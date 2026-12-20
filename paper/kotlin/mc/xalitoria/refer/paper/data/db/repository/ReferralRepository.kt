package mc.xalitoria.refer.paper.data.db.repository

import com.xalitoria.util.time.Period
import com.xalitoria.util.time.Window
import mc.xalitoria.refer.paper.data.db.DatabaseManager.dbTransaction
import mc.xalitoria.refer.paper.data.db.repository.PlayerRepository.upsertPlayer
import mc.xalitoria.refer.paper.data.db.tables.BonusTable
import mc.xalitoria.refer.paper.data.db.tables.PlayerTable
import mc.xalitoria.refer.paper.data.db.tables.ReferralTable
import mc.xalitoria.refer.paper.data.model.Ranked
import mc.xalitoria.refer.paper.data.model.Referral
import mc.xalitoria.refer.paper.data.model.ReferralEntry
import mc.xalitoria.refer.paper.data.model.ReferralInfo
import mc.xalitoria.refer.paper.data.model.ReferralStats
import mc.xalitoria.refer.paper.data.model.Standing
import org.jetbrains.exposed.v1.core.Case
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.count
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.longLiteral
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.core.sum
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid
import kotlin.uuid.toKotlinUuid

/** The outcome of [ReferralRepository.claim]. */
sealed interface Claim {
    /** The referral is recorded. */
    data object Created : Claim

    /** The player switched from an earlier open referral ([previousReferrer]) to this one; playtime was reset to 0. */
    data class Switched(val previousReferrer: UUID) : Claim

    /** The player was referred before, by [referrer] (locked in, already completed, removed, or the same referrer). */
    data class Already(val referrer: UUID, val redeemed: Boolean = false, val removed: Boolean = false) : Claim

    /** The player tried to refer themselves. */
    data object Self : Claim
}

/** Database operations for referrals, bonus adjustments, completions, reviews, and period leaderboards. */
object ReferralRepository {
    private fun ResultRow.toReferral() = Referral(
        referred = this[ReferralTable.referred].toJavaUuid(),
        referrer = this[ReferralTable.referrer].toJavaUuid(),
        created = this[ReferralTable.created],
        playtimeMillis = this[ReferralTable.playtime],
        redeemed = this[ReferralTable.redeemed],
        removed = this[ReferralTable.removed],
        removedBy = this[ReferralTable.removedBy],
        announced = this[ReferralTable.announced],
    )

    /**
     * Records that [referred] (called [referredName]) joined with [referrer]'s address. Never allows a player to refer
     * themselves ([Claim.Self]). When [lockIn] is true, the first claim wins, also when two servers claim at once. When
     * [lockIn] is false and the player already has an open (not completed and not removed) referral by another player,
     * switches it to [referrer] and overwrites the existing playtime with 0 ([Claim.Switched]).
     */
    suspend fun claim(
        referred: UUID,
        referredName: String,
        referrer: UUID,
        lockIn: Boolean = true,
        now: Long = System.currentTimeMillis(),
    ): Claim = dbTransaction {
        if (referred == referrer) return@dbTransaction Claim.Self
        // Reject mutual and transitive circular referrals (A <-> B, A -> B -> C -> A).
        var cursor: UUID = referrer
        val visited = HashSet<UUID>()
        var hops = 0
        while (hops < 64 && visited.add(cursor)) {
            val parent = ReferralTable.select(ReferralTable.referrer)
                .where { (ReferralTable.referred eq cursor.toKotlinUuid()) and ReferralTable.removed.isNull() }
                .singleOrNull()?.get(ReferralTable.referrer)?.toJavaUuid() ?: break
            if (parent == referred) return@dbTransaction Claim.Self
            cursor = parent
            hops++
        }
        upsertPlayer(referred, referredName)
        val id = referred.toKotlinUuid()
        val existing = ReferralTable.selectAll().where { ReferralTable.referred eq id }.singleOrNull()?.toReferral()
        if (existing == null) {
            val inserted = ReferralTable.insertIgnore {
                it[ReferralTable.referred] = id
                it[ReferralTable.referrer] = referrer.toKotlinUuid()
                it[created] = now
            }
            if (inserted.insertedCount > 0) return@dbTransaction Claim.Created
            val raced = ReferralTable.selectAll().where { ReferralTable.referred eq id }.single().toReferral()
            return@dbTransaction Claim.Already(raced.referrer, raced.isRedeemed, raced.isRemoved)
        }
        if (existing.referrer == referrer || existing.isRedeemed || existing.isRemoved || lockIn) {
            return@dbTransaction Claim.Already(existing.referrer, existing.isRedeemed, existing.isRemoved)
        }
        val updated = ReferralTable.update({
            (ReferralTable.referred eq id) and ReferralTable.redeemed.isNull() and ReferralTable.removed.isNull()
        }) {
            it[ReferralTable.referrer] = referrer.toKotlinUuid()
            it[created] = now
            it[playtime] = 0
            it[announced] = false
        }
        if (updated == 1) return@dbTransaction Claim.Switched(existing.referrer)
        val after = ReferralTable.selectAll().where { ReferralTable.referred eq id }.single().toReferral()
        Claim.Already(after.referrer, after.isRedeemed, after.isRemoved)
    }

