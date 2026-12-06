package mc.xalitoria.refer.paper.service

import com.xalitoria.util.cache.OfflineCache
import com.xalitoria.util.kotlin.ticks
import com.xalitoria.util.message.SafeFiller
import com.xalitoria.util.message.TimeWords
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.localeOf
import com.xalitoria.util.message.send
import com.xalitoria.util.serial.toUuidOrNull
import com.xalitoria.util.time.Period
import com.xalitoria.util.time.Snapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mc.xalitoria.refer.paper.ReferRuntime
import mc.xalitoria.refer.paper.XaliRefer.Companion.debug
import mc.xalitoria.refer.paper.data.db.repository.Claim
import mc.xalitoria.refer.paper.data.db.repository.IpRepository
import mc.xalitoria.refer.paper.data.db.repository.PlayerRepository
import mc.xalitoria.refer.paper.data.db.repository.ReferralRepository
import mc.xalitoria.refer.paper.data.model.OnlineEntry
import mc.xalitoria.refer.paper.data.model.Profile
import mc.xalitoria.refer.paper.data.model.Ranked
import mc.xalitoria.refer.paper.data.model.Referral
import mc.xalitoria.refer.paper.data.model.ReferralEntry
import mc.xalitoria.refer.paper.data.model.ReferralInfo
import mc.xalitoria.refer.paper.data.model.Standing
import mc.xalitoria.refer.paper.redis.RedisReferEvent
import net.xalitoria.playtime.PlaytimeListener
import net.xalitoria.refer.event.ReferralBonusChangeEvent
import net.xalitoria.refer.event.ReferralClaimEvent
import net.xalitoria.refer.event.ReferralCompleteEvent
import net.xalitoria.refer.event.ReferralCompletedEvent
import net.xalitoria.refer.event.ReferralRemoveEvent
import net.xalitoria.refer.event.ReferralResetEvent
import net.xalitoria.refer.event.ReferralRestoreEvent
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.UUID
import kotlin.random.Random

/** Reactive updates emitted on [ReferralService.updates]. */
sealed interface ReferralUpdate {
    /** A player claimed a referral from [referrer]. */
    data class Claimed(val referred: UUID, val referrer: UUID) : ReferralUpdate

    /** An uncompleted referral switched from [previousReferrer] to [referrer]. */
    data class Switched(val referred: UUID, val previousReferrer: UUID, val referrer: UUID) : ReferralUpdate

    /** A referral completed, bringing [referrer] to [total] completed referrals. */
    data class Completed(val referred: UUID, val referrer: UUID, val total: Int) : ReferralUpdate

    /** A referral was removed from standings by [by]. */
    data class Removed(val referred: UUID, val referrer: UUID, val by: String) : ReferralUpdate

    /** A previously removed referral was restored. */
    data class Restored(val referred: UUID, val referrer: UUID) : ReferralUpdate

    /** A referral row was permanently deleted by [by]. */
    data class Reset(val referred: UUID, val referrer: UUID, val by: String) : ReferralUpdate

    /** A player's manual bonus count changed to [standing]. */
    data class BonusChanged(val player: UUID, val standing: Standing) : ReferralUpdate

    /** Period leaderboard snapshots were refreshed from storage. */
    data object BoardRefreshed : ReferralUpdate
}

/** Result of a bonus adjustment (`give`, `take`, `setbonus`). */
sealed interface BonusOutcome {
    /** Bonus was saved; [standing] holds the updated totals. */
    data class Updated(val standing: Standing) : BonusOutcome

    /** An event listener canceled the adjustment with [reason]. */
    data class Canceled(val reason: String) : BonusOutcome
}

/** Result of manually assigning or switching a player's referral (`/refer admin set`). */
sealed interface SetOutcome {
    /** A new pending referral was created. */
    data object Created : SetOutcome

    /** An existing pending referral was switched from [previousReferrer]. */
    data class Switched(val previousReferrer: UUID) : SetOutcome

    /** The player already had the requested referrer. */
    data object Same : SetOutcome

    /** The target and referrer were the same player. */
    data object Self : SetOutcome

    /** The player already completed a referral. */
    data object AlreadyRedeemed : SetOutcome

    /** The player's referral was previously removed by staff. */
    data object Removed : SetOutcome

    /** An event listener canceled the assignment with [reason]. */
    data class Canceled(val reason: String) : SetOutcome
}

/** Result of completing a referral. */
sealed interface CompleteOutcome {
    /** The referral transitioned to completed and rewards ran. */
    data object Completed : CompleteOutcome

    /** The player had no eligible pending referral to complete. */
    data object NotApplicable : CompleteOutcome

    /** An event listener canceled completion with [reason]. */
    data class Canceled(val reason: String) : CompleteOutcome
}

/** Result of removing or restoring a referral. */
sealed interface ReviewOutcome {
    /** The review state change was persisted. */
    data object Applied : ReviewOutcome

    /** The referral was missing or already in the target state. */
    data object NotApplicable : ReviewOutcome

    /** An event listener canceled the review action with [reason]. */
    data class Canceled(val reason: String) : ReviewOutcome
}

/** Result of permanently resetting a player's referral row. */
sealed interface ResetOutcome {
    /** The referral row was deleted. */
    data object Reset : ResetOutcome

    /** No referral row existed for the player. */
    data object NotFound : ResetOutcome

    /** An event listener canceled the reset with [reason]. */
    data class Canceled(val reason: String) : ResetOutcome
}

/** Result of drawing a raffle winner from a freshly refreshed leaderboard. */
sealed interface RaffleOutcome {
    /** Randomly selected winner [profile]. */
    data class Winner(val profile: Profile) : RaffleOutcome

    /** No players met the raffle eligibility criteria. */
    data object NoEligible : RaffleOutcome

    /** Refreshing the leaderboard before drawing failed. */
    data object RefreshFailed : RaffleOutcome
}

/**
 * What a referral goes through: the player joins with an address ([refer]), plays (XaliPlaytime counts the active time and
 * hands it over to [credit]) and the referral is complete once they have played long enough ([complete]).
 */
class ReferralService(private val runtime: ReferRuntime) {
    private val _leaderboards = MutableStateFlow<Map<Period, Snapshot<Ranked>>>(emptyMap())

    /** Reactive leaderboard snapshots keyed by [Period], updated on refresh and on local/remote mutations. */
    val leaderboards: StateFlow<Map<Period, Snapshot<Ranked>>> = _leaderboards.asStateFlow()

