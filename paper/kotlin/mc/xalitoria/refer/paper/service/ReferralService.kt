package mc.xalitoria.refer.paper.service

import com.xalitoria.util.bukkit.runConsoleCommand
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.send
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mc.xalitoria.refer.paper.XaliRefer
import mc.xalitoria.refer.paper.XaliRefer.Companion.debug
import mc.xalitoria.refer.paper.data.db.repository.Claim
import mc.xalitoria.refer.paper.data.db.repository.IpRepository
import mc.xalitoria.refer.paper.data.db.repository.PlayerRepository
import mc.xalitoria.refer.paper.data.db.repository.ReferralRepository
import mc.xalitoria.refer.paper.data.model.Profile
import mc.xalitoria.refer.paper.data.model.Referral
import mc.xalitoria.refer.paper.data.model.ReferralInfo
import mc.xalitoria.refer.paper.data.model.Ranked
import net.xalitoria.playtime.PlaytimeListener
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/**
 * What a referral goes through: the player joins with an address ([refer]), plays (XaliPlaytime counts the active time and
 * hands it over to [credit]) and the referral is complete once they have played long enough ([complete]).
 */
class ReferralService(private val plugin: XaliRefer) {
    private val board = AtomicReference<List<Ranked>>(emptyList())

    /**
     * What the database holds for each online player's own referral (open, completed, or none). Placeholders are asked on a
     * region thread, which must not wait for the database, so what they show comes from here.
     */
    private val online = ConcurrentHashMap<UUID, CachedState>()

    /** Serializes per-player mutations ([arrive], [refer], [credit], [complete], [remove], [restore]) without growing over time. */
    private val locks = Array(LOCK_STRIPES) { Mutex() }

    /** The referral of a player who is not online here, as the database holds it, for the placeholders; see [OfflineCache]. */
    private val offline = OfflineCache(plugin.scope, { OFFLINE_MAX_AGE_MILLIS }, { player, e -> plugin.logger.warning("Could not read the referral of $player: ${e.message}") }) {
        ReferralRepository.info(it)
    }

    private sealed interface CachedState {
        data object None : CachedState
        data class Open(val millis: Long, val referrer: UUID, val referrerName: String) : CachedState
        data class Done(val millis: Long, val referrer: UUID, val referrerName: String) : CachedState
    }

    private fun lockFor(uuid: UUID): Mutex = locks[(uuid.hashCode() and Int.MAX_VALUE) % LOCK_STRIPES]

    private fun toCachedState(info: ReferralInfo?): CachedState {
        val referral = info?.referral ?: return CachedState.None
        if (referral.isRemoved || referral.isSelf) return CachedState.None
        return if (referral.isRedeemed) CachedState.Done(referral.playtimeMillis, referral.referrer, info.referrerName)
        else CachedState.Open(referral.playtimeMillis, referral.referrer, info.referrerName)
    }

    private fun cacheOnline(uuid: UUID, state: CachedState) {
        if (plugin.server.getPlayer(uuid) != null) online[uuid] = state
    }

    private val config get() = plugin.config.data
    private val msg get() = plugin.messageConfig.data

    /** Active milliseconds a referral needs. */
    val required: Long get() = config.playtime.requirement().inWholeMilliseconds

    fun start() {
        plugin.playtime.addListener(plugin, PlaytimeListener { player, millis -> plugin.scope.launch { credit(player, millis) } })
        // The loop reads its interval anew each time, so a reload changes it without restarting anything.
        plugin.scope.launch {
            while (isActive) {
                refreshBoard()
                offline.sweep()
                delay(config.leaderboard.refresh())
            }
        }
    }

    // --- Joining ---------------------------------------------------------------------------------------------

    /** The name of the player an address refers to: `audizian` for `audizian.xalitoria.com`; null for any other address. */
    fun referrerName(host: String): String? = referrerName(host, config.domain)

    /**
     * A player comes in: their row, the address they joined from ([address], see [IpRepository.normalize]) for the log, the
     * referral they are finishing and referrals that were completed while they were away.
     */
    suspend fun arrive(player: Player, address: String?) {
        val uuid = player.uniqueId
        lockFor(uuid).withLock {
            PlayerRepository.seen(uuid, player.name)
            if (address != null && config.log.enabled) {
                // The log is for admins; failing to write it must not keep the player from their referral.
                try {
                    IpRepository.record(uuid, player.name, address)
                } catch (e: Exception) {
                    plugin.logger.fail("Failed to log the address of ${player.name}", e)
                }
            }

            val state = toCachedState(ReferralRepository.info(uuid))
            cacheOnline(uuid, state)
            if (state is CachedState.Open) {
                debug("{0} is finishing a referral by {1}: {2} ms of {3}", player.name, state.referrerName, state.millis, required)
            }

            val completed = ReferralRepository.takeUnannounced(uuid)
            if (completed.isNotEmpty()) player send msg.referral.completedWhileAway(completed.size, completed.joinToString(", "))
        }
    }

