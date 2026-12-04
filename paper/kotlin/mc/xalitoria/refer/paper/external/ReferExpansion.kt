package mc.xalitoria.refer.paper.external

import com.xalitoria.util.time.Period
import mc.xalitoria.refer.paper.ReferRuntime
import mc.xalitoria.refer.paper.XaliRefer
import mc.xalitoria.refer.paper.service.ReferralService
import me.clip.placeholderapi.expansion.PlaceholderExpansion
import org.bukkit.OfflinePlayer

/**
 * `%xrefer_...%`. Everything is answered from memory, never from the database, since placeholders are asked for on a
 * region thread. Per-player counts (`count`, `count_referrals`, `count_bonus`, `pending`) and referral state (`referrer`,
 * `referrer_address`, `referrer_ip`, `playtime`, `playtime_formatted`, `progress`, `status`) are loaded on join, updated
 * immediately on local changes, and refreshed in the background after 15 seconds while asked for; `position` and `top_*`
 * come from the leaderboard as of its last refresh.
 *
 * - `address`: the address to share, `<name>.<domain>`.
 * - `referrer`: the name of the player who referred this player; empty when there is none.
 * - `referrer_address`, `referrer_ip`: the referrer's address, `<referrer>.<domain>`; empty when there is none.
 * - `status`: the player's own referral state (`none`, `open`, `done`, `removed`, or empty while loading offline).
 * - `count`, `count_referrals`, `count_bonus`: the player's total, the completed referrals in it and the bonus in it.
 * - `pending`: how many referrals of this player are currently still playing towards completion.
 * - `online_active`: how many visible online players currently have an open referral (respects staff vanish for the viewer).
 * - `position`, `position_<period>`: their place on the leaderboard of all time or of a period; empty when they are not on it.
 * - `count_<period>`: the referrals they completed in that period (an admin's bonus has no time, so it is only in the total of all time).
 * - `playtime`, `playtime_formatted`: the active seconds their own referral has, and the same in words.
 * - `required`, `required_formatted`: the active seconds a referral needs.
 * - `progress`: percent of it done (`0` when not referred or removed, `100` when complete).
 * - `top_<n>_name`, `top_<n>_count`, `top_<n>_position`: place n (from 1) of the leaderboard.
 * - `top_<period>_<n>_name`, `_count`, `_position`: the same for a period.
 */
class ReferExpansion(private val runtime: ReferRuntime, private val version: String) : PlaceholderExpansion() {
    constructor(plugin: XaliRefer) : this(plugin, plugin.pluginMeta.version)

    override fun getIdentifier() = "xrefer"
    override fun getAuthor() = "audizian"
    override fun getVersion() = version
    override fun persist() = true

    override fun onRequest(player: OfflinePlayer?, params: String): String? {
        val service = runtime.service
        val key = params.lowercase()
        if (key.startsWith("top_")) return top(key.removePrefix("top_"))
        if (key == "required" || key == "required_formatted") {
            val seconds = runtime.config.data.playtime.requirement().inWholeSeconds
            return if (key == "required") seconds.toString() else service.words(seconds)
        }
        if (key == "online_active") {
            val viewer = player?.player
            return service.onlineReferralsCached(viewer, includeAll = false).size.toString()
        }

        val uuid = player?.uniqueId ?: return ""
        return when (key) {
            "address" -> player.name?.let { "$it.${runtime.config.data.domain}" }.orEmpty()
            "referrer" -> service.progressOf(uuid, player.isOnline).referrerName().orEmpty()
            "referrer_address", "referrer_ip" -> service.progressOf(uuid, player.isOnline).referrerAddress(runtime.config.data.domain)
            "status" -> service.statusOf(uuid, player.isOnline)
            "count" -> service.standingOf(uuid).total.toString()
            "count_referrals" -> service.standingOf(uuid).referrals.toString()
            "count_bonus" -> service.standingOf(uuid).bonus.toString()
            "pending" -> service.pendingCountOf(uuid).toString()
            "position" -> service.positionOf(uuid)?.toString().orEmpty()
            "playtime" -> service.progressOf(uuid, player.isOnline).seconds(service.required)?.toString().orEmpty()
            "playtime_formatted" -> service.progressOf(uuid, player.isOnline).seconds(service.required)?.let(service::words).orEmpty()
            "progress" -> service.progressOf(uuid, player.isOnline).percent(service.required)
            else -> when {
                key.startsWith("position_") -> Period.parse(key.removePrefix("position_"))?.let { service.positionOf(uuid, it)?.toString().orEmpty() }
                key.startsWith("count_") -> Period.parse(key.removePrefix("count_"))?.let { service.countIn(uuid, it).toString() }
                else -> null
            }
        }
    }

    private fun top(rest: String): String? {
        val split = Period.split(rest)
        val after = split?.rest ?: rest
        val place = after.substringBefore('_').toIntOrNull() ?: return null
        val entry = runtime.service.leaderboard(split?.period ?: Period.ALL).getOrNull(place - 1)
        return when (after.substringAfter('_', "")) {
            "name" -> entry?.standing?.name.orEmpty()
            "count" -> entry?.standing?.total?.toString().orEmpty()
            "position" -> entry?.position?.toString().orEmpty()
            else -> null
        }
    }
}
