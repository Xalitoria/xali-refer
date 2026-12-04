package mc.xalitoria.refer.paper.data.config

import com.charleskorn.kaml.YamlComment
import com.xalitoria.util.message.TimeWords
import com.xalitoria.util.message.formatArgs
import com.xalitoria.util.message.verbatim
import com.xalitoria.util.serial.message.State
import com.xalitoria.util.time.Period
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What every heading starts with: the same colors in every Xali plugin. */
private const val HEAD = "{#a0a>}&lXALI{#fff<}&f&lREFER &7>"

/** Every message the plugin sends, in `language/<language>.yml`. `{0}`, `{1}`... are filled in by the plugin. */
@Serializable
data class MessageConfig(
    val commands: Commands = Commands(),
    val referral: Referral = Referral(),
    val info: Info = Info(),
    val admin: Admin = Admin(),
    val log: Log = Log(),
    @YamlComment("The units of a time such as \"1 hour 5 minutes\": the words of the language, and what goes between the parts.")
    val words: TimeWords = TimeWords(),
) {
    @Serializable
    data class Commands(
        @SerialName("no-permission")
        val noPermission: String = "You don't have permission to use this command.",
        @SerialName("player-only")
        val playerOnly: String = "You must be a player to use this command.",
        @SerialName("player-not-found")
        private val playerNotFound: String = "No player called {0} has joined.",
        @SerialName("not-a-number")
        private val notANumber: String = "{0} is not a number.",
        private val usage: String = "Usage: {0}",
        private val help: String = """
            $HEAD &dHELP
            &d/{0} &r- your referral address and how your referrals are doing
            &d/{0} &rinfo [player] &7- the same for another player
            &d/{0} &rip &7- the address to share
            &d/{0} &rtop [day|week|month|year|rolling_day|rolling_week|rolling_month|rolling_year|all] [page] &7- who referred the most players
            &d/{0} &rlist [page] &7- the players you referred and how far they are
            &d/{0} &rmenu [top] &7- open the referral menu
        """.trimIndent(),
        @SerialName("admin-help")
        private val adminHelp: String = """
            &d/{0} &radmin online [all|by <referrer>] [page] &7- online players currently using referrals
            &d/{0} &radmin pending [page] &7- open referrals across the database
            &d/{0} &radmin stats &7- server referral summary
            &d/{0} &radmin give|take <player> [amount] &7- change a player's bonus referrals
            &d/{0} &radmin setbonus <player> <amount> &7- set a player's bonus referrals directly
            &d/{0} &radmin set <player> <referrer> &7- assign or switch a player's referral
            &d/{0} &radmin redeem <player> &7- complete a player's referral now
            &d/{0} &radmin reset <player> &7- delete a player's referral record
            &d/{0} &radmin list <player> [page] &7- a player's referrals
            &d/{0} &radmin raffle [period] &7- draw a player, with a ticket for every referral
            &d/{0} &radmin menus reset [menu] &7- restore shipped XaliMenu files
            &d/{0} &radmin log player|alts <player> [page] &7- the addresses a player joined from, and the accounts sharing them
            &d/{0} &radmin log ip <address> [page] &7- the accounts that joined from an address (quote an IPv6 one)
            &d/{0} &radmin log remove|restore <player> &7- take a player's referral out of the count, or put it back
            &d/{0} &radmin reload|debug
        """.trimIndent(),
        val reload: String = "Configuration reloaded.",
        @SerialName("reload-failed")
        private val reloadFailed: String = "The configuration was not reloaded: {0}",
        @YamlComment("Said when /<command> admin debug turns the debug log on or off.")
        val debug: State = State("Debug logging is on.", "Debug logging is off."),
        @SerialName("menu-unavailable")
        val menuUnavailable: String = "The referral menu is unavailable (XaliMenu is not installed or menu.enabled is false).",
        @SerialName("unexpected-error")
        val unexpectedError: String = "An unexpected error occurred. Please try again.",
    ) {
        fun playerNotFound(name: String): String = playerNotFound.formatArgs(name.verbatim())
        fun notANumber(text: String): String = notANumber.formatArgs(text.verbatim())
        fun usage(text: String): String = usage.formatArgs(text.verbatim())
        fun help(label: String, admin: Boolean): String =
            help.formatArgs(label) + if (admin) "\n" + adminHelp.formatArgs(label) else ""
        fun reloadFailed(reason: String): String = reloadFailed.formatArgs(reason.verbatim())
    }

    @Serializable
    data class Referral(
        private val joined: String = "$HEAD You joined with {0}'s referral. Play for {1} and they get a point!",
        @SerialName("joined-locked")
        private val joinedLocked: String = "$HEAD You joined with {0}'s referral. Play for {1} and they get a point! &eYou are locked in to this referral and can't switch.",
        private val switched: String = "$HEAD You switched to {0}'s referral and your previous progress was reset. Play for {1} and they get a point!",
        @SerialName("unknown-referrer")
        private val unknownReferrer: String = "&c{0} has not played here, so the referral doesn't count.",
        val self: String = "&cYou can't use your own referral.",
        @SerialName("too-late")
        private val tooLate: String = "&cReferrals only count for players who joined in the last {0}.",
        @SerialName("already-referred")
        val alreadyReferred: String = "&cYou have been referred already.",
        @SerialName("already-completed")
        val alreadyCompleted: String = "&cYou have already completed a referral.",
        private val locked: String = "&cYou are locked in to {0}'s referral and can't switch.",
        private val completed: String = "$HEAD &aYou have redeemed &f{0}&a's referral!",
        @SerialName("completed-referrer")
        private val completedReferrer: String = "$HEAD &f{0} &ahas redeemed your referral! You have &f{1}&a.",
        @SerialName("completed-while-away")
        private val completedWhileAway: String = "$HEAD &aWhile you were away &f{0} &areferrals were redeemed: &f{1}",
    ) {
        fun joined(referrer: String, requirement: String): String = joined.formatArgs(referrer.verbatim(), requirement)
        fun joinedLocked(referrer: String, requirement: String): String = joinedLocked.formatArgs(referrer.verbatim(), requirement)
        fun switched(referrer: String, requirement: String): String = switched.formatArgs(referrer.verbatim(), requirement)
        fun unknownReferrer(name: String): String = unknownReferrer.formatArgs(name.verbatim())
        fun tooLate(window: String): String = tooLate.formatArgs(window)
        fun locked(referrer: String): String = locked.formatArgs(referrer.verbatim())
        fun completed(referrer: String): String = completed.formatArgs(referrer.verbatim())
        fun completedReferrer(player: String, total: String): String = completedReferrer.formatArgs(player.verbatim(), total)
        fun completedWhileAway(count: Int, players: String): String = completedWhileAway.formatArgs(count, players.verbatim())
    }

    @Serializable
    data class Info(
        private val header: String = "$HEAD &d{0}",
        private val address: String = "&dAddress: &f{0}",
        @SerialName("address-copy")
        private val addressCopy: String = "$HEAD &dYour referral address: &f{0} &7(click to copy)",
        @SerialName("address-copy-hover")
        val addressCopyHover: String = "&eClick to copy your referral address",
        private val count: String = "&dReferrals: &f{0} &7({1} from players, {2} bonus)",
        private val position: String = "&dPosition: &f#{0}",
        @SerialName("pending-count")
        private val pendingCount: String = "&dStill playing for it: &f{0}",
        private val progress: String = "&dYour referral by {0}: &f{1}&7/{2}",
        @SerialName("referral-done")
        private val referralDone: String = "&dYour referral by {0}: &aDone",
        @SerialName("no-referral")
        val noReferral: String = "&7No one referred you.",
        @SerialName("top-header")
        private val topHeader: String = "$HEAD &dTop referrers &7({0}/{1})",
        @SerialName("top-header-period")
        private val topHeaderPeriod: String = "$HEAD &dTop referrers, {0} &7({1}/{2})",
        @SerialName("period-day")
        val periodDay: String = "today",
        @SerialName("period-week")
        val periodWeek: String = "this week",
        @SerialName("period-month")
        val periodMonth: String = "this month",
        @SerialName("period-year")
        val periodYear: String = "this year",
        @SerialName("period-rolling-day")
        val periodRollingDay: String = "in the last 24 hours",
        @SerialName("period-rolling-week")
        val periodRollingWeek: String = "in the last 7 days",
        @SerialName("period-rolling-month")
        val periodRollingMonth: String = "in the last 30 days",
        @SerialName("period-rolling-year")
        val periodRollingYear: String = "in the last 365 days",
        @SerialName("period-all")
        val periodAll: String = "of all time",
        @SerialName("top-entry")
        private val topEntry: String = "&d#{0} &f{1} &7- {2}",
        @SerialName("top-empty")
        val topEmpty: String = "&7Nobody has referred anyone yet.",
        @SerialName("list-header")
        private val listHeader: String = "$HEAD &d{0}'s referrals &7({1}/{2})",
        @SerialName("list-entry")
        private val listEntry: String = "  &f{0} &7- {1}",
        @SerialName("list-done")
        val listDone: String = "&aDone",
        @SerialName("list-progress")
        private val listProgress: String = "&7{0}/{1}",
        @SerialName("list-removed")
        val listRemoved: String = "&cNot counted",
        @SerialName("referral-removed")
        val referralRemoved: String = "&cYour referral is not being counted.",
        @SerialName("list-empty")
        val listEmpty: String = "&7No referrals.",
    ) {
        fun header(name: String): String = header.formatArgs(name.verbatim())
        fun address(address: String): String = this.address.formatArgs(address.verbatim())
        fun addressCopy(address: String): String = addressCopy.formatArgs(address.verbatim())
        fun count(total: Int, referrals: Int, bonus: Int): String = count.formatArgs(total, referrals, bonus)
        fun position(position: Int): String = this.position.formatArgs(position)
        fun pendingCount(count: Int): String = pendingCount.formatArgs(count)
        fun progress(referrer: String, done: String, required: String): String = progress.formatArgs(referrer.verbatim(), done, required)
        fun referralDone(referrer: String): String = referralDone.formatArgs(referrer.verbatim())
        fun topHeader(page: Int, pages: Int): String = topHeader.formatArgs(page, pages)

        /** The heading of the board of [period]; all of time has [topHeader]. */
        fun topHeader(period: Period, page: Int, pages: Int): String =
            if (period == Period.ALL) topHeader(page, pages) else topHeaderPeriod.formatArgs(period(period), page, pages)

        /** How [period] is named in a heading. */
        fun period(period: Period): String = when (period) {
            Period.DAY -> periodDay
            Period.WEEK -> periodWeek
            Period.MONTH -> periodMonth
            Period.YEAR -> periodYear
            Period.ROLLING_DAY -> periodRollingDay
            Period.ROLLING_WEEK -> periodRollingWeek
            Period.ROLLING_MONTH -> periodRollingMonth
            Period.ROLLING_YEAR -> periodRollingYear
            Period.ALL -> periodAll
        }
        fun topEntry(position: Int, name: String, count: Int): String = topEntry.formatArgs(position, name.verbatim(), count)
        fun listHeader(name: String, page: Int, pages: Int): String = listHeader.formatArgs(name.verbatim(), page, pages)
        fun listEntry(name: String, status: String): String = listEntry.formatArgs(name.verbatim(), status)
        fun listProgress(done: String, required: String): String = listProgress.formatArgs(done, required)
    }

    @Serializable
    data class Admin(
        private val given: String = "&aGave {0} &f{1}&a bonus referrals. They have &f{2}&a.",
        private val taken: String = "&aTook &f{1}&a bonus referrals from {0}. They have &f{2}&a.",
        @SerialName("bonus-set")
        private val bonusSet: String = "&aSet {0}'s bonus referrals to &f{1}&a (total &f{2}&a).",
        private val redeemed: String = "&aCompleted the referral of {0}.",
        @SerialName("not-referred")
        private val notReferred: String = "&c{0} has no referral to complete.",
        @SerialName("already-redeemed")
        private val alreadyRedeemed: String = "&c{0}'s referral is complete already.",
        private val raffle: String = "&bThe winner of the raffle is &d{0}&b!",
        @SerialName("raffle-period")
        private val rafflePeriod: String = "&bThe winner of the raffle ({0}) is &d{1}&b!",
        @SerialName("referral-removed")
        private val referralRemoved: String = "&c{0}'s referral is removed from the count. Restore it first.",
        @SerialName("no-winner")
        val noWinner: String = "&cNo one has a referral to draw.",
        @SerialName("online-header")
        private val onlineHeader: String = "$HEAD &dOnline active referrals &7({2} online, {0}/{1})",
        @SerialName("online-all-header")
        private val onlineAllHeader: String = "$HEAD &dOnline referred players &7({2} online, {0}/{1})",
        @SerialName("online-by-header")
        private val onlineByHeader: String = "$HEAD &dOnline referrals for {0} &7({3} online, {1}/{2})",
        @SerialName("online-entry-open")
        private val onlineEntryOpen: String = "  &f{0} &7-> &d{1} &7- &e{2}/{3} &7({4}%)",
        @SerialName("online-entry-done")
        private val onlineEntryDone: String = "  &f{0} &7-> &d{1} &7- &aDone",
        @SerialName("online-entry-removed")
        private val onlineEntryRemoved: String = "  &f{0} &7-> &d{1} &7- &cNot counted",
        @SerialName("online-empty")
        val onlineEmpty: String = "&7No online players match.",
        @SerialName("pending-header")
        private val pendingHeader: String = "$HEAD &dPending referrals &7({2} total, {0}/{1})",
        @SerialName("pending-entry")
        private val pendingEntry: String = "  &f{0} &7-> &d{1} &7- &e{2}/{3} &7({4}%)",
        @SerialName("pending-empty")
        val pendingEmpty: String = "&7There are no pending referrals.",
        @SerialName("set-created")
        private val setCreated: String = "&aSet {0}'s referrer to &f{1}&a.",
        @SerialName("set-switched")
        private val setSwitched: String = "&aSwitched {0}'s referrer to &f{1}&a (playtime reset to 0).",
        @SerialName("set-same")
        private val setSame: String = "&c{0} is already referred by {1}.",
        @SerialName("set-self")
        val setSelf: String = "&cA player cannot be referred by themselves.",
        @SerialName("reset-done")
        private val resetDone: String = "&aReset {0}'s referral record.",
        @SerialName("reset-none")
        private val resetNone: String = "&c{0} has no referral record to reset.",
        @SerialName("stats-header")
        val statsHeader: String = "$HEAD &dReferral Statistics",
        @SerialName("stats-players")
        private val statsPlayers: String = "&dPlayers seen: &f{0}",
        @SerialName("stats-referrals")
        private val statsReferrals: String = "&dReferrals: &f{0} &7(&a{1} completed&7, &e{2} pending&7, &c{3} removed&7)",
        @SerialName("stats-online")
        private val statsOnline: String = "&dOnline active referrals: &f{0} &7({1} total online referred)",
        @SerialName("stats-bonus")
        private val statsBonus: String = "&dNet bonus referrals: &f{0}",
        @SerialName("menus-unavailable")
        val menusUnavailable: String = "&cXaliMenu is not installed or menu.enabled is false.",
        @SerialName("menus-reset")
        private val menusReset: String = "&aRestored shipped menus: &f{0} &7(previous files backed up as .conf.bak).",
        @SerialName("menus-up-to-date")
        val menusUpToDate: String = "&aShipped menus already match the defaults.",
        @SerialName("menus-unknown")
        private val menusUnknown: String = "&cUnknown shipped menu '{0}'. Available: {1}",
    ) {
        fun given(player: String, amount: Int, total: Int): String = given.formatArgs(player.verbatim(), amount, total)
        fun taken(player: String, amount: Int, total: Int): String = taken.formatArgs(player.verbatim(), amount, total)
        fun bonusSet(player: String, amount: Int, total: Int): String = bonusSet.formatArgs(player.verbatim(), amount, total)
        fun redeemed(player: String): String = redeemed.formatArgs(player.verbatim())
        fun referralRemoved(player: String): String = referralRemoved.formatArgs(player.verbatim())
        fun notReferred(player: String): String = notReferred.formatArgs(player.verbatim())
        fun alreadyRedeemed(player: String): String = alreadyRedeemed.formatArgs(player.verbatim())
        fun raffle(player: String): String = raffle.formatArgs(player.verbatim())
        fun rafflePeriod(period: String, player: String): String = rafflePeriod.formatArgs(period, player.verbatim())
        fun onlineHeader(page: Int, pages: Int, count: Int): String = onlineHeader.formatArgs(page, pages, count)
        fun onlineAllHeader(page: Int, pages: Int, count: Int): String = onlineAllHeader.formatArgs(page, pages, count)
        fun onlineByHeader(referrer: String, page: Int, pages: Int, count: Int): String =
            onlineByHeader.formatArgs(referrer.verbatim(), page, pages, count)
        fun onlineEntryOpen(player: String, referrer: String, done: String, required: String, percent: Int): String =
            onlineEntryOpen.formatArgs(player.verbatim(), referrer.verbatim(), done, required, percent)
        fun onlineEntryDone(player: String, referrer: String): String =
            onlineEntryDone.formatArgs(player.verbatim(), referrer.verbatim())
        fun onlineEntryRemoved(player: String, referrer: String): String =
            onlineEntryRemoved.formatArgs(player.verbatim(), referrer.verbatim())
        fun pendingHeader(page: Int, pages: Int, count: Long): String = pendingHeader.formatArgs(page, pages, count)
        fun pendingEntry(player: String, referrer: String, done: String, required: String, percent: Int): String =
            pendingEntry.formatArgs(player.verbatim(), referrer.verbatim(), done, required, percent)
        fun setCreated(player: String, referrer: String): String = setCreated.formatArgs(player.verbatim(), referrer.verbatim())
        fun setSwitched(player: String, referrer: String): String = setSwitched.formatArgs(player.verbatim(), referrer.verbatim())
        fun setSame(player: String, referrer: String): String = setSame.formatArgs(player.verbatim(), referrer.verbatim())
        fun resetDone(player: String): String = resetDone.formatArgs(player.verbatim())
        fun resetNone(player: String): String = resetNone.formatArgs(player.verbatim())
        fun statsPlayers(players: Long): String = statsPlayers.formatArgs(players)
        fun statsReferrals(total: Long, completed: Long, pending: Long, removed: Long): String =
            statsReferrals.formatArgs(total, completed, pending, removed)
        fun statsOnline(active: Int, total: Int): String = statsOnline.formatArgs(active, total)
        fun statsBonus(total: Long): String = statsBonus.formatArgs(total)
        fun menusReset(names: String): String = menusReset.formatArgs(names.verbatim())
        fun menusUnknown(name: String, available: String): String = menusUnknown.formatArgs(name.verbatim(), available)
    }

    /** `/refer admin log`. A time is written `yyyy-MM-dd HH:mm` in the server's time zone. */
    @Serializable
    data class Log(
        @SerialName("player-header")
        private val playerHeader: String = "$HEAD &d{0}'s addresses &7({1}/{2})",
        @SerialName("ip-header")
        private val ipHeader: String = "$HEAD &dAccounts on {0} &7({1}/{2})",
        @SerialName("alts-header")
        private val altsHeader: String = "$HEAD &d{0}'s alts &7({1}/{2})",
        @SerialName("player-entry")
        private val playerEntry: String = "  &f{0} &7- first {1}, last {2}",
        @SerialName("account-entry")
        private val accountEntry: String = "  &f{0} &7- last {1} - {2}",
        @SerialName("alt-entry")
        private val altEntry: String = "  &f{0} &7- last {1} - {2} &7- on &f{3}",
        @SerialName("referral")
        private val referral: String = "&dReferral: &f{0}",
        @SerialName("status-none")
        val statusNone: String = "&7not referred",
        @SerialName("status-open")
        private val statusOpen: String = "&e{0}/{1} played",
        @SerialName("status-done")
        private val statusDone: String = "&acompleted {0} after {1}",
        @SerialName("status-removed")
        private val statusRemoved: String = " &c[removed by {0}, {1}]",
        private val removed: String = "&aTook {0}'s referral out of the count.",
        private val restored: String = "&aPut {0}'s referral back in the count.",
        @SerialName("already-removed")
        private val alreadyRemoved: String = "&c{0}'s referral is out of the count already.",
        @SerialName("not-removed")
        private val notRemoved: String = "&c{0}'s referral is not removed.",
        val empty: String = "&7Nothing logged.",
        @SerialName("bad-address")
        private val badAddress: String = "&c{0} is not an address.",
        val disabled: String = "&7Logging is off in the configuration, so nothing new is recorded.",
    ) {
        fun playerHeader(name: String, page: Int, pages: Int): String = playerHeader.formatArgs(name.verbatim(), page, pages)
        fun ipHeader(address: String, page: Int, pages: Int): String = ipHeader.formatArgs(address.verbatim(), page, pages)
        fun altsHeader(name: String, page: Int, pages: Int): String = altsHeader.formatArgs(name.verbatim(), page, pages)
        fun playerEntry(address: String, first: String, last: String): String = playerEntry.formatArgs(address.verbatim(), first, last)
        fun accountEntry(name: String, last: String, status: String): String = accountEntry.formatArgs(name.verbatim(), last, status)
        fun altEntry(name: String, last: String, status: String, addresses: String): String =
            altEntry.formatArgs(name.verbatim(), last, status, addresses.verbatim())
        fun referral(status: String): String = referral.formatArgs(status)
        fun statusOpen(done: String, required: String): String = statusOpen.formatArgs(done, required)
        fun statusDone(time: String, played: String): String = statusDone.formatArgs(time, played)
        fun statusRemoved(by: String, time: String): String = statusRemoved.formatArgs(by.verbatim(), time)
        fun removed(player: String): String = removed.formatArgs(player.verbatim())
        fun restored(player: String): String = restored.formatArgs(player.verbatim())
        fun alreadyRemoved(player: String): String = alreadyRemoved.formatArgs(player.verbatim())
        fun notRemoved(player: String): String = notRemoved.formatArgs(player.verbatim())
        fun badAddress(text: String): String = badAddress.formatArgs(text.verbatim())
    }
}