    @Volatile
    private var boardByPlayer: Map<Period, Map<UUID, Ranked>> = emptyMap()

    private val boardLock = Mutex()

    private val _updates = MutableSharedFlow<ReferralUpdate>(extraBufferCapacity = 64)

    /** Hot stream of referral lifecycle mutations for reactive observers. */
    val updates: SharedFlow<ReferralUpdate> = _updates.asSharedFlow()

    /** Serializes per-player referral mutations without growing over time. */
    private val locks = Array(LOCK_STRIPES) { Mutex() }

    /**
     * Serializes per-player standing updates. Always acquired after [locks] when both are held, never before.
     */
    private val standingLocks = Array(LOCK_STRIPES) { Mutex() }

    /** Each player's own referral (open, completed, or none), kept in memory for placeholders, menus, and online queries. */
    private val referrals = OfflineCache<UUID, ReferralInfo>(
        runtime.scope,
        { CACHE_MAX_AGE_MILLIS },
        { player, e -> runtime.log.warning("Could not read the referral of $player: ${e.message}") },
    ) { ReferralRepository.info(it) }

    /** Each player's referral standing (completed referrals, bonus, and total). */
    private val standings = OfflineCache<UUID, Standing>(
        runtime.scope,
        { CACHE_MAX_AGE_MILLIS },
        { player, e -> runtime.log.warning("Could not read the standing of $player: ${e.message}") },
    ) { ReferralRepository.standing(it, "") }

    /** Count of pending/open referrals belonging to each referrer (for `%xrefer_pending%`). */
    private val pendingCounts = OfflineCache<UUID, Int>(
        runtime.scope,
        { CACHE_MAX_AGE_MILLIS },
        { player, e -> runtime.log.warning("Could not read pending count of $player: ${e.message}") },
    ) { ReferralRepository.pendingCount(it) }

    /** Cached recent referrals of each referrer (up to [MENU_LIST_LIMIT]) so XaliMenu catalogs never block the region thread. */
    private val referrerLists = OfflineCache<UUID, List<ReferralEntry>>(
        runtime.scope,
        { CACHE_MAX_AGE_MILLIS },
        { player, e -> runtime.log.warning("Could not read referrals list of $player: ${e.message}") },
    ) { ReferralRepository.byReferrer(it, 0, MENU_LIST_LIMIT) }

    private fun lockFor(uuid: UUID): Mutex = locks[(uuid.hashCode() and Int.MAX_VALUE) % LOCK_STRIPES]

    private fun standingLockFor(uuid: UUID): Mutex = standingLocks[(uuid.hashCode() and Int.MAX_VALUE) % LOCK_STRIPES]

    private val config get() = runtime.config.data
    private val msg get() = runtime.messages

    @Volatile
    private var cachedRequiredConfig: mc.xalitoria.refer.paper.data.config.MainConfig? = null

    @Volatile
    private var cachedRequiredMillis: Long = 0L

    /** Active milliseconds a referral needs. */
    val required: Long
        get() {
            val cfg = config
            if (cachedRequiredConfig === cfg) return cachedRequiredMillis
            val ms = cfg.playtime.requirement().inWholeMilliseconds
            cachedRequiredMillis = ms
            cachedRequiredConfig = cfg
            return ms
        }

    private suspend fun publishRedis(
        kind: String,
        referredUuid: UUID? = null,
        referredName: String = "",
        referrerUuid: UUID? = null,
        referrerName: String = "",
        total: Int = 0,
        previousReferrerUuid: UUID? = null,
    ) {
        val sync = runtime.redis ?: return
        withContext(Dispatchers.IO) {
            sync.publish(kind, referredUuid, referredName, referrerUuid, referrerName, total, previousReferrerUuid)
        }
    }

    fun start(plugin: Plugin? = runtime as? Plugin) {
        if (plugin != null) {
            runtime.playtime.addListener(plugin, PlaytimeListener { player, millis ->
                runtime.scope.launch { credit(player, millis) }
            })
        }
        // Midnight-aware leaderboard refresh loop; reads the interval anew each cycle so reload takes effect immediately.
        runtime.scope.launch {
            while (isActive) {
                refreshBoard()
                val now = System.currentTimeMillis()
                val nextDelay = minOf(
                    config.leaderboard.refresh().inWholeMilliseconds.coerceAtLeast(1_000L),
                    (config.leaderboard.clock().nextBoundary(now) - now + 1_000L).coerceAtLeast(1_000L),
                )
                delay(nextDelay)
            }
        }
        // Periodic cache sweep driven by util/common's ticks Flow.
        runtime.scope.launch {
            ticks { SWEEP_INTERVAL_MILLIS }.collect {
                val keepOnline = { id: UUID -> runtime.bukkitServer.getPlayer(id) != null }
                referrals.sweep(keepOnline)
                standings.sweep(keepOnline)
                pendingCounts.sweep(keepOnline)
                referrerLists.sweep(keepOnline)
            }
        }
    }

    // --- Joining ---------------------------------------------------------------------------------------------

    /** The name of the player an address refers to: `audizian` for `audizian.xalitoria.com`; null for any other address. */
    fun referrerName(host: String): String? = referrerName(host, config.domain)

    /**
     * A player comes in: their row, the address they joined from for the log, the referral they are finishing,
     * their current standing, and referrals that were completed while they were away.
     */
    private fun sendIfPresent(player: Player?, text: String) {
        if (player != null && text.isNotBlank()) player send text
    }

    suspend fun arrive(player: Player, address: String?) {
        val uuid = player.uniqueId
        lockFor(uuid).withLock {
            val arrival = ReferralRepository.arriveLoad(uuid, player.name)
            val info = arrival.info
            referrals.put(uuid, info)
            standingLockFor(uuid).withLock {
                standings.put(uuid, arrival.standing)
            }
            val referral = info?.referral
            if (referral != null && referral.isOpen) {
                debug("{0} is finishing a referral by {1}: {2} ms of {3}", player.name, info.referrerName, referral.playtimeMillis, required)
            }

            if (address != null && config.log.enabled) {
                // The log is for admins; failing to write it must not keep the player from their referral.
                try {
                    IpRepository.record(uuid, player.name, address)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    runtime.log.fail("Failed to log the address of ${player.name}", e)
                }
            }

            val completed = arrival.unannounced
            if (completed.isNotEmpty()) sendIfPresent(player, msg.referral.completedWhileAway(filler(), completed.size, completed.joinToString(", ")))
        }
    }

