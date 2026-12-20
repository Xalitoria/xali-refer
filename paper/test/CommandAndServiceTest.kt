import com.mojang.brigadier.CommandDispatcher
import com.xalitoria.util.config.YamlFile
import com.xalitoria.util.message.PLAIN
import com.xalitoria.util.redis.RedisConfig
import com.xalitoria.util.redis.RedisLog
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.papermc.paper.command.brigadier.CommandSourceStack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mc.xalitoria.refer.paper.ReferRuntime
import mc.xalitoria.refer.paper.api.ReferApiImpl
import mc.xalitoria.refer.paper.command.ReferCommand
import mc.xalitoria.refer.paper.data.config.MainConfig
import mc.xalitoria.refer.paper.data.config.MessageConfig
import mc.xalitoria.refer.paper.data.constants.Permissions
import mc.xalitoria.refer.paper.data.db.DatabaseManager
import mc.xalitoria.refer.paper.data.db.repository.Claim
import mc.xalitoria.refer.paper.data.db.repository.PlayerRepository
import mc.xalitoria.refer.paper.data.db.repository.ReferralRepository
import mc.xalitoria.refer.paper.external.MenuHook
import mc.xalitoria.refer.paper.external.ReferExpansion
import mc.xalitoria.refer.paper.external.VanishHook
import mc.xalitoria.refer.paper.redis.RedisReferEvent
import mc.xalitoria.refer.paper.redis.RedisSync
import mc.xalitoria.refer.paper.service.ReferralService
import mc.xalitoria.refer.paper.service.ReferralUpdate
import mc.xalitoria.refer.paper.webhook.WebhookDispatcher
import net.kyori.adventure.text.Component
import net.xalitoria.playtime.XaliPlaytimeApi
import net.xalitoria.refer.event.ReferralBonusChangeEvent
import net.xalitoria.refer.event.ReferralClaimEvent
import net.xalitoria.refer.event.ReferralCompleteEvent
import net.xalitoria.refer.event.ReferralCompletedEvent
import net.xalitoria.refer.event.ReferralRemoveEvent
import net.xalitoria.refer.event.ReferralResetEvent
import net.xalitoria.refer.event.ReferralRestoreEvent
import org.bukkit.Server
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.event.Event
import java.lang.reflect.Proxy
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Logger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * End-to-end tests of every `/xalirefer` player & admin command, permission check, tab completion, staff vanish respect,
 * Bukkit events API (including ConditionalEvents-style cancellation), reactive Flows, PlaceholderAPI expansion,
 * public [ReferApiImpl], and Redis remote event handling against a real SQLite database and Brigadier dispatcher.
 */
class CommandAndServiceTest {
    private val tempDir = Files.createTempDirectory("xalirefer-cmd-test")
    private val runtime = TestRuntime(tempDir)
    private val command = ReferCommand(runtime)
    private val dispatcher = CommandDispatcher<CommandSourceStack>().apply { register(command.builder()) }

    @AfterTest
    fun tearDown() {
        runtime.scope.cancel()
        DatabaseManager.close()
        tempDir.toFile().deleteRecursively()
    }

    private fun runCmd(sender: CommandSender, input: String) = runBlocking<Unit> {
        dispatcher.execute(input, runtime.source(sender))
        // Wait deterministically for all launched command coroutines to finish.
        runtime.scope.coroutineContext[Job]?.children?.toList()?.forEach { it.join() }
    }

    private fun suggest(sender: CommandSender, input: String): List<String> {
        val parsed = dispatcher.parse(input, runtime.source(sender))
        return dispatcher.getCompletionSuggestions(parsed).get().list.map { it.text }
    }

    private suspend fun joinPlayer(
        name: String,
        permissions: Set<String> = setOf(Permissions.USE),
        vanished: Boolean = false,
        ip: String = "203.0.113.10",
    ): FakePlayer {
        val uuid = UUID.randomUUID()
        val fake = FakePlayer(uuid, name, permissions.toMutableSet(), vanished, ip)
        runtime.onlinePlayers[uuid] = fake
        runtime.service.arrive(fake.player, ip)
        return fake
    }

