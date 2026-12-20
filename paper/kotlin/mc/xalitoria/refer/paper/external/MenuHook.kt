package mc.xalitoria.refer.paper.external

import com.xalitoria.util.paper.runTask
import com.xalitoria.util.message.send
import com.xalitoria.util.time.Period
import mc.xalitoria.refer.paper.XaliRefer
import mc.xalitoria.refer.paper.service.ReferralService.Progress
import net.xalitoria.menu.Action
import net.xalitoria.menu.ActivatorFilter
import net.xalitoria.menu.ActivatorSource
import net.xalitoria.menu.ActivatorType
import net.xalitoria.menu.Catalog
import net.xalitoria.menu.Completer
import net.xalitoria.menu.Condition
import net.xalitoria.menu.MenuContext
import net.xalitoria.menu.XaliMenuApi
import org.bukkit.entity.Player
import java.nio.file.Path
import java.util.UUID

/**
 * XaliMenu's side of XaliRefer. Only constructed when `menu.enabled` is true and XaliMenu is installed,
 * so XaliMenu's classes are never touched otherwise.
 *
 * Registers:
 * - Catalogs: `xalirefer:referrals`, `xalirefer:top`, `xalirefer:online` (all non-blocking from memory; vanish-safe)
 * - Actions: `xalirefer:share`, `xalirefer:open`
 * - Conditions: `xalirefer:has_referrer`, `xalirefer:min_referrals`
 * - Completer: `xalirefer:periods`
 * - Activator: `xalirefer:completed`
 * - Shipped menu folder: `plugins/XaliRefer/menus` (namespace `xalirefer`)
 */
class MenuHook(private val plugin: XaliRefer) {
    private val api = XaliMenuApi.get()
    private val completedActivator: ActivatorSource