    suspend fun get(referred: UUID): Referral? = dbTransaction {
        ReferralTable.selectAll().where { ReferralTable.referred eq referred.toKotlinUuid() }.singleOrNull()?.toReferral()
    }

    /** The referral of [referred] paired with the referrer's latest name in a single JOIN query, or null when not referred. */
    suspend fun info(referred: UUID): ReferralInfo? = dbTransaction {
        ReferralTable
            .join(PlayerTable, JoinType.LEFT, additionalConstraint = { ReferralTable.referrer eq PlayerTable.uuid })
            .selectAll()
            .where { ReferralTable.referred eq referred.toKotlinUuid() }
            .singleOrNull()
            ?.let { row -> ReferralInfo(row.toReferral(), row.getOrNull(PlayerTable.name) ?: "?") }
    }

    /** Batched [info] lookup for many players in one JOIN query; players without a referral are omitted. */
    suspend fun infos(referred: Collection<UUID>): Map<UUID, ReferralInfo> {
        if (referred.isEmpty()) return emptyMap()
        return dbTransaction {
            ReferralTable
                .join(PlayerTable, JoinType.LEFT, additionalConstraint = { ReferralTable.referrer eq PlayerTable.uuid })
                .selectAll()
                .where { ReferralTable.referred inList referred.distinct().map { it.toKotlinUuid() } }
                .associate { row ->
                    val ref = row.toReferral()
                    ref.referred to ReferralInfo(ref, row.getOrNull(PlayerTable.name) ?: "?")
                }
        }
    }

    /** The referrals of the players [referred], by player; players without one are left out. Joins the transaction it is called in. */
    internal fun JdbcTransaction.referralsOf(referred: Collection<UUID>): Map<UUID, Referral> {
        if (referred.isEmpty()) return emptyMap()
        val ids = referred.distinct().map { it.toKotlinUuid() }
        val result = HashMap<UUID, Referral>(ids.size)
        for (chunk in ids.chunked(500)) ReferralTable.selectAll()
            .where { ReferralTable.referred inList chunk }
            .map { it.toReferral() }
            .forEach { result[it.referred] = it }
        return result
    }

    /** Bundled data loaded in one transaction when a player joins. */
    data class ArrivalData(val info: ReferralInfo?, val standing: Standing, val unannounced: List<String>)

    /** Upserts the joining player, loads their referral info, standing, and unannounced completions in one transaction. */
    suspend fun arriveLoad(uuid: UUID, name: String): ArrivalData = dbTransaction {
        upsertPlayer(uuid, name)
        val id = uuid.toKotlinUuid()
        val info = ReferralTable
            .join(PlayerTable, JoinType.LEFT, additionalConstraint = { ReferralTable.referrer eq PlayerTable.uuid })
            .selectAll()
            .where { ReferralTable.referred eq id }
            .singleOrNull()
            ?.let { row -> ReferralInfo(row.toReferral(), row.getOrNull(PlayerTable.name) ?: "?") }
        val standing = standingOf(uuid, name)
        val unannounced = takeUnannounced0(id)
        ArrivalData(info, standing, unannounced)
    }

