package mc.xalitoria.refer.paper.service

import com.xalitoria.util.bukkit.runConsoleCommand
import com.xalitoria.util.cache.OfflineCache
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.send
import com.xalitoria.util.time.Period
import com.xalitoria.util.time.Snapshot
import kotlinx.coroutines.CancellationException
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
import mc.xalitoria.refer.paper.data.model.Ranked
import mc.xalitoria.refer.paper.data.model.Referral
import mc.xalitoria.refer.paper.data.model.ReferralInfo
import mc.xalitoria.refer.paper.data.model.Standing
import net.xalitoria.playtime.PlaytimeListener
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/**
 * What a referral goes through: the player joins with an address ([refer]), plays (XaliPlaytime counts the active time and
 * hands it over to [credit]) and the referral is complete once they have played long enough ([complete]).
 */
class ReferralService(private val plugin: XaliRefer) {
    private val boards = AtomicReference<Map<Period, Snapshot<Ranked>>>(emptyMap())

    /** Serializes per-player referral mutations ([arrive], [refer], [credit], [complete], [remove], [restore]) without growing over time. */
    private val locks = Array(LOCK_STRIPES) { Mutex() }

    /**
     * Serializes per-player standing updates ([addBonus], [completeLocked], [remove], [restore], [arrive]).
     * Always acquired after [locks] when both are held, never before.
     */
    private val standingLocks = Array(LOCK_STRIPES) { Mutex() }

    /**
     * Each player's own referral (open, completed, or none), kept in memory for the placeholders; loaded on join, updated
     * immediately on local changes, and refreshed in the background after [CACHE_MAX_AGE_MILLIS] while asked for.
     */
    private val referrals = OfflineCache<UUID, _>(plugin.scope, { CACHE_MAX_AGE_MILLIS }, { player, e -> plugin.logger.warning("Could not read the referral of $player: ${e.message}") }) {
        ReferralRepository.info(it)
    }

    /**
     * Each player's referral standing (completed referrals, bonus, and total), kept in memory for the `count*` placeholders;
     * loaded on join, updated immediately on local changes, and refreshed in the background after [CACHE_MAX_AGE_MILLIS]
     * while asked for. Separate from the boards so bonuses and completions show immediately and zero/negative totals still keep
     * their referral and bonus parts.
     */
    private val standings = OfflineCache<UUID, _>(plugin.scope, { CACHE_MAX_AGE_MILLIS }, { player, e -> plugin.logger.warning("Could not read the standing of $player: ${e.message}") }) {
        ReferralRepository.standing(it, "")
    }

    private fun lockFor(uuid: UUID): Mutex = locks[(uuid.hashCode() and Int.MAX_VALUE) % LOCK_STRIPES]