    /**
     * [player] connected with [host]. If that is a referral address, records it (or switches to it when `referral.lock-in` is
     * false and the existing referral is still open, resetting playtime to 0), unless the player is the referrer, the referrer
     * has never logged in, the player is locked in or already completed a referral, or joined too long ago. [firstPlayed] is
     * when they first joined the server.
     *
     * The proxy sends the host when the player joins the network, not at every server, so a player using their own
     * address is told so once per visit. Alts are allowed; the address log is there for a person to review them.
     */
    suspend fun refer(player: Player, host: String, firstPlayed: Long) {
        val name = referrerName(host) ?: return
        // An address of the server itself (play.xalitoria.com) is nobody's referral, and not worth a message.
        if (name in config.referral.reserved.map { it.trim().lowercase() }) return
        val uuid = player.uniqueId
        debug("{0} joined with the address of {1}", player.name, name)

        // Never allow a player to refer themselves, even before touching the database.
        if (name.equals(player.name, ignoreCase = true)) {
            player send msg.referral.self
            return
        }

        lockFor(uuid).withLock {
            // The proxy's message can arrive before arrive() has written the player's row.
            PlayerRepository.seen(uuid, player.name)
            val referrer = PlayerRepository.byName(name) ?: knownToServer(name, excludeUuid = uuid)
            if (referrer == null) {
                player send msg.referral.unknownReferrer(name)
                return
            }
            if (referrer.uuid == uuid) {
                player send msg.referral.self
                return
            }

            val lockIn = config.referral.lockIn
            val existing = ReferralRepository.info(uuid)
            val existingRef = existing?.referral?.takeUnless { it.isSelf }
            if (existingRef != null) {
                // Rejoining with the same referral address is silent, even past the window or after completion.
                if (existingRef.referrer == referrer.uuid) return
                if (existingRef.isRedeemed) {
                    player send msg.referral.alreadyCompleted
                    return
                }
                if (existingRef.isRemoved) {
                    player send msg.referral.alreadyReferred
                    return
                }
                if (lockIn) {
                    player send msg.referral.locked(existing.referrerName)
                    return
                }
            } else {
                val window = config.referral.window()
                if (window.isPositive() && firstPlayed > 0 && System.currentTimeMillis() - firstPlayed > window.inWholeMilliseconds) {
                    player send msg.referral.tooLate(words(window.inWholeSeconds))
                    return
                }
            }

            val requirement = words(config.playtime.requirement().inWholeSeconds)
            when (val claim = ReferralRepository.claim(uuid, player.name, referrer.uuid, lockIn = lockIn)) {
                Claim.Created -> {
                    cacheOnline(uuid, CachedState.Open(0, referrer.uuid, referrer.name))
                    offline.invalidate(uuid)
                    player send if (lockIn) msg.referral.joinedLocked(referrer.name, requirement) else msg.referral.joined(referrer.name, requirement)
                }
                is Claim.Switched -> {
                    cacheOnline(uuid, CachedState.Open(0, referrer.uuid, referrer.name))
                    offline.invalidate(uuid)
                    debug("{0} switched referral to {1}, resetting playtime", player.name, referrer.name)
                    player send msg.referral.switched(referrer.name, requirement)
                }
                // The same address again is what every later join with it is; only another referrer is worth saying.
                is Claim.Already -> if (claim.referrer != referrer.uuid) {
                    when {
                        claim.redeemed -> player send msg.referral.alreadyCompleted
                        lockIn && !claim.removed -> {
                            val currentName = PlayerRepository.get(claim.referrer)?.name ?: "?"
                            player send msg.referral.locked(currentName)
                        }
                        else -> player send msg.referral.alreadyReferred
                    }
                }
                Claim.Self -> player send msg.referral.self
            }
        }
    }

    /**
     * A player this server has had that the database has not seen yet, such as one who last played before the plugin was
     * installed: found in the server's own name cache, and added. Null when the server doesn't know the name either, or
     * the name belongs to someone who never played.
     */
    private suspend fun knownToServer(name: String, excludeUuid: UUID): Profile? {
        val offline = plugin.server.getOfflinePlayerIfCached(name)?.takeIf { it.hasPlayedBefore() } ?: return null
        val profile = Profile(offline.uniqueId, offline.name ?: name)
        if (profile.uuid != excludeUuid) {
            PlayerRepository.seen(profile.uuid, profile.name)
            debug("{0} was not in the database; added from the server's cache", profile.name)
        }
        return profile
    }

    /** The player leaves; what they earned since the last credit still arrives, and is counted. */
    fun leave(uuid: UUID) {
        online.remove(uuid)
        offline.invalidate(uuid)
    }

