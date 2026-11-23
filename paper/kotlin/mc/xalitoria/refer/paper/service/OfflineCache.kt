package mc.xalitoria.refer.paper.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * What the database holds of players, kept in memory for the placeholders, which are asked for on a region thread and must
 * not wait for it. The first request for a player starts a read in the background and has no answer yet ([get] is null);
 * after that the answer is what was read (or written directly by [put]), and it is read again in the background once it is
 * older than [maxAge] milliseconds while it keeps being asked for. What nobody asks for in [IDLE_MINUTES] minutes is dropped
 * by [sweep] unless kept.
 *
 * [load] gives null for a player who has no row, which is an answer too: [Read.value] is null then.
 */
class OfflineCache<T : Any>(
    private val scope: CoroutineScope,
    private val maxAge: () -> Long,
    private val failed: (UUID, Exception) -> Unit,
    private val load: suspend (UUID) -> T?,
) {
    class Read<T : Any>(
        @Volatile var value: T?,
        @Volatile var at: Long,
        @Volatile internal var version: Long = 0,
    ) {
        @Volatile
        var asked = System.currentTimeMillis()
    }

    private val entries = ConcurrentHashMap<UUID, Read<T>>()
    private val loading = ConcurrentHashMap.newKeySet<UUID>()
    private val epoch = AtomicLong()

    /** What was read of [player], or null while the first read is under way. */
    fun get(player: UUID): Read<T>? {
        val entry = entries[player]
        if (entry == null) {
            start(player)
            return null
        }
        val now = System.currentTimeMillis()
        entry.asked = now
        if (now - entry.at > maxAge()) start(player)
        return entry
    }

    /** What is held of [player] right now, without starting a read or touching its age. */
    fun peek(player: UUID): Read<T>? = entries[player]

    /**
     * Writes [value] straight into the cache for [player] as fresh now, superseding any background read already under way
     * so a local change is visible immediately.
     */
    fun put(player: UUID, value: T?) {
        entries[player] = Read(value, System.currentTimeMillis())
    }

    /** What is held of [player] is out of date: it is read again on the next request, and answers with what it has until then. */
    fun invalidate(player: UUID) {
        entries.computeIfPresent(player) { _, entry ->
            entry.at = 0
            entry.version++
            entry
        }
    }

    /** Forgets what is held of [player]. */
    fun forget(player: UUID) {
        entries.remove(player)
    }

    fun clear() {
        epoch.incrementAndGet()
        entries.clear()
    }

    /** Drops what has not been asked for lately, except players for whom [keep] is true. Run on a timer. */
    fun sweep(keep: (UUID) -> Boolean = { false }) {
        val limit = System.currentTimeMillis() - IDLE_MINUTES * 60_000
        entries.entries.removeIf { !keep(it.key) && it.value.asked < limit }
    }

    private fun start(player: UUID) {
        if (!loading.add(player)) return
        val startedEpoch = epoch.get()
        val snapshot = entries[player]
        val expectedVersion = snapshot?.version ?: 0L
        scope.launch {
            try {
                val value = load(player)
                val now = System.currentTimeMillis()
                entries.compute(player) { _, current ->
                    if (epoch.get() != startedEpoch) return@compute current
                    if (current !== snapshot) return@compute current
                    if (current != null && current.version != expectedVersion) return@compute current
                    if (current == null) Read(value, now) else {
                        current.value = value
                        current.at = now
                        current
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(player, e)
            } finally {
                loading.remove(player)
            }
        }
    }

    companion object {
        const val IDLE_MINUTES = 10L
    }
}
