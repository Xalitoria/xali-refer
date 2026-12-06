package mc.xalitoria.refer.paper

import com.xalitoria.util.bukkit.coroutineScope
import com.xalitoria.util.bukkit.forwardingSecret
import com.xalitoria.util.bukkit.register
import com.xalitoria.util.bukkit.runConsoleCommand
import com.xalitoria.util.bukkit.runOwned
import com.xalitoria.util.config.YamlFile
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.formatArgs
import com.xalitoria.util.redis.RedisLog
import com.xalitoria.util.serial.toUuidOrNull
import com.xalitoria.util.time.Period
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import mc.xalitoria.refer.paper.api.ReferApiImpl
import mc.xalitoria.refer.paper.command.ReferCommand
import mc.xalitoria.refer.paper.data.config.MainConfig
import mc.xalitoria.refer.paper.data.config.MessageConfig
import mc.xalitoria.refer.paper.data.constants.Permissions
import mc.xalitoria.refer.paper.data.db.DatabaseManager
import mc.xalitoria.refer.paper.data.db.repository.PlayerRepository
import mc.xalitoria.refer.paper.data.db.repository.ReferralRepository
import mc.xalitoria.refer.paper.external.ConditionalEventsHook
import mc.xalitoria.refer.paper.external.MenuHook
import mc.xalitoria.refer.paper.external.MetadataVanishHook
import mc.xalitoria.refer.paper.external.ReferExpansion
import mc.xalitoria.refer.paper.external.VanishHook
import mc.xalitoria.refer.paper.listener.PlayerListener
import mc.xalitoria.refer.paper.proxy.ProxyLink
import mc.xalitoria.refer.paper.redis.RedisSync
import mc.xalitoria.refer.paper.service.BonusOutcome
import mc.xalitoria.refer.paper.service.CompleteOutcome
import mc.xalitoria.refer.paper.service.ReferralService
import mc.xalitoria.refer.paper.service.ResetOutcome
import mc.xalitoria.refer.paper.service.ReviewOutcome
import mc.xalitoria.refer.paper.service.SetOutcome
import mc.xalitoria.refer.paper.webhook.IncomingActionRequest
import mc.xalitoria.refer.paper.webhook.IncomingActionResponse
import mc.xalitoria.refer.paper.webhook.IncomingWebhookHandler
import mc.xalitoria.refer.paper.webhook.IncomingWebhookServer
import mc.xalitoria.refer.paper.webhook.WebhookDispatcher
import net.xalitoria.playtime.XaliPlaytimeApi
import net.xalitoria.refer.XaliReferApi
import org.bukkit.Server
import org.bukkit.command.CommandSender
import org.bukkit.event.Event
import org.bukkit.permissions.Permission
import org.bukkit.permissions.PermissionDefault
import org.bukkit.plugin.ServicePriority
import org.bukkit.plugin.java.JavaPlugin
import java.util.logging.Logger
import kotlin.io.path.exists
import kotlin.io.path.readText

/** Paper/Folia entry point for XaliRefer: coordinates referral tracking, XaliPlaytime credit, webhooks, Redis sync, menus, and [XaliReferApi]. */
class XaliRefer : JavaPlugin(), ReferRuntime {
    override val bukkitServer: Server get() = server
    override val log: Logger get() = logger

    override lateinit var config: YamlFile<MainConfig>
        private set

    override lateinit var messageConfig: YamlFile<MessageConfig>
        private set

    @Volatile
    private var sharedMessages: MessageConfig? = null

    override val messages: MessageConfig get() = sharedMessages ?: messageConfig.data

    override lateinit var scope: CoroutineScope
        private set

    override lateinit var service: ReferralService
        private set

    /** XaliPlaytime's API: it counts the time a referred player has to play. */
    override lateinit var playtime: XaliPlaytimeApi
        private set

    override var vanish: VanishHook = MetadataVanishHook
        private set

    override var menu: MenuHook? = null
        private set

    override var redis: RedisSync? = null
        private set

    override var webhooks: WebhookDispatcher? = null
        private set

    private var incomingWebhooks: IncomingWebhookServer? = null
    private var link: ProxyLink? = null
    private var expansion: ReferExpansion? = null