    /**
     * [player] connected with [host]. If that is a referral address, records it (or switches to it when `referral.lock-in` is
     * false and the existing referral is still open, resetting playtime to 0), unless the player is the referrer, the referrer
     * has never logged in, the player is locked in or already completed a referral, joined too long ago, or a listener cancels
     * [ReferralClaimEvent].
     */
    suspend fun refer(player: Player, host: String, firstPlayed: Long) {
        val name = referrerName(host) ?: return
        if (name in config.referral.reserved.map { it.trim().lowercase() }) return
        val uuid = player.uniqueId
        debug("{0} joined with the address of {1}", player.name, name)

        if (name.equals(player.name, ignoreCase = true)) {
            sendIfPresent(player, msg.referral.self)
            return
        }

        lockFor(uuid).withLock {
            PlayerRepository.seen(uuid, player.name)
            val referrer = PlayerRepository.byName(name) ?: knownToServer(name, excludeUuid = uuid)
            if (referrer == null) {
                sendIfPresent(player, msg.referral.unknownReferrer(filler(), name))
                return
            }
            if (referrer.uuid == uuid) {
                sendIfPresent(player, msg.referral.self)
                return
            }

            val lockIn = config.referral.lockIn
            val existing = ReferralRepository.info(uuid)
            val existingRef = existing?.referral?.takeUnless { it.isSelf }
            if (existingRef != null) {
                if (existingRef.referrer == referrer.uuid) return
                if (existingRef.isRedeemed) {
                    sendIfPresent(player, msg.referral.alreadyCompleted)
                    return
                }
                if (existingRef.isRemoved) {
                    sendIfPresent(player, msg.referral.alreadyReferred)
                    return
                }
                if (lockIn) {
                    sendIfPresent(player, msg.referral.locked(filler(), existing.referrerName))
                    return
                }
            } else {
                val window = config.referral.window()
                val dbFirst = PlayerRepository.firstSeen(uuid) ?: 0L
                val earliest = listOf(firstPlayed, dbFirst).filter { it > 0L }.minOrNull() ?: 0L
                if (window.isPositive() && earliest > 0L && System.currentTimeMillis() - earliest > window.inWholeMilliseconds) {
                    sendIfPresent(player, msg.referral.tooLate(filler(), words(window.inWholeSeconds)))
                    return
                }
            }

            val claimEvent = ReferralClaimEvent(
                player = player,
                playerUuid = uuid,
                playerName = player.name,
                referrerUuid = referrer.uuid,
                referrerName = referrer.name,
                host = host,
                isSwitch = existingRef != null,
                previousReferrerUuid = existingRef?.referrer,
                previousReferrerName = existing?.referrerName.orEmpty(),
                source = "join",
            )
            runtime.callEvent(claimEvent)
            if (claimEvent.isCancelled) {
                claimEvent.getCancelReason().takeIf { it.isNotBlank() }?.let { player fail it }
                return
            }

            val requirement = words(config.playtime.requirement().inWholeSeconds)
            val now = System.currentTimeMillis()
            val f = filler()
            when (val claim = ReferralRepository.claim(uuid, player.name, referrer.uuid, lockIn = lockIn, now = now)) {
                Claim.Created -> {
                    referrals.put(uuid, ReferralInfo(Referral(uuid, referrer.uuid, now, 0, null, null, null, false), referrer.name))
                    refreshReferrerCaches(referrer.uuid)
                    sendIfPresent(player, if (lockIn) msg.referral.joinedLocked(f, referrer.name, requirement) else msg.referral.joined(f, referrer.name, requirement))
                    publishRedis(RedisReferEvent.CLAIMED, uuid, player.name, referrer.uuid, referrer.name)
                    runtime.webhooks?.emit("referral_claimed", uuid.toString(), player.name, referrer.uuid.toString(), referrer.name, detail = host)
                    _updates.tryEmit(ReferralUpdate.Claimed(uuid, referrer.uuid))
                }
                is Claim.Switched -> {
                    referrals.put(uuid, ReferralInfo(Referral(uuid, referrer.uuid, now, 0, null, null, null, false), referrer.name))
                    refreshReferrerCaches(claim.previousReferrer, referrer.uuid)
                    debug("{0} switched referral to {1}, resetting playtime", player.name, referrer.name)
                    sendIfPresent(player, msg.referral.switched(f, referrer.name, requirement))
                    publishRedis(
                        RedisReferEvent.SWITCHED,
                        referredUuid = uuid,
                        referredName = player.name,
                        referrerUuid = referrer.uuid,
                        referrerName = referrer.name,
                        previousReferrerUuid = claim.previousReferrer,
                    )
                    runtime.webhooks?.emit("referral_switched", uuid.toString(), player.name, referrer.uuid.toString(), referrer.name, detail = "previous=${claim.previousReferrer}")
                    _updates.tryEmit(ReferralUpdate.Switched(uuid, claim.previousReferrer, referrer.uuid))
                }
                is Claim.Already -> if (claim.referrer != referrer.uuid) {
                    when {
                        claim.redeemed -> sendIfPresent(player, msg.referral.alreadyCompleted)
                        lockIn && !claim.removed -> {
                            val currentName = PlayerRepository.get(claim.referrer)?.name ?: "?"
                            sendIfPresent(player, msg.referral.locked(f, currentName))
                        }
                        else -> sendIfPresent(player, msg.referral.alreadyReferred)
                    }
                }
                Claim.Self -> sendIfPresent(player, msg.referral.self)
            }
        }
    }