    private fun standingLockFor(uuid: UUID): Mutex = standingLocks[(uuid.hashCode() and Int.MAX_VALUE) % LOCK_STRIPES]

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
                val keepOnline = { id: UUID -> plugin.server.getPlayer(id) != null }
                referrals.sweep(keepOnline)
                standings.sweep(keepOnline)
                // Not past midnight, when the board of the day (and of a week, month or year that ends with it) starts over.
                val now = System.currentTimeMillis()
                delay(minOf(config.leaderboard.refresh().inWholeMilliseconds, config.leaderboard.clock().nextBoundary(now) - now + 1_000))
            }
        }
    }

    // --- Joining ---------------------------------------------------------------------------------------------

    /** The name of the player an address refers to: `audizian` for `audizian.xalitoria.com`; null for any other address. */
    fun referrerName(host: String): String? = referrerName(host, config.domain)

    /**
     * A player comes in: their row, the address they joined from ([address], see [IpRepository.normalize]) for the log, the
     * referral they are finishing, their current standing, and referrals that were completed while they were away.
     */
    suspend fun arrive(player: Player, address: String?) {
        val uuid = player.uniqueId
        lockFor(uuid).withLock {
            PlayerRepository.seen(uuid, player.name)
            val info = ReferralRepository.info(uuid)
            referrals.put(uuid, info)
            standingLockFor(uuid).withLock {
                standings.put(uuid, ReferralRepository.standing(uuid, player.name))
            }
            val referral = info?.referral
            if (referral != null && !referral.isRemoved && !referral.isSelf && !referral.isRedeemed) {
                debug("{0} is finishing a referral by {1}: {2} ms of {3}", player.name, info.referrerName, referral.playtimeMillis, required)
            }

            if (address != null && config.log.enabled) {
                // The log is for admins; failing to write it must not keep the player from their referral.
                try {
                    IpRepository.record(uuid, player.name, address)
                } catch (e: Exception) {
                    plugin.logger.fail("Failed to log the address of ${player.name}", e)
                }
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
            val now = System.currentTimeMillis()
            when (val claim = ReferralRepository.claim(uuid, player.name, referrer.uuid, lockIn = lockIn, now = now)) {
                Claim.Created -> {
                    referrals.put(uuid, ReferralInfo(Referral(uuid, referrer.uuid, now, 0, null, null, null, false), referrer.name))
                    player send if (lockIn) msg.referral.joinedLocked(referrer.name, requirement) else msg.referral.joined(referrer.name, requirement)
                }
                is Claim.Switched -> {
                    referrals.put(uuid, ReferralInfo(Referral(uuid, referrer.uuid, now, 0, null, null, null, false), referrer.name))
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
        referrals.invalidate(uuid)
        standings.invalidate(uuid)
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
            val total = try {
                ReferralRepository.addPlaytime(player, millis)
            } catch (e: Exception) {
                plugin.logger.fail("Failed to save the playtime of $player", e)
                return
            }
            if (total == null) {
                // There is no open referral: none, completed from another server, or removed.
                if (referrals.peek(player)?.value?.referral?.let { !it.isRemoved && !it.isSelf } == true) refreshReferral(player)
                return
            }
            val current = referrals.peek(player)?.value
            if (current != null && !current.referral.isRedeemed && !current.referral.isRemoved && !current.referral.isSelf) {
                referrals.put(player, current.copy(referral = current.referral.copy(playtimeMillis = total)))
            } else {
                refreshReferral(player)
            }
            // The time is saved whether or not the cache could be read again, so completion is judged either way.
            if (total >= required) completed = completeLocked(player)
        }
        if (completed) refreshBoard()
    }

    /**
     * Reads the referral of [uuid] again into the cache. A read that fails is logged and leaves the entry to be read on the next
     * request (the playtime that [credit] saved must not be lost to it), and does not stop what the caller goes on to do.
     */
    private suspend fun refreshReferral(uuid: UUID) {
        try {
            referrals.put(uuid, ReferralRepository.info(uuid))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            plugin.logger.fail("Failed to read the referral of $uuid", e)
            referrals.invalidate(uuid)
        }
    }

    /**
     * Active milliseconds [referral] has as of now, capped at [required]: what the database holds, plus what its player has
     * earned since XaliPlaytime last handed time over (nothing for a player who is not online here). Answered from memory.
     */
    fun progress(referral: Referral): Long {
        val raw = if (referral.isRedeemed || referral.isRemoved || referral.isSelf || plugin.server.getPlayer(referral.referred) == null) {
            referral.playtimeMillis
        } else {
            referral.playtimeMillis + plugin.playtime.pendingActive(referral.referred)
        }
        return raw.coerceIn(0, required.coerceAtLeast(0))
    }

    /** [progress] of the referral [uuid] is finishing on this server, capped at [required], or null when there isn't one. */
    fun progress(uuid: UUID): Long? {
        if (plugin.server.getPlayer(uuid) == null) return null
        val referral = referrals.peek(uuid)?.value?.referral?.takeIf { !it.isRedeemed && !it.isRemoved && !it.isSelf } ?: return null
        return (referral.playtimeMillis + plugin.playtime.pendingActive(uuid)).coerceIn(0, required.coerceAtLeast(0))
    }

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

        /** Active seconds counted towards the referral, capped at [required]; 0 when there is none, null while an offline player is being read. */
        fun seconds(required: Long): Long? = when (this) {
            Unknown -> null
            None -> 0
            is Open -> millis.coerceIn(0, required.coerceAtLeast(0)) / 1000
            is Done -> millis.coerceIn(0, required.coerceAtLeast(0)) / 1000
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
     * [progress] for a player who may not be online here ([isOnline] says whether they are): answered from memory, adding
     * live pending playtime from XaliPlaytime when [isOnline] is true, and refreshed in the background after
     * [CACHE_MAX_AGE_MILLIS].
     */
    fun progressOf(uuid: UUID, isOnline: Boolean): Progress {
        val read = referrals.get(uuid) ?: return if (isOnline) Progress.None else Progress.Unknown
        val info = read.value
        val referral = info?.referral
        return when {
            referral == null || referral.isRemoved || referral.isSelf -> Progress.None
            referral.isRedeemed -> Progress.Done(referral.playtimeMillis, info.referrerName)
            else -> Progress.Open(referral.playtimeMillis + if (isOnline) plugin.playtime.pendingActive(uuid) else 0L, info.referrerName)
        }
    }

    /**
     * What [uuid] has as of now: completed referrals, bonus referrals, and their total (never below 0). Answered from
     * memory so placeholders never wait for the database, and refreshed in the background after [CACHE_MAX_AGE_MILLIS];
     * while the first background read of an uncached player is under way, falls back to the leaderboard snapshot or zeroes.
     */
    fun standingOf(uuid: UUID): Standing {
        standings.get(uuid)?.value?.let { return it }
        return leaderboard().firstOrNull { it.standing.uuid == uuid }?.standing ?: Standing(uuid, "", 0, 0)
    }

    /** Writes a freshly read [standing] into memory so placeholders reflect it straight away. */
    fun cacheStanding(uuid: UUID, standing: Standing) {
        standings.put(uuid, standing)
    }

    /**
     * Adds [amount] (negative to take) to the bonus of [uuid], updates the cached standing straight away so placeholders
     * show it immediately, and brings the leaderboard up to date. Returns the player's new bonus.
     */
    suspend fun addBonus(uuid: UUID, name: String, amount: Int): Int {
        val standing = standingLockFor(uuid).withLock {
            ReferralRepository.addBonusAndStanding(uuid, name, amount).also { standings.put(uuid, it) }
        }
        refreshBoard()
        return standing.bonus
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
        val now = System.currentTimeMillis()
        if (!ReferralRepository.redeem(referred, now = now)) return false

        val names = PlayerRepository.getAll(listOf(referred, referral.referrer))
        val player = names[referred]?.name ?: "?"
        val referrer = names[referral.referrer]?.name ?: "?"
        referrals.put(referred, ReferralInfo(referral.copy(redeemed = now), referrer))
        val standing = standingLockFor(referral.referrer).withLock {
            ReferralRepository.standing(referral.referrer, referrer).also { standings.put(referral.referrer, it) }
        }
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
            val existing = ReferralRepository.get(referred)
            if (!ReferralRepository.remove(referred, by)) return@withLock false
            referrals.put(referred, null)
            if (existing != null && !existing.isSelf && existing.isRedeemed) {
                standingLockFor(existing.referrer).withLock {
                    val referrerName = PlayerRepository.get(existing.referrer)?.name ?: "?"
                    standings.put(existing.referrer, ReferralRepository.standing(existing.referrer, referrerName))
                }
            }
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
            val info = ReferralRepository.info(referred)
            val referral = info?.referral
            if (referral != null && !referral.isSelf) {
                if (!referral.isRedeemed && referral.playtimeMillis >= required) {
                    completeLocked(referred)
                } else {
                    referrals.put(referred, info)
                    if (referral.isRedeemed) {
                        standingLockFor(referral.referrer).withLock {
                            standings.put(referral.referrer, ReferralRepository.standing(referral.referrer, info.referrerName))
                        }
                    }
                }
            } else {
                referrals.put(referred, null)
            }
            debug("The referral of {0} is restored", referred)
            true
        }
        if (restored) refreshBoard()
        return restored
    }

    // --- The leaderboard -------------------------------------------------------------------------------------

    /**
     * Everyone with a completed referral in [period] on the server's clock, as of the last refresh; of all time it has the bonuses too.
     * Empty for a calendar period that ended since (yesterday's board is not today's) until it is read again, which happens at midnight.
     */
    fun leaderboard(period: Period = Period.ALL): List<Ranked> = boards.get()[period]?.at().orEmpty()

    fun positionOf(uuid: UUID, period: Period = Period.ALL): Int? = leaderboard(period).firstOrNull { it.standing.uuid == uuid }?.position

    /** The referrals [uuid] completed in [period]; 0 for all but the players on that board. */
    fun countIn(uuid: UUID, period: Period): Int =
        if (period == Period.ALL) standingOf(uuid).total else leaderboard(period).firstOrNull { it.standing.uuid == uuid }?.standing?.referrals ?: 0

    suspend fun refreshBoard() {
        try {
            val clock = config.leaderboard.clock()
            val now = System.currentTimeMillis()
            boards.set(Period.entries.associateWith { period ->
                val window = clock.window(period, now)
                Snapshot(window, ReferralRepository.leaderboard(window))
            })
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
        private const val CACHE_MAX_AGE_MILLIS = 15_000L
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
