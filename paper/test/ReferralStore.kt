import com.xalitoria.util.time.Period
import com.xalitoria.util.time.PeriodClock
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.runBlocking
import mc.xalitoria.refer.paper.data.config.MainConfig
import mc.xalitoria.refer.paper.data.db.DatabaseManager
import mc.xalitoria.refer.paper.data.db.repository.Claim
import mc.xalitoria.refer.paper.data.db.repository.PlayerRepository
import mc.xalitoria.refer.paper.data.db.repository.ReferralRepository
import mc.xalitoria.refer.paper.data.db.tables.ReferralTable
import mc.xalitoria.refer.paper.data.model.Ranked
import mc.xalitoria.refer.paper.data.model.Standing
import mc.xalitoria.refer.paper.service.ReferralService
import org.jetbrains.exposed.v1.jdbc.insert
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.toKotlinUuid

/** The referral rules against a real SQLite file. The tables read the prefix once, so one database serves a class. */
class ReferralStore {
    private val alice = UUID.randomUUID()
    private val bob = UUID.randomUUID()
    private val carol = UUID.randomUUID()
    private val dave = UUID.randomUUID()

    @BeforeTest
    fun database() {
        val file = Files.createTempFile("xalirefer-test", ".db").also { it.toFile().deleteOnExit() }
        val config = HikariConfig().apply {
            jdbcUrl = "jdbc:sqlite:$file"
            driverClassName = "org.sqlite.JDBC"
            maximumPoolSize = 1
            connectionInitSql = "PRAGMA foreign_keys = ON"
        }
        DatabaseManager.attach(HikariDataSource(config), MainConfig().database)
        runBlocking {
            PlayerRepository.seen(alice, "Alice")
            PlayerRepository.seen(bob, "Bob")
            PlayerRepository.seen(carol, "Carol")
            PlayerRepository.seen(dave, "Dave")
        }
    }

    private fun run(block: suspend () -> Unit) = runBlocking<Unit> { block() }

    @Test
    fun `players are found by name in any case, the latest holder of a name first`() = run {
        assertEquals(alice, PlayerRepository.byName("aLiCe")?.uuid)
        assertNull(PlayerRepository.byName("Nobody"))
        val newer = UUID.randomUUID()
        Thread.sleep(2)
        PlayerRepository.seen(newer, "alice")
        assertEquals(newer, PlayerRepository.byName("ALICE")?.uuid)
        PlayerRepository.seen(alice, "AliceRenamed")
        assertEquals("AliceRenamed", PlayerRepository.get(alice)?.name)
        PlayerRepository.seen(alice, "")
        PlayerRepository.seen(alice, "   ")
        assertEquals("AliceRenamed", PlayerRepository.get(alice)?.name)
    }

    @Test
    fun `a player is referred once when locked in, by whoever came first`() = run {
        assertEquals(Claim.Created, ReferralRepository.claim(bob, "Bob", alice, lockIn = true))
        assertEquals(Claim.Already(alice), ReferralRepository.claim(bob, "Bob", carol, lockIn = true))
        assertEquals(Claim.Already(alice), ReferralRepository.claim(bob, "Bob", alice, lockIn = true))
        val info = assertNotNull(ReferralRepository.info(bob))
        assertEquals(alice, info.referral.referrer)
        assertEquals("Alice", info.referrerName)
        assertEquals(0, info.referral.playtimeMillis)
        assertFalse(info.referral.isRedeemed)
    }