    /** Manually assigns or switches [referred]'s referrer to [referrer] (used by `/refer admin set` and incoming webhooks). */
    suspend fun adminSetReferrer(referred: Profile, referrer: Profile, by: String, source: String = "admin"): SetOutcome {
        if (referred.uuid == referrer.uuid) return SetOutcome.Self
        return lockFor(referred.uuid).withLock {
            val existing = ReferralRepository.info(referred.uuid)
            val existingRef = existing?.referral?.takeUnless { it.isSelf }
            if (existingRef != null) {
                if (existingRef.referrer == referrer.uuid && !existingRef.isRemoved) return@withLock SetOutcome.Same
                if (existingRef.isRedeemed) return@withLock SetOutcome.AlreadyRedeemed
                if (existingRef.isRemoved) return@withLock SetOutcome.Removed
            }
            val onlineReferred = runtime.bukkitServer.getPlayer(referred.uuid)
            val event = ReferralClaimEvent(
                player = onlineReferred,
                playerUuid = referred.uuid,
                playerName = referred.name,
                referrerUuid = referrer.uuid,
                referrerName = referrer.name,
                host = "",
                isSwitch = existingRef != null,
                previousReferrerUuid = existingRef?.referrer,
                previousReferrerName = existing?.referrerName.orEmpty(),
                source = source,
            )
            runtime.callEvent(event)
            if (event.isCancelled) return@withLock SetOutcome.Canceled(event.getCancelReason())

            val now = System.currentTimeMillis()
            when (val claim = ReferralRepository.claim(referred.uuid, referred.name, referrer.uuid, lockIn = false, now = now)) {
                Claim.Created -> {
                    referrals.put(referred.uuid, ReferralInfo(Referral(referred.uuid, referrer.uuid, now, 0, null, null, null, false), referrer.name))
                    refreshReferrerCaches(referrer.uuid)
                    publishRedis(RedisReferEvent.CLAIMED, referred.uuid, referred.name, referrer.uuid, referrer.name)
                    runtime.webhooks?.emit("referral_claimed", referred.uuid.toString(), referred.name, referrer.uuid.toString(), referrer.name, detail = "set_by=$by")
                    _updates.tryEmit(ReferralUpdate.Claimed(referred.uuid, referrer.uuid))
                    SetOutcome.Created
                }
                is Claim.Switched -> {
                    referrals.put(referred.uuid, ReferralInfo(Referral(referred.uuid, referrer.uuid, now, 0, null, null, null, false), referrer.name))
                    refreshReferrerCaches(claim.previousReferrer, referrer.uuid)
                    publishRedis(
                        RedisReferEvent.SWITCHED,
                        referredUuid = referred.uuid,
                        referredName = referred.name,
                        referrerUuid = referrer.uuid,
                        referrerName = referrer.name,
                        previousReferrerUuid = claim.previousReferrer,
                    )
                    runtime.webhooks?.emit("referral_switched", referred.uuid.toString(), referred.name, referrer.uuid.toString(), referrer.name, detail = "set_by=$by")
                    _updates.tryEmit(ReferralUpdate.Switched(referred.uuid, claim.previousReferrer, referrer.uuid))
                    SetOutcome.Switched(claim.previousReferrer)
                }
                is Claim.Already -> when {
                    claim.redeemed -> SetOutcome.AlreadyRedeemed
                    claim.removed -> SetOutcome.Removed
                    else -> SetOutcome.Same
                }
                Claim.Self -> SetOutcome.Self
            }
        }
    }

    private suspend fun knownToServer(name: String, excludeUuid: UUID): Profile? {
        val offline = runtime.bukkitServer.getOfflinePlayerIfCached(name)?.takeIf { it.hasPlayedBefore() } ?: return null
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
        pendingCounts.invalidate(uuid)
        referrerLists.invalidate(uuid)
    }

    // --- Playing ---------------------------------------------------------------------------------------------

    /**
     * XaliPlaytime counted [millis] of active time for [player] and saved it: adds it to their referral, if they have an open
     * one, and completes it if it is enough.
     */
    suspend fun credit(player: UUID, millis: Long) {
        // Fast-path: skip lock and DB entirely when this player is already known to have no open referral.
        val cached = referrals.peek(player)
        if (cached != null && cached.value?.referral?.isOpen != true) return
        var completed = false
        lockFor(player).withLock {
            val rechecked = referrals.peek(player)
            if (rechecked != null && rechecked.value?.referral?.isOpen != true) return
            val total = try {
                ReferralRepository.addPlaytime(player, millis)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runtime.log.fail("Failed to save the playtime of $player", e)
                return
            }
            if (total == null) {
                if (referrals.peek(player)?.value?.referral?.let { !it.isRemoved && !it.isSelf } == true) refreshReferral(player)
                return
            }
            val current = referrals.peek(player)?.value
            if (current != null && current.referral.isOpen) {
                referrals.put(player, current.copy(referral = current.referral.copy(playtimeMillis = total)))
            } else {
                refreshReferral(player)
            }
            if (total >= required) {
                completed = completeLocked(player, source = "playtime") is CompleteOutcome.Completed
            }
        }
        if (completed) refreshBoard()
    }

    private suspend fun refreshReferral(uuid: UUID) {
        try {
            referrals.put(uuid, ReferralRepository.info(uuid))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runtime.log.fail("Failed to read the referral of $uuid", e)
            referrals.invalidate(uuid)
        }
    }

    /**
     * Active milliseconds [referral] has as of now, capped at [required]: what the database holds, plus what its player has
     * earned since XaliPlaytime last handed time over (nothing for a player who is not online here). Answered from memory.
     */
    fun progress(referral: Referral): Long {
        val raw = if (!referral.isOpen || runtime.bukkitServer.getPlayer(referral.referred) == null) {
            referral.playtimeMillis
        } else {
            referral.playtimeMillis + runtime.playtime.pendingActive(referral.referred)
        }
        return raw.coerceIn(0, required.coerceAtLeast(0))
    }

    /** [progress] of the referral [uuid] is finishing on this server, capped at [required], or null when there isn't one. */
    fun progress(uuid: UUID): Long? {
        if (runtime.bukkitServer.getPlayer(uuid) == null) return null
        val referral = referrals.peek(uuid)?.value?.referral?.takeIf { it.isOpen } ?: return null
        return (referral.playtimeMillis + runtime.playtime.pendingActive(uuid)).coerceIn(0, required.coerceAtLeast(0))
    }

    /** Cached [ReferralInfo] for [uuid], or null if uncached or not referred. */
    fun cachedReferralInfo(uuid: UUID): ReferralInfo? = referrals.peek(uuid)?.value

    /** Cached recent referrals of [referrer] for non-blocking XaliMenu catalogs. */
    fun cachedReferralsByReferrer(referrer: UUID): List<ReferralEntry> = referrerLists.get(referrer)?.value.orEmpty()

    /** Cached pending referral count of [referrer] for non-blocking placeholders (`%xrefer_pending%`). */
    fun pendingCountOf(referrer: UUID): Int = pendingCounts.get(referrer)?.value ?: 0