    /**
     * Adds [millis] of active time to the referral of [referred], which only counts while it isn't complete, removed, or a
     * self-referral. Added in the database, not set, so that nothing written by another server in the meantime is lost.
     * Returns the new total, or null when there is no open referral.
     */
    suspend fun addPlaytime(referred: UUID, millis: Long): Long? = dbTransaction {
        val id = referred.toKotlinUuid()
        val open = (ReferralTable.referred eq id) and (ReferralTable.referrer neq id) and ReferralTable.redeemed.isNull() and ReferralTable.removed.isNull()
        if (millis > 0) ReferralTable.update({ open }) { it[playtime] = playtime + millis }
        ReferralTable.select(ReferralTable.playtime).where { open }.singleOrNull()?.get(ReferralTable.playtime)
    }

    /**
     * Completes the referral of [referred], unless it is removed from the count or a self-referral. When [expectedReferrer]
     * or [minPlaytimeMillis] is given, the guarded `UPDATE` also verifies neither changed concurrently (e.g. a `lock-in: false`
     * switch on another server). True for the single caller that completed it.
     */
    suspend fun redeem(
        referred: UUID,
        now: Long = System.currentTimeMillis(),
        expectedReferrer: UUID? = null,
        minPlaytimeMillis: Long? = null,
    ): Boolean = dbTransaction {
        val id = referred.toKotlinUuid()
        var where = (ReferralTable.referred eq id) and (ReferralTable.referrer neq id) and ReferralTable.redeemed.isNull() and ReferralTable.removed.isNull()
        if (expectedReferrer != null) where = where and (ReferralTable.referrer eq expectedReferrer.toKotlinUuid())
        if (minPlaytimeMillis != null && minPlaytimeMillis > 0L) where = where and (ReferralTable.playtime greaterEq minPlaytimeMillis)
        ReferralTable.update({ where }) {
            it[redeemed] = now
        } == 1
    }

    /** Takes the referral of [referred] out of the count, as [by]. False when there is none or it is out already. */
    suspend fun remove(referred: UUID, by: String, now: Long = System.currentTimeMillis()): Boolean = dbTransaction {
        ReferralTable.update({ (ReferralTable.referred eq referred.toKotlinUuid()) and ReferralTable.removed.isNull() }) {
            it[removed] = now
            it[removedBy] = by.take(24)
        } == 1
    }

    /** Puts the referral of [referred] back in the count. False when there is none or it isn't removed. */
    suspend fun restore(referred: UUID): Boolean = dbTransaction {
        ReferralTable.update({ (ReferralTable.referred eq referred.toKotlinUuid()) and ReferralTable.removed.isNotNull() }) {
            it[removed] = null
            it[removedBy] = null
        } == 1
    }

    /** Permanently deletes the referral row for [referred] and returns what was deleted, or null if none existed. */
    suspend fun deleteReferral(referred: UUID): Referral? = dbTransaction {
        val id = referred.toKotlinUuid()
        val existing = ReferralTable.selectAll().where { ReferralTable.referred eq id }.singleOrNull()?.toReferral()
            ?: return@dbTransaction null
        if (ReferralTable.deleteWhere { ReferralTable.referred eq id } > 0) existing else null
    }

    /** Referrals [referrer] got, newest first, [limit] of them from [offset]. */
    suspend fun byReferrer(referrer: UUID, offset: Long, limit: Int): List<ReferralEntry> = dbTransaction {
        val rows = ReferralTable.selectAll()
            .where { ReferralTable.referrer eq referrer.toKotlinUuid() }
            .orderBy(ReferralTable.created, SortOrder.DESC)
            .limit(limit).offset(offset)
            .map { it.toReferral() }
        val names = names(rows.map { it.referred } + referrer)
        rows.map { ReferralEntry(it, names[it.referred] ?: "?", names[referrer] ?: "?") }
    }

    /** How many referrals [referrer] has, complete or not. */
    suspend fun countByReferrer(referrer: UUID): Long = dbTransaction {
        ReferralTable.selectAll().where { ReferralTable.referrer eq referrer.toKotlinUuid() }.count()
    }