    init {
        api.registerCatalog(plugin, CATALOG_REFERRALS, REFERRAL_VALUES) { ReferralsCatalog(plugin) }
        api.registerCatalog(plugin, CATALOG_TOP, TOP_VALUES, TOP_SETTINGS) { settings ->
            TopCatalog(plugin, Period.parse(settings.string("period", "all")) ?: Period.ALL)
        }
        api.registerCatalog(plugin, CATALOG_ONLINE, ONLINE_VALUES, ONLINE_SETTINGS) { settings ->
            OnlineCatalog(plugin, settings.boolean("include-all", false))
        }

        api.registerAction(plugin, ACTION_SHARE) { ShareAddressAction(plugin) }
        api.registerAction(plugin, ACTION_OPEN) { settings -> OpenMenuAction(this, settings.string("target", "main").lowercase()) }

        api.registerCondition(plugin, CONDITION_HAS_REFERRER) { settings ->
            HasReferrerCondition(plugin, settings.string("state", "any").lowercase())
        }
        api.registerCondition(plugin, CONDITION_MIN_REFERRALS) { settings ->
            MinReferralsCondition(
                plugin,
                settings.int("amount", 1).coerceAtLeast(0),
                Period.parse(settings.string("period", "all")) ?: Period.ALL,
            )
        }

        api.registerCompleter(plugin, COMPLETER_PERIODS, Completer { Period.entries.map { it.key } })

        completedActivator = api.registerActivator(plugin, ACTIVATOR_COMPLETED, ActivatorType { settings ->
            val roleFilter = settings.string("role")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "any" }
            ActivatorFilter { values ->
                roleFilter == null || values["role"].equals(roleFilter, ignoreCase = true)
            }
        })
    }

    /** The folder this plugin keeps its menus in, which XaliMenu reads as the namespace `xalirefer`. */
    val menuFolder: Path get() = plugin.dataPath.resolve("menus")

    /** Has XaliMenu read [menuFolder] (`xalirefer:refer`, `xalirefer:top`). Returns the namespace in effect. */
    fun registerMenus(): String = api.registerMenuFolder(plugin, menuFolder.toFile())

    private fun open(player: Player, name: String): Boolean {
        if (!plugin.config.data.menu.enabled || !player.isOnline) return false
        val id = if (name in api.menus) name else api.menuId(plugin, ShippedMenus.current(name)) ?: return false
        player.runTask(plugin) { api.open(player, id) }
        return true
    }

    /** Opens the main referral menu for [player]; false if unavailable. */
    fun openMain(player: Player): Boolean = open(player, plugin.config.data.menu.main)

    /** Opens the top referrers menu for [player]; false if unavailable. */
    fun openTop(player: Player): Boolean = open(player, plugin.config.data.menu.top)

    /** Writes missing shipped menus into [menuFolder]; leaves existing admin files untouched. */
    fun writeMenus(): List<String> = ShippedMenus.write(menuFolder, shippedMenus())

    /** Resets [name] (or all shipped menus when null) in [menuFolder], keeping previous files as `.conf.bak`. */
    fun resetMenus(name: String? = null): List<String> =
        ShippedMenus.write(menuFolder, shippedMenus().filterKeys { name == null || it == name }, replace = true)

    /** Fires the `xalirefer:completed` menu activator for [target] (`role` is `"referrer"` or `"referred"`). */
    fun fireCompletedActivator(
        target: Player,
        role: String,
        referredUuid: UUID,
        referredName: String,
        referrerUuid: UUID,
        referrerName: String,
        total: Int,
    ) {
        if (!plugin.config.data.menu.enabled || !target.isOnline) return
        completedActivator.fire(target, mapOf(
            "role"          to role,
            "player"        to referredName,
            "player_uuid"   to referredUuid.toString(),
            "referrer"      to referrerName,
            "referrer_uuid" to referrerUuid.toString(),
            "total"         to total.toString(),
        ))
    }

    private class ReferralsCatalog(private val plugin: XaliRefer) : Catalog {
        override fun elements(ctx: MenuContext): List<Map<String, String>> {
            val viewer = ctx.player
            val service = plugin.service
            val requiredSec = plugin.config.data.playtime.requirement().inWholeSeconds
            val requiredMs = service.required.coerceAtLeast(1L)
            return service.cachedReferralsByReferrer(viewer.uniqueId).map { entry ->
                val ref = entry.referral
                val millis = service.progress(ref)
                val state = when {
                    ref.isRemoved -> "removed"
                    ref.isRedeemed -> "done"
                    else -> "open"
                }
                val percent = when {
                    ref.isRemoved -> 0
                    ref.isRedeemed -> 100
                    else -> ((millis * 100) / requiredMs).toInt().coerceIn(0, 100)
                }
                val statusText = when {
                    ref.isRemoved -> "Not counted"
                    ref.isRedeemed -> "Done"
                    else -> "${service.words(millis / 1000)} / ${service.words(requiredSec)}"
                }
                val visibleOnline = plugin.server.getPlayer(ref.referred)?.let { plugin.vanish.canSee(viewer, it) } == true
                mapOf(
                    "name"     to entry.referredName,
                    "uuid"     to ref.referred.toString(),
                    "status"   to statusText,
                    "progress" to percent.toString(),
                    "playtime" to service.words(millis / 1000),
                    "required" to service.words(requiredSec),
                    "state"    to state,
                    "online"   to if (visibleOnline) "yes" else "no",
                )
            }
        }
    }

    private class TopCatalog(private val plugin: XaliRefer, private val period: Period) : Catalog {
        override fun elements(ctx: MenuContext): List<Map<String, String>> = plugin.service.leaderboard(period).map { ranked ->
            mapOf(
                "position"  to ranked.position.toString(),
                "name"      to ranked.standing.name,
                "uuid"      to ranked.standing.uuid.toString(),
                "count"     to ranked.standing.total.toString(),
                "referrals" to ranked.standing.referrals.toString(),
                "bonus"     to ranked.standing.bonus.toString(),
            )
        }
    }

    private class OnlineCatalog(private val plugin: XaliRefer, private val includeAll: Boolean) : Catalog {
        override fun elements(ctx: MenuContext): List<Map<String, String>> {
            val service = plugin.service
            val requiredSec = plugin.config.data.playtime.requirement().inWholeSeconds
            return service.onlineReferralsCached(ctx.player, includeAll).map { entry ->
                val state = when {
                    entry.referral.isRemoved -> "removed"
                    entry.referral.isRedeemed -> "done"
                    else -> "open"
                }
                val statusText = when {
                    entry.referral.isRemoved -> "Not counted"
                    entry.referral.isRedeemed -> "Done"
                    else -> "${service.words(entry.progressMillis / 1000)} / ${service.words(requiredSec)}"
                }
                mapOf(
                    "name"     to entry.name,
                    "uuid"     to entry.uuid.toString(),
                    "referrer" to entry.referrerName,
                    "status"   to statusText,
                    "progress" to entry.progressPercent.toString(),
                    "playtime" to service.words(entry.progressMillis / 1000),
                    "required" to service.words(requiredSec),
                    "state"    to state,
                )
            }
        }
    }

    private class ShareAddressAction(private val plugin: XaliRefer) : Action {
        override fun run(ctx: MenuContext) {
            val address = "${ctx.player.name}.${plugin.config.data.domain}"
            val rendered = plugin.messages.info.addressCopy(plugin.service.filler(), address, ctx.player.name, "xalirefer", "xalirefer ip")
            if (rendered.isNotBlank()) ctx.player send rendered
        }
    }

    private class OpenMenuAction(private val hook: MenuHook, private val target: String) : Action {
        override fun run(ctx: MenuContext) {
            when (target) {
                "top" -> hook.openTop(ctx.player)
                else -> hook.openMain(ctx.player)
            }
        }
    }

    private class HasReferrerCondition(private val plugin: XaliRefer, private val state: String) : Condition {
        override fun test(ctx: MenuContext): Boolean {
            val progress = plugin.service.progressOf(ctx.player.uniqueId, true)
            return when (state) {
                "open" -> progress is Progress.Open
                "done" -> progress is Progress.Done
                else   -> progress is Progress.Open || progress is Progress.Done
            }
        }
    }

    private class MinReferralsCondition(
        private val plugin: XaliRefer,
        private val amount: Int,
        private val period: Period,
    ) : Condition {
        override fun test(ctx: MenuContext): Boolean =
            plugin.service.countIn(ctx.player.uniqueId, period) >= amount
    }

    companion object {
        const val CATALOG_REFERRALS = "xalirefer:referrals"
        const val CATALOG_TOP = "xalirefer:top"
        const val CATALOG_ONLINE = "xalirefer:online"
        const val ACTION_SHARE = "xalirefer:share"
        const val ACTION_OPEN = "xalirefer:open"
        const val CONDITION_HAS_REFERRER = "xalirefer:has_referrer"
        const val CONDITION_MIN_REFERRALS = "xalirefer:min_referrals"
        const val COMPLETER_PERIODS = "xalirefer:periods"
        const val ACTIVATOR_COMPLETED = "xalirefer:completed"

        /** The shipped menus bundled inside the jar, keyed by name. */
        fun shippedMenus(): Map<String, String> = ShippedMenus.NAMES.associateWith { name ->
            MenuHook::class.java.getResourceAsStream("/menu/$name.conf")?.use { String(it.readAllBytes(), Charsets.UTF_8) }
                ?: error("the menu $name is not in the jar")
        }

        private val REFERRAL_VALUES = mapOf(
            "name"     to "Alex",
            "uuid"     to "069a79f4-44e9-4726-a5be-fca90e38aaf5",
            "status"   to "45 minutes / 2 hours",
            "progress" to "37",
            "playtime" to "45 minutes",
            "required" to "2 hours",
            "state"    to "open",
            "online"   to "yes",
        )

        private val TOP_VALUES = mapOf(
            "position"  to "1",
            "name"      to "Notch",
            "uuid"      to "069a79f4-44e9-4726-a5be-fca90e38aaf5",
            "count"     to "12",
            "referrals" to "10",
            "bonus"     to "2",
        )

        private val TOP_SETTINGS = mapOf("period" to "all")

        private val ONLINE_VALUES = mapOf(
            "name"     to "Alex",
            "uuid"     to "069a79f4-44e9-4726-a5be-fca90e38aaf5",
            "referrer" to "Notch",
            "status"   to "45 minutes / 2 hours",
            "progress" to "37",
            "playtime" to "45 minutes",
            "required" to "2 hours",
            "state"    to "open",
        )

        private val ONLINE_SETTINGS = mapOf("include-all" to "false")
    }
}