    /** How far the referral of a player is, for a placeholder. */
    sealed interface Progress {
        /** Referral state has not loaded from storage yet. */
        data object Unknown : Progress

        /** The player has no active or completed referral. */
        data object None : Progress

        /** Pending referral toward [referrer] with [millis] of active playtime credited so far. */
        data class Open(val millis: Long, val referrer: String) : Progress

        /** Completed referral for [referrer] with final credited [millis]. */
        data class Done(val millis: Long, val referrer: String) : Progress

        fun seconds(required: Long): Long? = when (this) {
            Unknown -> null
            None -> 0
            is Open -> millis.coerceIn(0, required.coerceAtLeast(0)) / 1000
            is Done -> millis.coerceIn(0, required.coerceAtLeast(0)) / 1000
        }

        fun percent(required: Long): String = when (this) {
            Unknown -> ""
            None -> "0"
            is Open -> (millis * 100 / required.coerceAtLeast(1)).coerceIn(0, 100).toString()
            is Done -> "100"
        }

        fun referrerName(): String? = when (this) {
            Unknown, None -> null
            is Open -> referrer
            is Done -> referrer
        }

        fun referrerAddress(domain: String): String = referrerName()?.let { "$it.$domain" }.orEmpty()
    }

    fun progressOf(uuid: UUID, isOnline: Boolean): Progress {
        val read = referrals.get(uuid) ?: return if (isOnline) Progress.None else Progress.Unknown
        val info = read.value
        val referral = info?.referral
        return when {
            referral == null || referral.isRemoved || referral.isSelf -> Progress.None
            referral.isRedeemed -> Progress.Done(referral.playtimeMillis, info.referrerName)
            else -> Progress.Open(referral.playtimeMillis + if (isOnline) runtime.playtime.pendingActive(uuid) else 0L, info.referrerName)
        }
    }

    /** Machine status string for `%xrefer_status%`: `none`, `open`, `done`, `removed`, or empty while loading offline. */
    fun statusOf(uuid: UUID, isOnline: Boolean): String {
        val read = referrals.get(uuid) ?: return if (isOnline) "none" else ""
        val referral = read.value?.referral ?: return "none"
        return when {
            referral.isSelf -> "none"
            referral.isRemoved -> "removed"
            referral.isRedeemed -> "done"
            else -> "open"
        }
    }

    /** Allocation-free count of visible online players with an open referral (for `%xrefer_online_active%`). */
    fun countOnlineActiveReferrals(viewer: CommandSender?): Int {
        var count = 0
        for (player in runtime.bukkitServer.onlinePlayers) {
            if (!runtime.vanish.canSee(viewer, player)) continue
            val ref = referrals.get(player.uniqueId)?.value?.referral ?: continue
            if (!ref.isSelf && ref.isOpen) count++
        }
        return count
    }

    /**
     * Non-blocking snapshot of visible online players currently associated with a referral (respecting staff vanish).
     * Used by XaliMenu catalogs, PlaceholderAPI, and [net.xalitoria.refer.XaliReferApi].
     */
    fun onlineReferralsCached(viewer: CommandSender?, includeAll: Boolean): List<OnlineEntry> {
        val req = required
        val visible = runtime.bukkitServer.onlinePlayers.filter { runtime.vanish.canSee(viewer, it) }
        return visible.mapNotNull { player ->
            val info = referrals.get(player.uniqueId)?.value ?: return@mapNotNull null
            val ref = info.referral
            if (ref.isSelf) return@mapNotNull null
            if (!includeAll && !ref.isOpen) return@mapNotNull null
            OnlineEntry(player.uniqueId, player.name, ref, info.referrerName, progress(ref), req)
        }.sortedWith(ONLINE_ORDER)
    }

    /**
     * Fresh database-backed snapshot of visible online players using a referral, fetched in a single batched JOIN query
     * (respecting staff vanish). Used by `/refer admin online` and incoming webhooks.
     */
    suspend fun onlineReferrals(
        viewer: CommandSender?,
        includeAll: Boolean,
        referrerFilter: UUID? = null,
        includeVanished: Boolean = false,
    ): List<OnlineEntry> {
        val visible = runtime.bukkitServer.onlinePlayers.filter { includeVanished || runtime.vanish.canSee(viewer, it) }
        if (visible.isEmpty()) return emptyList()
        val infos = ReferralRepository.infos(visible.map { it.uniqueId })
        val req = required
        return visible.mapNotNull { player ->
            val info = infos[player.uniqueId]
            referrals.put(player.uniqueId, info)
            if (info == null) return@mapNotNull null
            val ref = info.referral
            if (ref.isSelf) return@mapNotNull null
            if (referrerFilter != null && ref.referrer != referrerFilter) return@mapNotNull null
            if (!includeAll && !ref.isOpen) return@mapNotNull null
            OnlineEntry(player.uniqueId, player.name, ref, info.referrerName, progress(ref), req)
        }.sortedWith(ONLINE_ORDER)
    }

    fun standingOf(uuid: UUID): Standing {
        standings.get(uuid)?.value?.let { return it }
        return rankedOf(uuid, Period.ALL)?.standing ?: Standing(uuid, "", 0, 0)
    }

    fun cacheStanding(uuid: UUID, standing: Standing) {
        standings.put(uuid, standing)
    }

    /** Adds [amount] (negative to take) to the bonus of [uuid], firing [ReferralBonusChangeEvent]. */
    suspend fun addBonus(uuid: UUID, name: String, amount: Int, source: String = "admin"): BonusOutcome {
        val outcome = standingLockFor(uuid).withLock {
            val current = ReferralRepository.standing(uuid, name)
            val event = ReferralBonusChangeEvent(
                player = runtime.bukkitServer.getPlayer(uuid),
                playerUuid = uuid,
                playerName = name,
                oldBonus = current.bonus,
                newBonus = current.bonus + amount,
                delta = amount,
                source = source,
            )
            runtime.callEvent(event)
            if (event.isCancelled) return@withLock BonusOutcome.Canceled(event.getCancelReason())
            val standing = ReferralRepository.addBonusAndStanding(uuid, name, amount)
            standings.put(uuid, standing)
            BonusOutcome.Updated(standing)
        }
        if (outcome is BonusOutcome.Updated) {
            refreshBoard()
            publishRedis(RedisReferEvent.BONUS_CHANGED, referrerUuid = uuid, referrerName = name, total = outcome.standing.total)
            runtime.webhooks?.emit(
                event = "bonus_changed",
                referrerUuid = uuid.toString(),
                referrerName = name,
                detail = "delta=$amount bonus=${outcome.standing.bonus} source=$source",
                total = outcome.standing.total,
            )
            _updates.tryEmit(ReferralUpdate.BonusChanged(uuid, outcome.standing))
        }
        return outcome
    }