    // --- Playing ---------------------------------------------------------------------------------------------

    /**
     * XaliPlaytime counted [millis] of active time for [player] and saved it: adds it to their referral, if they have an open
     * one, and completes it if it is enough. One guarded statement, so a second server or an admin completing it at the same
     * time cannot count it twice. Players without a referral cost one lookup.
     */
    suspend fun credit(player: UUID, millis: Long) {
        var completed = false
        lockFor(player).withLock {
            offline.invalidate(player)
            val total = try {
                ReferralRepository.addPlaytime(player, millis)
            } catch (e: Exception) {
                plugin.logger.fail("Failed to save the playtime of $player", e)
                return
            }
            if (total == null) {
                // There is no open referral: none, completed from another server, or removed.
                if (online[player] is CachedState.Open) {
                    cacheOnline(player, toCachedState(ReferralRepository.info(player)))
                }
                return
            }
            online.computeIfPresent(player) { _, current ->
                if (current is CachedState.Open) current.copy(millis = total) else current
            }
            if (total >= required) completed = completeLocked(player)
        }
        if (completed) refreshBoard()
    }

    /**
     * Active milliseconds [referral] has as of now: what the database holds, and what its player has earned since XaliPlaytime
     * last handed time over (nothing for a player who is not online here). Answered from memory.
     */
    fun progress(referral: Referral): Long {
        val state = online[referral.referred] as? CachedState.Open ?: return referral.playtimeMillis
        return state.millis + plugin.playtime.pendingActive(referral.referred)
    }

    /** [progress] of the referral [uuid] is finishing on this server, or null when there isn't one. */
    fun progress(uuid: UUID): Long? = (online[uuid] as? CachedState.Open)?.let { it.millis + plugin.playtime.pendingActive(uuid) }

    /** How far the referral of a player is, for a placeholder. */
    sealed interface Progress {
        /** Not read yet: a player who is not online here is read in the background. */
        data object Unknown : Progress

        /** No referral, or a referral that was removed from the count. */
        data object None : Progress

        /** The active milliseconds counted towards a referral that is open, and who referred the player. */
        data class Open(val millis: Long, val referrer: String) : Progress

        /** A completed referral, with the active milliseconds it had and who referred the player. */
        data class Done(val millis: Long, val referrer: String) : Progress

        /** Active seconds counted towards the referral; 0 when there is none, null while an offline player is being read. */
        fun seconds(): Long? = when (this) {
            Unknown -> null
            None -> 0
            is Open -> millis / 1000
            is Done -> millis / 1000
        }

        /** Percent of [required] done; empty while loading, 0 with no referral, 100 when complete. */
        fun percent(required: Long): String = when (this) {
            Unknown -> ""
            None -> "0"
            is Open -> (millis * 100 / required.coerceAtLeast(1)).coerceIn(0, 100).toString()
            is Done -> "100"
        }

        /** Name of the referrer, or null when there is none or it has not been read yet. */
        fun referrerName(): String? = when (this) {
            Unknown, None -> null
            is Open -> referrer
            is Done -> referrer
        }

        /** Referrer's referral address (`<referrer>.<domain>`), or empty when there is none. */
        fun referrerAddress(domain: String): String = referrerName()?.let { "$it.$domain" }.orEmpty()
    }

    /**
     * [progress] for a player who may not be online here ([isOnline] says whether they are): from memory for one who is, and for one who
     * is not, what the database held of their referral when it was last read in the background.
     */
    fun progressOf(uuid: UUID, isOnline: Boolean): Progress {
        when (val state = online[uuid]) {
            is CachedState.Open -> return Progress.Open(state.millis + plugin.playtime.pendingActive(uuid), state.referrerName)
            is CachedState.Done -> return Progress.Done(state.millis, state.referrerName)
            CachedState.None -> return Progress.None
            null -> if (isOnline) return Progress.None
        }
        val read = offline.get(uuid) ?: return Progress.Unknown
        val info = read.value
        val referral = info?.referral
        return when {
            referral == null || referral.isRemoved || referral.isSelf -> Progress.None
            referral.isRedeemed -> Progress.Done(referral.playtimeMillis, info.referrerName)
            else -> Progress.Open(referral.playtimeMillis, info.referrerName)
        }
    }

    /**
     * Completes the referral of [referred], if it is open: tells the players, runs the commands of `completion`, and
     * brings the leaderboard up to date. False when it was complete already, by this server or another.
     */
    suspend fun complete(referred: UUID): Boolean {
        val completed = lockFor(referred).withLock { completeLocked(referred) }
        if (completed) refreshBoard()
        return completed
    }