    /** Open/pending referrals across the database, closest to completion first (highest playtime, then oldest). */
    suspend fun pending(offset: Long, limit: Int): List<ReferralEntry> = dbTransaction {
        val rows = ReferralTable.selectAll()
            .where { (ReferralTable.referrer neq ReferralTable.referred) and ReferralTable.redeemed.isNull() and ReferralTable.removed.isNull() }
            .orderBy(ReferralTable.playtime to SortOrder.DESC, ReferralTable.created to SortOrder.ASC)
            .limit(limit).offset(offset)
            .map { it.toReferral() }
        val names = names(rows.flatMap { listOf(it.referred, it.referrer) })
        rows.map { ReferralEntry(it, names[it.referred] ?: "?", names[it.referrer] ?: "?") }
    }

    /** Total open/pending referrals across the database. */
    suspend fun countPending(): Long = dbTransaction {
        ReferralTable.selectAll()
            .where { (ReferralTable.referrer neq ReferralTable.referred) and ReferralTable.redeemed.isNull() and ReferralTable.removed.isNull() }
            .count()
    }

    /** Referrals of [referrer] that are still being played for. */
    suspend fun pendingCount(referrer: UUID): Int = dbTransaction {
        ReferralTable.selectAll().where {
            (ReferralTable.referrer eq referrer.toKotlinUuid()) and
                (ReferralTable.referred neq ReferralTable.referrer) and
                ReferralTable.redeemed.isNull() and
                ReferralTable.removed.isNull()
        }.count().toInt()
    }

    /** Marks the referral of [referred] as told to the referrer. */
    suspend fun markAnnounced(referred: UUID) {
        dbTransaction { ReferralTable.update({ ReferralTable.referred eq referred.toKotlinUuid() }) { it[announced] = true } }
    }

    /**
     * Atomically claims the completion announcement for [referred]: returns `true` only if the referral is completed,
     * not removed, and has not been announced yet, preventing duplicate messages between `arrive` and Redis delivery.
     */
    suspend fun claimAnnouncement(referred: UUID): Boolean = dbTransaction {
        ReferralTable.update({
            (ReferralTable.referred eq referred.toKotlinUuid()) and
                ReferralTable.redeemed.isNotNull() and
                ReferralTable.removed.isNull() and
                (ReferralTable.announced eq false)
        }) { it[announced] = true } == 1
    }

    private fun JdbcTransaction.takeUnannounced0(referrerId: Uuid): List<String> {
        val rows = ReferralTable.selectAll()
            .where { (ReferralTable.referrer eq referrerId) and ReferralTable.redeemed.isNotNull() and ReferralTable.removed.isNull() and (ReferralTable.announced eq false) }
            .map { it.toReferral() }
        if (rows.isEmpty()) return []
        val claimed = rows.filter { row ->
            ReferralTable.update({
                (ReferralTable.referred eq row.referred.toKotlinUuid()) and (ReferralTable.announced eq false)
            }) { it[announced] = true } == 1
        }
        if (claimed.isEmpty()) return []
        val names = names(claimed.map { it.referred })
        return claimed.map { names[it.referred] ?: "?" }
    }

    /** The names of the players whose completed referrals [referrer] was not told about; atomically marks each told. */
    suspend fun takeUnannounced(referrer: UUID): List<String> = dbTransaction {
        takeUnannounced0(referrer.toKotlinUuid())
    }

    private fun JdbcTransaction.standingOf(uuid: UUID, name: String): Standing {
        val id = uuid.toKotlinUuid()
        val referrals = ReferralTable.selectAll().where {
            (ReferralTable.referrer eq id) and (ReferralTable.referred neq id) and ReferralTable.redeemed.isNotNull() and ReferralTable.removed.isNull()
        }.count().toInt()
        val bonus = BonusTable.select(BonusTable.amount).where { BonusTable.player eq id }.singleOrNull()?.get(BonusTable.amount) ?: 0
        return Standing(uuid, name, referrals, bonus)
    }

    /** One player's standing. */
    suspend fun standing(uuid: UUID, name: String): Standing = dbTransaction { standingOf(uuid, name) }