    /** Sets the bonus of [uuid] directly to [amount], firing [ReferralBonusChangeEvent]. */
    suspend fun setBonus(uuid: UUID, name: String, amount: Int, source: String = "admin"): BonusOutcome {
        val outcome = standingLockFor(uuid).withLock {
            val current = ReferralRepository.standing(uuid, name)
            val delta = amount - current.bonus
            val event = ReferralBonusChangeEvent(
                player = runtime.bukkitServer.getPlayer(uuid),
                playerUuid = uuid,
                playerName = name,
                oldBonus = current.bonus,
                newBonus = amount,
                delta = delta,
                source = source,
            )
            runtime.callEvent(event)
            if (event.isCancelled) return@withLock BonusOutcome.Canceled(event.getCancelReason())
            val standing = ReferralRepository.setBonusAndStanding(uuid, name, amount)
            standings.put(uuid, standing)
            BonusOutcome.Updated(standing)
        }
        if (outcome is BonusOutcome.Updated) {
            refreshBoard()
            publishRedis(RedisReferEvent.BONUS_CHANGED, referrerUuid = uuid, referrerName = name, total = outcome.standing.total)
            runtime.webhooks?.emit(
                event = "bonus_changed",
                referrerUuid = uuid.toString(),
                referrerName = name,
                detail = "set=$amount bonus=${outcome.standing.bonus} source=$source",
                total = outcome.standing.total,
            )
            _updates.tryEmit(ReferralUpdate.BonusChanged(uuid, outcome.standing))
        }
        return outcome
    }

    /** Completes the referral of [referred], if open. Returns whether it completed, wasn't open, or was canceled. */
    suspend fun completeWithOutcome(referred: UUID, source: String = "admin"): CompleteOutcome {
        val outcome = lockFor(referred).withLock { completeLocked(referred, source) }
        if (outcome is CompleteOutcome.Completed) refreshBoard()
        return outcome
    }

    /** Convenience wrapper returning `true` only when [completeWithOutcome] completed the referral. */
    suspend fun complete(referred: UUID, source: String = "admin"): Boolean =
        completeWithOutcome(referred, source) is CompleteOutcome.Completed

    private suspend fun completeLocked(referred: UUID, source: String): CompleteOutcome {
        val referral = ReferralRepository.get(referred) ?: return CompleteOutcome.NotApplicable
        if (!referral.isOpen) return CompleteOutcome.NotApplicable

        val names = PlayerRepository.getAll(listOf(referred, referral.referrer))
        val playerName = names[referred]?.name ?: "?"
        val referrerName = names[referral.referrer]?.name ?: "?"
        val referredOnline = runtime.bukkitServer.getPlayer(referred)
        val referrerOnline = runtime.bukkitServer.getPlayer(referral.referrer)

        val preEvent = ReferralCompleteEvent(
            referredPlayer = referredOnline,
            referrerPlayer = referrerOnline,
            referredUuid = referred,
            referredName = playerName,
            referrerUuid = referral.referrer,
            referrerName = referrerName,
            playtimeMillis = referral.playtimeMillis,
            source = source,
        )
        runtime.callEvent(preEvent)
        if (preEvent.isCancelled) return CompleteOutcome.Canceled(preEvent.getCancelReason())

        return withContext(NonCancellable) {
            val now = System.currentTimeMillis()
            val minPlaytime = if (source == "playtime") config.playtime.requirement().inWholeMilliseconds else null
            if (!ReferralRepository.redeem(referred, now = now, expectedReferrer = referral.referrer, minPlaytimeMillis = minPlaytime)) {
                return@withContext CompleteOutcome.NotApplicable
            }

            referrals.put(referred, ReferralInfo(referral.copy(redeemed = now), referrerName))
            val standing = standingLockFor(referral.referrer).withLock {
                ReferralRepository.standing(referral.referrer, referrerName).also { standings.put(referral.referrer, it) }
            }
            refreshReferrerCaches(referral.referrer)
            debug("{0}'s referral by {1} is complete", playerName, referrerName)

            val f = filler()
            sendIfPresent(referredOnline, msg.referral.completed(f, referrerName))
            if (referrerOnline != null) {
                sendIfPresent(referrerOnline, msg.referral.completedReferrer(f, playerName, standing.total))
                ReferralRepository.markAnnounced(referred)
            }

            // Fire post-completion Bukkit event (ConditionalEvents / third-party plugins).
            runtime.callEvent(
                ReferralCompletedEvent(
                    referredPlayer = referredOnline,
                    referrerPlayer = referrerOnline,
                    referredUuid = referred,
                    referredName = playerName,
                    referrerUuid = referral.referrer,
                    referrerName = referrerName,
                    playtimeMillis = referral.playtimeMillis,
                    referrerTotal = standing.total,
                    source = source,
                ),
            )

            // Fire XaliMenu `xalirefer:completed` activator for online participants.
            referredOnline?.let {
                runtime.menu?.fireCompletedActivator(it, "referred", referred, playerName, referral.referrer, referrerName, standing.total)
            }
            referrerOnline?.let {
                runtime.menu?.fireCompletedActivator(it, "referrer", referred, playerName, referral.referrer, referrerName, standing.total)
            }

            for (template in config.completion.commands) {
                val safePlayer = playerName.filterNot { it.isISOControl() || it.isWhitespace() }
                val safeReferrer = referrerName.filterNot { it.isISOControl() || it.isWhitespace() }
                if (safePlayer.isEmpty() || safeReferrer.isEmpty()) continue
                val command = template
                    .replace("{player}", safePlayer)
                    .replace("{player_uuid}", referred.toString())
                    .replace("{referrer}", safeReferrer)
                    .replace("{referrer_uuid}", referral.referrer.toString())
                    .filterNot { it.isISOControl() }
                    .trim()
                    .removePrefix("/")
                if (command.isEmpty()) continue
                debug("Running '{0}'", command)
                runtime.runConsoleCommand(command)
            }

            publishRedis(RedisReferEvent.COMPLETED, referred, playerName, referral.referrer, referrerName, standing.total)
            runtime.webhooks?.emit(
                event = "referral_completed",
                referredUuid = referred.toString(),
                referredName = playerName,
                referrerUuid = referral.referrer.toString(),
                referrerName = referrerName,
                detail = "source=$source",
                total = standing.total,
            )
            _updates.tryEmit(ReferralUpdate.Completed(referred, referral.referrer, standing.total))
            CompleteOutcome.Completed
        }
    }