    @Test
    fun `player commands root, help, ip, info, top, list, and menu work end to end`() = runBlocking<Unit> {
        val alice = joinPlayer("Alice")
        val bob = joinPlayer("Bob")
        val carol = joinPlayer("Carol")

        // Root /xalirefer and /xalirefer help
        runCmd(alice.player, "xalirefer help")
        assertTrue(alice.text().any { "HELP" in it && "/xalirefer menu" in it }, alice.text().toString())
        assertTrue(alice.text().none { "admin online" in it }, "non-admin must not see admin help")
        alice.clear()

        // /xalirefer ip
        runCmd(alice.player, "xalirefer ip")
        assertTrue(alice.text().any { "Alice.xalitoria.com" in it }, alice.text().toString())
        alice.clear()

        // /xalirefer menu when XaliMenu is not installed
        runCmd(alice.player, "xalirefer menu")
        assertTrue(alice.text().any { "menu is unavailable" in it }, alice.text().toString())
        alice.clear()
        runCmd(alice.player, "xalirefer menu top")
        assertTrue(alice.text().any { "menu is unavailable" in it }, alice.text().toString())
        alice.clear()

        // Bob joins via Alice's referral address, plays 30 minutes (plus 10m pending).
        runtime.service.refer(bob.player, "alice.xalitoria.com", 0L)
        runtime.service.credit(bob.uuid, 1_800_000L)
        runtime.pendingActive[bob.uuid] = 600_000L

        // Carol joins via Alice's referral address and completes it.
        runtime.service.refer(carol.player, "alice.xalitoria.com", 0L)
        runtime.service.credit(carol.uuid, 7_200_000L)
        assertTrue(runtime.events.any { it is ReferralClaimEvent && it.referrerUuid == alice.uuid })
        assertTrue(runtime.events.any { it is ReferralCompleteEvent && it.referredUuid == carol.uuid })
        assertTrue(runtime.events.any { it is ReferralCompletedEvent && it.referredUuid == carol.uuid && it.referrerTotal == 1 })

        // /xalirefer (root -> own info) and /xalirefer info Alice
        alice.clear()
        runCmd(alice.player, "xalirefer")
        assertTrue(alice.text().any { "Alice.xalitoria.com" in it }, alice.text().toString())
        assertTrue(alice.text().any { "Referrals: 1" in it }, alice.text().toString())
        assertTrue(alice.text().any { "Still playing for it: 1" in it }, alice.text().toString())

        // Bob sees own progress on /xalirefer info Bob
        bob.clear()
        runCmd(bob.player, "xalirefer info Bob")
        assertTrue(bob.text().any { "Your referral by Alice: 40 minutes/2 hours" in it }, bob.text().toString())

        // /xalirefer list
        alice.clear()
        runCmd(alice.player, "xalirefer list")
        assertTrue(alice.text().any { "Carol" in it && "Done" in it }, alice.text().toString())
        assertTrue(alice.text().any { "Bob" in it && "40 minutes/2 hours" in it }, alice.text().toString())

        // /xalirefer top & /xalirefer top week 1
        alice.clear()
        runCmd(alice.player, "xalirefer top")
        assertTrue(alice.text().any { "#1 Alice - 1" in it }, alice.text().toString())
        alice.clear()
        runCmd(alice.player, "xalirefer top week 1")
        assertTrue(alice.text().any { "Top referrers, this week" in it }, alice.text().toString())
        assertTrue(alice.text().any { "#1 Alice - 1" in it }, alice.text().toString())

        // Console attempting player-only commands gets player-only error.
        val console = FakeSender("CONSOLE", mutableSetOf(Permissions.USE, Permissions.ADMIN, Permissions.LOG, Permissions.REVIEW))
        runCmd(console.sender, "xalirefer ip")
        assertTrue(console.text().any { "must be a player" in it })
        console.clear()
        runCmd(console.sender, "xalirefer list")
        assertTrue(console.text().any { "must be a player" in it })
        console.clear()
        runCmd(console.sender, "xalirefer menu")
        assertTrue(console.text().any { "must be a player" in it })
    }