    @Test
    fun `when not locked in, switching referrer overwrites playtime while keeping same referrer and blocking completed or removed`() = run {
        assertEquals(Claim.Created, ReferralRepository.claim(bob, "Bob", alice, lockIn = false, now = 1000))
        assertEquals(5000, ReferralRepository.addPlaytime(bob, 5000))
        // Joining with the same referrer again does not overwrite progress.
        assertEquals(Claim.Already(alice), ReferralRepository.claim(bob, "Bob", alice, lockIn = false, now = 2000))
        assertEquals(5000, ReferralRepository.get(bob)?.playtimeMillis)

        // Switching to a different referrer overwrites the playtime to 0.
        assertEquals(Claim.Switched(alice), ReferralRepository.claim(bob, "Bob", carol, lockIn = false, now = 3000))
        val switched = assertNotNull(ReferralRepository.info(bob))
        assertEquals(carol, switched.referral.referrer)
        assertEquals("Carol", switched.referrerName)
        assertEquals(0, switched.referral.playtimeMillis)
        assertEquals(3000, switched.referral.created)

        // Once completed, switching is no longer allowed even when lock-in is off.
        assertEquals(7000, ReferralRepository.addPlaytime(bob, 7000))
        assertTrue(ReferralRepository.redeem(bob))
        assertEquals(Claim.Already(carol, redeemed = true), ReferralRepository.claim(bob, "Bob", dave, lockIn = false))
        assertEquals(carol, ReferralRepository.get(bob)?.referrer)
        assertEquals(7000, ReferralRepository.get(bob)?.playtimeMillis)

        // A removed referral cannot be bypassed by switching either.
        assertEquals(Claim.Created, ReferralRepository.claim(dave, "Dave", alice, lockIn = false))
        assertTrue(ReferralRepository.remove(dave, "Reviewer"))
        assertEquals(Claim.Already(alice, removed = true), ReferralRepository.claim(dave, "Dave", carol, lockIn = false))
        assertEquals(alice, ReferralRepository.get(dave)?.referrer)
    }

    @Test
    fun `a player cannot claim, earn playtime on, or complete their own referral`() = run {
        assertEquals(Claim.Self, ReferralRepository.claim(alice, "Alice", alice, lockIn = true))
        assertEquals(Claim.Self, ReferralRepository.claim(alice, "Alice", alice, lockIn = false))
        assertNull(ReferralRepository.get(alice))

        // Even if a self-referral row were somehow present in the database, it can never earn playtime or redeem.
        DatabaseManager.dbTransaction {
            ReferralTable.insert {
                it[referred] = alice.toKotlinUuid()
                it[referrer] = alice.toKotlinUuid()
                it[created] = 1000
            }
        }
        assertTrue(ReferralRepository.get(alice)!!.isSelf)
        assertNull(ReferralRepository.addPlaytime(alice, 60_000))
        assertEquals(0, ReferralRepository.get(alice)?.playtimeMillis)
        assertFalse(ReferralRepository.redeem(alice))
        assertFalse(ReferralRepository.get(alice)!!.isRedeemed)
    }

    @Test
    fun `a claim makes the row of a player the plugin has not seen`() = run {
        val stranger = UUID.randomUUID()
        assertEquals(Claim.Created, ReferralRepository.claim(stranger, "Stranger", alice))
        assertEquals("Stranger", PlayerRepository.get(stranger)?.name)
    }

    @Test
    fun `playtime adds up in the database and stops when the referral is complete`() = run {
        ReferralRepository.claim(bob, "Bob", alice)
        assertEquals(1000, ReferralRepository.addPlaytime(bob, 1000))
        assertEquals(1500, ReferralRepository.addPlaytime(bob, 500), "added to, not set, so another server's time stays")
        assertEquals(1500, ReferralRepository.addPlaytime(bob, 0))
        assertTrue(ReferralRepository.redeem(bob))
        assertNull(ReferralRepository.addPlaytime(bob, 1000), "nothing counts once it is complete")
        assertEquals(1500, ReferralRepository.get(bob)?.playtimeMillis)
        assertNull(ReferralRepository.addPlaytime(carol, 1000), "carol has no referral")
    }

    @Test
    fun `a referral is completed once, however many ask`() = run {
        ReferralRepository.claim(bob, "Bob", alice)
        assertTrue(ReferralRepository.redeem(bob))
        assertFalse(ReferralRepository.redeem(bob))
        assertFalse(ReferralRepository.redeem(carol))
        assertTrue(ReferralRepository.get(bob)!!.isRedeemed)
    }