    /**
     * Everyone with a completed referral or a bonus, most first; equal totals share a place. With a [window] other than all of time it is
     * the referrals that were completed inside it (when their `redeemed` time says), and no bonus: an admin's bonus has no time, it
     * corrects the total of all time.
     */
    suspend fun leaderboard(window: Window = Window.ALL): List<Ranked> = dbTransaction {
        val counted = ReferralTable.referred.count()
        val referrals = ReferralTable.select(ReferralTable.referrer, counted)
            .where {
                (ReferralTable.referrer neq ReferralTable.referred) and ReferralTable.redeemed.isNotNull() and ReferralTable.removed.isNull() and
                    (ReferralTable.redeemed greaterEq window.from) and (ReferralTable.redeemed less window.until)
            }
            .groupBy(ReferralTable.referrer)
            .associate { it[ReferralTable.referrer].toJavaUuid() to it[counted].toInt() }
        val bonuses = if (window == Window.ALL) BonusTable.selectAll().associate { it[BonusTable.player].toJavaUuid() to it[BonusTable.amount] } else emptyMap()
        val ids = referrals.keys + bonuses.keys
        val names = names(ids)
        rank(ids.map { Standing(it, names[it] ?: "?", referrals[it] ?: 0, bonuses[it] ?: 0) })
    }

    /** Loads every period leaderboard in a single transaction with one batched name lookup and one bonus table read. */
    suspend fun allLeaderboards(windows: Map<Period, Window>): Map<Period, List<Ranked>> = dbTransaction {
        val counted = ReferralTable.referred.count()
        val perPeriod = HashMap<Period, Map<UUID, Int>>(windows.size * 2)
        val allIds = HashSet<UUID>()
        for ([period, window] in windows) {
            val map = ReferralTable.select(ReferralTable.referrer, counted)
                .where {
                    (ReferralTable.referrer neq ReferralTable.referred) and ReferralTable.redeemed.isNotNull() and ReferralTable.removed.isNull() and
                        (ReferralTable.redeemed greaterEq window.from) and (ReferralTable.redeemed less window.until)
                }
                .groupBy(ReferralTable.referrer)
                .associate { it[ReferralTable.referrer].toJavaUuid() to it[counted].toInt() }
            perPeriod[period] = map
            allIds.addAll(map.keys)
        }
        val bonuses = if (Period.ALL in windows) {
            BonusTable.selectAll().associate { it[BonusTable.player].toJavaUuid() to it[BonusTable.amount] }.also { allIds.addAll(it.keys) }
        } else emptyMap()
        val names = names(allIds)
        windows.keys.associateWith { period ->
            val refs = perPeriod[period].orEmpty()
            val bonusMap = if (period == Period.ALL) bonuses else emptyMap()
            val ids = if (bonusMap.isEmpty()) refs.keys else refs.keys + bonusMap.keys
            rank(ids.map { Standing(it, names[it] ?: "?", refs[it] ?: 0, bonusMap[it] ?: 0) })
        }
    }

    /** Adds [amount] (negative to take) to the bonus of [uuid], saturating within 32-bit [Int] bounds, and returns their updated [Standing]. */
    suspend fun addBonusAndStanding(uuid: UUID, name: String, amount: Int): Standing = dbTransaction {
        upsertPlayer(uuid, name)
        val id = uuid.toKotlinUuid()
        val updated = when {
            amount > 0 -> {
                val inc = BonusTable.update({ (BonusTable.player eq id) and (BonusTable.amount lessEq Int.MAX_VALUE - amount) }) {
                    it[BonusTable.amount] = BonusTable.amount + amount
                }
                if (inc > 0) inc else BonusTable.update({ BonusTable.player eq id }) { it[BonusTable.amount] = Int.MAX_VALUE }
            }
            amount < 0 -> {
                val dec = BonusTable.update({ (BonusTable.player eq id) and (BonusTable.amount greaterEq Int.MIN_VALUE - amount) }) {
                    it[BonusTable.amount] = BonusTable.amount + amount
                }
                if (dec > 0) dec else BonusTable.update({ BonusTable.player eq id }) { it[BonusTable.amount] = Int.MIN_VALUE }
            }
            else -> BonusTable.select(BonusTable.amount).where { BonusTable.player eq id }.limit(1).count().toInt()
        }
        if (updated == 0) {
            val inserted = BonusTable.insertIgnore {
                it[player] = id
                it[BonusTable.amount] = amount
            }
            if (inserted.insertedCount == 0 && amount != 0) {
                if (amount > 0) {
                    val inc = BonusTable.update({ (BonusTable.player eq id) and (BonusTable.amount lessEq Int.MAX_VALUE - amount) }) {
                        it[BonusTable.amount] = BonusTable.amount + amount
                    }
                    if (inc == 0) BonusTable.update({ BonusTable.player eq id }) { it[BonusTable.amount] = Int.MAX_VALUE }
                } else {
                    val dec = BonusTable.update({ (BonusTable.player eq id) and (BonusTable.amount greaterEq Int.MIN_VALUE - amount) }) {
                        it[BonusTable.amount] = BonusTable.amount + amount
                    }
                    if (dec == 0) BonusTable.update({ BonusTable.player eq id }) { it[BonusTable.amount] = Int.MIN_VALUE }
                }
            }
        }
        standingOf(uuid, name)
    }

