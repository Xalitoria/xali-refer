package mc.xalitoria.refer.paper.data.config

import com.charleskorn.kaml.YamlComment
import com.xalitoria.util.message.Pager
import com.xalitoria.util.message.SafeFiller
import com.xalitoria.util.message.TimeWords
import com.xalitoria.util.serial.message.State
import com.xalitoria.util.time.Period
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What every heading starts with: the same colors in every Xali plugin. */
private const val HEAD = "{#a0a>}&lXALI{#fff<}&f&lREFER &7>"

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
    /** Pagination metadata passed into headers so both in-memory [Pager] and SQL-paged views expose identical placeholders. */
    data class PageMeta(
        val currentPage: Int,
        val lastPage: Int,
        val perPage: Int,
        val elements: Long,
    ) {
        val previousPage: Int get() = (currentPage - 1).coerceAtLeast(1)
        val nextPage: Int get() = (currentPage + 1).coerceAtMost(lastPage)

        companion object {
            fun of(pager: Pager<*>, page: Int = pager.currentPage): PageMeta = PageMeta(
                currentPage = page.coerceIn(1, pager.totalPages),
                lastPage = pager.totalPages,
                perPage = pager.perPage,
                elements = pager.elements.size.toLong(),
            )
        }
    }

    @Serializable
    data class Commands(
        @SerialName("no-permission")
        val noPermission: String = "You don't have permission to use this command.",
        @SerialName("player-only")
        val playerOnly: String = "You must be a player to use this command.",
        @SerialName("player-not-found")
        @YamlComment("Placeholders: {player}")
        private val playerNotFound: String = "No player called {player} has joined.",
        val reload: String = "Configuration reloaded.",
        @SerialName("reload-failed")
        @YamlComment("Placeholders: {reason}")
        private val reloadFailed: String = "The configuration was not reloaded: {reason}",
        @SerialName("menu-unavailable")
        val menuUnavailable: String = "The referral menu is unavailable (XaliMenu is not installed or menu.enabled is false).",
        @SerialName("unexpected-error")
        val unexpectedError: String = "An unexpected error occurred. Please try again.",
        @YamlComment("Shown when /<command> admin debug turns the debug log on or off.")
        val debug: State = State("Debug logging is on.", "Debug logging is off."),
    ) {
        fun playerNotFound(filler: SafeFiller, name: String): String = filler.fill(playerNotFound, "player" to name)
        fun reloadFailed(filler: SafeFiller, reason: String): String = filler.fill(reloadFailed, "reason" to reason)
    }

    @Serializable
    data class Help(
        val header: String = "$HEAD &dHELP",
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

    @Serializable
    data class Info(
        @YamlComment("Placeholders: {player}")
        private val header: String = "$HEAD &d{player}",
        @YamlComment("Shown inside /refer and /refer info. Supports click/hover MiniMessage tags. Placeholders: {address}")
        private val address: String = "&dAddress: <click:copy_to_clipboard:'{address}'><hover:show_text:'&eClick to copy your referral address'>&f{address}</hover></click>",
        @SerialName("address-copy")
        @YamlComment("Shown by /refer ip and XaliMenu's xalirefer:share action. Placeholders: {address}")
        private val addressCopy: String = "$HEAD &dYour referral address: <click:copy_to_clipboard:'{address}'><hover:show_text:'&eClick to copy your referral address'>&f{address} &7(click to copy)</hover></click>",
        @YamlComment("Placeholders: {total}, {referrals}, {bonus}")
        private val count: String = "&dReferrals: &f{total|number} &7({referrals|number} from players, {bonus|number} bonus)",
        @YamlComment("Shown when the player is on the leaderboard. Placeholders: {position}")
        private val position: String = "&dPosition: &f#{position}",
        @SerialName("pending-count")
        @YamlComment("Shown when the player has open referrals in progress. Placeholders: {count}")
        private val pendingCount: String = "&dStill playing for it: &f{count|number}",
        @YamlComment("Placeholders: {referrer}, {done}, {required}, {percent}")
        private val progress: String = "&dYour referral by {referrer}: &f{done}&7/{required} &7({percent}%)",
        @SerialName("referral-done")
        @YamlComment("Placeholders: {referrer}")
        private val referralDone: String = "&dYour referral by {referrer}: &aDone",
        @SerialName("referral-removed")
        val referralRemoved: String = "&cYour referral is not being counted.",
        @SerialName("no-referral")
        val noReferral: String = "&7No one referred you.",
        @YamlComment("Optional bottom line (leave empty \"\" to omit).")
        val footer: String = "",
    ) {
        fun header(filler: SafeFiller, player: String): String = filler.fill(header, "player" to player)
        fun address(filler: SafeFiller, address: String): String = filler.fill(this.address, "address" to address)
        fun addressCopy(filler: SafeFiller, address: String): String = filler.fill(addressCopy, "address" to address)
        fun count(filler: SafeFiller, total: Int, referrals: Int, bonus: Int): String =
            filler.fill(count, "total" to total, "referrals" to referrals, "bonus" to bonus)
        fun position(filler: SafeFiller, position: Int): String = filler.fill(this.position, "position" to position)
        fun pendingCount(filler: SafeFiller, count: Int): String = filler.fill(pendingCount, "count" to count)
        fun progress(filler: SafeFiller, referrer: String, done: String, required: String, percent: Int): String =
            filler.fill(progress, "referrer" to referrer, "done" to done, "required" to required, "percent" to percent)
        fun referralDone(filler: SafeFiller, referrer: String): String = filler.fill(referralDone, "referrer" to referrer)
    }

    @Serializable
    data class Top(
        @YamlComment(
            "Placeholders: {period} (from `periods.*`), {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {elements}.",
            "For clickable page buttons, {command} is this leaderboard's command without the page, as in",
            "<click:run_command:'/{command} {previous_page}'>&c<<</click> &7{current_page}/{last_page} <click:run_command:'/{command} {next_page}'>&a>></click>",
        )
        private val header: String = "$HEAD &dTop referrers, {period} &7({current_page}/{last_page})",
        @YamlComment("One leaderboard row. Placeholders: {position}, {player}, {count}, {referrals}, {bonus}")
        private val entry: String = "&d#{position} &f{player} &7- {count|number}",
        val empty: String = "&7Nobody has referred anyone yet.",
        @YamlComment("Optional bottom line (leave empty \"\" to omit).")
        val footer: String = "",
    ) {
        fun header(filler: SafeFiller, page: PageMeta, periodText: String, command: String): String =
            fillPage(filler, header, page, command, rawKeys = setOf("period"), "period" to periodText)

        fun entry(filler: SafeFiller, position: Int, player: String, count: Int, referrals: Int, bonus: Int): String =
            filler.fill(entry, "position" to position, "player" to player, "count" to count, "referrals" to referrals, "bonus" to bonus)
    }

    @Serializable
    data class ReferList(
        @YamlComment(
            "Placeholders: {player}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {elements}, {command}.",
            "Use {command} with {previous_page}/{next_page} for clickable page buttons.",
        )
        private val header: String = "$HEAD &d{player}'s referrals &7({current_page}/{last_page})",
        @YamlComment("Placeholders: {player}, {status}")
        private val entry: String = "  &f{player} &7- {status}",
        val done: String = "&aDone",
        @YamlComment("Placeholders: {done}, {required}, {percent}")
        private val progress: String = "&7{done}/{required}",
        val removed: String = "&cNot counted",
        val empty: String = "&7No referrals.",
        @YamlComment("Optional bottom line (leave empty \"\" to omit).")
        val footer: String = "",
    ) {
        fun header(filler: SafeFiller, player: String, page: PageMeta, command: String): String =
            fillPage(filler, header, page, command, emptySet(), "player" to player)

        fun entry(filler: SafeFiller, player: String, status: String): String =
            filler.fillExcept(entry, rawKeys = setOf("status"), "player" to player, "status" to status)

        fun progress(filler: SafeFiller, done: String, required: String, percent: Int): String =
            filler.fill(progress, "done" to done, "required" to required, "percent" to percent)
    }

    @Serializable
    data class Periods(
        val day: String = "today",
        val week: String = "this week",
        val month: String = "this month",
        val year: String = "this year",
        @SerialName("rolling-day")
        val rollingDay: String = "in the last 24 hours",
        @SerialName("rolling-week")
        val rollingWeek: String = "in the last 7 days",
        @SerialName("rolling-month")
        val rollingMonth: String = "in the last 30 days",
        @SerialName("rolling-year")
        val rollingYear: String = "in the last 365 days",
        val all: String = "of all time",
    ) {
        fun of(period: Period): String = when (period) {
            Period.DAY -> day
            Period.WEEK -> week
            Period.MONTH -> month
            Period.YEAR -> year
            Period.ROLLING_DAY -> rollingDay
            Period.ROLLING_WEEK -> rollingWeek
            Period.ROLLING_MONTH -> rollingMonth
            Period.ROLLING_YEAR -> rollingYear
            Period.ALL -> all
        }
    }

    @Serializable
    data class Online(
        @YamlComment("Placeholders: {elements}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {command}")
        private val header: String = "$HEAD &dOnline active referrals &7({elements|number} online, {current_page}/{last_page})",
        @SerialName("all-header")
        @YamlComment("Placeholders: {elements}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {command}")
        private val allHeader: String = "$HEAD &dOnline referred players &7({elements|number} online, {current_page}/{last_page})",
        @SerialName("by-header")
        @YamlComment("Placeholders: {referrer}, {elements}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {command}")
        private val byHeader: String = "$HEAD &dOnline referrals for {referrer} &7({elements|number} online, {current_page}/{last_page})",
        @SerialName("entry-open")
        @YamlComment("Placeholders: {player}, {referrer}, {done}, {required}, {percent}")
        private val entryOpen: String = "  &f{player} &7-> &d{referrer} &7- &e{done}/{required} &7({percent}%)",
        @SerialName("entry-done")
        @YamlComment("Placeholders: {player}, {referrer}")
        private val entryDone: String = "  &f{player} &7-> &d{referrer} &7- &aDone",
        @SerialName("entry-removed")
        @YamlComment("Placeholders: {player}, {referrer}")
        private val entryRemoved: String = "  &f{player} &7-> &d{referrer} &7- &cNot counted",
        val empty: String = "&7No online players match.",
        @YamlComment("Optional bottom line (leave empty \"\" to omit).")
        val footer: String = "",
    ) {
        fun header(filler: SafeFiller, page: PageMeta, command: String): String = fillPage(filler, header, page, command)
        fun allHeader(filler: SafeFiller, page: PageMeta, command: String): String = fillPage(filler, allHeader, page, command)
        fun byHeader(filler: SafeFiller, referrer: String, page: PageMeta, command: String): String =
            fillPage(filler, byHeader, page, command, emptySet(), "referrer" to referrer)
        fun entryOpen(filler: SafeFiller, player: String, referrer: String, done: String, required: String, percent: Int): String =
            filler.fill(entryOpen, "player" to player, "referrer" to referrer, "done" to done, "required" to required, "percent" to percent)
        fun entryDone(filler: SafeFiller, player: String, referrer: String): String =
            filler.fill(entryDone, "player" to player, "referrer" to referrer)
        fun entryRemoved(filler: SafeFiller, player: String, referrer: String): String =
            filler.fill(entryRemoved, "player" to player, "referrer" to referrer)
    }

    @Serializable
    data class Pending(
        @YamlComment("Placeholders: {elements}, {previous_page}, {current_page}, {next_page}, {last_page}, {per_page}, {command}")
        private val header: String = "$HEAD &dPending referrals &7({elements|number} total, {current_page}/{last_page})",
        @YamlComment("Placeholders: {player}, {referrer}, {done}, {required}, {percent}")
        private val entry: String = "  &f{player} &7-> &d{referrer} &7- &e{done}/{required} &7({percent}%)",
        val empty: String = "&7There are no pending referrals.",
        @YamlComment("Optional bottom line (leave empty \"\" to omit).")
        val footer: String = "",
    ) {
        fun header(filler: SafeFiller, page: PageMeta, command: String): String = fillPage(filler, header, page, command)
        fun entry(filler: SafeFiller, player: String, referrer: String, done: String, required: String, percent: Int): String =
            filler.fill(entry, "player" to player, "referrer" to referrer, "done" to done, "required" to required, "percent" to percent)
    }

    @Serializable
    data class Stats(
        val header: String = "$HEAD &dReferral Statistics",
        @YamlComment("Placeholders: {players}")
        private val players: String = "&dPlayers seen: &f{players|number}",
        @YamlComment("Placeholders: {total}, {completed}, {pending}, {removed}")
        private val referrals: String = "&dReferrals: &f{total|number} &7(&a{completed|number} completed&7, &e{pending|number} pending&7, &c{removed|number} removed&7)",
        @YamlComment("Placeholders: {active}, {total}")
        private val online: String = "&dOnline active referrals: &f{active|number} &7({total|number} total online referred)",
        @YamlComment("Placeholders: {bonus}")
        private val bonus: String = "&dNet bonus referrals: &f{bonus|number}",
        @YamlComment("Optional bottom line (leave empty \"\" to omit).")
        val footer: String = "",
    ) {
        fun players(filler: SafeFiller, players: Long): String = filler.fill(this.players, "players" to players)
        fun referrals(filler: SafeFiller, total: Long, completed: Long, pending: Long, removed: Long): String =
            filler.fill(referrals, "total" to total, "completed" to completed, "pending" to pending, "removed" to removed)
        fun online(filler: SafeFiller, active: Int, total: Int): String = filler.fill(online, "active" to active, "total" to total)
        fun bonus(filler: SafeFiller, bonus: Long): String = filler.fill(this.bonus, "bonus" to bonus)
    }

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
        val menusUnavailable: String = "XaliMenu is not installed or menu.enabled is false.",
        @SerialName("menus-reset")
        @YamlComment("Placeholders: {menus}")
        private val menusReset: String = "Restored shipped menus: {menus} (previous files backed up as .conf.bak).",
        @SerialName("menus-up-to-date")
        val menusUpToDate: String = "Shipped menus already match the defaults.",
        @SerialName("menus-unknown")
        @YamlComment("Placeholders: {menu}, {available}")
        private val menusUnknown: String = "Unknown shipped menu '{menu}'. Available: {available}",
    ) {
        fun given(filler: SafeFiller, player: String, amount: Int, bonus: Int, total: Int): String =
            filler.fill(given, "player" to player, "amount" to amount, "bonus" to bonus, "total" to total)
        fun taken(filler: SafeFiller, player: String, amount: Int, bonus: Int, total: Int): String =
            filler.fill(taken, "player" to player, "amount" to amount, "bonus" to bonus, "total" to total)
        fun bonusSet(filler: SafeFiller, player: String, bonus: Int, total: Int): String =
            filler.fill(bonusSet, "player" to player, "bonus" to bonus, "total" to total)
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
        val empty: String = "&7Nothing logged.",
        @SerialName("bad-address")
        @YamlComment("Placeholders: {address}")
        private val badAddress: String = "{address} is not an address.",
        val disabled: String = "&7Logging is off in the configuration, so nothing new is recorded.",
        @YamlComment("Optional bottom line (leave empty \"\" to omit).")
        val footer: String = "",
    ) {
        fun playerHeader(filler: SafeFiller, player: String, page: PageMeta, command: String): String =
            fillPage(filler, playerHeader, page, command, emptySet(), "player" to player)
        fun ipHeader(filler: SafeFiller, address: String, page: PageMeta, command: String): String =
            fillPage(filler, ipHeader, page, command, emptySet(), "address" to address)
        fun altsHeader(filler: SafeFiller, player: String, page: PageMeta, command: String): String =
            fillPage(filler, altsHeader, page, command, emptySet(), "player" to player)
        fun playerEntry(filler: SafeFiller, address: String, first: String, last: String): String =
            filler.fill(playerEntry, "address" to address, "first" to first, "last" to last)
        fun accountEntry(filler: SafeFiller, player: String, last: String, status: String): String =
            filler.fillExcept(accountEntry, rawKeys = setOf("status"), "player" to player, "last" to last, "status" to status)
        fun altEntry(filler: SafeFiller, player: String, last: String, status: String, addresses: String): String =
            filler.fillExcept(altEntry, rawKeys = setOf("status"), "player" to player, "last" to last, "status" to status, "addresses" to addresses)
        fun referral(filler: SafeFiller, status: String): String =
            filler.fillExcept(referral, rawKeys = setOf("status"), "status" to status)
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

    companion object {
        private fun fillPage(
            filler: SafeFiller,
            template: String,
            page: PageMeta,
            command: String,
            rawKeys: Set<String> = emptySet(),
            vararg extra: Pair<String, Any?>,
        ): String {
            // Strip single quotes and newlines from command so it can never break out of <click:run_command:'/{command} {next_page}'>.
            val safeCommand = command.replace("'", "").replace("\n", "").replace("\r", "")
            val values = arrayOf<Pair<String, Any?>>(
                "previous_page" to page.previousPage,
                "current_page" to page.currentPage,
                "next_page" to page.nextPage,
                "last_page" to page.lastPage,
                "per_page" to page.perPage,
                "elements" to page.elements,
                "command" to safeCommand,
                *extra,
            )
            return if (rawKeys.isEmpty()) filler.fill(template, *values)
            else filler.fillExcept(template, rawKeys = rawKeys, *values)
        }
    }
}
