package mc.xalitoria.refer.paper.data.config

import com.charleskorn.kaml.YamlComment
import com.xalitoria.util.serial.message.State
import com.xalitoria.util.strings.CommandMessages
import com.xalitoria.util.strings.Heading
import com.xalitoria.util.strings.PageMeta
import com.xalitoria.util.strings.PeriodLabels
import com.xalitoria.util.strings.SafeFiller
import com.xalitoria.util.strings.TimeWords
import com.xalitoria.util.time.Period
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What every heading starts with: the same colors in every Xali plugin. */
private const val HEAD = "${Heading.PREFIX}REFER${Heading.SUFFIX}"

/** Strips characters that could break out of a quoted MiniMessage click argument such as `<click:run_command:'/{command}'>`. */
private fun sanitizeCommand(command: String): String = command.filterNot { it in "'\"\\<>\r\n" }

/**
 * Every message the plugin sends, stored in `language/<language>.yml`.
 *
 * Uses named, localized placeholders powered by `SafeFiller` / `LocalizedPlaceholders` (`{player}`, `{count|number}`,
 * `{count|plural:one,many}`, `{command}`, `{previous_page}`, `{next_page}`, etc.) so every template is self-documenting,
 * reorderable by translators, supports MiniMessage click/hover actions, and is safe against formatting injection from
 * player-supplied strings.
 */