    @Test
    fun `a referrer is told of what was completed while away, once`() = run {
        ReferralRepository.claim(bob, "Bob", alice)
        ReferralRepository.claim(carol, "Carol", alice)
        ReferralRepository.redeem(bob)
        assertEquals(listOf("Bob"), ReferralRepository.takeUnannounced(alice))
        assertEquals(emptyList(), ReferralRepository.takeUnannounced(alice))
        ReferralRepository.redeem(carol)
        ReferralRepository.markAnnounced(carol)
        assertEquals(emptyList(), ReferralRepository.takeUnannounced(alice), "already told by the server they were on")
    }

    @Test
    fun `the leaderboard counts completed referrals and bonus, with places shared by equal totals`() = run {
        ReferralRepository.claim(bob, "Bob", alice)
        ReferralRepository.claim(carol, "Carol", alice)
        ReferralRepository.claim(dave, "Dave", alice)
        ReferralRepository.redeem(bob)
        ReferralRepository.redeem(carol)
        // Dave's is still open, so it doesn't count; Bob has a bonus and no referral at all.
        assertEquals(2, ReferralRepository.addBonus(bob, "Bob", 2))
        assertEquals(1, ReferralRepository.addBonus(carol, "Carol", 1))
        assertEquals(0, ReferralRepository.addBonus(carol, "Carol", -1))
        assertEquals(-1, ReferralRepository.addBonus(dave, "Dave", -1))

        val board = ReferralRepository.leaderboard()
        assertEquals(listOf("Alice", "Bob"), board.map { it.standing.name })
        assertEquals(listOf(1, 1), board.map { it.position }, "two each")
        assertEquals(2, board[0].standing.referrals)
        assertEquals(2, board[1].standing.bonus)
        assertEquals(0, ReferralRepository.standing(dave, "Dave").total, "a negative total reads as nothing")
        assertEquals(-1, ReferralRepository.standing(dave, "Dave").bonus, "standing keeps the negative bonus")
        assertEquals(1, ReferralRepository.pendingCount(alice))
        assertEquals(3, ReferralRepository.countByReferrer(alice))
    }

    @Test
    fun `addBonusAndStanding adds bonus to completed referrals and preserves parts when total is zero`() = run {
        ReferralRepository.claim(bob, "Bob", alice)
        ReferralRepository.claim(carol, "Carol", alice)
        ReferralRepository.redeem(bob)
        ReferralRepository.redeem(carol)

        val plus = ReferralRepository.addBonusAndStanding(alice, "Alice", 3)
        assertEquals(2, plus.referrals)
        assertEquals(3, plus.bonus)
        assertEquals(5, plus.total)
        val board = ReferralRepository.leaderboard()
        assertEquals(5, board.single { it.standing.uuid == alice }.standing.total)

        // Taking bonus down to -5 brings total to 0 (off the leaderboard), while standing keeps both parts.
        val zeroed = ReferralRepository.addBonusAndStanding(alice, "Alice", -5)
        assertEquals(2, zeroed.referrals)
        assertEquals(-2, zeroed.bonus)
        assertEquals(0, zeroed.total)
        assertTrue(ReferralRepository.leaderboard().none { it.standing.uuid == alice })

        val stored = ReferralRepository.standing(alice, "Alice")
        assertEquals(2, stored.referrals)
        assertEquals(-2, stored.bonus)
        assertEquals(0, stored.total)
    }

    @Test
    fun `self-referral rows are never counted in standing or leaderboard`() = run {
        DatabaseManager.dbTransaction {
            ReferralTable.insert {
                it[referred] = alice.toKotlinUuid()
                it[referrer] = alice.toKotlinUuid()
                it[created] = 1000
                it[redeemed] = 2000
            }
        }
        assertEquals(0, ReferralRepository.standing(alice, "Alice").referrals)
        assertEquals(0, ReferralRepository.standing(alice, "Alice").total)
        assertEquals(emptyList(), ReferralRepository.leaderboard())
    }

    @Test
    fun `places skip after a tie`() {
        fun standing(name: String, total: Int) = Standing(UUID.randomUUID(), name, total, 0)
        val ranked = ReferralRepository.rank([standing("b", 3), standing("a", 3), standing("c", 2), standing("d", 0)])
        assertEquals(listOf("a" to 1, "b" to 1, "c" to 3), ranked.map { it.standing.name to it.position })
    }

