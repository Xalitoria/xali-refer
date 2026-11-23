import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mc.xalitoria.refer.paper.service.OfflineCache
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the placeholders keep of a player who is not online: read in the background, never waited for. */
class OfflineReads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val reads = AtomicInteger()
    private val rows = HashMap<UUID, Long>()
    private val failures = ArrayList<UUID>()
    private var maxAge = 60_000L
    private val cache = OfflineCache<Long>(scope, { maxAge }, { player, _ -> failures.add(player) }) {
        reads.incrementAndGet()
        rows[it]
    }
    private val alice = UUID.randomUUID()

    @AfterTest
    fun stop() = scope.cancel()

    private fun <T : Any> waitFor(read: () -> T?): T? {
        repeat(200) {
            read()?.let { return it }
            Thread.sleep(10)
        }
        return null
    }

    @Test
    fun `the first request has no answer and starts one read`() {
        rows[alice] = 7
        assertNull(cache.get(alice))
        cache.get(alice)
        assertEquals(7, waitFor { cache.get(alice) }?.value)
        assertEquals(1, reads.get())
    }

    @Test
    fun `a player with no row is an answer, not a missing one`() {
        val read = waitFor { cache.get(alice) }
        assertNotNull(read)
        assertNull(read.value)
    }

    @Test
    fun `an old answer is given again while it is read anew`() {
        rows[alice] = 1
        waitFor { cache.get(alice) }
        rows[alice] = 2
        cache.invalidate(alice)
        assertEquals(1, cache.get(alice)?.value)
        assertEquals(2, waitFor { cache.get(alice)?.takeIf { it.value == 2L } }?.value)
        maxAge = 0
        rows[alice] = 3
        Thread.sleep(5)
        cache.get(alice)
        assertEquals(3, waitFor { cache.get(alice)?.takeIf { it.value == 3L } }?.value)
    }

    @Test
    fun `a read that fails is told and tried again on the next request`() {
        val broken = OfflineCache<Long>(scope, { 60_000 }, { player, _ -> failures.add(player) }) { error("down") }
        assertNull(broken.get(alice))
        assertTrue(waitFor { failures.firstOrNull() } == alice)
        assertNull(broken.get(alice))
    }

    @Test
    fun `forgotten players are read again`() {
        rows[alice] = 1
        waitFor { cache.get(alice) }
        cache.forget(alice)
        assertNull(cache.get(alice))
        assertEquals(1, waitFor { cache.get(alice) }?.value)
        assertEquals(2, reads.get())
    }

    @Test
    fun `put writes immediately and supersedes an in-flight background read`() {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val slow = OfflineCache<Long>(scope, { 60_000 }, { player, _ -> failures.add(player) }) {
            started.complete(Unit)
            release.await()
            10L
        }
        assertNull(slow.get(alice))
        waitFor { if (started.isCompleted) Unit else null }
        // A local mutation writes the newer value while the background read is still in flight.
        slow.put(alice, 42L)
        assertEquals(42L, slow.get(alice)?.value)
        release.complete(Unit)
        Thread.sleep(30)
        assertEquals(42L, slow.peek(alice)?.value)
    }

    @Test
    fun `invalidating during an in-flight read discards the stale result and reloads`() {
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val attempt = AtomicInteger()
        var age = 60_000L
        val slow = OfflineCache<Long>(scope, { age }, { player, _ -> failures.add(player) }) {
            val n = attempt.incrementAndGet()
            if (n == 1) {
                firstStarted.complete(Unit)
                releaseFirst.await()
                1L
            } else {
                2L
            }
        }
        slow.put(alice, 0L)
        age = 0L
        Thread.sleep(5)
        // Triggers refresh #1 in the background.
        assertEquals(0L, slow.get(alice)?.value)
        waitFor { if (firstStarted.isCompleted) Unit else null }
        age = 60_000L
        // Invalidate while refresh #1 is still in flight.
        slow.invalidate(alice)
        releaseFirst.complete(Unit)
        // Refresh #1's stale result (1L) must be discarded and at stays 0, so the next get triggers refresh #2 (2L).
        assertEquals(2L, waitFor { slow.get(alice)?.takeIf { it.value == 2L } }?.value)
        assertEquals(2, attempt.get())
    }

    @Test
    fun `sweep drops idle entries unless kept`() {
        val bob = UUID.randomUUID()
        cache.put(alice, 1L)
        cache.put(bob, 2L)
        val stale = System.currentTimeMillis() - (OfflineCache.IDLE_MINUTES + 1) * 60_000
        cache.peek(alice)!!.asked = stale
        cache.peek(bob)!!.asked = stale
        cache.sweep(keep = { it == alice })
        assertEquals(1L, cache.peek(alice)?.value)
        assertNull(cache.peek(bob))
    }
}