@Serializable
data class MessageConfig(
    @YamlComment("General command responses shared across all subcommands.")
    val commands: Commands = Commands(),
    @YamlComment("/refer help output. `admin-lines` is appended automatically for admins before `footer`.")
    val help: Help = Help(),
    @YamlComment("Notifications sent to players when claiming, switching, or completing referrals.")
    val referral: Referral = Referral(),
    @YamlComment("/refer, /refer info [player], and /refer ip.")
    val info: Info = Info(),
    @YamlComment("/refer top [period] [page].")
    val top: Top = Top(),
    @YamlComment("/refer list [page] and /refer admin list <player> [page].")
    val list: ReferList = ReferList(),
    @YamlComment("Human-readable names of leaderboard periods filled into `{period}` in `top.header` and `admin.raffle-period`.")
    val periods: Periods = Periods(),
    @YamlComment("/refer admin online [all|by <referrer>] [page].")
    val online: Online = Online(),
    @YamlComment("/refer admin pending [page].")
    val pending: Pending = Pending(),
    @YamlComment("/refer admin stats.")
    val stats: Stats = Stats(),
    @YamlComment("/refer admin ... action responses.")
    val admin: Admin = Admin(),
    @YamlComment("/refer admin log ... responses.")
    val log: Log = Log(),
    @YamlComment("Duration unit words such as \"1 hour, 5 minutes\" and the separator between parts.")
    val words: TimeWords = TimeWords(separator = ", "),
) {
    /** General command, reload, and error templates. */
    @Serializable
    data class Commands(
        @SerialName("no-permission")
        val noPermission: String = CommandMessages.NO_PERMISSION,
        @SerialName("player-only")
        val playerOnly: String = CommandMessages.PLAYER_ONLY,
        @SerialName("player-not-found")
        @YamlComment("Placeholders: {player}")
        private val playerNotFound: String = CommandMessages.PLAYER_NOT_FOUND,
        @SerialName("unknown-period")
        @YamlComment("Placeholders: {period}")
        private val unknownPeriod: String = CommandMessages.UNKNOWN_PERIOD,
        val reload: String = CommandMessages.RELOAD_PASS,
        @SerialName("reload-failed")
        @YamlComment("Placeholders: {reason}")
        private val reloadFailed: String = CommandMessages.RELOAD_FAIL,
        @SerialName("menu-unavailable")
        val menuUnavailable: String = "The referral menu is unavailable (XaliMenu is not installed or menu.enabled is false).",
        @SerialName("unexpected-error")
        val unexpectedError: String = CommandMessages.UNEXPECTED_ERROR,
        @YamlComment("Shown when /<command> admin debug turns the debug log on or off.")
        val debug: State = State(CommandMessages.DEBUG_ON, CommandMessages.DEBUG_OFF),
    ) {
        fun playerNotFound(filler: SafeFiller, name: String): String = filler.fill(playerNotFound, "player" to name)
        fun unknownPeriod(filler: SafeFiller, period: String): String = filler.fill(unknownPeriod, "period" to period)
        fun reloadFailed(filler: SafeFiller, reason: String): String = filler.fill(reloadFailed, "reason" to reason)
    }

    /** `/refer help` player and admin command usage lines. */
    @Serializable
    data class Help(
        val header: String = "$HEAD ${CommandMessages.HELP_TITLE}",
        @YamlComment("Player commands. Placeholders: {label}")
        private val lines: String = """
            &d/{label} &7- your referral address and how your referrals are doing
            &d/{label} info [player] &7- the same for another player
            &d/{label} ip &7- your clickable referral address to share
            &d/{label} top [period] [page] &7- who referred the most players
            &d/{label} list [page] &7- the players you referred and how far they are
            &d/{label} menu [top] &7- open the referral menu
        """.trimIndent(),
        @SerialName("admin-lines")
        @YamlComment("Admin commands, appended below `lines` for players with xalirefer.admin. Placeholders: {label}")
        private val adminLines: String = """
            &b/{label} admin online [all|by <referrer>] [page] &7- online players currently using referrals
            &b/{label} admin pending [page] &7- open referrals across the database
            &b/{label} admin stats &7- server referral summary
            &b/{label} admin give|take <player> [amount] &7- change a player's bonus referrals
            &b/{label} admin setbonus <player> <amount> &7- set a player's bonus referrals directly
            &b/{label} admin set <player> <referrer> &7- assign or switch a player's referral
            &b/{label} admin redeem <player> &7- complete a player's referral now
            &b/{label} admin reset <player> &7- delete a player's referral record
            &b/{label} admin list <player> [page] &7- a player's referrals
            &b/{label} admin raffle [period] &7- draw a player, with a ticket for every referral
            &b/{label} admin menus reset [menu] &7- restore shipped XaliMenu files
            &b/{label} admin log player|alts <player> [page] &7- addresses a player joined from, and shared accounts
            &b/{label} admin log ip <address> [page] &7- accounts that joined from an address (quote an IPv6 one)
            &b/{label} admin log remove|restore <player> &7- take a player's referral out of the count, or put it back
            &b/{label} admin reload &7- reload configuration and language files
            &b/{label} admin debug &7- turn the debug log on or off
        """.trimIndent(),
        @YamlComment("Optional bottom line (leave empty \"\" to omit).")
        val footer: String = "",
    ) {
        fun render(filler: SafeFiller, label: String, admin: Boolean): String = buildList {
            if (header.isNotBlank()) add(filler.fill(header, "label" to label))
            if (lines.isNotBlank()) add(filler.fill(lines, "label" to label))
            if (admin && adminLines.isNotBlank()) add(filler.fill(adminLines, "label" to label))
            if (footer.isNotBlank()) add(filler.fill(footer, "label" to label))
        }.joinToString("\n")
    }

    /** Referral claim, switch, refusal, and completion notice templates. */
    @Serializable
    data class Referral(
        @YamlComment("Placeholders: {referrer}, {requirement}")
        private val joined: String = "$HEAD You joined with {referrer}'s referral. Play for {requirement} and they get a point!",
        @SerialName("joined-locked")
        @YamlComment("Placeholders: {referrer}, {requirement}")
        private val joinedLocked: String = "$HEAD You joined with {referrer}'s referral. Play for {requirement} and they get a point! &eYou are locked in to this referral and can't switch.",
        @YamlComment("Placeholders: {referrer}, {requirement}")
        private val switched: String = "$HEAD You switched to {referrer}'s referral and your previous progress was reset. Play for {requirement} and they get a point!",
        @SerialName("unknown-referrer")
        @YamlComment("Placeholders: {referrer}")
        private val unknownReferrer: String = "&c{referrer} has not played here, so the referral doesn't count.",
        val self: String = "&cYou can't use your own referral.",
        @SerialName("too-late")
        @YamlComment("Placeholders: {window}")
        private val tooLate: String = "&cReferrals only count for players who joined in the last {window}.",
        @SerialName("already-referred")
        val alreadyReferred: String = "&cYou have been referred already.",
        @SerialName("already-completed")
        val alreadyCompleted: String = "&cYou have already completed a referral.",
        @YamlComment("Placeholders: {referrer}")
        private val locked: String = "&cYou are locked in to {referrer}'s referral and can't switch.",
        @YamlComment("Placeholders: {referrer}")
        private val completed: String = "$HEAD &aYou have redeemed &f{referrer}&a's referral!",
        @SerialName("completed-referrer")
        @YamlComment("Placeholders: {player}, {total}")
        private val completedReferrer: String = "$HEAD &f{player} &ahas redeemed your referral! You have &f{total|number}&a.",
        @SerialName("completed-while-away")
        @YamlComment("Placeholders: {count}, {players}")
        private val completedWhileAway: String = "$HEAD &aWhile you were away, &f{count|number} &a{count|plural:referral was,referrals were} redeemed: &f{players}",
    ) {
        fun joined(filler: SafeFiller, referrer: String, requirement: String): String =
            filler.fill(joined, "referrer" to referrer, "requirement" to requirement)
        fun joinedLocked(filler: SafeFiller, referrer: String, requirement: String): String =
            filler.fill(joinedLocked, "referrer" to referrer, "requirement" to requirement)
        fun switched(filler: SafeFiller, referrer: String, requirement: String): String =
            filler.fill(switched, "referrer" to referrer, "requirement" to requirement)
        fun unknownReferrer(filler: SafeFiller, name: String): String = filler.fill(unknownReferrer, "referrer" to name)
        fun tooLate(filler: SafeFiller, window: String): String = filler.fill(tooLate, "window" to window)
        fun locked(filler: SafeFiller, referrer: String): String = filler.fill(locked, "referrer" to referrer)
        fun completed(filler: SafeFiller, referrer: String): String = filler.fill(completed, "referrer" to referrer)
        fun completedReferrer(filler: SafeFiller, player: String, total: Int): String =
            filler.fill(completedReferrer, "player" to player, "total" to total)
        fun completedWhileAway(filler: SafeFiller, count: Int, players: String): String =
            filler.fill(completedWhileAway, "count" to count, "players" to players)
    }

    /** `/refer info` standing and progress templates. */
    @Serializable
    data class Info(
        @YamlComment(
            "Every line in `info` shares all player placeholders: {player}, {address}, {total}, {referrals}, {bonus},",
            "{position}, {pending}, {count} (alias for {pending}), {referrer}, {done}, {required}, {percent}, {label}, {command}.",
            "Leave any line empty \"\" to omit it.",
        )
        private val header: String = "$HEAD &d{player}",
        @YamlComment("Shown inside /refer and /refer info. Supports click/hover MiniMessage tags and all `info` placeholders.")
        private val address: String = "&dAddress: <click:copy_to_clipboard:'{address}'><hover:show_text:'&eClick to copy your referral address'>&f{address}</hover></click>",
        @SerialName("address-copy")
        @YamlComment("Shown by /refer ip and XaliMenu's xalirefer:share action. Placeholders: {address}, {player}, {label}, {command}")
        private val addressCopy: String = "$HEAD &dYour referral address: <click:copy_to_clipboard:'{address}'><hover:show_text:'&eClick to copy your referral address'>&f{address} &7(click to copy)</hover></click>",
        @YamlComment("Default placeholders: {total}, {referrals}, {bonus}")
        private val count: String = "&dReferrals: &f{total|number} &7({referrals|number} from players, {bonus|number} bonus)",
        @YamlComment("Shown when the player is on the leaderboard. Default placeholder: {position}")
        private val position: String = "&dPosition: &f#{position}",
        @SerialName("pending-count")
        @YamlComment("Shown when the player has open referrals in progress. Default placeholder: {count} (also {pending})")
        private val pendingCount: String = "&dStill playing for it: &f{count|number}",
        @YamlComment("Default placeholders: {referrer}, {done}, {required}, {percent}")
        private val progress: String = "&dYour referral by {referrer}: &f{done}&7/{required} &7({percent}%)",
        @SerialName("referral-done")
        @YamlComment("Default placeholder: {referrer}")
        private val referralDone: String = "&dYour referral by {referrer}: &aDone",
        @SerialName("referral-removed")
        private val referralRemoved: String = "&cYour referral is not being counted.",
        @SerialName("no-referral")
        private val noReferral: String = "&7No one referred you.",
        @YamlComment("Optional bottom line (leave empty \"\" to omit). Supports all `info` placeholders, {label}, and {command}.")
        private val footer: String = "",
    ) {
        /** Shared placeholder values available to every template in `info`. */
        data class Values(
            val player: String = "",
            val address: String = "",
            val total: Int = 0,
            val referrals: Int = 0,
            val bonus: Int = 0,
            val position: Int? = null,
            val pending: Int = 0,
            val referrer: String = "",
            val done: String = "",
            val required: String = "",
            val percent: Int = 0,
            val label: String = "",
            val command: String = "",
        ) {
            internal fun fill(filler: SafeFiller, template: String): String {
                if (template.isBlank()) return ""
                return filler.fillExcept(
                    template,
                    RAW_KEYS,
                    "player"    to player,
                    "address"   to address,
                    "total"     to total,
                    "referrals" to referrals,
                    "bonus"     to bonus,
                    "position"  to (position ?: ""),
                    "pending"   to pending,
                    "count"     to pending,
                    "referrer" to referrer,
                    "done"     to done,
                    "required" to required,
                    "percent"  to percent,
                    "label"   to label,
                    "command" to sanitizeCommand(command),
                )
            }

            companion object {
                private val RAW_KEYS = setOf("command")
            }
        }

        fun header(filler: SafeFiller, values: Values): String = values.fill(filler, header)
        fun header(filler: SafeFiller, player: String): String = header(filler, Values(player = player))
        fun address(filler: SafeFiller, values: Values): String = values.fill(filler, address)
        fun address(filler: SafeFiller, address: String): String = address(filler, Values(address = address))
        fun addressCopy(filler: SafeFiller, address: String, player: String = "", label: String = "", command: String = ""): String =
            Values(player = player, address = address, label = label, command = command).fill(filler, addressCopy)
        fun count(filler: SafeFiller, values: Values): String = values.fill(filler, count)
        fun position(filler: SafeFiller, values: Values): String = values.fill(filler, position)
        fun pendingCount(filler: SafeFiller, values: Values): String = values.fill(filler, pendingCount)
        fun progress(filler: SafeFiller, values: Values): String = values.fill(filler, progress)
        fun referralDone(filler: SafeFiller, values: Values): String = values.fill(filler, referralDone)
        fun referralRemoved(filler: SafeFiller, values: Values): String = values.fill(filler, referralRemoved)
        fun noReferral(filler: SafeFiller, values: Values): String = values.fill(filler, noReferral)
        fun footer(filler: SafeFiller, values: Values): String = values.fill(filler, footer)
    }

    /** `/refer top` paged leaderboard templates. */
    @Serializable
    data class Top(
        @YamlComment(
            "Placeholders: {period} (from `periods.*`), {period_key}, {label}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {elements}.",
            "For clickable page buttons, {command} is this leaderboard's command without the page, as in",
            "<click:run_command:'/{command} {previous_page}'>&c<<</click> &7{current_page}/{last_page} <click:run_command:'/{command} {next_page}'>&a>></click>",
            "(also available in `footer`, `entry`, `yours`, and `empty`).",
        )
        private val header: String = "$HEAD &dTop referrers, {period} &7({current_page}/{last_page})",
        @YamlComment("One leaderboard row. Placeholders: {position}, {player}, {count}, {referrals}, {bonus}, plus all `top.header` placeholders.")
        private val entry: String = "&d#{position} &f{player} &7- {count|number}",
        @YamlComment("Shown when the leaderboard is empty. Supports all `top.header` placeholders.")
        private val empty: String = "&7Nobody has referred anyone yet.",
        @YamlComment("Optional line showing the viewer's own rank when on the board (leave empty \"\" to omit). Placeholders: {position}, {player}, {count}, {referrals}, {bonus}, plus all `top.header` placeholders.")
        private val yours: String = "",
        @YamlComment("Optional bottom line (leave empty \"\" to omit). Supports all `top.header` placeholders, including {command} and page buttons.")
        private val footer: String = "",
    ) {
        data class Context(
            val page: PageMeta,
            val period: String,
            val periodKey: String = "",
            val label: String = "",
            val command: String = "",
        ) {
            internal fun fill(filler: SafeFiller, template: String, vararg extra: Pair<String, Any?>): String {
                if (template.isBlank()) return ""
                return filler.fillPageExcept(
                    template,
                    RAW_KEYS,
                    page,
                    command,
                    "period"     to period,
                    "period_key" to periodKey,
                    "label"      to label,
                    *extra,
                )
            }

            companion object {
                private val RAW_KEYS = setOf("period")
            }
        }

        fun header(filler: SafeFiller, context: Context): String = context.fill(filler, header)

        fun header(filler: SafeFiller, page: PageMeta, periodText: String, command: String): String =
            header(filler, Context(page, period = periodText, command = command))

        fun entry(filler: SafeFiller, position: Int, player: String, count: Int, referrals: Int, bonus: Int, context: Context): String =
            context.fill(
                filler,
                entry,
                "position"  to position,
                "player"    to player,
                "count"     to count,
                "referrals" to referrals,
                "bonus"     to bonus,
            )

        fun empty(filler: SafeFiller, context: Context): String = context.fill(filler, empty)

        fun yours(filler: SafeFiller, position: Int, player: String, count: Int, referrals: Int, bonus: Int, context: Context): String =
            context.fill(
                filler,
                yours,
                "position"  to position,
                "player"    to player,
                "count"     to count,
                "referrals" to referrals,
                "bonus"     to bonus,
            )

        fun footer(filler: SafeFiller, context: Context): String = context.fill(filler, footer)
    }

    /** `/refer list` paged referred-players templates. */
    @Serializable
    data class ReferList(
        @YamlComment(
            "Placeholders: {player}, {label}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {elements}, {command}.",
            "Use {command} with {previous_page}/{next_page} for clickable page buttons (also available in `footer`, `entry`, and `empty`).",
        )
        private val header: String = "$HEAD &d{player}'s referrals &7({current_page}/{last_page})",
        @YamlComment("Placeholders: {player}, {referrer}, {status}, plus all `list.header` placeholders.")
        private val entry: String = "  &f{player} &7- {status}",
        val done: String = "&aDone",
        @YamlComment("Placeholders: {done}, {required}, {percent}")
        private val progress: String = "&7{done}/{required}",
        val removed: String = "&cNot counted",
        @YamlComment("Supports all `list.header` placeholders.")
        private val empty: String = "&7No referrals.",
        @YamlComment("Optional bottom line (leave empty \"\" to omit). Supports all `list.header` placeholders, including {command} and page buttons.")
        private val footer: String = "",
    ) {
        data class Context(
            val player: String,
            val page: PageMeta,
            val label: String = "",
            val command: String = "",
        ) {
            internal fun fill(filler: SafeFiller, template: String, rawKeys: Set<String> = emptySet(), vararg extra: Pair<String, Any?>): String {
                if (template.isBlank()) return ""
                return filler.fillPageExcept(
                    template,
                    rawKeys,
                    page,
                    command,
                    "player"   to player,
                    "referrer" to player,
                    "label"    to label,
                    *extra,
                )
            }
        }

        fun header(filler: SafeFiller, context: Context): String = context.fill(filler, header)

        fun entry(filler: SafeFiller, player: String, status: String, context: Context): String =
            context.fill(filler, entry, rawKeys = setOf("status"), "player" to player, "status" to status)

        fun progress(filler: SafeFiller, done: String, required: String, percent: Int): String = filler.fill(
            progress,
            "done"     to done,
            "required" to required,
            "percent"  to percent,
        )

        fun empty(filler: SafeFiller, context: Context): String = context.fill(filler, empty)

        fun footer(filler: SafeFiller, context: Context): String = context.fill(filler, footer)
    }

    /** Display names for each leaderboard [com.xalitoria.util.time.Period]. */
    @Serializable
    data class Periods(
        val day: String = PeriodLabels.DAY,
        val week: String = PeriodLabels.WEEK,
        val month: String = PeriodLabels.MONTH,
        val year: String = PeriodLabels.YEAR,
        @SerialName("rolling-day")
        val rollingDay: String = PeriodLabels.ROLLING_DAY,
        @SerialName("rolling-week")
        val rollingWeek: String = PeriodLabels.ROLLING_WEEK,
        @SerialName("rolling-month")
        val rollingMonth: String = PeriodLabels.ROLLING_MONTH,
        @SerialName("rolling-year")
        val rollingYear: String = PeriodLabels.ROLLING_YEAR,
        val all: String = PeriodLabels.ALL,
    ) {
        fun of(period: Period): String = when (period) {
            DAY           -> day
            WEEK          -> week
            MONTH         -> month
            YEAR          -> year
            ROLLING_DAY   -> rollingDay
            ROLLING_WEEK  -> rollingWeek
            ROLLING_MONTH -> rollingMonth
            ROLLING_YEAR  -> rollingYear
            ALL           -> all
        }
    }

    /** `/refer admin online` paged online-referrals templates. */
    @Serializable
    data class Online(
        @YamlComment("Placeholders: {elements}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {label}, {command} (also available in `footer` and `empty`).")
        private val header: String = "$HEAD &dOnline active referrals &7({elements|number} online, {current_page}/{last_page})",
        @SerialName("all-header")
        @YamlComment("Placeholders: {elements}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {label}, {command}")
        private val allHeader: String = "$HEAD &dOnline referred players &7({elements|number} online, {current_page}/{last_page})",
        @SerialName("by-header")
        @YamlComment("Placeholders: {referrer}, {elements}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {label}, {command}")
        private val byHeader: String = "$HEAD &dOnline referrals for {referrer} &7({elements|number} online, {current_page}/{last_page})",
        @SerialName("entry-open")
        @YamlComment("Placeholders: {player}, {referrer}, {done}, {required}, {percent}, {label}, {command}")
        private val entryOpen: String = "  &f{player} &7-> &d{referrer} &7- &e{done}/{required} &7({percent}%)",
        @SerialName("entry-done")
        @YamlComment("Placeholders: {player}, {referrer}, {label}, {command}")
        private val entryDone: String = "  &f{player} &7-> &d{referrer} &7- &aDone",
        @SerialName("entry-removed")
        @YamlComment("Placeholders: {player}, {referrer}, {label}, {command}")
        private val entryRemoved: String = "  &f{player} &7-> &d{referrer} &7- &cNot counted",
        @YamlComment("Supports all `online.header` placeholders.")
        private val empty: String = "&7No online players match.",
        @YamlComment("Optional bottom line (leave empty \"\" to omit). Supports all `online.header` placeholders, including {command} and page buttons.")
        private val footer: String = "",
    ) {
        data class Context(
            val page: PageMeta,
            val label: String = "",
            val command: String = "",
            val referrer: String = "",
        ) {
            internal fun fill(filler: SafeFiller, template: String, vararg extra: Pair<String, Any?>): String {
                if (template.isBlank()) return ""
                return filler.fillPage(template, page, command, "label" to label, "referrer" to referrer, *extra)
            }
        }

        fun header(filler: SafeFiller, context: Context): String = context.fill(filler, header)
        fun allHeader(filler: SafeFiller, context: Context): String = context.fill(filler, allHeader)
        fun byHeader(filler: SafeFiller, context: Context): String = context.fill(filler, byHeader)
        fun entryOpen(filler: SafeFiller, player: String, referrer: String, done: String, required: String, percent: Int, context: Context): String =
            context.fill(
                filler,
                entryOpen,
                "player"   to player,
                "referrer" to referrer,
                "done"     to done,
                "required" to required,
                "percent"  to percent,
            )
        fun entryDone(filler: SafeFiller, player: String, referrer: String, context: Context): String =
            context.fill(filler, entryDone, "player" to player, "referrer" to referrer)
        fun entryRemoved(filler: SafeFiller, player: String, referrer: String, context: Context): String =
            context.fill(filler, entryRemoved, "player" to player, "referrer" to referrer)
        fun empty(filler: SafeFiller, context: Context): String = context.fill(filler, empty)
        fun footer(filler: SafeFiller, context: Context): String = context.fill(filler, footer)
    }

    /** `/refer admin pending` paged pending-referrals templates. */
    @Serializable
    data class Pending(
        @YamlComment("Placeholders: {elements}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {label}, {command} (also available in `footer` and `empty`).")
        private val header: String = "$HEAD &dPending referrals &7({elements|number} total, {current_page}/{last_page})",
        @YamlComment("Placeholders: {player}, {referrer}, {done}, {required}, {percent}, {label}, {command}")
        private val entry: String = "  &f{player} &7-> &d{referrer} &7- &e{done}/{required} &7({percent}%)",
        @YamlComment("Supports all `pending.header` placeholders.")
        private val empty: String = "&7There are no pending referrals.",
        @YamlComment("Optional bottom line (leave empty \"\" to omit). Supports all `pending.header` placeholders, including {command} and page buttons.")
        private val footer: String = "",
    ) {
        data class Context(
            val page: PageMeta,
            val label: String = "",
            val command: String = "",
        ) {
            internal fun fill(filler: SafeFiller, template: String, vararg extra: Pair<String, Any?>): String {
                if (template.isBlank()) return ""
                return filler.fillPage(template, page, command, "label" to label, *extra)
            }
        }

        fun header(filler: SafeFiller, context: Context): String = context.fill(filler, header)
        fun entry(filler: SafeFiller, player: String, referrer: String, done: String, required: String, percent: Int, context: Context): String =
            context.fill(
                filler,
                entry,
                "player"   to player,
                "referrer" to referrer,
                "done"     to done,
                "required" to required,
                "percent"  to percent,
            )
        fun empty(filler: SafeFiller, context: Context): String = context.fill(filler, empty)
        fun footer(filler: SafeFiller, context: Context): String = context.fill(filler, footer)
    }

    /** `/refer admin stats` summary templates. */
    @Serializable
    data class Stats(
        @YamlComment("Supports all `stats` placeholders: {players}, {total}, {referrals_total}, {completed}, {pending}, {removed}, {active}, {online_total}, {bonus}, {label}, {command}. Leave empty \"\" to omit.")
        private val header: String = "$HEAD &dReferral Statistics",
        @YamlComment("Default placeholder: {players}")
        private val players: String = "&dPlayers seen: &f{players|number}",
        @YamlComment("Default placeholders: {total}, {completed}, {pending}, {removed}")
        private val referrals: String = "&dReferrals: &f{total|number} &7(&a{completed|number} completed&7, &e{pending|number} pending&7, &c{removed|number} removed&7)",
        @YamlComment("Default placeholders: {active}, {total} (online total; {referrals_total} for all referrals)")
        private val online: String = "&dOnline active referrals: &f{active|number} &7({total|number} total online referred)",
        @YamlComment("Default placeholder: {bonus}")
        private val bonus: String = "&dNet bonus referrals: &f{bonus|number}",
        @YamlComment("Optional bottom line (leave empty \"\" to omit). Supports all `stats` placeholders, {label}, and {command}.")
        private val footer: String = "",
    ) {
        data class Values(
            val players: Long,
            val total: Long,
            val completed: Long,
            val pending: Long,
            val removed: Long,
            val activeOnline: Int,
            val totalOnline: Int,
            val bonus: Long,
            val label: String = "",
            val command: String = "",
        ) {
            internal fun fill(filler: SafeFiller, template: String, totalOverride: Number = total): String {
                if (template.isBlank()) return ""
                return filler.fillExcept(
                    template,
                    RAW_KEYS,
                    "players"         to players,
                    "total"           to totalOverride,
                    "referrals_total" to total,
                    "completed"       to completed,
                    "pending"         to pending,
                    "removed"         to removed,
                    "active"       to activeOnline,
                    "online_total" to totalOnline,
                    "bonus"        to bonus,
                    "label"   to label,
                    "command" to sanitizeCommand(command),
                )
            }

            companion object {
                private val RAW_KEYS = setOf("command")
            }
        }

        fun header(filler: SafeFiller, values: Values): String = values.fill(filler, header)
        fun players(filler: SafeFiller, values: Values): String = values.fill(filler, players)
        fun referrals(filler: SafeFiller, values: Values): String = values.fill(filler, referrals)
        fun online(filler: SafeFiller, values: Values): String = values.fill(filler, online, totalOverride = values.totalOnline)
        fun bonus(filler: SafeFiller, values: Values): String = values.fill(filler, bonus)
        fun footer(filler: SafeFiller, values: Values): String = values.fill(filler, footer)
    }

    /** Administrator bonus, set, review, reset, raffle, and menu reset templates. */
    @Serializable
    data class Admin(
        @YamlComment("Placeholders: {player}, {amount}, {bonus}, {total}")
        private val given: String = "Gave {player} {amount|number} bonus {amount|plural:referral,referrals}. They have {bonus|number} bonus ({total|number} total).",
        @YamlComment("Placeholders: {player}, {amount}, {bonus}, {total}")
        private val taken: String = "Took {amount|number} bonus {amount|plural:referral,referrals} from {player}. They have {bonus|number} bonus ({total|number} total).",
        @SerialName("bonus-set")
        @YamlComment("Placeholders: {player}, {bonus}, {total}")
        private val bonusSet: String = "Set {player}'s bonus referrals to {bonus|number} ({total|number} total).",
        @YamlComment("Placeholders: {player}")
        private val redeemed: String = "Completed the referral of {player}.",
        @SerialName("not-referred")
        @YamlComment("Placeholders: {player}")
        private val notReferred: String = "{player} has no referral to complete.",
        @SerialName("already-redeemed")
        @YamlComment("Placeholders: {player}")
        private val alreadyRedeemed: String = "{player}'s referral is complete already.",
        @SerialName("referral-removed")
        @YamlComment("Placeholders: {player}")
        private val referralRemoved: String = "{player}'s referral is removed from the count. Restore it first.",
        @YamlComment("Placeholders: {player}")
        private val raffle: String = "The winner of the raffle is {player}!",
        @SerialName("raffle-period")
        @YamlComment("Placeholders: {period}, {player}")
        private val rafflePeriod: String = "The winner of the raffle ({period}) is {player}!",
        @SerialName("no-winner")
        val noWinner: String = "No one has a referral to draw.",
        @SerialName("set-created")
        @YamlComment("Placeholders: {player}, {referrer}")
        private val setCreated: String = "Set {player}'s referrer to {referrer}.",
        @SerialName("set-switched")
        @YamlComment("Placeholders: {player}, {referrer}")
        private val setSwitched: String = "Switched {player}'s referrer to {referrer} (playtime reset to 0).",
        @SerialName("set-same")
        @YamlComment("Placeholders: {player}, {referrer}")
        private val setSame: String = "{player} is already referred by {referrer}.",
        @SerialName("set-self")
        val setSelf: String = "A player cannot be referred by themselves.",
        @SerialName("reset-done")
        @YamlComment("Placeholders: {player}")
        private val resetDone: String = "Reset {player}'s referral record.",
        @SerialName("reset-none")
        @YamlComment("Placeholders: {player}")
        private val resetNone: String = "{player} has no referral record to reset.",
        @SerialName("menus-unavailable")
        val menusUnavailable: String = CommandMessages.MENUS_UNAVAILABLE,
        @SerialName("menus-reset")
        @YamlComment("Placeholders: {menus}")
        private val menusReset: String = CommandMessages.MENUS_RESET,
        @SerialName("menus-up-to-date")
        val menusUpToDate: String = CommandMessages.MENUS_CURRENT,
        @SerialName("menus-unknown")
        @YamlComment("Placeholders: {menu}, {available}")
        private val menusUnknown: String = CommandMessages.MENUS_UNKNOWN,
    ) {
        fun given(filler: SafeFiller, player: String, amount: Int, bonus: Int, total: Int): String = filler.fill(
            given,
            "player" to player,
            "amount" to amount,
            "bonus"  to bonus,
            "total"  to total,
        )
        fun taken(filler: SafeFiller, player: String, amount: Int, bonus: Int, total: Int): String = filler.fill(
            taken,
            "player" to player,
            "amount" to amount,
            "bonus"  to bonus,
            "total"  to total,
        )
        fun bonusSet(filler: SafeFiller, player: String, bonus: Int, total: Int): String = filler.fill(
            bonusSet,
            "player" to player,
            "bonus"  to bonus,
            "total"  to total,
        )
        fun redeemed(filler: SafeFiller, player: String): String = filler.fill(redeemed, "player" to player)
        fun notReferred(filler: SafeFiller, player: String): String = filler.fill(notReferred, "player" to player)
        fun alreadyRedeemed(filler: SafeFiller, player: String): String = filler.fill(alreadyRedeemed, "player" to player)
        fun referralRemoved(filler: SafeFiller, player: String): String = filler.fill(referralRemoved, "player" to player)
        fun raffle(filler: SafeFiller, player: String): String = filler.fill(raffle, "player" to player)
        fun rafflePeriod(filler: SafeFiller, period: String, player: String): String =
            filler.fillExcept(rafflePeriod, rawKeys = setOf("period"), "period" to period, "player" to player)
        fun setCreated(filler: SafeFiller, player: String, referrer: String): String =
            filler.fill(setCreated, "player" to player, "referrer" to referrer)
        fun setSwitched(filler: SafeFiller, player: String, referrer: String): String =
            filler.fill(setSwitched, "player" to player, "referrer" to referrer)
        fun setSame(filler: SafeFiller, player: String, referrer: String): String =
            filler.fill(setSame, "player" to player, "referrer" to referrer)
        fun resetDone(filler: SafeFiller, player: String): String = filler.fill(resetDone, "player" to player)
        fun resetNone(filler: SafeFiller, player: String): String = filler.fill(resetNone, "player" to player)
        fun menusReset(filler: SafeFiller, menus: String): String = filler.fill(menusReset, "menus" to menus)
        fun menusUnknown(filler: SafeFiller, menu: String, available: String): String =
            filler.fill(menusUnknown, "menu" to menu, "available" to available)
    }

    /** `/refer admin log`. A time is written `yyyy-MM-dd HH:mm` in the server's time zone. */
    @Serializable
    data class Log(
        @SerialName("player-header")
        @YamlComment("Placeholders: {player}, {elements}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {command}")
        private val playerHeader: String = "$HEAD &d{player}'s addresses &7({current_page}/{last_page})",
        @SerialName("ip-header")
        @YamlComment("Placeholders: {address}, {elements}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {command}")
        private val ipHeader: String = "$HEAD &dAccounts on {address} &7({current_page}/{last_page})",
        @SerialName("alts-header")
        @YamlComment("Placeholders: {player}, {elements}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {command}")
        private val altsHeader: String = "$HEAD &d{player}'s alts &7({current_page}/{last_page})",
        @SerialName("player-entry")
        @YamlComment("Placeholders: {address}, {first}, {last}")
        private val playerEntry: String = "  &f{address} &7- first {first}, last {last}",
        @SerialName("account-entry")
        @YamlComment("Placeholders: {player}, {last}, {status}")
        private val accountEntry: String = "  &f{player} &7- last {last} - {status}",
        @SerialName("alt-entry")
        @YamlComment("Placeholders: {player}, {last}, {status}, {addresses}")
        private val altEntry: String = "  &f{player} &7- last {last} - {status} &7- on &f{addresses}",
        @YamlComment("Placeholders: {status}")
        private val referral: String = "&dReferral: &f{status}",
        @SerialName("status-none")
        val statusNone: String = "&7not referred",
        @SerialName("status-open")
        @YamlComment("Placeholders: {done}, {required}")
        private val statusOpen: String = "&e{done}/{required} played",
        @SerialName("status-done")
        @YamlComment("Placeholders: {time}, {played}")
        private val statusDone: String = "&acompleted {time} after {played}",
        @SerialName("status-removed")
        @YamlComment("Placeholders: {by}, {time}")
        private val statusRemoved: String = " &c[removed by {by}, {time}]",
        @YamlComment("Placeholders: {player}")
        private val removed: String = "Took {player}'s referral out of the count.",
        @YamlComment("Placeholders: {player}")
        private val restored: String = "Put {player}'s referral back in the count.",
        @SerialName("already-removed")
        @YamlComment("Placeholders: {player}")
        private val alreadyRemoved: String = "{player}'s referral is out of the count already.",
        @SerialName("not-removed")
        @YamlComment("Placeholders: {player}")
        private val notRemoved: String = "{player}'s referral is not removed.",
        @YamlComment("Supports all `log` header placeholders.")
        private val empty: String = "&7Nothing logged.",
        @SerialName("bad-address")
        @YamlComment("Placeholders: {address}")
        private val badAddress: String = "{address} is not an address.",
        val disabled: String = "&7Logging is off in the configuration, so nothing new is recorded.",
        @YamlComment("Optional bottom line (leave empty \"\" to omit). Supports all `log` header placeholders, including {command} and page buttons.")
        private val footer: String = "",
    ) {
        data class Context(
            val page: PageMeta,
            val label: String = "",
            val command: String = "",
            val player: String = "",
            val address: String = "",
        ) {
            internal fun fill(filler: SafeFiller, template: String, rawKeys: Set<String> = emptySet(), vararg extra: Pair<String, Any?>): String {
                if (template.isBlank()) return ""
                return filler.fillPageExcept(
                    template,
                    rawKeys,
                    page,
                    command,
                    "label"   to label,
                    "player"  to player,
                    "address" to address,
                    *extra,
                )
            }
        }

        fun playerHeader(filler: SafeFiller, context: Context): String = context.fill(filler, playerHeader)
        fun ipHeader(filler: SafeFiller, context: Context): String = context.fill(filler, ipHeader)
        fun altsHeader(filler: SafeFiller, context: Context): String = context.fill(filler, altsHeader)
        fun playerEntry(filler: SafeFiller, address: String, first: String, last: String, context: Context): String = context.fill(
            filler,
            playerEntry,
            extra = arrayOf(
                "address" to address,
                "first"   to first,
                "last"    to last,
            ),
        )
        fun accountEntry(filler: SafeFiller, player: String, last: String, status: String, context: Context): String = context.fill(
            filler,
            accountEntry,
            rawKeys = setOf("status"),
            "player" to player,
            "last"   to last,
            "status" to status,
        )
        fun altEntry(filler: SafeFiller, player: String, last: String, status: String, addresses: String, context: Context): String = context.fill(
            filler,
            altEntry,
            rawKeys = setOf("status"),
            "player"    to player,
            "last"      to last,
            "status"    to status,
            "addresses" to addresses,
        )
        fun referral(filler: SafeFiller, status: String, context: Context): String =
            context.fill(filler, referral, rawKeys = setOf("status"), "status" to status)
        fun empty(filler: SafeFiller, context: Context): String = context.fill(filler, empty)
        fun footer(filler: SafeFiller, context: Context): String = context.fill(filler, footer)
        fun statusOpen(filler: SafeFiller, done: String, required: String): String =
            filler.fill(statusOpen, "done" to done, "required" to required)
        fun statusDone(filler: SafeFiller, time: String, played: String): String =
            filler.fill(statusDone, "time" to time, "played" to played)
        fun statusRemoved(filler: SafeFiller, by: String, time: String): String =
            filler.fill(statusRemoved, "by" to by, "time" to time)
        fun removed(filler: SafeFiller, player: String): String = filler.fill(removed, "player" to player)
        fun restored(filler: SafeFiller, player: String): String = filler.fill(restored, "player" to player)
        fun alreadyRemoved(filler: SafeFiller, player: String): String = filler.fill(alreadyRemoved, "player" to player)
        fun notRemoved(filler: SafeFiller, player: String): String = filler.fill(notRemoved, "player" to player)
        fun badAddress(filler: SafeFiller, address: String): String = filler.fill(badAddress, "address" to address)
    }
}