    @Test
    fun `referrals are listed newest first with the names of both`() = run {
        ReferralRepository.claim(bob, "Bob", alice, now = 1000)
        ReferralRepository.claim(carol, "Carol", alice, now = 2000)
        ReferralRepository.claim(dave, "Dave", alice, now = 3000)
        val page = ReferralRepository.byReferrer(alice, offset = 0, limit = 2)
        assertEquals(listOf("Dave", "Carol"), page.map { it.referredName })
        assertEquals("Alice", page.first().referrerName)
        assertEquals(listOf("Bob"), ReferralRepository.byReferrer(alice, offset = 2, limit = 2).map { it.referredName })
    }

    @Test
    fun `a removed referral is out of every count, earns nothing and cannot complete until it is restored`() = run {
        ReferralRepository.claim(bob, "Bob", alice)
        ReferralRepository.claim(carol, "Carol", alice)
        ReferralRepository.addPlaytime(bob, 1000)
        ReferralRepository.redeem(carol)

        assertTrue(ReferralRepository.remove(bob, "Reviewer", now = 5000))
        assertFalse(ReferralRepository.remove(bob, "Someone"), "out already")
        assertFalse(ReferralRepository.remove(dave, "Reviewer"), "dave has no referral")
        val removed = assertNotNull(ReferralRepository.get(bob))
        assertEquals(5000, removed.removed)
        assertEquals("Reviewer", removed.removedBy)
        assertTrue(removed.isRemoved)

        assertNull(ReferralRepository.addPlaytime(bob, 1000), "no more time while it is out")
        assertEquals(1000, ReferralRepository.get(bob)?.playtimeMillis)
        assertFalse(ReferralRepository.redeem(bob), "and it can't complete")
        assertEquals(0, ReferralRepository.pendingCount(alice))

        // A completed one that is removed stops counting, and isn't announced while it is out.
        assertEquals(1, ReferralRepository.standing(alice, "Alice").referrals)
        assertTrue(ReferralRepository.remove(carol, "Reviewer"))
        assertEquals(0, ReferralRepository.standing(alice, "Alice").referrals)
        assertEquals(emptyList(), ReferralRepository.leaderboard())
        assertEquals(emptyList(), ReferralRepository.takeUnannounced(alice))
        assertEquals(2, ReferralRepository.countByReferrer(alice), "still listed")

        assertTrue(ReferralRepository.restore(carol))
        assertFalse(ReferralRepository.restore(carol), "not removed any more")
        assertEquals(1, ReferralRepository.standing(alice, "Alice").referrals)
        assertEquals(listOf("Carol"), ReferralRepository.takeUnannounced(alice))

        assertTrue(ReferralRepository.restore(bob))
        assertNull(ReferralRepository.get(bob)?.removedBy)
        assertEquals(1, ReferralRepository.pendingCount(alice))
        assertEquals(1500, ReferralRepository.addPlaytime(bob, 500), "carries on from where it was")
        assertTrue(ReferralRepository.redeem(bob))
    }

    private val utc = PeriodClock(ZoneOffset.UTC)
    private fun at(text: String) = LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()

    /** [referrer] referred a new player, and it was completed at [time]; the referred player's id is returned. */
    private suspend fun completed(referrer: UUID, time: String): UUID {
        val referred = UUID.randomUUID()
        ReferralRepository.claim(referred, "P" + referred.toString().take(8), referrer)
        assertTrue(ReferralRepository.redeem(referred, at(time)))
        return referred
    }