    // --- Review & Reset --------------------------------------------------------------------------------------

    suspend fun removeWithOutcome(referred: UUID, by: String): ReviewOutcome {
        val outcome = lockFor(referred).withLock {
            val info = ReferralRepository.info(referred) ?: return@withLock ReviewOutcome.NotApplicable
            val existing = info.referral
            if (existing.isRemoved) return@withLock ReviewOutcome.NotApplicable
            val referredName = PlayerRepository.get(referred)?.name ?: "?"
            val event = ReferralRemoveEvent(
                player = runtime.bukkitServer.getPlayer(referred),
                referredUuid = referred,
                referredName = referredName,
                referrerUuid = existing.referrer,
                referrerName = info.referrerName,
                removedBy = by,
            )
            runtime.callEvent(event)
            if (event.isCancelled) return@withLock ReviewOutcome.Canceled(event.getCancelReason())

            if (!ReferralRepository.remove(referred, by)) return@withLock ReviewOutcome.NotApplicable
            referrals.put(referred, ReferralRepository.info(referred))
            if (!existing.isSelf && existing.isRedeemed) {
                standingLockFor(existing.referrer).withLock {
                    standings.put(existing.referrer, ReferralRepository.standing(existing.referrer, info.referrerName))
                }
            }
            refreshReferrerCaches(existing.referrer)
            debug("{0} removed the referral of {1}", by, referred)
            publishRedis(RedisReferEvent.REMOVED, referred, referredName, existing.referrer, info.referrerName)
            runtime.webhooks?.emit("referral_removed", referred.toString(), referredName, existing.referrer.toString(), info.referrerName, detail = "by=$by")
            _updates.tryEmit(ReferralUpdate.Removed(referred, existing.referrer, by))
            ReviewOutcome.Applied
        }
        if (outcome is ReviewOutcome.Applied) refreshBoard()
        return outcome
    }

    suspend fun remove(referred: UUID, by: String): Boolean = removeWithOutcome(referred, by) is ReviewOutcome.Applied

    suspend fun restoreWithOutcome(referred: UUID): ReviewOutcome {
        val outcome = lockFor(referred).withLock {
            val info = ReferralRepository.info(referred) ?: return@withLock ReviewOutcome.NotApplicable
            val existing = info.referral
            if (!existing.isRemoved) return@withLock ReviewOutcome.NotApplicable
            val referredName = PlayerRepository.get(referred)?.name ?: "?"
            val event = ReferralRestoreEvent(
                player = runtime.bukkitServer.getPlayer(referred),
                referredUuid = referred,
                referredName = referredName,
                referrerUuid = existing.referrer,
                referrerName = info.referrerName,
            )
            runtime.callEvent(event)
            if (event.isCancelled) return@withLock ReviewOutcome.Canceled(event.getCancelReason())

            if (!ReferralRepository.restore(referred)) return@withLock ReviewOutcome.NotApplicable
            val after = ReferralRepository.info(referred)
            val referral = after?.referral
            if (referral != null && !referral.isSelf) {
                referrals.put(referred, after)
                if (!referral.isRedeemed && referral.playtimeMillis >= required) {
                    completeLocked(referred, source = "restore")
                } else if (referral.isRedeemed) {
                    standingLockFor(referral.referrer).withLock {
                        standings.put(referral.referrer, ReferralRepository.standing(referral.referrer, after.referrerName))
                    }
                }
            } else {
                referrals.put(referred, null)
            }
            refreshReferrerCaches(existing.referrer)
            debug("The referral of {0} is restored", referred)
            publishRedis(RedisReferEvent.RESTORED, referred, referredName, existing.referrer, info.referrerName)
            runtime.webhooks?.emit("referral_restored", referred.toString(), referredName, existing.referrer.toString(), info.referrerName)
            _updates.tryEmit(ReferralUpdate.Restored(referred, existing.referrer))
            ReviewOutcome.Applied
        }
        if (outcome is ReviewOutcome.Applied) refreshBoard()
        return outcome
    }

    suspend fun restore(referred: UUID): Boolean = restoreWithOutcome(referred) is ReviewOutcome.Applied

    /** Permanently deletes [referred]'s referral row so they can be referred again cleanly. */
    suspend fun reset(referred: UUID, referredName: String, by: String): ResetOutcome {
        val outcome = lockFor(referred).withLock {
            val info = ReferralRepository.info(referred) ?: return@withLock ResetOutcome.NotFound
            val existing = info.referral
            val event = ReferralResetEvent(
                player = runtime.bukkitServer.getPlayer(referred),
                referredUuid = referred,
                referredName = referredName,
                referrerUuid = existing.referrer,
                referrerName = info.referrerName,
                resetBy = by,
            )
            runtime.callEvent(event)
            if (event.isCancelled) return@withLock ResetOutcome.Canceled(event.getCancelReason())

            val deleted = ReferralRepository.deleteReferral(referred) ?: return@withLock ResetOutcome.NotFound
            referrals.put(referred, null)
            if (!deleted.isSelf && deleted.isRedeemed && !deleted.isRemoved) {
                standingLockFor(deleted.referrer).withLock {
                    standings.put(deleted.referrer, ReferralRepository.standing(deleted.referrer, info.referrerName))
                }
            }
            refreshReferrerCaches(deleted.referrer)
            debug("{0} reset the referral record of {1}", by, referredName)
            publishRedis(RedisReferEvent.RESET, referred, referredName, deleted.referrer, info.referrerName)
            runtime.webhooks?.emit("referral_reset", referred.toString(), referredName, deleted.referrer.toString(), info.referrerName, detail = "by=$by")
            _updates.tryEmit(ReferralUpdate.Reset(referred, deleted.referrer, by))
            ResetOutcome.Reset
        }
        if (outcome is ResetOutcome.Reset) refreshBoard()
        return outcome
    }

