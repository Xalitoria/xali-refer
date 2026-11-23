package mc.xalitoria.refer.paper.data.config

import com.charleskorn.kaml.YamlComment
import com.xalitoria.util.config.DatabaseConfig
import com.xalitoria.util.kotlin.parseDuration
import com.xalitoria.util.time.PeriodClock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Duration

@Serializable
data class MainConfig(
    val debug: Boolean = false,
    val language: String = "en-us",
    @YamlComment(
        "The address players join with to be referred: <player>.<domain>, such as audizian.xalitoria.com. The domain has to point",
        "at the proxy (or this server) like the main address does, which a wildcard DNS record does.",
    )
    val domain: String = "xalitoria.com",
    val referral: Referral = Referral(),
    @YamlComment("What a referred player has to play before the referral counts, and how that time is measured.")
    val playtime: Playtime = Playtime(),
    val completion: Completion = Completion(),
    val leaderboard: Leaderboard = Leaderboard(),
    @YamlComment(
        "Keeps the addresses players join from, so a person can review accounts that share one: /refer admin log. Alts are allowed;",
        "a reviewer can take a referral out of the count. An address is personal data, so the log is only readable with",
        "xalirefer.log, and turning this off stops recording (what is logged already stays).",
    )
    val log: Log = Log(),
    val database: DatabaseConfig = DatabaseConfig(
        tablePrefix = "xalirefer_",
        sqlite = DatabaseConfig.Sqlite("xalirefer.db"),
        mysql = DatabaseConfig.Mysql(database = "xalirefer"),
    ),
    @YamlComment(
        "Where the address a player joined with comes from. Behind Velocity, the proxy plugin (XaliRefer on Velocity) sends it,",
        "signed with the forwarding secret in Paper's config/paper-global.yml. Without a proxy, turn this off and the server reads",
        "the address from the connection itself.",
    )
    val proxy: Proxy = Proxy(),
) {
    @Serializable
    data class Referral(
        @YamlComment(
            "How long after first joining a player can still be referred, such as 1d or 12h. A player can only complete one referral.",
            "0s has no limit, which lets players who have been here for years claim a referral.",
        )
        val window: String = "1d",
        @YamlComment(
            "Whether a player is locked in to the first valid referral address they join with (the referrer must have logged in before).",
            "When true, they are told they can't switch and later referral addresses are refused. When false, joining with another",
            "valid referral address before completion switches to that referrer and overwrites the existing referral playtime with 0.",
        )
        @SerialName("lock-in")
        val lockIn: Boolean = true,
        @YamlComment(
            "Names that are addresses of the server, not players: joining with play.<domain> is no referral and says nothing.",
            "A player with one of these names can't be referred to.",
        )
        val reserved: List<String> = ["www", "play", "mc"],
    ) {
        fun window(): Duration = parseDuration("referral.window", window)
    }

    @Serializable
    data class Playtime(
        @YamlComment(
            "Time the referred player has to be active for. Units: d, h, m, s, and mixes such as 1h 30m. What counts as active (AFK",
            "time, machines) is set in XaliPlaytime's configuration, and the time is handed over at its counting.save-interval.",
        )
        val requirement: String = "2h",
    ) {
        fun requirement(): Duration = parseDuration("playtime.requirement", requirement)
    }

    @Serializable
    data class Completion(
        @YamlComment(
            "Commands the console runs when a referral is completed, for example \"lp user {referrer} permission settemp ...\" or",
            "\"eco give {referrer} 500\". Placeholders: {player}, {player_uuid} (who was referred), {referrer}, {referrer_uuid}.",
            "They run on the server the player is on when it completes.",
        )
        val commands: List<String> = [],
    )

    @Serializable
    data class Leaderboard(
        @YamlComment("How often /refer top, position and the top_* placeholders are brought up to date from the database.")
        val refresh: String = "5m",
        @YamlComment("Lines per page of /refer top and /refer list.")
        @SerialName("per-page")
        val perPage: Int = 10,
        @SerialName("time-zone")
        @YamlComment(
            "The clock the day, week, month and year of the leaderboards follow: a time zone such as Europe/Paris or America/New_York.",
            "Empty is the time zone of the server.",
        )
        val timeZone: String = "",
        @SerialName("week-starts-on")
        @YamlComment("The first day of a week of the leaderboards: monday (ISO 8601, the week number most calendars show) or sunday, saturday...")
        val weekStartsOn: String = "monday",
    ) {
        fun refresh(): Duration = parseDuration("leaderboard.refresh", refresh)

        /** The clock of the leaderboards; fails with the key named when a setting is wrong. */
        fun clock(): PeriodClock = PeriodClock.of(timeZone, weekStartsOn)
    }

    @Serializable
    data class Log(
        val enabled: Boolean = true,
    )

    @Serializable
    data class Proxy(
        val enabled: Boolean = true,
    )

    /** Fails with the key named when a time is unreadable or negative, so a typo is found when the file loads. */
    fun validate() {
        referral.window()
        require(playtime.requirement() > Duration.ZERO) { "playtime.requirement must be more than 0s" }
        leaderboard.refresh()
        leaderboard.clock()
        require(leaderboard.perPage >= 1) { "leaderboard.per-page must be at least 1" }
        require(domain.isNotBlank() && !domain.startsWith('.')) { "domain must be a host name such as xalitoria.com" }
    }
}