    @Test
    fun `the leaderboard of a period counts the referrals completed inside it, and no bonus`() = run {
        val now = at("2026-06-17T12:00:00")  // Wednesday of ISO week 25
        val today = completed(alice, "2026-06-17T03:00:00")
        completed(alice, "2026-06-15T00:00:00")  // Monday: this week
        completed(alice, "2026-06-01T00:00:00")  // this month
        completed(bob, "2026-06-17T04:00:00")
        completed(bob, "2025-12-31T23:00:00")    // last year
        completed(carol, "2026-06-14T23:59:59")  // Sunday: last week, this month
        ReferralRepository.addBonus(alice, "Alice", 5)

        suspend fun board(period: Period) = ReferralRepository.leaderboard(utc.window(period, now)).map { Triple(it.standing.name, it.standing.total, it.position) }
        assertEquals(listOf(Triple("Alice", 1, 1), Triple("Bob", 1, 1)), board(Period.DAY))
        assertEquals(listOf(Triple("Alice", 2, 1), Triple("Bob", 1, 2)), board(Period.WEEK))
        assertEquals(listOf(Triple("Alice", 3, 1), Triple("Bob", 1, 2), Triple("Carol", 1, 2)), board(Period.MONTH))
        assertEquals(listOf(Triple("Alice", 3, 1), Triple("Bob", 1, 2), Triple("Carol", 1, 2)), board(Period.YEAR))
        assertEquals(listOf(Triple("Alice", 8, 1), Triple("Bob", 2, 2), Triple("Carol", 1, 3)), board(Period.ALL), "all of time has the bonus too")
        assertEquals(listOf(Triple("Alice", 1, 1), Triple("Bob", 1, 1)), board(Period.ROLLING_DAY))
        assertEquals(listOf(Triple("Alice", 3, 1), Triple("Bob", 1, 2), Triple("Carol", 1, 2)), board(Period.ROLLING_MONTH))

        // A removed referral is not in any period, as it is not in the total.
        ReferralRepository.remove(today, "Reviewer")
        assertEquals(listOf(Triple("Bob", 1, 1)), board(Period.DAY))
    }

    @Test
    fun `a referral completed at the edge of a period is in the period it began`() = run {
        val now = at("2026-06-17T12:00:00")
        completed(alice, "2026-06-17T00:00:00")  // the first moment of the day: in
        completed(bob, "2026-06-16T23:59:59")    // the last second of yesterday: out
        assertEquals(listOf("Alice"), ReferralRepository.leaderboard(utc.window(Period.DAY, now)).map { it.standing.name })
        assertEquals(listOf("Alice", "Bob"), ReferralRepository.leaderboard(utc.window(Period.ROLLING_DAY, now)).map { it.standing.name })
    }

    @Test
    fun `batched infos, pending list, setBonusAndStanding, deleteReferral, and stats work accurately`() = run {
        ReferralRepository.claim(bob, "Bob", alice, now = 1_000)
        ReferralRepository.addPlaytime(bob, 60_000)
        ReferralRepository.claim(carol, "Carol", alice, now = 2_000)
        ReferralRepository.addPlaytime(carol, 120_000)
        ReferralRepository.claim(dave, "Dave", alice, now = 3_000)
        ReferralRepository.redeem(dave, now = 4_000)

        // Batched infos returns all matching referrals in one query.
        val infos = ReferralRepository.infos([bob, carol, dave, alice])
        assertEquals(setOf(bob, carol, dave), infos.keys)
        assertEquals("Alice", infos[bob]?.referrerName)

        // Pending list is ordered by playtime descending (Carol 120s before Bob 60s).
        assertEquals(2L, ReferralRepository.countPending())
        val pending = ReferralRepository.pending(0, 10)
        assertEquals(listOf("Carol", "Bob"), pending.map { it.referredName })

        // setBonusAndStanding sets exact bonus (including negative and zero).
        val setPos = ReferralRepository.setBonusAndStanding(alice, "Alice", 5)
        assertEquals(5, setPos.bonus)
        assertEquals(6, setPos.total)
        val setNeg = ReferralRepository.setBonusAndStanding(alice, "Alice", -2)
        assertEquals(-2, setNeg.bonus)
        assertEquals(0, setNeg.total)

        // Stats reflect exact counts across all tables.
        val stats = ReferralRepository.stats()
        assertEquals(4L, stats.players)
        assertEquals(3L, stats.totalReferrals)
        assertEquals(1L, stats.completed)
        assertEquals(2L, stats.pending)
        assertEquals(0L, stats.removed)
        assertEquals(-2L, stats.totalBonus)

        // deleteReferral permanently deletes the row.
        val deleted = assertNotNull(ReferralRepository.deleteReferral(bob))
        assertEquals(alice, deleted.referrer)
        assertNull(ReferralRepository.get(bob))
        assertNull(ReferralRepository.deleteReferral(bob))
        assertEquals(1L, ReferralRepository.countPending())
    }

