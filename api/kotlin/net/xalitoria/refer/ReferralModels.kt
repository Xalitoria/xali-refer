package net.xalitoria.refer

import java.time.Instant
import java.util.Objects
import java.util.UUID

/**
 * Immutable snapshot of one player's referral claim, safe to share across plugin class loaders.
 *
 * Uses only JDK types so Java and Kotlin plugins with their own Kotlin runtime never hit a LinkageError.
 */
class ReferralRecord(
    val referredUuid: UUID,
    val referredName: String,
    val referrerUuid: UUID,
    val referrerName: String,
    val createdAt: Instant,
    val playtimeMillis: Long,
    val redeemedAt: Instant?,
    val removedAt: Instant?,
    val removedBy: String?,
) {
    val isRedeemed: Boolean get() = redeemedAt != null
    val isRemoved: Boolean get() = removedAt != null
    val isOpen: Boolean get() = redeemedAt == null && removedAt == null && referredUuid != referrerUuid

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ReferralRecord) return false
        return referredUuid == other.referredUuid &&
            referredName == other.referredName &&
            referrerUuid == other.referrerUuid &&
            referrerName == other.referrerName &&
            createdAt == other.createdAt &&
            playtimeMillis == other.playtimeMillis &&
            redeemedAt == other.redeemedAt &&
            removedAt == other.removedAt &&
            removedBy == other.removedBy
    }

    override fun hashCode(): Int = Objects.hash(
        referredUuid, referredName, referrerUuid, referrerName, createdAt, playtimeMillis, redeemedAt, removedAt, removedBy,
    )

    override fun toString(): String =
        "ReferralRecord(referred=$referredName, referrer=$referrerName, playtimeMillis=$playtimeMillis, redeemed=$isRedeemed, removed=$isRemoved)"
}

/**
 * Immutable snapshot of a player's referral standing (completed referrals, admin bonus, and clamped total).
 */
class ReferralStanding(
    val playerUuid: UUID,
    val playerName: String,
    val referrals: Int,
    val bonus: Int,
    val total: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ReferralStanding) return false
        return playerUuid == other.playerUuid &&
            playerName == other.playerName &&
            referrals == other.referrals &&
            bonus == other.bonus &&
            total == other.total
    }

    override fun hashCode(): Int = Objects.hash(playerUuid, playerName, referrals, bonus, total)

    override fun toString(): String =
        "ReferralStanding(player=$playerName, referrals=$referrals, bonus=$bonus, total=$total)"
}

/**
 * Immutable snapshot of an online player currently associated with a referral.
 */
class OnlineReferral(
    val playerUuid: UUID,
    val playerName: String,
    val referrerUuid: UUID,
    val referrerName: String,
    val playtimeMillis: Long,
    val requiredMillis: Long,
    val progressPercent: Int,
    val isRedeemed: Boolean,
    val isRemoved: Boolean,
) {
    val isOpen: Boolean get() = !isRedeemed && !isRemoved

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OnlineReferral) return false
        return playerUuid == other.playerUuid &&
            playerName == other.playerName &&
            referrerUuid == other.referrerUuid &&
            referrerName == other.referrerName &&
            playtimeMillis == other.playtimeMillis &&
            requiredMillis == other.requiredMillis &&
            progressPercent == other.progressPercent &&
            isRedeemed == other.isRedeemed &&
            isRemoved == other.isRemoved
    }

    override fun hashCode(): Int = Objects.hash(
        playerUuid, playerName, referrerUuid, referrerName, playtimeMillis, requiredMillis, progressPercent, isRedeemed, isRemoved,
    )

    override fun toString(): String =
        "OnlineReferral(player=$playerName, referrer=$referrerName, progress=$progressPercent%, redeemed=$isRedeemed, removed=$isRemoved)"
}
