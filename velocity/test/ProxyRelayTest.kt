import com.velocitypowered.api.event.EventManager
import com.velocitypowered.api.event.connection.PluginMessageEvent
import com.velocitypowered.api.event.player.ServerPostConnectEvent
import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.proxy.ServerConnection
import com.velocitypowered.api.proxy.messages.ChannelIdentifier
import com.velocitypowered.api.proxy.messages.ChannelRegistrar
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier
import com.velocitypowered.api.proxy.server.RegisteredServer
import com.xalitoria.refer.protocol.Protocol
import mc.xalitoria.refer.velocity.XaliRefer
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.lang.reflect.Proxy
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.Optional
import java.util.UUID
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

class ProxyRelayTest {
    @Test
    fun `relays signed referral host on initial connect only and blocks client channel messages`() {
        val root = Files.createTempDirectory("xalirefer-velocity-test")
        try {
            root.resolve("forwarding.secret").writeText("super-secret-key\n")
            val dataDir = root.resolve("plugins/xalirefer").apply { createDirectories() }
            val sent = mutableListOf<Pair<ChannelIdentifier, ByteArray>>()
            val registeredChannels = mutableListOf<ChannelIdentifier>()

            val registrar = Proxy.newProxyInstance(
                ChannelRegistrar::class.java.classLoader,
                arrayOf(ChannelRegistrar::class.java),
            ) { _, method, args ->
                if (method.name == "register") {
                    @Suppress("UNCHECKED_CAST")
                    (args[0] as Array<ChannelIdentifier>).forEach { registeredChannels.add(it) }
                }
                null
            } as ChannelRegistrar

            val eventManager = Proxy.newProxyInstance(
                EventManager::class.java.classLoader,
                arrayOf(EventManager::class.java),
            ) { _, _, _ -> null } as EventManager

            val proxy = Proxy.newProxyInstance(
                ProxyServer::class.java.classLoader,
                arrayOf(ProxyServer::class.java),
            ) { _, method, _ ->
                when (method.name) {
                    "getChannelRegistrar" -> registrar
                    "getEventManager" -> eventManager
                    else -> null
                }
            } as ProxyServer

            val plugin = XaliRefer(proxy, LoggerFactory.getLogger("XaliReferTest"), dataDir, Any(), environment = { null })
            plugin.run()
            assertEquals(1, registeredChannels.size)
            assertEquals(Protocol.CHANNEL, registeredChannels.single().id)

            val playerId = UUID.randomUUID()
            val serverConn = Proxy.newProxyInstance(
                ServerConnection::class.java.classLoader,
                arrayOf(ServerConnection::class.java),
            ) { _, method, args ->
                if (method.name == "sendPluginMessage") {
                    sent.add((args[0] as ChannelIdentifier) to (args[1] as ByteArray))
                    true
                } else null
            } as ServerConnection

            val player = Proxy.newProxyInstance(
                Player::class.java.classLoader,
                arrayOf(Player::class.java),
            ) { _, method, _ ->
                when (method.name) {
                    "getUniqueId" -> playerId
                    "getVirtualHost" -> Optional.of(InetSocketAddress.createUnresolved("Audizian.Xalitoria.COM.", 25565))
                    "getCurrentServer" -> Optional.of(serverConn)
                    else -> null
                }
            } as Player

            // Initial join relays signed host.
            plugin.onServerPostConnect(ServerPostConnectEvent(player, null))
            assertEquals(1, sent.size)
            val opened = assertNotNull(Protocol.open("super-secret-key", sent.single().second))
            assertEquals(playerId, opened.player)
            assertEquals("audizian.xalitoria.com", opened.host)

            // Subsequent server switch does not re-send.
            val prevServer = Proxy.newProxyInstance(
                RegisteredServer::class.java.classLoader,
                arrayOf(RegisteredServer::class.java),
            ) { _, _, _ -> null } as RegisteredServer
            plugin.onServerPostConnect(ServerPostConnectEvent(player, prevServer))
            assertEquals(1, sent.size)

            // Client plugin messages on xalirefer:main are marked handled and not forwarded.
            val channelId = MinecraftChannelIdentifier.from(Protocol.CHANNEL)
            val msgEvent = PluginMessageEvent(player, serverConn, channelId, ByteArray(4))
            plugin.onPluginMessage(msgEvent)
            assertFalse(msgEvent.result.isAllowed)

            plugin.close()
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `exposes four-argument JVM constructor expected by VelocityLoader`() {
        val ctor = XaliRefer::class.java.getConstructor(
            ProxyServer::class.java,
            Logger::class.java,
            Path::class.java,
            Any::class.java,
        )
        assertNotNull(ctor)
    }
}
