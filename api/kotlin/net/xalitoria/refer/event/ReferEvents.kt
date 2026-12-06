package net.xalitoria.refer.event

import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.Event
import org.bukkit.event.HandlerList
import java.util.UUID

/**
 * Base class for all XaliRefer Bukkit events.
 *
 * Events are fired asynchronously (`Event(true)`) from database/command coroutines so gameplay threads are never blocked.
 * Listeners that touch the world or inventory must schedule onto the player's entity/region scheduler.
 *
 * Every concrete event exposes simple Java getters (`getPlayer()`, `getPlayerUuid()`, `getPlayerName()`, etc.)
 * designed to work seamlessly with both Java/Kotlin listeners and ConditionalEvents `custom_event_data`.
 */
abstract class ReferEvent(
    val player: Player?,
    val playerUuid: UUID,
    val playerName: String,
    async: Boolean,
) : Event(async)

/** Base class for cancellable XaliRefer events with an optional custom cancel message. */
abstract class CancellableReferEvent(
    player: Player?,
    playerUuid: UUID,
    playerName: String,
    async: Boolean,
) : ReferEvent(player, playerUuid, playerName, async), Cancellable {
    private var canceled = false
    private var reason = ""

    override fun isCancelled(): Boolean = canceled

    override fun setCancelled(cancel: Boolean) {
        canceled = cancel
    }

    /** Optional feedback sent to the actor if canceled; leave empty to suppress any default message (e.g. when ConditionalEvents sends its own). */
    fun getCancelReason(): String = reason

    /** Sets the optional feedback message sent to the actor when canceled; null clears it. */
    fun setCancelReason(reason: String?) {
        this.reason = reason ?: ""
    }
}

/**
 * Fired before [player] claims (or switches to) a referral for [referrerUuid] ([referrerName]).
 * Cancel to block the referral claim or switch.
 */
class ReferralClaimEvent(
    player: Player?,
    playerUuid: UUID,
    playerName: String,
    val referrerUuid: UUID,
    val referrerName: String,
    val host: String,
    val isSwitch: Boolean,
    val previousReferrerUuid: UUID?,
    val previousReferrerName: String,
    val source: String,
) : CancellableReferEvent(player, playerUuid, playerName, true) {
    override fun getHandlers(): HandlerList = handlerList

    companion object {
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = handlerList
    }
}

/**
 * Fired before a referral completes (via playtime, `/refer admin redeem`, restore, API, or webhook).
 * Cancel to prevent completion.
 */
class ReferralCompleteEvent(
    val referredPlayer: Player?,
    val referrerPlayer: Player?,
    val referredUuid: UUID,
    val referredName: String,
    val referrerUuid: UUID,
    val referrerName: String,
    val playtimeMillis: Long,
    val source: String,
) : CancellableReferEvent(referredPlayer ?: referrerPlayer, referredUuid, referredName, true) {
    override fun getHandlers(): HandlerList = handlerList

    companion object {
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = handlerList
    }
}

/**
 * Fired after a referral has been completed in the database and the referrer's standing updated.
 * Ideal for ConditionalEvents reward rules, announcements, and analytics hooks.
 */
class ReferralCompletedEvent(
    val referredPlayer: Player?,
    val referrerPlayer: Player?,
    val referredUuid: UUID,
    val referredName: String,
    val referrerUuid: UUID,
    val referrerName: String,
    val playtimeMillis: Long,
    val referrerTotal: Int,
    val source: String,
) : ReferEvent(referredPlayer ?: referrerPlayer, referredUuid, referredName, true) {
    override fun getHandlers(): HandlerList = handlerList

    companion object {
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = handlerList
    }
}

/**
 * Fired before a referral is soft-removed from the count via `/refer admin log remove` or webhook.
 * Cancel to keep the referral counted.
 */
class ReferralRemoveEvent(
    player: Player?,
    val referredUuid: UUID,
    val referredName: String,
    val referrerUuid: UUID,
    val referrerName: String,
    val removedBy: String,
) : CancellableReferEvent(player, referredUuid, referredName, true) {
    override fun getHandlers(): HandlerList = handlerList

    companion object {
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = handlerList
    }
}

/**
 * Fired before a removed referral is restored to the count via `/refer admin log restore` or webhook.
 * Cancel to keep the referral removed.
 */
class ReferralRestoreEvent(
    player: Player?,
    val referredUuid: UUID,
    val referredName: String,
    val referrerUuid: UUID,
    val referrerName: String,
) : CancellableReferEvent(player, referredUuid, referredName, true) {
    override fun getHandlers(): HandlerList = handlerList

    companion object {
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = handlerList
    }
}

/**
 * Fired before a player's referral record is permanently reset/deleted via `/refer admin reset` or webhook.
 * Cancel to keep the referral record.
 */
class ReferralResetEvent(
    player: Player?,
    val referredUuid: UUID,
    val referredName: String,
    val referrerUuid: UUID,
    val referrerName: String,
    val resetBy: String,
) : CancellableReferEvent(player, referredUuid, referredName, true) {
    override fun getHandlers(): HandlerList = handlerList

    companion object {
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = handlerList
    }
}

/**
 * Fired before a player's bonus referral count changes via `/refer admin give|take|setbonus`, API, or webhook.
 * Cancel to prevent the bonus adjustment.
 */
class ReferralBonusChangeEvent(
    player: Player?,
    playerUuid: UUID,
    playerName: String,
    val oldBonus: Int,
    val newBonus: Int,
    val delta: Int,
    val source: String,
) : CancellableReferEvent(player, playerUuid, playerName, true) {
    override fun getHandlers(): HandlerList = handlerList

    companion object {
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = handlerList
    }
}