    private suspend fun completeLocked(referred: UUID): Boolean {
        val referral = ReferralRepository.get(referred) ?: return false
        if (referral.isSelf) return false
        if (!ReferralRepository.redeem(referred)) return false
        offline.invalidate(referred)

        val names = PlayerRepository.getAll(listOf(referred, referral.referrer))
        val player = names[referred]?.name ?: "?"
        val referrer = names[referral.referrer]?.name ?: "?"
        cacheOnline(referred, CachedState.Done(referral.playtimeMillis, referral.referrer, referrer))
        val standing = ReferralRepository.standing(referral.referrer, referrer)
        debug("{0}'s referral by {1} is complete", player, referrer)

        plugin.server.getPlayer(referred)?.send(msg.referral.completed(referrer))
        val referrerOnline = plugin.server.getPlayer(referral.referrer)
        if (referrerOnline != null) {
            referrerOnline send msg.referral.completedReferrer(player, standing.total.toString())
            ReferralRepository.markAnnounced(referred)
        }

        for (template in config.completion.commands) {
            val command = template
                .replace("{player}", player)
                .replace("{player_uuid}", referred.toString())
                .replace("{referrer}", referrer)
                .replace("{referrer_uuid}", referral.referrer.toString())
                .removePrefix("/")
            debug("Running '{0}'", command)
            plugin.runConsoleCommand(command)
        }
        return true
    }

    // --- Review ----------------------------------------------------------------------------------------------

    /**
     * Takes the referral of [referred] out of the count, as [by]: it stops earning time, can't complete and is not counted
     * for the referrer, whether it was complete or not. Commands that ran when it completed are not undone. False when
     * there is no referral or it is out already.
     */
    suspend fun remove(referred: UUID, by: String): Boolean {
        val removed = lockFor(referred).withLock {
            if (!ReferralRepository.remove(referred, by)) return@withLock false
            cacheOnline(referred, CachedState.None)
            offline.invalidate(referred)
            debug("{0} removed the referral of {1}", by, referred)
            true
        }
        if (removed) refreshBoard()
        return removed
    }

    /**
     * Puts the referral of [referred] back in the count. One that had not completed carries on from the time it had, for a
     * player who is online, and completes at once if that is enough. False when it isn't removed.
     */
    suspend fun restore(referred: UUID): Boolean {
        val restored = lockFor(referred).withLock {
            if (!ReferralRepository.restore(referred)) return@withLock false
            offline.invalidate(referred)
            val info = ReferralRepository.info(referred)
            val referral = info?.referral
            if (referral != null && !referral.isSelf) {
                if (!referral.isRedeemed && referral.playtimeMillis >= required) {
                    completeLocked(referred)
                } else {
                    cacheOnline(referred, toCachedState(info))
                }
            } else {
                cacheOnline(referred, CachedState.None)
            }
            debug("The referral of {0} is restored", referred)
            true
        }
        if (restored) refreshBoard()
        return restored
    }

    // --- The leaderboard -------------------------------------------------------------------------------------

    /** Everyone with a completed referral, as of the last refresh. */
    fun leaderboard(): List<Ranked> = board.get()

    fun positionOf(uuid: UUID): Int? = board.get().firstOrNull { it.standing.uuid == uuid }?.position

    suspend fun refreshBoard() {
        try {
            board.set(ReferralRepository.leaderboard())
        } catch (e: Exception) {
            plugin.logger.fail("Failed to refresh the leaderboard", e)
        }
    }

    /** [seconds] in the words of the language. */
    fun words(seconds: Long): String = msg.words.duration(seconds)

    /** The address [player] joined from, as the log has it; null when there isn't one to know. */
    fun addressOf(player: Player): String? = IpRepository.normalize(player.address?.address)

    /** [Profile] of a player who is online, without asking the database. */
    fun profileOf(player: Player) = Profile(player.uniqueId, player.name)

    companion object {
        private const val OFFLINE_MAX_AGE_MILLIS = 30_000L
        private const val LOCK_STRIPES = 64
        private val NAME = Regex("[a-z0-9_]{1,24}")

        /**
         * The player named by the first part of [host] when it is a subdomain of [domain], in any case and with or
         * without a port; null otherwise. `a.b.xalitoria.com` names no one: a name has no dot.
         */
        fun referrerName(host: String, domain: String): String? {
            val clean = host.trim().lowercase().substringBeforeLast(':').trimEnd('.')
            val suffix = "." + domain.trim().lowercase().trim('.')
            if (!clean.endsWith(suffix)) return null
            return clean.removeSuffix(suffix).takeIf { NAME.matches(it) }
        }

        /** A winner among [entries], each with as many tickets as their total; null when there are none. */
        fun draw(entries: List<Ranked>, random: Random = Random): Profile? {
            val total = entries.sumOf { it.standing.total }
            if (total <= 0) return null
            var ticket = random.nextInt(total)
            for (entry in entries) {
                ticket -= entry.standing.total
                if (ticket < 0) return Profile(entry.standing.uuid, entry.standing.name)
            }
            return null
        }
    }
}