    // --- Redis sync ------------------------------------------------------------------------------------------

    /** Processes a remote mutation received over Redis pub/sub without echoing it back. */
    suspend fun handleRemoteEvent(event: RedisReferEvent) {
        val referred = event.referredUuid.toUuidOrNull()
        val referrer = event.referrerUuid.toUuidOrNull()
        val previousReferrer = event.previousReferrerUuid.toUuidOrNull()
        if (referred != null) referrals.invalidate(referred)
        if (referrer != null) {
            standings.invalidate(referrer)
            invalidateReferrerLists(referrer)
        }
        if (previousReferrer != null) {
            standings.invalidate(previousReferrer)
            invalidateReferrerLists(previousReferrer)
        }
        if (event.kind == RedisReferEvent.COMPLETED && referred != null && referrer != null) {
            val onlineReferrer = runtime.bukkitServer.getPlayer(referrer)
            if (onlineReferrer != null && ReferralRepository.claimAnnouncement(referred)) {
                val standing = standingLockFor(referrer).withLock {
                    ReferralRepository.standing(referrer, onlineReferrer.name).also { standings.put(referrer, it) }
                }
                sendIfPresent(onlineReferrer, msg.referral.completedReferrer(filler(), event.referredName.ifBlank { "?" }, standing.total))
            }
        }
        if (event.kind in setOf(
                RedisReferEvent.COMPLETED,
                RedisReferEvent.REMOVED,
                RedisReferEvent.RESTORED,
                RedisReferEvent.RESET,
                RedisReferEvent.BONUS_CHANGED,
            )
        ) {
            refreshBoard()
        }
    }

    private fun invalidateReferrerLists(vararg referrers: UUID) {
        for (id in referrers) {
            pendingCounts.invalidate(id)
            referrerLists.invalidate(id)
        }
    }

    /** Immediately refreshes cached pending count and referral list for [referrers] so placeholders and menus reflect local changes right away. */
    private suspend fun refreshReferrerCaches(vararg referrers: UUID) {
        for (id in referrers.distinct()) {
            try {
                pendingCounts.put(id, ReferralRepository.pendingCount(id))
                referrerLists.put(id, ReferralRepository.byReferrer(id, 0, MENU_LIST_LIMIT))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pendingCounts.invalidate(id)
                referrerLists.invalidate(id)
            }
        }
    }

    // --- The leaderboard & raffle ----------------------------------------------------------------------------

    fun leaderboard(period: Period = Period.ALL): List<Ranked> = _leaderboards.value[period]?.at().orEmpty()

    private fun rankedOf(uuid: UUID, period: Period): Ranked? {
        val snap = _leaderboards.value[period] ?: return null
        if (snap.at().isEmpty()) return null
        return boardByPlayer[period]?.get(uuid)
    }

    fun positionOf(uuid: UUID, period: Period = Period.ALL): Int? = rankedOf(uuid, period)?.position

    fun countIn(uuid: UUID, period: Period): Int =
        if (period == Period.ALL) standingOf(uuid).total else rankedOf(uuid, period)?.standing?.referrals ?: 0

    /** Reloads all period leaderboards from the database in one transaction; returns the fresh map on success, or null on failure. */
    suspend fun refreshBoard(): Map<Period, Snapshot<Ranked>>? = boardLock.withLock {
        try {
            val clock = config.leaderboard.clock()
            val now = System.currentTimeMillis()
            val windows = Period.entries.associateWith { clock.window(it, now) }
            val loaded = ReferralRepository.allLeaderboards(windows)
            val fresh = windows.mapValues { [period, window] -> Snapshot(window, loaded[period].orEmpty()) }
            boardByPlayer = loaded.mapValues { [_, list] -> list.associateBy { it.standing.uuid } }
            _leaderboards.value = fresh
            _updates.tryEmit(ReferralUpdate.BoardRefreshed)
            fresh
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runtime.log.fail("Failed to refresh the leaderboard", e)
            null
        }
    }

    suspend fun drawRaffle(period: Period = Period.ALL, random: Random = Random): RaffleOutcome {
        val fresh = refreshBoard() ?: return RaffleOutcome.RefreshFailed
        val entries = fresh[period]?.at().orEmpty()
        val winner = draw(entries, random) ?: return RaffleOutcome.NoEligible
        runtime.webhooks?.emit(
            event = "raffle_drawn",
            referrerUuid = winner.uuid.toString(),
            referrerName = winner.name,
            detail = "period=${period.key}",
        )
        return RaffleOutcome.Winner(winner)
    }

    @Volatile
    private var cachedFiller: Triple<String, TimeWords, SafeFiller>? = null

    /** Returns the [SafeFiller] matching the active language and [MessageConfig.words]. */
    fun filler(): SafeFiller {
        val lang = config.language
        val words = msg.words
        val current = cachedFiller
        if (current != null && current.first == lang && current.second == words) return current.third
        val built = SafeFiller(localeOf(lang), words)
        cachedFiller = Triple(lang, words, built)
        return built
    }

    fun words(seconds: Long): String = msg.words.duration(seconds, filler().locale)

    fun addressOf(player: Player): String? = IpRepository.normalize(player.address?.address)

    fun profileOf(player: Player) = Profile(player.uniqueId, player.name)

    companion object {
        private const val CACHE_MAX_AGE_MILLIS = 15_000L
        private const val SWEEP_INTERVAL_MILLIS = 60_000L
        private const val LOCK_STRIPES = 64
        private const val MENU_LIST_LIMIT = 100
        private val NAME = Regex("[a-z0-9_]{1,24}")

        private val ONLINE_ORDER: Comparator<OnlineEntry> = compareBy<OnlineEntry>(
            { entry ->
                when {
                    entry.referral.isOpen -> 0
                    entry.referral.isRedeemed && !entry.referral.isRemoved -> 1
                    else -> 2
                }
            },
            { -it.progressPercent },
            { it.name.lowercase() },
        )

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
            val total = entries.sumOf { it.standing.total.toLong().coerceAtLeast(0L) }
            if (total <= 0L) return null
            var ticket = random.nextLong(total)
            for (entry in entries) {
                val tickets = entry.standing.total.toLong().coerceAtLeast(0L)
                ticket -= tickets
                if (ticket < 0L) return Profile(entry.standing.uuid, entry.standing.name)
            }
            return null
        }
    }
}
