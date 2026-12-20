package mc.xalitoria.refer.paper

import com.xalitoria.util.config.YamlFile
import kotlinx.coroutines.CoroutineScope
import mc.xalitoria.refer.paper.data.config.MainConfig
import mc.xalitoria.refer.paper.data.config.MessageConfig
import mc.xalitoria.refer.paper.external.MenuHook
import mc.xalitoria.refer.paper.external.VanishHook
import mc.xalitoria.refer.paper.redis.RedisSync
import mc.xalitoria.refer.paper.service.ReferralService
import mc.xalitoria.refer.paper.webhook.WebhookDispatcher
import net.xalitoria.playtime.XaliPlaytimeApi
import org.bukkit.Server
import org.bukkit.command.CommandSender
import org.bukkit.event.Event
import java.util.logging.Logger

/**
 * Runtime contract implemented by [XaliRefer] and by lightweight test doubles, allowing [ReferralService],
 * [mc.xalitoria.refer.paper.command.ReferCommand], [mc.xalitoria.refer.paper.api.ReferApiImpl], and
 * [mc.xalitoria.refer.paper.external.ReferExpansion] to be thoroughly tested against a real SQLite database
 * and real Brigadier dispatcher without a Paper server.
 */
interface ReferRuntime {
    val bukkitServer: Server
    val log: Logger
    val scope: CoroutineScope
    val config: YamlFile<MainConfig>
    val messageConfig: YamlFile<MessageConfig>
    val messages: MessageConfig get() = messageConfig.data
    val playtime: XaliPlaytimeApi
    val service: ReferralService
    val vanish: VanishHook
    val menu: MenuHook?
    val redis: RedisSync?
    val webhooks: WebhookDispatcher?

    fun reload()
    fun toggleDebug(): Boolean
    fun runConsoleCommand(command: String)
    fun runOwned(sender: CommandSender, block: () -> Unit)
    fun runGlobal(block: () -> Unit) = block()
    fun callEvent(event: Event)
}
