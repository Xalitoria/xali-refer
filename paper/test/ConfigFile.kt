import com.xalitoria.util.message.TimeWords
import com.xalitoria.util.config.DatabaseType
import com.xalitoria.util.config.YamlFile
import com.xalitoria.util.config.databaseType
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import mc.xalitoria.refer.paper.data.config.MainConfig
import mc.xalitoria.refer.paper.data.config.MessageConfig
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
        val config = MainConfig(playtime = MainConfig.Playtime(requirement = "1h 30m"))
        assertEquals(5400, config.playtime.requirement().inWholeSeconds)
        assertEquals(0, MainConfig(referral = MainConfig.Referral(window = "0s")).referral.window().inWholeSeconds)
    }

    @Test
    fun `a wrong time names the setting`() {
        val bad = MainConfig(playtime = MainConfig.Playtime(requirement = "two hours"))
        val error = assertFailsWith<IllegalArgumentException> { bad.validate() }
        assertTrue("playtime.requirement" in error.message!!, error.message)
        assertFailsWith<IllegalArgumentException> { MainConfig(playtime = MainConfig.Playtime(requirement = "-5m")).validate() }
        assertFailsWith<IllegalArgumentException> { MainConfig(playtime = MainConfig.Playtime(requirement = "0s")).validate() }
        assertFailsWith<IllegalArgumentException> { MainConfig(leaderboard = MainConfig.Leaderboard(refresh = "0s")).validate() }
        assertFailsWith<IllegalArgumentException> { MainConfig(webhooks = MainConfig.Webhooks(incoming = MainConfig.Webhooks.Incoming(port = 70000))).validate() }
        assertFailsWith<IllegalArgumentException> { MainConfig(webhooks = MainConfig.Webhooks(outgoing = MainConfig.Webhooks.Outgoing(maxRetries = 11))).validate() }
    }

    @Test
    fun `a file is written with the defaults and read back`() {
        val dir = Files.createTempDirectory("xalirefer-config")
        val file = YamlFile(dir.resolve("config.yml"), MainConfig.serializer(), ::MainConfig)
        file.load()
        val text = Files.readString(dir.resolve("config.yml"))
        assertTrue("table-prefix: \"xalirefer_\"" in text || "table-prefix: xalirefer_" in text, text)
        assertTrue("requirement" in text, text)
        assertTrue("lock-in: true" in text, text)

        Files.writeString(dir.resolve("config.yml"), text.replace("requirement: \"2h\"", "requirement: \"3h\"").replace("requirement: 2h", "requirement: 3h"))
        val again = YamlFile(dir.resolve("config.yml"), MainConfig.serializer(), ::MainConfig)
        again.load()
        assertEquals(10_800, again.data.playtime.requirement().inWholeSeconds)

        val messages = YamlFile(dir.resolve("en-us.yml"), MessageConfig.serializer(), ::MessageConfig, MainConfig.YAML)
        messages.load()
        assertEquals("1 hour 5 minutes", messages.data.words.duration(3900))
        val msgText = Files.readString(dir.resolve("en-us.yml"))
        assertTrue("admin-help:" in msgText, msgText)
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
