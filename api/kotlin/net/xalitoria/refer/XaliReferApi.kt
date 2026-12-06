package net.xalitoria.refer

import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * Public API for XaliRefer, registered on Bukkit's [org.bukkit.plugin.ServicesManager].
 *
 * Exposes only JDK, Bukkit, and `net.xalitoria.refer` types (no Kotlin types or default interface method bodies)
 * so Java and Kotlin plugins running with separate Kotlin runtimes can use it safely.
 */
interface XaliReferApi {
    /** Cached referral standing of [player] (safe on any thread; falls back to the leaderboard or zeroes while loading). */
    fun getStandingCached(player: UUID): ReferralStanding

    /** Loads [player]'s referral standing from the database asynchronously. */
    fun getStanding(player: UUID): CompletableFuture<ReferralStanding>

    /** Cached referral record for [player], or null if not cached or not referred. */
    fun getReferralCached(player: UUID): ReferralRecord?

    /** Loads [player]'s referral record from the database asynchronously. */
    fun getReferral(player: UUID): CompletableFuture<ReferralRecord?>

    /** All-time leaderboard position of [player] (1-based), or `0` when not ranked. */
    fun getPosition(player: UUID): Int

    /** Leaderboard position of [player] (1-based) in [period] (`day`, `week`, `month`, `year`, `rolling_*`, `all`), or `0` when not ranked. */
    fun getPosition(player: UUID, period: String): Int

    /** Current leaderboard snapshot for [period] (`all` if unknown). */
    fun getLeaderboard(period: String): List<ReferralStanding>

    /**
     * Online players currently using a referral visible to [viewer] (respecting staff vanish; `null` hides vanished
     * players so public displays/holograms never leak vanished staff). When [includeAll] is false, only players with
     * an open/in-progress referral are returned.
     */
    fun getOnlineReferrals(viewer: Player?, includeAll: Boolean): List<OnlineReferral>

    /** Formatted referral address (`<playerName>.<domain>`) for [playerName]. */
    fun getReferralAddress(playerName: String): String

    /** Completes [referred]'s open referral asynchronously. Returns `true` if completed by this call. */
    fun completeReferral(referred: UUID): CompletableFuture<Boolean>

    /** Adjusts [player]'s bonus referrals by [amount] (negative to subtract) asynchronously. Returns the new bonus. */
    fun addBonus(player: UUID, playerName: String, amount: Int): CompletableFuture<Int>

    companion object {
        /** Returns the registered [XaliReferApi] service, throwing if XaliRefer is not enabled. */
        @JvmStatic
        fun get(): XaliReferApi = Bukkit.getServicesManager().load(XaliReferApi::class.java)
            ?: error("XaliRefer is not enabled; add it as a dependency of your plugin")
    }
}
