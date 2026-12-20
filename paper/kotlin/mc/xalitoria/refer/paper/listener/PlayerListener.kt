package mc.xalitoria.refer.paper.listener

import com.xalitoria.util.message.fail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import mc.xalitoria.refer.paper.XaliRefer
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.AsyncPlayerPreLoginEvent
import org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import java.util.UUID

/**
 * Brings a player in and out: their row and the referral they are finishing, and, without a proxy plugin, the address
 * they connected with (a proxy plugin tells the server that itself, see [mc.xalitoria.refer.paper.proxy.ProxyLink]).
 */
class PlayerListener(private val plugin: XaliRefer) : Listener {
    /** The address each connecting player used, from login until they join. Few and short-lived; the oldest go when it fills. */
    private val hosts = object : LinkedHashMap<UUID, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<UUID, String>) = size > MAX_PENDING
    }

    @EventHandler
    fun onPreLogin(event: AsyncPlayerPreLoginEvent) {
        if (plugin.config.data.proxy.enabled || event.loginResult != Result.ALLOWED) return
        synchronized(hosts) { hosts[event.uniqueId] = event.hostname }
    }

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {
        val player = event.player
        val host = synchronized(hosts) { hosts.remove(player.uniqueId) }
        val firstPlayed = player.firstPlayed
        val address = plugin.service.addressOf(player)
        plugin.scope.launch {
            try {
                plugin.service.arrive(player, address)
                if (host != null) plugin.service.refer(player, host, firstPlayed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                plugin.logger.fail("Failed to load the referral of ${player.name}", e)
            }
        }
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        synchronized(hosts) { hosts.remove(event.player.uniqueId) }
        plugin.service.leave(event.player.uniqueId)
    }

    companion object {
        private const val MAX_PENDING = 256
    }
}