    @Test
    fun `admin online, pending, and stats respect staff vanish and filter accurately`() = runBlocking<Unit> {
        val alice = joinPlayer("Alice")
        val bob = joinPlayer("Bob")
        val ghost = joinPlayer("GhostStaff", vanished = true)
        val carol = joinPlayer("Carol")
        val adminNoSee = joinPlayer("ModNoSee", permissions = setOf(Permissions.USE, Permissions.ADMIN))
        val adminCanSee = joinPlayer("AdminSee", permissions = setOf(Permissions.USE, Permissions.ADMIN, Permissions.VANISH_BYPASS))
        val console = FakeSender("CONSOLE", mutableSetOf(Permissions.USE, Permissions.ADMIN))

        // Bob (open, 1h/2h), GhostStaff (open, vanished, 30m/2h), Carol (completed) all referred by Alice.
        runtime.service.refer(bob.player, "alice.xalitoria.com", 0L)
        runtime.service.credit(bob.uuid, 3_600_000L)
        runtime.service.refer(ghost.player, "alice.xalitoria.com", 0L)
        runtime.service.credit(ghost.uuid, 1_800_000L)
        runtime.service.refer(carol.player, "alice.xalitoria.com", 0L)
        runtime.service.credit(carol.uuid, 7_200_000L)

        // Admin WITHOUT vanish bypass: sees Bob only (not GhostStaff, not completed Carol).
        runCmd(adminNoSee.player, "xalirefer admin online")
        assertTrue(adminNoSee.text().any { "1 online" in it }, adminNoSee.text().toString())
        assertTrue(adminNoSee.text().any { "Bob -> Alice" in it && "50%" in it }, adminNoSee.text().toString())
        assertTrue(adminNoSee.text().none { "GhostStaff" in it }, "vanished player leaked to admin without bypass")
        assertTrue(adminNoSee.text().none { "Carol" in it }, "completed referral should not be in default open online list")

        // Admin WITH vanish bypass: sees both Bob and GhostStaff.
        runCmd(adminCanSee.player, "xalirefer admin online")
        assertTrue(adminCanSee.text().any { "2 online" in it }, adminCanSee.text().toString())
        assertTrue(adminCanSee.text().any { "Bob -> Alice" in it && "50%" in it })
        assertTrue(adminCanSee.text().any { "GhostStaff -> Alice" in it && "25%" in it })

        // Console sees everyone in `admin online all` (Bob, GhostStaff, Carol).
        runCmd(console.sender, "xalirefer admin online all")
        assertTrue(console.text().any { "3 online" in it }, console.text().toString())
        assertTrue(console.text().any { "Carol -> Alice" in it && "Done" in it }, console.text().toString())

        // `admin online by Alice` filters by referrer and still respects vanish for adminNoSee.
        adminNoSee.clear()
        runCmd(adminNoSee.player, "xalirefer admin online by Alice")
        assertTrue(adminNoSee.text().any { "Bob -> Alice" in it && "50%" in it }, adminNoSee.text().toString())
        assertTrue(adminNoSee.text().any { "Carol -> Alice" in it && "Done" in it }, adminNoSee.text().toString())
        assertTrue(adminNoSee.text().none { "GhostStaff" in it })

        // Tab-completion of player names hides vanished GhostStaff from adminNoSee, shows to adminCanSee.
        val noSeeSuggestions = suggest(adminNoSee.player, "xalirefer admin list ")
        assertFalse("GhostStaff" in noSeeSuggestions)
        assertTrue("Bob" in noSeeSuggestions)
        val seeSuggestions = suggest(adminCanSee.player, "xalirefer admin list ")
        assertTrue("GhostStaff" in seeSuggestions)

        // `/xalirefer admin pending` lists open referrals across the DB (ordered by playtime desc).
        console.clear()
        runCmd(console.sender, "xalirefer admin pending")
        val pendingLines = console.text()
        assertTrue(pendingLines.any { "2 total" in it }, pendingLines.toString())
        val bobIdx = pendingLines.indexOfFirst { "Bob -> Alice" in it }
        val ghostIdx = pendingLines.indexOfFirst { "GhostStaff -> Alice" in it }
        assertTrue(bobIdx in 0 until ghostIdx, "Bob (1h) should appear before GhostStaff (30m): $pendingLines")

        // `/xalirefer admin stats` respects vanish in online counts!
        adminNoSee.clear()
        runCmd(adminNoSee.player, "xalirefer admin stats")
        assertTrue(adminNoSee.text().any { "Online active referrals: 1 (2 total online referred)" in it }, adminNoSee.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin stats")
        assertTrue(console.text().any { "Online active referrals: 2 (3 total online referred)" in it }, console.text().toString())
        assertTrue(console.text().any { "1 completed, 2 pending, 0 removed" in it }, console.text().toString())

        // Public API getOnlineReferrals & PlaceholderAPI `%xrefer_online_active%` also respect vanish!
        val api = ReferApiImpl(runtime)
        assertEquals(listOf("Bob"), api.getOnlineReferrals(adminNoSee.player, false).map { it.playerName })
        assertEquals(listOf("Bob", "GhostStaff"), api.getOnlineReferrals(adminCanSee.player, false).map { it.playerName })
        assertEquals(listOf("Bob", "Carol"), api.getOnlineReferrals(null, true).map { it.playerName })

        val papi = ReferExpansion(runtime, "0.7.0")
        assertEquals("1", papi.onRequest(adminNoSee.player, "online_active"))
        assertEquals("2", papi.onRequest(adminCanSee.player, "online_active"))
        assertEquals("1", papi.onRequest(null, "online_active"))
        assertEquals("open", papi.onRequest(bob.player, "status"))
        assertEquals("done", papi.onRequest(carol.player, "status"))
        assertEquals("none", papi.onRequest(alice.player, "status"))
        assertEquals("2", papi.onRequest(alice.player, "pending"))
    }

    @Test
    fun `admin give, take, setbonus, set, redeem, reset, list, raffle, menus, log, reload, and debug work thoroughly`() = runBlocking<Unit> {
        val alice = joinPlayer("Alice", ip = "10.0.0.1")
        val bob = joinPlayer("Bob", ip = "10.0.0.1")
        val carol = joinPlayer("Carol", ip = "10.0.0.2")
        val console = FakeSender("CONSOLE", mutableSetOf(Permissions.USE, Permissions.ADMIN, Permissions.LOG, Permissions.REVIEW))

        // give, take, setbonus
        runCmd(console.sender, "xalirefer admin give Alice 3")
        assertTrue(console.text().any { "Gave Alice 3 bonus referrals. They have 3 bonus (3 total)." in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin take Alice 1")
        assertTrue(console.text().any { "Took 1 bonus referral from Alice. They have 2 bonus (2 total)." in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin setbonus Alice 0")
        assertTrue(console.text().any { "Set Alice's bonus referrals to 0 (0 total)." in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin setbonus Alice -2")
        assertTrue(console.text().any { "Set Alice's bonus referrals to -2 (0 total)." in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin setbonus Alice 0")

        // admin set: self-referral refused, valid set creates, switching works, same refused.
        console.clear()
        runCmd(console.sender, "xalirefer admin set Bob Bob")
        assertTrue(console.text().any { "cannot be referred by themselves" in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin set Bob Alice")
        assertTrue(console.text().any { "Set Bob's referrer to Alice." in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin set Bob Alice")
        assertTrue(console.text().any { "already referred by Alice" in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin set Bob Carol")
        assertTrue(console.text().any { "Switched Bob's referrer to Carol" in it }, console.text().toString())

        // admin redeem
        console.clear()
        runCmd(console.sender, "xalirefer admin redeem Bob")
        assertTrue(console.text().any { "Completed the referral of Bob." in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin redeem Bob")
        assertTrue(console.text().any { "complete already" in it }, console.text().toString())

        // admin list
        console.clear()
        runCmd(console.sender, "xalirefer admin list Carol")
        assertTrue(console.text().any { "Carol's referrals" in it }, console.text().toString())
        assertTrue(console.text().any { "Bob" in it && "Done" in it }, console.text().toString())

        // admin raffle & period raffle
        console.clear()
        runCmd(console.sender, "xalirefer admin raffle")
        assertTrue(console.text().any { "winner of the raffle is Carol" in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin raffle week")
        assertTrue(console.text().any { "winner of the raffle (this week) is Carol" in it }, console.text().toString())

        // admin log player / alts / ip / remove / restore
        console.clear()
        runCmd(console.sender, "xalirefer admin log player Bob")
        assertTrue(console.text().any { "10.0.0.1" in it }, console.text().toString())
        assertTrue(console.text().any { "completed" in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin log alts Bob")
        assertTrue(console.text().any { "Alice" in it && "10.0.0.1" in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin log ip 10.0.0.1")
        assertTrue(console.text().any { "Alice" in it } && console.text().any { "Bob" in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin log ip not-an-ip")
        assertTrue(console.text().any { "is not an address" in it }, console.text().toString())
        console.clear()
        runCmd(console.sender, "xalirefer admin log remove Bob")
        assertTrue(console.text().any { "Took Bob's referral out of the count." in it }, console.text().toString())
        assertTrue(runtime.events.any { it is ReferralRemoveEvent && it.referredUuid == bob.uuid })
        console.clear()
        runCmd(console.sender, "xalirefer admin log restore Bob")
        assertTrue(console.text().any { "Put Bob's referral back in the count." in it }, console.text().toString())
        assertTrue(runtime.events.any { it is ReferralRestoreEvent && it.referredUuid == bob.uuid })

        // admin reset permanently deletes referral record & updates referrer standing.
        console.clear()
        runCmd(console.sender, "xalirefer admin reset Bob")
        assertTrue(console.text().any { "Reset Bob's referral record." in it }, console.text().toString())
        assertTrue(runtime.events.any { it is ReferralResetEvent && it.referredUuid == bob.uuid })
        assertNull(ReferralRepository.get(bob.uuid))
        assertEquals(0, ReferralRepository.standing(carol.uuid, "Carol").total)
        console.clear()
        runCmd(console.sender, "xalirefer admin reset Bob")
        assertTrue(console.text().any { "no referral record to reset" in it }, console.text().toString())

        // admin menus reset (unavailable in headless test) & permission check
        console.clear()
        runCmd(console.sender, "xalirefer admin menus reset")
        assertTrue(console.text().any { "XaliMenu is not installed" in it }, console.text().toString())
        alice.clear()
        command.resetMenus(alice.player, null)
        assertTrue(alice.text().any { "don't have permission" in it })

        // admin reload & debug
        console.clear()
        runCmd(console.sender, "xalirefer admin reload")
        assertEquals(1, runtime.reloadCount.get())
        assertTrue(console.text().any { "Configuration reloaded." in it })
        console.clear()
        runCmd(console.sender, "xalirefer admin debug")
        assertTrue(console.text().any { "Debug logging is on." in it })
        console.clear()
        runCmd(console.sender, "xalirefer admin debug")
        assertTrue(console.text().any { "Debug logging is off." in it })

        // Period tab-completion suggestions
        val periodSuggestions = suggest(console.sender, "xalirefer admin raffle r")
        assertTrue("rolling_day" in periodSuggestions && "rolling_week" in periodSuggestions, periodSuggestions.toString())
        val menuSuggestions = suggest(console.sender, "xalirefer admin menus reset ")
        assertEquals(listOf("refer", "top"), menuSuggestions)
    }

    @Test
    fun `cancellable Bukkit events support ConditionalEvents cancellation with custom or silent reason`() = runBlocking<Unit> {
        val alice = joinPlayer("Alice")
        val bob = joinPlayer("Bob")
        val console = FakeSender("CONSOLE", mutableSetOf(Permissions.USE, Permissions.ADMIN))

        // Cancel ReferralClaimEvent with a custom reason.
        runtime.eventInterceptor = { event ->
            if (event is ReferralClaimEvent) {
                event.isCancelled = true
                event.setCancelReason("Blocked by ConditionalEvents rule")
            }
        }
        bob.clear()
        runtime.service.refer(bob.player, "alice.xalitoria.com", 0L)
        assertNull(ReferralRepository.get(bob.uuid))
        assertTrue(bob.text().any { "Blocked by ConditionalEvents rule" in it }, bob.text().toString())

        // Allow claim, then cancel ReferralBonusChangeEvent silently (empty reason).
        runtime.eventInterceptor = { event ->
            if (event is ReferralBonusChangeEvent) {
                event.isCancelled = true
                event.setCancelReason("")
            }
        }
        runCmd(console.sender, "xalirefer admin give Alice 5")
        assertEquals(0, ReferralRepository.standing(alice.uuid, "Alice").bonus)
        assertEquals(emptyList(), console.text(), "empty cancelReason must stay silent so ConditionalEvents can send its own message")
    }

    @Test
    fun `reactive Flows and Redis inbound events update caches and announce remote completions`() = runBlocking<Unit> {
        val alice = joinPlayer("Alice")
        val bob = joinPlayer("Bob")
        val seenUpdates = CopyOnWriteArrayList<ReferralUpdate>()
        val subscribed = CompletableDeferred<Unit>()
        val sawClaimed = CompletableDeferred<Unit>()
        val sawCompleted = CompletableDeferred<Unit>()
        val collector = runtime.scope.launch {
            runtime.service.updates
                .onSubscription { subscribed.complete(Unit) }
                .collect { update ->
                    seenUpdates.add(update)
                    if (update is ReferralUpdate.Claimed && update.referred == bob.uuid) sawClaimed.complete(Unit)
                    if (update is ReferralUpdate.Completed && update.referred == bob.uuid) sawCompleted.complete(Unit)
                }
        }
        withTimeout(5_000) { subscribed.await() }

        runtime.service.refer(bob.player, "alice.xalitoria.com", 0L)
        runtime.service.complete(bob.uuid, source = "test")
        withTimeout(5_000) {
            sawClaimed.await()
            sawCompleted.await()
        }
        assertTrue(runtime.service.leaderboards.value.isNotEmpty())
        collector.cancel()

        // Simulate a remote Redis COMPLETED event for Carol (referred) -> Alice (online on this server).
        val carolId = UUID.randomUUID()
        PlayerRepository.seen(carolId, "Carol")
        ReferralRepository.claim(carolId, "Carol", alice.uuid)
        ReferralRepository.redeem(carolId)

        val receivedFromRedis = CopyOnWriteArrayList<RedisReferEvent>()
        val noopLog = object : RedisLog {
            override fun info(message: String) {}
            override fun warn(message: String, error: Throwable?) {}
            override fun debug(message: String) {}
        }
        val sync = RedisSync(RedisConfig(enable = false, prefix = "test"), noopLog, { receivedFromRedis.add(it) }, { _, _ -> }, origin = "node-A")
        // Self-origin event is ignored.
        sync.handleEvent("""{"origin":"node-A","kind":"COMPLETED","referredUuid":"$carolId","referredName":"Carol","referrerUuid":"${alice.uuid}","referrerName":"Alice","total":2}""")
        assertTrue(receivedFromRedis.isEmpty())
        // Remote-origin event is delivered.
        sync.handleEvent("""{"origin":"node-B","kind":"COMPLETED","referredUuid":"$carolId","referredName":"Carol","referrerUuid":"${alice.uuid}","referrerName":"Alice","total":2}""")
        assertEquals(1, receivedFromRedis.size)
        alice.clear()
        runtime.service.handleRemoteEvent(receivedFromRedis.single())
        assertTrue(alice.text().any { "Carol has redeemed your referral! You have 2." in it }, alice.text().toString())
        // Re-delivering the same Redis COMPLETED event must NOT send a duplicate announcement (claimAnnouncement prevents races).
        alice.clear()
        runtime.service.handleRemoteEvent(receivedFromRedis.single())
        assertEquals(emptyList(), alice.text(), "duplicate remote completion must not double-announce")
        // And it was marked announced in DB so Alice won't be told again on reconnect.
        assertEquals(emptyList(), ReferralRepository.takeUnannounced(alice.uuid))
    }

    @Test
    fun `invalidated referral cache entries still credit playtime against DB`() = runBlocking<Unit> {
        val alice = joinPlayer("Alice")
        val bob = joinPlayer("Bob")
        // Bob joined with no referral yet (cache holds null); leave() invalidates the cache entry (at = 0L).
        runtime.service.leave(bob.uuid)
        assertEquals(Claim.Created, ReferralRepository.claim(bob.uuid, "Bob", alice.uuid))
        // Even with the invalidated cached Read(null, at = 0L), credit() must still write playtime to DB.
        runtime.service.credit(bob.uuid, 10_000L)
        assertEquals(10_000L, ReferralRepository.get(bob.uuid)?.playtimeMillis)
    }

    // --- Test doubles ---------------------------------------------------------------------------------------

    private class FakeSender(val name: String, val permissions: MutableSet<String>) {
        val messages = CopyOnWriteArrayList<Component>()
        val sender: CommandSender = Proxy.newProxyInstance(
            CommandSender::class.java.classLoader,
            arrayOf(CommandSender::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getName" -> name
                "hasPermission" -> args[0].toString() in permissions || "*" in permissions
                "sendMessage" -> {
                    args?.filterIsInstance<Component>()?.forEach { messages.add(it) }
                    null
                }
                "equals" -> args[0] === this
                "hashCode" -> System.identityHashCode(this)
                "toString" -> "FakeSender($name)"
                else -> defaultValue(method.returnType)
            }
        } as CommandSender

        fun text(): List<String> = messages.map { PLAIN.serialize(it) }
        fun clear() = messages.clear()
    }

    private class FakePlayer(
        val uuid: UUID,
        val name: String,
        val permissions: MutableSet<String>,
        val vanished: Boolean,
        val ip: String,
    ) {
        val messages = CopyOnWriteArrayList<Component>()
        val player: Player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "getUniqueId" -> uuid
                "getName" -> name
                "isOnline" -> true
                "getPlayer" -> proxy
                "getFirstPlayed" -> 0L
                "getAddress" -> InetSocketAddress(InetAddress.getByName(ip), 50000)
                "hasPermission" -> args[0].toString() in permissions || "*" in permissions
                "sendMessage" -> {
                    args?.filterIsInstance<Component>()?.forEach { messages.add(it) }
                    null
                }
                "equals" -> args[0] === this
                "hashCode" -> uuid.hashCode()
                "toString" -> "FakePlayer($name)"
                else -> defaultValue(method.returnType)
            }
        } as Player

        fun text(): List<String> = messages.map { PLAIN.serialize(it) }
        fun clear() = messages.clear()
    }

    private class TestRuntime(dir: Path) : ReferRuntime {
        val onlinePlayers = LinkedHashMap<UUID, FakePlayer>()
        val pendingActive = HashMap<UUID, Long>()
        val events = CopyOnWriteArrayList<Event>()
        val consoleCommands = CopyOnWriteArrayList<String>()
        val reloadCount = AtomicInteger()
        val debugFlag = AtomicBoolean(false)
        var eventInterceptor: ((Event) -> Unit)? = null

        override val log: Logger = Logger.getLogger("XaliReferTest")
        override val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        override val config: YamlFile<MainConfig> = YamlFile(dir.resolve("config.yml"), MainConfig.serializer(), ::MainConfig, MainConfig.YAML).also { it.load() }
        override val messageConfig: YamlFile<MessageConfig> = YamlFile(dir.resolve("en-us.yml"), MessageConfig.serializer(), ::MessageConfig, MainConfig.YAML).also { it.load() }

        override val bukkitServer: Server = Proxy.newProxyInstance(
            Server::class.java.classLoader,
            arrayOf(Server::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getOnlinePlayers" -> onlinePlayers.values.map { it.player }
                "getPlayer" -> when (val arg = args[0]) {
                    is UUID -> onlinePlayers[arg]?.player
                    is String -> onlinePlayers.values.firstOrNull { it.name.equals(arg, ignoreCase = true) }?.player
                    else -> null
                }
                "getOfflinePlayerIfCached" -> null
                else -> defaultValue(method.returnType)
            }
        } as Server

        override val playtime: XaliPlaytimeApi = Proxy.newProxyInstance(
            XaliPlaytimeApi::class.java.classLoader,
            arrayOf(XaliPlaytimeApi::class.java),
        ) { _, method, args ->
            when (method.name) {
                "pendingActive" -> pendingActive[args[0] as UUID] ?: 0L
                "addListener", "removeListeners" -> null
                else -> defaultValue(method.returnType)
            }
        } as XaliPlaytimeApi

        override val vanish: VanishHook = object : VanishHook {
            override fun isVanished(player: Player): Boolean = onlinePlayers[player.uniqueId]?.vanished == true

            override fun canSee(viewer: CommandSender?, target: Player): Boolean {
                if (!isVanished(target)) return true
                if (viewer == null) return false
                if (viewer !is Player || viewer.uniqueId == target.uniqueId) return true
                return viewer.hasPermission(Permissions.VANISH_BYPASS)
            }
        }

        override val menu: MenuHook? = null
        override val redis: RedisSync? = null
        override val webhooks: WebhookDispatcher? = null

        init {
            val dbFile = dir.resolve("test.db")
            val hc = HikariConfig().apply {
                jdbcUrl = "jdbc:sqlite:$dbFile"
                driverClassName = "org.sqlite.JDBC"
                maximumPoolSize = 1
                connectionInitSql = "PRAGMA foreign_keys = ON"
            }
            DatabaseManager.attach(HikariDataSource(hc), MainConfig().database)
        }

        override val service: ReferralService = ReferralService(this)

        override fun reload() {
            reloadCount.incrementAndGet()
        }

        override fun toggleDebug(): Boolean {
            val next = !debugFlag.get()
            debugFlag.set(next)
            return next
        }

        override fun runConsoleCommand(command: String) {
            consoleCommands.add(command)
        }

        override fun runOwned(sender: CommandSender, block: () -> Unit) = block()

        override fun callEvent(event: Event) {
            events.add(event)
            eventInterceptor?.invoke(event)
        }

        fun source(sender: CommandSender): CommandSourceStack = Proxy.newProxyInstance(
            CommandSourceStack::class.java.classLoader,
            arrayOf(CommandSourceStack::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getSender" -> sender
                "getExecutor" -> sender as? Player
                else -> defaultValue(method.returnType)
            }
        } as CommandSourceStack
    }

    companion object {
        private fun defaultValue(type: Class<*>): Any? = when (type) {
            Boolean::class.javaPrimitiveType -> false
            Byte::class.javaPrimitiveType -> 0.toByte()
            Short::class.javaPrimitiveType -> 0.toShort()
            Int::class.javaPrimitiveType -> 0
            Long::class.javaPrimitiveType -> 0L
            Float::class.javaPrimitiveType -> 0f
            Double::class.javaPrimitiveType -> 0.0
            Char::class.javaPrimitiveType -> '\u0000'
            else -> null
        }
    }
}
