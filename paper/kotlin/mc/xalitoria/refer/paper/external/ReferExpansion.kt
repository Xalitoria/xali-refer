package mc.xalitoria.refer.paper.external

import mc.xalitoria.refer.paper.XaliRefer
import com.xalitoria.util.time.Period
import me.clip.placeholderapi.expansion.PlaceholderExpansion
import org.bukkit.OfflinePlayer

/**
 * `%xrefer_...%`. Everything is answered from memory, never from the database, since placeholders are asked for on a
 * region thread. Per-player counts (`count`, `count_referrals`, `count_bonus`) and referral state (`referrer`,
 * `referrer_address`, `referrer_ip`, `playtime`, `playtime_formatted`, `progress`) are loaded on join, updated immediately on
 * local changes, and refreshed in the background after 15 seconds while asked for; `position` and `top_*` come from the
 * leaderboard as of its last refresh. `playtime`, `playtime_formatted`, `progress`, `referrer`, `referrer_address` and
 * `referrer_ip` of a player who is not online are empty until their first background read finishes.
 *
 * - `address`: the address to share, `<name>.<domain>`.
 * - `referrer`: the name of the player who referred this player; empty when there is none.
 * - `referrer_address`, `referrer_ip`: the referrer's address, `<referrer>.<domain>`; empty when there is none.
 * - `count`, `count_referrals`, `count_bonus`: the player's total, the completed referrals in it and the bonus in it.
 * - `position`, `position_<period>`: their place on the leaderboard of all time or of a period; empty when they are not on it.
 * - `count_<period>`: the referrals they completed in that period (an admin's bonus has no time, so it is only in the total of all time).
 * - `playtime`, `playtime_formatted`: the active seconds their own referral has, and the same in words.
 * - `required`, `required_formatted`: the active seconds a referral needs.
 * - `progress`: percent of it done (`0` when not referred or removed, `100` when complete).
 * - `top_<n>_name`, `top_<n>_count`, `top_<n>_position`: place n (from 1) of the leaderboard.
 * - `top_<period>_<n>_name`, `_count`, `_position`: the same for a period.
 *
 * A `<period>` is on the server's clock (`leaderboard.time-zone`): `day`, `week`, `month` and `year` are the current calendar day, week (by
 * `leaderboard.week-starts-on`), month and year; `rolling_day`, `rolling_week`, `rolling_month` and `rolling_year` are the last 24 hours and the
 * last 7, 30 and 365 days; `all` is all time. The calendar boards start over at midnight.
 */
class ReferExpansion(private val plugin: XaliRefer) : PlaceholderExpansion() {
    override fun getIdentifier() = "xrefer"
    override fun getAuthor() = "audizian"
    override fun getVersion() = plugin.pluginMeta.version
    override fun persist() = true

    override fun onRequest(player: OfflinePlayer?, params: String): String? {
        val service = plugin.service
        val key = params.lowercase()
        if (key.startsWith("top_")) return top(key.removePrefix("top_"))
        if (key == "required" || key == "required_formatted") {
            val seconds = plugin.config.data.playtime.requirement().inWholeSeconds
            return if (key == "required") seconds.toString() else service.words(seconds)
        }

        val uuid = player?.uniqueId ?: return ""
        return when (key) {
            "address" -> player.name?.let { "$it.${plugin.config.data.domain}" }.orEmpty()
            "referrer" -> service.progressOf(uuid, player.isOnline).referrerName().orEmpty()
            "referrer_address", "referrer_ip" -> service.progressOf(uuid, player.isOnline).referrerAddress(plugin.config.data.domain)
            "count" -> service.standingOf(uuid).total.toString()
            "count_referrals" -> service.standingOf(uuid).referrals.toString()
            "count_bonus" -> service.standingOf(uuid).bonus.toString()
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
        // `top_<n>_...` is of all time; `top_<period>_<n>_...` names the period, whose key may have an underscore (`rolling_week`).
        val split = Period.split(rest)
        val after = split?.rest ?: rest
        val place = after.substringBefore('_').toIntOrNull() ?: return null
        val entry = plugin.service.leaderboard(split?.period ?: Period.ALL).getOrNull(place - 1)
        return when (after.substringAfter('_', "")) {
            "name" -> entry?.standing?.name.orEmpty()
            "count" -> entry?.standing?.total?.toString().orEmpty()
            "position" -> entry?.position?.toString().orEmpty()
            else -> null
        }
    }
}
