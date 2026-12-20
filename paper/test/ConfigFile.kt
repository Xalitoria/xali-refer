import com.xalitoria.util.config.DatabaseType
import com.xalitoria.util.config.YamlFile
import com.xalitoria.util.config.databaseType
import com.xalitoria.util.strings.PageMeta
import com.xalitoria.util.strings.SafeFiller
import com.xalitoria.util.strings.TimeWords
import com.xalitoria.util.message.toComponent
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import mc.xalitoria.refer.paper.data.config.MainConfig
import mc.xalitoria.refer.paper.data.config.MainConfig.Leaderboard
import mc.xalitoria.refer.paper.data.config.MainConfig.Playtime
import mc.xalitoria.refer.paper.data.config.MainConfig.Referral
import mc.xalitoria.refer.paper.data.config.MainConfig.Webhooks
import mc.xalitoria.refer.paper.data.config.MessageConfig
import mc.xalitoria.refer.paper.data.config.MessageConfig.Info
import mc.xalitoria.refer.paper.data.config.MessageConfig.ReferList
import mc.xalitoria.refer.paper.data.config.MessageConfig.Top
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import java.nio.file.Files
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConfigFile {
    @Test
    fun `the defaults are valid and read as times`() {
        val config = MainConfig()
        config.validate()
        assertEquals(7200, config.playtime.requirement().inWholeSeconds)
        assertEquals(86_400, config.referral.window().inWholeSeconds)
        assertTrue(config.referral.lockIn)
        assertEquals(["www", "play", "mc"], config.referral.reserved)
        assertEquals(DatabaseType.SQLITE, config.database.databaseType)
        assertEquals("xalirefer_", config.database.tablePrefix)
        assertTrue(config.menu.enabled)
        assertEquals("xalirefer:refer", config.menu.main)
        assertEquals("xalirefer:top", config.menu.top)
        assertEquals(false, config.menu.openOnRoot)
        assertEquals("xalirefer", config.redis.prefix)
        assertEquals(false, config.redis.enable)
        assertEquals(false, config.webhooks.outgoing.enabled)
        assertEquals(false, config.webhooks.incoming.enabled)
        assertEquals(8194, config.webhooks.incoming.port)
    }

    @Test
    fun `times may be mixed units`() {
        val config = MainConfig(playtime = Playtime(requirement = "1h 30m"))
        assertEquals(5400, config.playtime.requirement().inWholeSeconds)
        assertEquals(0, MainConfig(referral = Referral(window = "0s")).referral.window().inWholeSeconds)
    }

    @Test
    fun `a wrong time names the setting`() {
        val bad = MainConfig(playtime = Playtime(requirement = "two hours"))
        val error = assertFailsWith<IllegalArgumentException> { bad.validate() }
        assertTrue("playtime.requirement" in error.message!!, error.message)
        assertFailsWith<IllegalArgumentException> { MainConfig(playtime = Playtime(requirement = "-5m")).validate() }
        assertFailsWith<IllegalArgumentException> { MainConfig(playtime = Playtime(requirement = "0s")).validate() }
        assertFailsWith<IllegalArgumentException> { MainConfig(leaderboard = Leaderboard(refresh = "0s")).validate() }
        assertFailsWith<IllegalArgumentException> { MainConfig(webhooks = Webhooks(incoming = Webhooks.Incoming(port = 70000))).validate() }
        assertFailsWith<IllegalArgumentException> { MainConfig(webhooks = Webhooks(outgoing = Webhooks.Outgoing(maxRetries = 11))).validate() }
    }

    @Test
    fun `a file is written with the defaults and read back without line-wrap backslashes`() {
        val dir = Files.createTempDirectory("xalirefer-config")
        val file = YamlFile(dir.resolve("config.yml"), MainConfig.serializer(), ::MainConfig, MainConfig.YAML)
        file.load()
        val text = Files.readString(dir.resolve("config.yml"))
        assertTrue("table-prefix: \"xalirefer_\"" in text || "table-prefix: xalirefer_" in text, text)
        assertTrue("requirement" in text, text)
        assertTrue("lock-in: true" in text, text)
        assertFalse("\\\n" in text, "config.yml must not wrap lines with trailing backslashes:\n$text")

        Files.writeString(dir.resolve("config.yml"), text.replace("requirement: \"2h\"", "requirement: \"3h\"").replace("requirement: 2h", "requirement: 3h"))
        val again = YamlFile(dir.resolve("config.yml"), MainConfig.serializer(), ::MainConfig, MainConfig.YAML)
        again.load()
        assertEquals(10_800, again.data.playtime.requirement().inWholeSeconds)

        val messages = YamlFile(dir.resolve("en-us.yml"), MessageConfig.serializer(), ::MessageConfig, MainConfig.YAML)
        messages.load()
        assertEquals("1 hour, 5 minutes", messages.data.words.duration(3900))
        val msgText = Files.readString(dir.resolve("en-us.yml"))
        assertTrue("admin-lines: |-" in msgText, msgText)
        assertFalse("\\\n" in msgText, "en-us.yml must not wrap lines with trailing backslashes:\n$msgText")
        assertFalse("\\n" in msgText, "en-us.yml multiline blocks must use literal style, not escaped \\n:\n$msgText")
    }

    @Test
    fun `clickable pagination and copy-to-clipboard templates render Adventure click events`() {
        val filler = SafeFiller(Locale.US, MessageConfig().words)
        val topYaml = """
            top:
              header: "<click:run_command:'/{command} {previous_page}'>&c<<</click> &7{current_page}/{last_page} <click:run_command:'/{command} {next_page}'>&a>></click>"
        """.trimIndent()
        val custom = MainConfig.YAML.decodeFromString(MessageConfig.serializer(), topYaml)
        val rendered = custom.top.header(filler, PageMeta(2, 5, 10, 42), "this week", "xalirefer top week")
        val clicks = collectClicks(rendered.toComponent())
        assertTrue(ClickEvent.runCommand("/xalirefer top week 1") in clicks, clicks.toString())
        assertTrue(ClickEvent.runCommand("/xalirefer top week 3") in clicks, clicks.toString())

        val copyClicks = collectClicks(MessageConfig().info.addressCopy(filler, "Alice.xalitoria.com").toComponent())
        assertTrue(ClickEvent.copyToClipboard("Alice.xalitoria.com") in copyClicks, copyClicks.toString())

        // Shared placeholders, footer page buttons, `yours`, and blank line omission.
        val flexYaml = """
            info:
              header: "&d{player} &7({total} referrals, #{position})"
              position: ""
              footer: "<click:run_command:'/{command}'>Refresh</click> &7/{label}"
            top:
              entry: "&d#{position} <click:run_command:'/{label} info {player}'>&f{player}</click> &7- {count|number}"
              yours: "&7You are #{position} with {count|number} ({period})"
              footer: "<click:run_command:'/{command} {previous_page}'><<</click> {current_page}/{last_page} <click:run_command:'/{command} {next_page}'>>></click>"
            list:
              footer: "<click:run_command:'/{command} {next_page}'>Next for {player}</click>"
        """.trimIndent()
        val flex = MainConfig.YAML.decodeFromString(MessageConfig.serializer(), flexYaml)
        val infoValues = Info.Values(player = "Alice", address = "Alice.xalitoria.com", total = 4, referrals = 3, bonus = 1, position = 2, label = "xalirefer", command = "xalirefer info Alice")
        assertEquals("&dAlice &7(4 referrals, #2)", flex.info.header(filler, infoValues))
        assertEquals("", flex.info.position(filler, infoValues))
        assertTrue(ClickEvent.runCommand("/xalirefer info Alice") in collectClicks(flex.info.footer(filler, infoValues).toComponent()))

        val topCtx = Top.Context(PageMeta(2, 5, 10, 42), period = "this week", periodKey = "week", label = "xalirefer", command = "xalirefer top week")
        val footerClicks = collectClicks(flex.top.footer(filler, topCtx).toComponent())
        assertTrue(ClickEvent.runCommand("/xalirefer top week 1") in footerClicks, footerClicks.toString())
        assertTrue(ClickEvent.runCommand("/xalirefer top week 3") in footerClicks, footerClicks.toString())
        assertTrue(ClickEvent.runCommand("/xalirefer info Alice") in collectClicks(flex.top.entry(filler, 1, "Alice", 4, 3, 1, topCtx).toComponent()))
        assertEquals("&7You are #2 with 4 (this week)", flex.top.yours(filler, 2, "Alice", 4, 3, 1, topCtx))

        val listCtx = ReferList.Context("Alice", PageMeta(1, 3, 10, 25), label = "xalirefer", command = "xalirefer list")
        assertTrue(ClickEvent.runCommand("/xalirefer list 2") in collectClicks(flex.list.footer(filler, listCtx).toComponent()))
    }

    private fun collectClicks(component: Component): List<ClickEvent<*>> = buildList {
        component.clickEvent()?.let(::add)
        for (child in component.children()) addAll(collectClicks(child))
    }

    @Test
    fun `every message and config key is kebab-case`() {
        val kebab = Regex("^[a-z0-9]+(-[a-z0-9]+)*$")
        val bad = mutableListOf<String>()

        fun walk(descriptor: SerialDescriptor, path: String) {
            if (descriptor.kind != StructureKind.CLASS) return
            for (i in 0 until descriptor.elementsCount) {
                val name = descriptor.getElementName(i)
                val full = if (path.isEmpty()) name else "$path.$name"
                if (!kebab.matches(name)) bad += full
                walk(descriptor.getElementDescriptor(i), full)
            }
        }

        walk(MessageConfig.serializer().descriptor, "messages")
        walk(MainConfig.serializer().descriptor, "config")
        assertTrue(bad.isEmpty(), "Non-kebab-case keys found: $bad")
    }

    @Test
    fun `times are written in words`() {
        val words = TimeWords()
        assertEquals("0 seconds", words.duration(0))
        assertEquals("1 second", words.duration(1))
        assertEquals("2 hours", words.duration(7200))
        assertEquals("1 day 1 hour 1 minute 1 second", words.duration(90_061))
        assertEquals("0 seconds", words.duration(-5))
    }
}
