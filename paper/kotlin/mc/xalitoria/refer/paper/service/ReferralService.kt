package mc.xalitoria.refer.paper.service

import com.xalitoria.util.bukkit.runConsoleCommand
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.send
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import mc.xalitoria.refer.paper.XaliRefer
import mc.xalitoria.refer.paper.XaliRefer.Companion.debug
import mc.xalitoria.refer.paper.data.db.repository.Claim
import mc.xalitoria.refer.paper.data.db.repository.IpRepository
import mc.xalitoria.refer.paper.data.db.repository.PlayerRepository
import mc.xalitoria.refer.paper.data.db.repository.ReferralRepository
import mc.xalitoria.refer.paper.data.model.Profile
import mc.xalitoria.refer.paper.data.model.Referral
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
     * The active milliseconds the database has for each player who is online and has a referral to finish. Placeholders are
     * asked on a region thread, which must not wait for the database, so what they show comes from here.
     */
    private val open = ConcurrentHashMap<UUID, Long>()

    /** The referral of a player who is not online here, as the database holds it, for the placeholders; see [OfflineCache]. */
    private val offline = OfflineCache(plugin.scope, { OFFLINE_MAX_AGE_MILLIS }, { player, e -> plugin.logger.warning("Could not read the referral of $player: ${e.message}") }) {
        ReferralRepository.get(it)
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
        PlayerRepository.seen(uuid, player.name)
        if (address != null && config.log.enabled) {
            // The log is for admins; failing to write it must not keep the player from their referral.
            try {
                IpRepository.record(uuid, player.name, address)
            } catch (e: Exception) {
                plugin.logger.fail("Failed to log the address of ${player.name}", e)
            }
        }

        val referral = ReferralRepository.get(uuid)
        if (referral != null && !referral.isRedeemed && !referral.isRemoved) {
            open[uuid] = referral.playtimeMillis
            debug("{0} is finishing a referral: {1} ms of {2}", player.name, referral.playtimeMillis, required)
        }

        val completed = ReferralRepository.takeUnannounced(uuid)
        if (completed.isNotEmpty()) player send msg.referral.completedWhileAway(completed.size, completed.joinToString(", "))
    }

    /**
     * [player] connected with [host]. If that is a referral address, records it, unless the player is the referrer, has
     * been referred before or joined too long ago, and tells them. [firstPlayed] is when they first joined the server.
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

        // The proxy's message can arrive before arrive() has written the player's row, and their own address has to find them.
        PlayerRepository.seen(uuid, player.name)
        val referrer = PlayerRepository.byName(name) ?: knownToServer(name)
        if (referrer == null) {
            player send msg.referral.unknownReferrer(name)
            return
        }
        if (referrer.uuid == uuid) {
            player send msg.referral.self
            return
        }
        val window = config.referral.window()
        if (window.isPositive() && firstPlayed > 0 && System.currentTimeMillis() - firstPlayed > window.inWholeMilliseconds) {
            player send msg.referral.tooLate(words(window.inWholeSeconds))
            return
        }
        when (val claim = ReferralRepository.claim(uuid, player.name, referrer.uuid)) {
            Claim.Created -> {
                open[uuid] = 0
                offline.invalidate(uuid)
                player send msg.referral.joined(referrer.name, words(config.playtime.requirement().inWholeSeconds))
            }
            // The same address again is what every later join with it is; only another referrer is worth saying.
            is Claim.Already -> if (claim.referrer != referrer.uuid) player send msg.referral.alreadyReferred
        }
    }

    /**
     * A player this server has had that the database has not seen yet, such as one who last played before the plugin was
     * installed: found in the server's own name cache, and added. Null when the server doesn't know the name either, or
     * the name belongs to someone who never played.
     */
    private suspend fun knownToServer(name: String): Profile? {
        val offline = plugin.server.getOfflinePlayerIfCached(name)?.takeIf { it.hasPlayedBefore() } ?: return null
        val profile = Profile(offline.uniqueId, offline.name ?: name)
        PlayerRepository.seen(profile.uuid, profile.name)
        debug("{0} was not in the database; added from the server's cache", profile.name)
        return profile
    }

    /** The player leaves; what they earned since the last credit still arrives, and is counted. */
    fun leave(uuid: UUID) {
        open.remove(uuid)
        offline.invalidate(uuid)
    }

    // --- Playing ---------------------------------------------------------------------------------------------

    /**
     * XaliPlaytime counted [millis] of active time for [player] and saved it: adds it to their referral, if they have an open
     * one, and completes it if it is enough. One guarded statement, so a second server or an admin completing it at the same
     * time cannot count it twice. Players without a referral cost one lookup.
     */
    suspend fun credit(player: UUID, millis: Long) {
        offline.invalidate(player)
        val total = try {
            ReferralRepository.addPlaytime(player, millis)
        } catch (e: Exception) {
            plugin.logger.fail("Failed to save the playtime of $player", e)
            return
        }
        if (total == null) {
            // There is no open referral: none, completed from another server, or removed.
            open.remove(player)
            return
        }
        open.computeIfPresent(player) { _, _ -> total }
        if (total >= required) complete(player)
    }

    /**
     * Active milliseconds [referral] has as of now: what the database holds, and what its player has earned since XaliPlaytime
     * last handed time over (nothing for a player who is not online here). Answered from memory.
     */
    fun progress(referral: Referral): Long {
        val cached = open[referral.referred] ?: return referral.playtimeMillis
        return cached + plugin.playtime.pendingActive(referral.referred)
    }

    /** [progress] of the referral [uuid] is finishing on this server, or null when there isn't one. */
    fun progress(uuid: UUID): Long? = open[uuid]?.let { it + plugin.playtime.pendingActive(uuid) }

    /** How far the referral of a player is, for a placeholder. */
    sealed interface Progress {
        /** Not read yet: a player who is not online here is read in the background. */
        data object Unknown : Progress

        /** There is nothing to finish: no referral, or it is complete or removed. */
        data object None : Progress

        /** The active milliseconds counted towards a referral that is open. */
        data class Open(val millis: Long) : Progress
    }

    /**
     * [progress] for a player who may not be online here ([online] says whether they are): from memory for one who is, and for one who
     * is not, what the database held of their referral when it was last read in the background.
     */
    fun progressOf(uuid: UUID, online: Boolean): Progress {
        progress(uuid)?.let { return Progress.Open(it) }
        if (online) return Progress.None
        val read = offline.get(uuid) ?: return Progress.Unknown
        val referral = read.value
        return if (referral == null || referral.isRedeemed || referral.isRemoved) Progress.None else Progress.Open(referral.playtimeMillis)
    }

    /**
     * Completes the referral of [referred], if it is open: tells the players, runs the commands of `completion`, and
     * brings the leaderboard up to date. False when it was complete already, by this server or another.
     */
    suspend fun complete(referred: UUID): Boolean {
        val referral = ReferralRepository.get(referred) ?: return false
        if (!ReferralRepository.redeem(referred)) return false
        open.remove(referred)
        offline.invalidate(referred)

        val names = PlayerRepository.getAll(listOf(referred, referral.referrer))
        val player = names[referred]?.name ?: "?"
        val referrer = names[referral.referrer]?.name ?: "?"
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
        refreshBoard()
        return true
    }

    // --- Review ----------------------------------------------------------------------------------------------

    /**
     * Takes the referral of [referred] out of the count, as [by]: it stops earning time, can't complete and is not counted
     * for the referrer, whether it was complete or not. Commands that ran when it completed are not undone. False when
     * there is no referral or it is out already.
     */
    suspend fun remove(referred: UUID, by: String): Boolean {
        if (!ReferralRepository.remove(referred, by)) return false
        open.remove(referred)
        offline.invalidate(referred)
        debug("{0} removed the referral of {1}", by, referred)
        refreshBoard()
        return true
    }

    /**
     * Puts the referral of [referred] back in the count. One that had not completed carries on from the time it had, for a
     * player who is online, and completes at once if that is enough. False when it isn't removed.
     */
    suspend fun restore(referred: UUID): Boolean {
        if (!ReferralRepository.restore(referred)) return false
        offline.invalidate(referred)
        val referral = ReferralRepository.get(referred)
        if (referral != null && !referral.isRedeemed) {
            if (referral.playtimeMillis >= required) complete(referred)
            else if (plugin.server.getPlayer(referred) != null) open[referred] = referral.playtimeMillis
        }
        debug("The referral of {0} is restored", referred)
        refreshBoard()
        return true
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