    /** Sets the bonus of [uuid] directly to [amount] (may be negative or 0) and returns their updated [Standing]. */
    suspend fun setBonusAndStanding(uuid: UUID, name: String, amount: Int): Standing = dbTransaction {
        upsertPlayer(uuid, name)
        val id = uuid.toKotlinUuid()
        val updated = BonusTable.update({ BonusTable.player eq id }) { it[BonusTable.amount] = amount }
        if (updated == 0) {
            val inserted = BonusTable.insertIgnore {
                it[player] = id
                it[BonusTable.amount] = amount
            }
            if (inserted.insertedCount == 0) BonusTable.update({ BonusTable.player eq id }) { it[BonusTable.amount] = amount }
        }
        standingOf(uuid, name)
    }

    /** Adds [amount] (negative to take) to the bonus of [uuid] and returns the new bonus. */
    suspend fun addBonus(uuid: UUID, name: String, amount: Int): Int = addBonusAndStanding(uuid, name, amount).bonus

    /** Aggregate database counts in one transaction using a single conditional aggregation over [ReferralTable]. */
    suspend fun stats(): ReferralStats = dbTransaction {
        val players = PlayerTable.selectAll().count()
        val totalCol = ReferralTable.referred.count()
        val completedCol = Case()
            .When(ReferralTable.redeemed.isNotNull() and ReferralTable.removed.isNull(), longLiteral(1L))
            .Else(longLiteral(0L)).sum()
        val pendingCol = Case()
            .When(ReferralTable.redeemed.isNull() and ReferralTable.removed.isNull(), longLiteral(1L))
            .Else(longLiteral(0L)).sum()
        val removedCol = Case()
            .When(ReferralTable.removed.isNotNull(), longLiteral(1L))
            .Else(longLiteral(0L)).sum()
        val refRow = ReferralTable.select(totalCol, completedCol, pendingCol, removedCol)
            .where { ReferralTable.referrer neq ReferralTable.referred }
            .singleOrNull()
        val bonusSumExpr = BonusTable.amount.sum()
        val totalBonus = BonusTable.select(bonusSumExpr).singleOrNull()?.get(bonusSumExpr)?.toLong() ?: 0L
        ReferralStats(
            players = players,
            totalReferrals = refRow?.get(totalCol) ?: 0L,
            completed = refRow?.get(completedCol) ?: 0L,
            pending = refRow?.get(pendingCol) ?: 0L,
            removed = refRow?.get(removedCol) ?: 0L,
            totalBonus = totalBonus,
        )
    }

    private fun names(uuids: Collection<UUID>): Map<UUID, String> {
        if (uuids.isEmpty()) return emptyMap()
        val result = HashMap<UUID, String>()
        for (chunk in uuids.distinct().chunked(500)) PlayerTable.selectAll()
            .where { PlayerTable.uuid inList chunk.map { it.toKotlinUuid() } }
            .forEach { result[it[PlayerTable.uuid].toJavaUuid()] = it[PlayerTable.name] }
        return result
    }

    /** [standings] with a total above 0, most first. Equal totals get the place of the first of them, then the next place skips the others. */
    internal fun rank(standings: List<Standing>): List<Ranked> {
        val sorted = standings.filter { it.total > 0 }.sortedWith(compareByDescending<Standing> { it.total }.thenBy { it.name.lowercase() })
        var place = 0
        var previous = Int.MIN_VALUE
        return sorted.mapIndexed { index, standing ->
            if (standing.total != previous) place = index + 1
            previous = standing.total
            Ranked(place, standing)
        }
    }
}