    override fun onEnable() {
        scope = coroutineScope()

        try {
            config = loadConfig()
            messageConfig = loadMessages(config.data)
        } catch (e: Exception) {
            logger.fail("The configuration is wrong; disabling.", e)
            server.pluginManager.disablePlugin(this)
            return
        }
        applyDebug()

        val pm = server.pluginManager
        try {
            DatabaseManager.connect(this, config.data.database)
        } catch (e: Exception) {
            logger.fail("Failed to connect to the database; disabling.", e)
            pm.disablePlugin(this)
            return
        }
        debug("Connected to the {0} database", config.data.database.type)

        // Register permissions once.
        registerPermission(Permissions.USE, PermissionDefault.TRUE)
        registerPermission(Permissions.ADMIN, PermissionDefault.OP)
        registerPermission(Permissions.LOG, PermissionDefault.OP)
        registerPermission(Permissions.REVIEW, PermissionDefault.OP)
        registerPermission(Permissions.VANISH_BYPASS, PermissionDefault.OP)

        // XaliPlaytime is a required dependency, so it has enabled and registered its API already.
        playtime = server.servicesManager.load(XaliPlaytimeApi::class.java) ?: run {
            logger.severe("XaliPlaytime is not enabled, and it counts the playtime of referrals; disabling.")
            pm.disablePlugin(this)
            return
        }

        vanish = VanishHook.detect(this) { logger.info(it) }
        service = ReferralService(this)
        service.start(this)
        pm.registerEvents(PlayerListener(this), this)

        server.servicesManager.register(XaliReferApi::class.java, ReferApiImpl(this), this, ServicePriority.Normal)

        if (config.data.proxy.enabled) {
            val secret = forwardingSecret { debug("Could not read the Velocity secret from paper-global.yml: {0}", it) }
            if (secret.isNotEmpty()) {
                link = ProxyLink(this, secret).also { it.start() }
                logger.info("Velocity forwarding found: referral addresses are read from the proxy plugin")
            } else logger.warning(
                "proxy.enabled is on, but Velocity forwarding is not set up in config/paper-global.yml, so no referral address will " +
                    "arrive. Behind Velocity, turn on modern forwarding; without a proxy, set proxy.enabled to false.",
            )
        }

        setupMenu()
        setupRedis()
        setupWebhooks()

        if (pm.isPluginEnabled("PlaceholderAPI")) {
            expansion = ReferExpansion(this).also { it.register() }
        }
        ConditionalEventsHook.detect(this)

        val command = ReferCommand(this)
        lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
            event.registrar().register(this, command.builder().build(), command.description, command.aliases)
        }
        debug("Enabled")
    }

    override fun onDisable() {
        server.servicesManager.unregisterAll(this)
        expansion?.unregister()
        link?.stop()
        incomingWebhooks?.close()
        if (::playtime.isInitialized) playtime.removeListeners(this)
        if (::scope.isInitialized) {
            scope.cancel("XaliRefer is disabling")
            // Let any in-flight NonCancellable referral completions finish before closing DB, Redis, and webhooks.
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(5_000L) {
                    scope.coroutineContext[kotlinx.coroutines.Job]?.cancelAndJoin()
                }
            }
        }
        webhooks?.close()
        redis?.close()
        DatabaseManager.close()
    }

    /**
     * Reads the configuration and the language file again, re-wiring optional integrations (menus, Redis, webhooks).
     * If either file is invalid, the old ones stay in use and this throws.
     */
    override fun reload() {
        val previous = config.data
        val newConfig = loadConfig()
        val newMessages = loadMessages(newConfig.data)
        config = newConfig
        messageConfig = newMessages
        sharedMessages = null
        applyDebug()
        setupMenu()
        if (previous.redis != newConfig.data.redis) setupRedis() else publishActiveLocale()
        if (previous.webhooks != newConfig.data.webhooks) setupWebhooks()
        scope.launch { runCatching { service.refreshBoard() } }
        debug("Reloaded")
    }

    override fun runConsoleCommand(command: String) {
        (this as org.bukkit.plugin.Plugin).runConsoleCommand(command)
    }

    override fun runOwned(sender: CommandSender, block: () -> Unit) {
        sender.runOwned(this, block)
    }

    override fun callEvent(event: Event) {
        server.pluginManager.callEvent(event)
    }

    private fun registerPermission(name: String, default: PermissionDefault) {
        if (server.pluginManager.getPermission(name) == null) {
            server.pluginManager.addPermission(Permission(name, default))
        }
    }

    private fun setupMenu() {
        val cfg = config.data.menu
        if (!cfg.enabled) {
            if (menu != null) logger.info("menu.enabled is off: /refer menu is disabled. XaliMenu keeps registered menus until restart.")
            return
        }
        if (!server.pluginManager.isPluginEnabled("XaliMenu")) {
            logger.info("menu.enabled is on, but XaliMenu is not installed: referral commands answer in chat")
            return
        }
        val hook = menu ?: MenuHook(this).also { menu = it }
        if (cfg.writeMenus) {
            val written = hook.writeMenus()
            if (written.isNotEmpty()) logger.info("Wrote default referral menus into ${hook.menuFolder}: ${written.joinToString(", ")}")
        }
        val ns = hook.registerMenus()
        debug("Registered XaliMenu folder under namespace '{0}'", ns)
    }

    private fun setupRedis() {
        redis?.close()
        redis = null
        val cfg = config.data.redis
        if (!cfg.enable) return
        val logAdapter = object : RedisLog {
            override fun info(message: String) = logger.info(message)
            override fun warn(message: String, error: Throwable?) {
                if (error != null) logger.fail(message, error) else logger.warning(message)
            }
            override fun debug(message: String) = XaliRefer.debug("{0}", message)
        }
        val sync = RedisSync(
            config = cfg,
            log = logAdapter,
            onEvent = { event ->
                scope.launch {
                    try {
                        service.handleRemoteEvent(event)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.fail("Failed to apply Redis referral event (${event.kind})", e)
                    }
                }
            },
            onLocale = { language, yaml ->
                if (language.equals(config.data.language, ignoreCase = true)) {
                    runCatching {
                        sharedMessages = MainConfig.YAML.decodeFromString(MessageConfig.serializer(), yaml)
                        debug("Applied shared locale '{0}' from Redis", language)
                    }.onFailure { logger.warning("Ignored invalid locale '$language' from Redis: ${it.message}") }
                }
            },
        )
        sync.start()
        redis = sync
        publishActiveLocale()
    }

    private fun publishActiveLocale() {
        val sync = redis ?: return
        val lang = config.data.language
        val langPath = dataPath.resolve("language", "$lang.yml")
        if (!langPath.exists()) return
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val age = (System.currentTimeMillis() - java.nio.file.Files.getLastModifiedTime(langPath).toMillis()).coerceAtLeast(0L)
                sync.publishLocale(lang, langPath.readText(Charsets.UTF_8), age)
            }
        }
    }

    private fun setupWebhooks() {
        webhooks?.close()
        webhooks = null
        incomingWebhooks?.close()
        incomingWebhooks = null

        val cfg = config.data.webhooks
        if (cfg.outgoing.enabled) {
            webhooks = WebhookDispatcher(cfg.outgoing, scope, logger).also { it.start() }
        }
        if (cfg.incoming.enabled) {
            val handler = createWebhookHandler()
            incomingWebhooks = IncomingWebhookServer(cfg.incoming, handler, logger).also { server ->
                runCatching { server.start() }.onFailure { logger.fail("Failed to start incoming webhook server", it) }
            }
        }
    }

    private fun createWebhookHandler(): IncomingWebhookHandler = object : IncomingWebhookHandler {
        private val json = Json { encodeDefaults = true }

        override suspend fun profile(player: String): String? {
            val uuid = player.toUuidOrNull()
            val prof = (if (uuid != null) PlayerRepository.get(uuid) else PlayerRepository.byName(player)) ?: return null
            val standing = ReferralRepository.standing(prof.uuid, prof.name)
            val info = ReferralRepository.info(prof.uuid)
            val pending = ReferralRepository.pendingCount(prof.uuid)
            val pos = service.positionOf(prof.uuid)
            val root = buildJsonObject {
                put("uuid", prof.uuid.toString())
                put("name", prof.name)
                put("address", "${prof.name}.${config.data.domain}")
                put("total", standing.total)
                put("referrals", standing.referrals)
                put("bonus", standing.bonus)
                put("pending", pending)
                if (pos != null) put("position", pos)
                if (info != null && !info.referral.isSelf) {
                    putJsonObject("referral") {
                        put("referrerUuid", info.referral.referrer.toString())
                        put("referrerName", info.referrerName)
                        put("playtimeMillis", service.progress(info.referral))
                        put("requiredMillis", service.required)
                        put("redeemed", info.referral.isRedeemed)
                        put("removed", info.referral.isRemoved)
                    }
                }
            }
            return json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), root)
        }

        override suspend fun online(includeAll: Boolean): String {
            val entries = service.onlineReferrals(viewer = null, includeAll = includeAll, includeVanished = true)
            val root = buildJsonObject {
                put("count", entries.size)
                put("players", buildJsonArray {
                    for (entry in entries) {
                        add(buildJsonObject {
                            put("uuid", entry.uuid.toString())
                            put("name", entry.name)
                            put("referrerUuid", entry.referral.referrer.toString())
                            put("referrerName", entry.referrerName)
                            put("playtimeMillis", entry.progressMillis)
                            put("requiredMillis", entry.requiredMillis)
                            put("progressPercent", entry.progressPercent)
                            put("redeemed", entry.referral.isRedeemed)
                            put("removed", entry.referral.isRemoved)
                        })
                    }
                })
            }
            return json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), root)
        }

        override suspend fun leaderboard(period: String, limit: Int): String {
            val parsed = Period.parse(period) ?: Period.ALL
            val entries = service.leaderboard(parsed).take(limit)
            val root = buildJsonObject {
                put("period", parsed.key)
                put("entries", buildJsonArray {
                    for (ranked in entries) {
                        add(buildJsonObject {
                            put("position", ranked.position)
                            put("uuid", ranked.standing.uuid.toString())
                            put("name", ranked.standing.name)
                            put("total", ranked.standing.total)
                            put("referrals", ranked.standing.referrals)
                            put("bonus", ranked.standing.bonus)
                        })
                    }
                })
            }
            return json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), root)
        }

        override suspend fun stats(): String {
            val s = ReferralRepository.stats()
            val online = service.onlineReferrals(viewer = null, includeAll = true, includeVanished = true)
            val root = buildJsonObject {
                put("players", s.players)
                put("totalReferrals", s.totalReferrals)
                put("completed", s.completed)
                put("pending", s.pending)
                put("removed", s.removed)
                put("totalBonus", s.totalBonus)
                put("onlineActive", online.count { it.referral.isOpen })
                put("onlineTotalReferred", online.size)
            }
            return json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), root)
        }

        override suspend fun action(request: IncomingActionRequest): IncomingActionResponse {
            suspend fun resolve(input: String) = input.toUuidOrNull()?.let { PlayerRepository.get(it) } ?: PlayerRepository.byName(input)
            val target = resolve(request.player) ?: return IncomingActionResponse(false, "Player '${request.player}' not found")
            return when (request.action.lowercase()) {
                "give_bonus" -> {
                    if (request.amount <= 0) return IncomingActionResponse(false, "amount must be positive")
                    when (val res = service.addBonus(target.uuid, target.name, request.amount, source = "webhook")) {
                        is BonusOutcome.Updated -> IncomingActionResponse(true, "Bonus updated to ${res.standing.bonus}")
                        is BonusOutcome.Canceled -> IncomingActionResponse(false, res.reason.ifBlank { "Canceled by event listener" })
                    }
                }
                "take_bonus" -> {
                    if (request.amount <= 0) return IncomingActionResponse(false, "amount must be positive")
                    when (val res = service.addBonus(target.uuid, target.name, -request.amount, source = "webhook")) {
                        is BonusOutcome.Updated -> IncomingActionResponse(true, "Bonus updated to ${res.standing.bonus}")
                        is BonusOutcome.Canceled -> IncomingActionResponse(false, res.reason.ifBlank { "Canceled by event listener" })
                    }
                }
                "set_bonus" -> {
                    when (val res = service.setBonus(target.uuid, target.name, request.amount, source = "webhook")) {
                        is BonusOutcome.Updated -> IncomingActionResponse(true, "Bonus set to ${res.standing.bonus}")
                        is BonusOutcome.Canceled -> IncomingActionResponse(false, res.reason.ifBlank { "Canceled by event listener" })
                    }
                }
                "redeem" -> {
                    when (val res = service.completeWithOutcome(target.uuid, source = "webhook")) {
                        CompleteOutcome.Completed -> IncomingActionResponse(true, "Completed referral of ${target.name}")
                        CompleteOutcome.NotApplicable -> IncomingActionResponse(false, "No open referral to complete for ${target.name}")
                        is CompleteOutcome.Canceled -> IncomingActionResponse(false, res.reason.ifBlank { "Canceled by event listener" })
                    }
                }
                "set_referrer" -> {
                    val referrer = resolve(request.referrer) ?: return IncomingActionResponse(false, "Referrer '${request.referrer}' not found")
                    when (val res = service.adminSetReferrer(target, referrer, by = request.by.ifBlank { "webhook" }, source = "webhook")) {
                        SetOutcome.Created -> IncomingActionResponse(true, "Set ${target.name}'s referrer to ${referrer.name}")
                        is SetOutcome.Switched -> IncomingActionResponse(true, "Switched ${target.name}'s referrer to ${referrer.name}")
                        SetOutcome.Same -> IncomingActionResponse(false, "${target.name} is already referred by ${referrer.name}")
                        SetOutcome.Self -> IncomingActionResponse(false, "Self-referral is not allowed")
                        SetOutcome.AlreadyRedeemed -> IncomingActionResponse(false, "${target.name}'s referral is already completed")
                        SetOutcome.Removed -> IncomingActionResponse(false, "${target.name}'s referral is removed")
                        is SetOutcome.Canceled -> IncomingActionResponse(false, res.reason.ifBlank { "Canceled by event listener" })
                    }
                }
                "remove" -> {
                    when (val res = service.removeWithOutcome(target.uuid, request.by.ifBlank { "webhook" })) {
                        ReviewOutcome.Applied -> IncomingActionResponse(true, "Removed referral of ${target.name}")
                        ReviewOutcome.NotApplicable -> IncomingActionResponse(false, "No active referral to remove for ${target.name}")
                        is ReviewOutcome.Canceled -> IncomingActionResponse(false, res.reason.ifBlank { "Canceled by event listener" })
                    }
                }
                "restore" -> {
                    when (val res = service.restoreWithOutcome(target.uuid)) {
                        ReviewOutcome.Applied -> IncomingActionResponse(true, "Restored referral of ${target.name}")
                        ReviewOutcome.NotApplicable -> IncomingActionResponse(false, "No removed referral to restore for ${target.name}")
                        is ReviewOutcome.Canceled -> IncomingActionResponse(false, res.reason.ifBlank { "Canceled by event listener" })
                    }
                }
                "reset" -> {
                    when (val res = service.reset(target.uuid, target.name, by = request.by.ifBlank { "webhook" })) {
                        ResetOutcome.Reset -> IncomingActionResponse(true, "Reset referral record of ${target.name}")
                        ResetOutcome.NotFound -> IncomingActionResponse(false, "No referral record for ${target.name}")
                        is ResetOutcome.Canceled -> IncomingActionResponse(false, res.reason.ifBlank { "Canceled by event listener" })
                    }
                }
                else -> IncomingActionResponse(false, "Unknown action '${request.action}'")
            }
        }
    }

    private fun loadConfig(): YamlFile<MainConfig> {
        val file = YamlFile(dataPath.resolve("config.yml"), MainConfig.serializer(), ::MainConfig, MainConfig.YAML)
        file.load()
        file.data.validate()
        return file
    }

    private fun loadMessages(config: MainConfig): YamlFile<MessageConfig> {
        val file = YamlFile(dataPath.resolve("language", config.language + ".yml"), MessageConfig.serializer(), ::MessageConfig, MainConfig.YAML)
        file.load()
        return file
    }

    private fun applyDebug() {
        debugOn = config.data.debug
        updateDebugger()
    }

    override fun toggleDebug(): Boolean {
        debugOn = !debugOn
        updateDebugger()
        return debugOn
    }

    private fun updateDebugger() {
        debugger =
            if (debugOn) { message: String, args: Array<out Any?> -> logger.info(message.formatArgs(*args)) }
            else { _: String, _: Array<out Any?> -> }
    }

    private var debugOn = false

    companion object {
        private var debugger: (String, Array<out Any?>) -> Unit = { _, _ -> }
        fun debug(message: String, vararg args: Any?) = debugger(message, args)
    }
}
