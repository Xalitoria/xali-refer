package mc.xalitoria.refer.paper.api

import com.xalitoria.util.time.Period
import kotlinx.coroutines.future.future
import mc.xalitoria.refer.paper.ReferRuntime
import mc.xalitoria.refer.paper.data.db.repository.PlayerRepository
import mc.xalitoria.refer.paper.data.db.repository.ReferralRepository
import mc.xalitoria.refer.paper.data.model.OnlineEntry
import mc.xalitoria.refer.paper.data.model.ReferralInfo
import mc.xalitoria.refer.paper.data.model.Standing
import net.xalitoria.refer.OnlineReferral
import net.xalitoria.refer.ReferralRecord
import net.xalitoria.refer.ReferralStanding
import net.xalitoria.refer.XaliReferApi
import org.bukkit.entity.Player
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * Paper implementation of [XaliReferApi], backed by [ReferRuntime].
 */
class ReferApiImpl(private val runtime: ReferRuntime) : XaliReferApi {
    override fun getStandingCached(player: UUID): ReferralStanding =
        runtime.service.standingOf(player).toApi()

    override fun getStanding(player: UUID): CompletableFuture<ReferralStanding> = runtime.scope.future {
        val name = PlayerRepository.get(player)?.name.orEmpty()
        ReferralRepository.standing(player, name).also { runtime.service.cacheStanding(player, it) }.toApi()
    }

    override fun getReferralCached(player: UUID): ReferralRecord? {
        val info = runtime.service.cachedReferralInfo(player) ?: return null
        val name = runtime.bukkitServer.getPlayer(player)?.name.orEmpty()
        return info.toApi(name)
    }

    override fun getReferral(player: UUID): CompletableFuture<ReferralRecord?> = runtime.scope.future {
        val info = ReferralRepository.info(player) ?: return@future null
        val name = PlayerRepository.get(player)?.name.orEmpty()
        info.toApi(name)
    }

    override fun getPosition(player: UUID): Int = runtime.service.positionOf(player, Period.ALL) ?: 0

    override fun getPosition(player: UUID, period: String): Int {
        val parsed = Period.parse(period) ?: Period.ALL
        return runtime.service.positionOf(player, parsed) ?: 0
    }

    override fun getLeaderboard(period: String): List<ReferralStanding> {
        val parsed = Period.parse(period) ?: Period.ALL
        return runtime.service.leaderboard(parsed).map { it.standing.toApi() }
    }

    override fun getOnlineReferrals(viewer: Player?, includeAll: Boolean): List<OnlineReferral> =
        runtime.service.onlineReferralsCached(viewer, includeAll).map { it.toApi() }

    override fun getReferralAddress(playerName: String): String =
        "$playerName.${runtime.config.data.domain}"

    override fun completeReferral(referred: UUID): CompletableFuture<Boolean> = runtime.scope.future {
        runtime.service.complete(referred, source = "api")
    }

    override fun addBonus(player: UUID, playerName: String, amount: Int): CompletableFuture<Int> = runtime.scope.future {
        when (val res = runtime.service.addBonus(player, playerName, amount, source = "api")) {
            is mc.xalitoria.refer.paper.service.BonusOutcome.Updated -> res.standing.bonus
            is mc.xalitoria.refer.paper.service.BonusOutcome.Canceled -> runtime.service.standingOf(player).bonus
        }
    }

    private fun Standing.toApi() = ReferralStanding(uuid, name, referrals, bonus, total)

    private fun ReferralInfo.toApi(referredName: String) = ReferralRecord(
        referredUuid = referral.referred,
        referredName = referredName,
        referrerUuid = referral.referrer,
        referrerName = referrerName,
        createdAt = Instant.ofEpochMilli(referral.created),
        playtimeMillis = referral.playtimeMillis,
        redeemedAt = referral.redeemed?.let(Instant::ofEpochMilli),
        removedAt = referral.removed?.let(Instant::ofEpochMilli),
        removedBy = referral.removedBy,
    )

    private fun OnlineEntry.toApi() = OnlineReferral(
        playerUuid = uuid,
        playerName = name,
        referrerUuid = referral.referrer,
        referrerName = referrerName,
        playtimeMillis = progressMillis,
        requiredMillis = requiredMillis,
        progressPercent = progressPercent,
        isRedeemed = referral.isRedeemed,
        isRemoved = referral.isRemoved,
    )
}