    @Test
    fun `redeem guards expected referrer and minimum playtime against cross-server switch races`() = run {
        assertEquals(Claim.Created, ReferralRepository.claim(bob, "Bob", alice, lockIn = false, now = 1_000L))
        assertEquals(60_000L, ReferralRepository.addPlaytime(bob, 60_000L))
        // Simulate another server switching Bob to Carol (resetting playtime to 0) right before Alice's server redeems.
        assertEquals(Claim.Switched(alice), ReferralRepository.claim(bob, "Bob", carol, lockIn = false, now = 2_000L))
        assertFalse(ReferralRepository.redeem(bob, now = 3_000L, expectedReferrer = alice, minPlaytimeMillis = 60_000L))
        assertFalse(ReferralRepository.redeem(bob, now = 3_000L, expectedReferrer = carol, minPlaytimeMillis = 60_000L))
        assertNull(ReferralRepository.get(bob)?.redeemed)
        // Once Carol earns the required playtime, redeem succeeds for Carol.
        assertEquals(60_000L, ReferralRepository.addPlaytime(bob, 60_000L))
        assertTrue(ReferralRepository.redeem(bob, now = 4_000L, expectedReferrer = carol, minPlaytimeMillis = 60_000L))
        assertEquals(carol, ReferralRepository.get(bob)?.referrer)
    }

    @Test
    fun `player firstSeen persists across subsequent joins`() = run {
        val fresh = UUID.randomUUID()
        PlayerRepository.seen(fresh, "Newbie", now = 10_000L)
        PlayerRepository.seen(fresh, "Newbie", now = 99_000L)
        assertEquals(10_000L, PlayerRepository.firstSeen(fresh))
    }

    @Test
    fun `weighted raffle draw handles sums exceeding Int MAX_VALUE without overflow`() {
        val entries = [
            Ranked(1, Standing(alice, "Alice", 0, 1_500_000_000)),
            Ranked(2, Standing(bob, "Bob", 0, 1_500_000_000)),
        ]
        val winner = ReferralService.draw(entries, Random(42))
        assertNotNull(winner)
        assertTrue(winner.uuid == alice || winner.uuid == bob)
    }

    @Test
    fun `bonus addition and standing total saturate at Int MAX_VALUE instead of wrapping to zero`() = run {
        ReferralRepository.claim(bob, "Bob", alice)
        ReferralRepository.redeem(bob)
        val first = ReferralRepository.addBonusAndStanding(alice, "Alice", Int.MAX_VALUE - 5)
        assertEquals(Int.MAX_VALUE - 5, first.bonus)
        assertEquals(Int.MAX_VALUE - 4, first.total)
        val saturated = ReferralRepository.addBonusAndStanding(alice, "Alice", Int.MAX_VALUE - 5)
        assertEquals(Int.MAX_VALUE, saturated.bonus)
        assertEquals(Int.MAX_VALUE, saturated.total)
    }

    @Test
    fun `mutual and circular referrals are rejected while removed edges do not block`() = run {
        // Alice -> Bob (Bob referred Alice)
        assertEquals(Claim.Created, ReferralRepository.claim(alice, "Alice", bob))
        // Mutual: Bob -> Alice must be refused as Claim.Self
        assertEquals(Claim.Self, ReferralRepository.claim(bob, "Bob", alice))
        // Chain: Carol -> Alice -> Bob; 3-cycle Bob -> Carol must be refused as Claim.Self
        assertEquals(Claim.Created, ReferralRepository.claim(carol, "Carol", alice))
        assertEquals(Claim.Self, ReferralRepository.claim(bob, "Bob", carol))
        // Removing Alice -> Bob breaks the cycle so Bob -> Carol is allowed.
        assertTrue(ReferralRepository.remove(alice, by = "admin"))
        assertEquals(Claim.Created, ReferralRepository.claim(bob, "Bob", carol))
    }
}
