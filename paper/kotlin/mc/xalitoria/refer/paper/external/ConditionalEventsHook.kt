package mc.xalitoria.refer.paper.external

import mc.xalitoria.refer.paper.XaliRefer

/**
 * Detects ConditionalEvents on startup so admins know XaliRefer's Bukkit events (`net.xalitoria.refer.event.*`)
 * and PlaceholderAPI expansion (`%xrefer_*%`) are ready for `type: custom` ConditionalEvents rules.
 */
object ConditionalEventsHook {
    const val PLUGIN = "ConditionalEvents"

    fun detect(plugin: XaliRefer): Boolean {
        if (!plugin.server.pluginManager.isPluginEnabled(PLUGIN)) return false
        plugin.logger.info("ConditionalEvents found: net.xalitoria.refer.event.* custom events and %xrefer_*% placeholders are ready")
        return true
    }
}
