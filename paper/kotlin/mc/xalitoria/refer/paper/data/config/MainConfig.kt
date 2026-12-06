package mc.xalitoria.refer.paper.data.config

import com.charleskorn.kaml.MultiLineStringStyle
import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlComment
import com.charleskorn.kaml.YamlConfiguration
import com.xalitoria.util.config.DatabaseConfig
import com.xalitoria.util.kotlin.parseDuration
import com.xalitoria.util.redis.RedisConfig
import com.xalitoria.util.time.PeriodClock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Duration

/** Root `config.yml` model for XaliRefer. */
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
        "XaliMenu integration: registers xalirefer:* catalogs, actions, conditions, completers, and the xalirefer:completed activator,",
        "and keeps shipped menus in plugins/XaliRefer/menus (namespace xalirefer). Works without XaliMenu installed.",
    )
    val menu: Menu = Menu(),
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
    @YamlComment("Optional Redis pub/sub for cross-server cache invalidation, instant completion notifications, and shared locales.")
    val redis: RedisConfig = RedisConfig(prefix = "xalirefer"),
    @YamlComment("Optional outgoing and incoming HTTP webhooks with authentication.")
    val webhooks: Webhooks = Webhooks(),
    @YamlComment(
        "Where the address a player joined with comes from. Behind Velocity, the proxy plugin (XaliRefer on Velocity) sends it,",
        "signed with the forwarding secret in Paper's config/paper-global.yml. Without a proxy, turn this off and the server reads",
        "the address from the connection itself.",
    )
    val proxy: Proxy = Proxy(),
) {
    /** Claim window, lock-in policy, and reserved hostnames. */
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

    /** Active playtime requirement credited from XaliPlaytime. */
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

    /** Console reward commands executed when a referral completes. */
    @Serializable
    data class Completion(
        @YamlComment(
            "Commands the console runs when a referral is completed, for example \"lp user {referrer} permission settemp ...\" or",
            "\"eco give {referrer} 500\". Placeholders: {player}, {player_uuid} (who was referred), {referrer}, {referrer_uuid}.",
            "They run on the server the player is on when it completes.",
        )
        val commands: List<String> = [],
    )

    /** Leaderboard refresh interval, page size, and calendar clock settings. */
    @Serializable
    data class Leaderboard(
        @YamlComment("How often /refer top, position and the top_* placeholders are brought up to date from the database.")
        val refresh: String = "5m",
        @YamlComment("Lines per page of /refer top, /refer list, and admin listings.")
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

    /** XaliMenu referral and leaderboard menu settings. */
    @Serializable
    data class Menu(
        @YamlComment("Enable XaliMenu integration when XaliMenu is installed.")
        val enabled: Boolean = true,
        @YamlComment("Main referral menu id or name opened by /refer menu (and /refer when open-on-root is true).")
        val main: String = "xalirefer:refer",
        @YamlComment("Leaderboard menu id or name opened from the menu or /refer menu top.")
        val top: String = "xalirefer:top",
        @SerialName("open-on-root")
        @YamlComment("When true and XaliMenu is installed, running /refer with no arguments opens the menu instead of printing chat info.")
        val openOnRoot: Boolean = false,
        @SerialName("write-menus")
        @YamlComment(
            "Writes missing default menu files into plugins/XaliRefer/menus. Existing files are never overwritten unless you run",
            "/refer admin menus reset [menu].",
        )
        val writeMenus: Boolean = true,
    )

    /** Join-address logging toggle for alt review. */
    @Serializable
    data class Log(
        val enabled: Boolean = true,
    )

    /** Outgoing event webhook and incoming HTTP API settings. */
    @Serializable
    data class Webhooks(
        val outgoing: Outgoing = Outgoing(),
        val incoming: Incoming = Incoming(),
    ) {
        /** Outgoing webhook payload format. */
        @Serializable
        enum class Format {
            @SerialName("json") JSON,
            @SerialName("discord") DISCORD,
        }

        /** Supported HTTP authentication schemes for webhooks. */
        @Serializable
        enum class AuthType {
            @SerialName("none") NONE,
            @SerialName("bearer") BEARER,
            @SerialName("header") HEADER,
            @SerialName("basic") BASIC,
            @SerialName("hmac-sha256") HMAC_SHA256,
        }

        /** Credentials and method used to authenticate outgoing or incoming webhook requests. */
        @Serializable
        data class Auth(
            @YamlComment("Authentication method: none, bearer, header, basic, or hmac-sha256.")
            val type: AuthType = AuthType.NONE,
            @YamlComment("Token used for bearer or header auth.")
            val token: String = "",
            @SerialName("header-name")
            @YamlComment("Header name used when type is header (e.g. X-API-Key).")
            val headerName: String = "X-API-Key",
            @YamlComment("Username for basic auth.")
            val username: String = "",
            @YamlComment("Password for basic auth.")
            val password: String = "",
            @YamlComment("Shared signing secret for hmac-sha256 (sends X-XaliRefer-Timestamp and X-XaliRefer-Signature: sha256=<hex>).")
            val secret: String = "",
        ) {
            override fun toString(): String = "Auth(type=$type, headerName=$headerName)"
        }

        /** Outgoing webhook target, retry, and event filter settings. */
        @Serializable
        data class Outgoing(
            val enabled: Boolean = false,
            @YamlComment("Destination HTTPS URL (or Discord webhook URL when format is discord).")
            val url: String = "",
            @SerialName("allow-insecure-http")
            @YamlComment("Allow plain http:// URLs (for local/internal services only).")
            val allowInsecureHttp: Boolean = false,
            @YamlComment("Payload format: json (structured event payload) or discord (embed message).")
            val format: Format = Format.JSON,
            val auth: Auth = Auth(),
            @YamlComment("Event types to send (empty sends all): referral_claimed, referral_switched, referral_completed, referral_removed, referral_restored, referral_reset, bonus_changed, raffle_drawn.")
            val events: List<String> = [],
            @SerialName("timeout-seconds")
            val timeoutSeconds: Int = 10,
            @SerialName("max-retries")
            val maxRetries: Int = 3,
        )

        /** Incoming HTTP listener bind address, auth, and replay-window settings. */
        @Serializable
        data class Incoming(
            val enabled: Boolean = false,
            @YamlComment("Interface to bind. Keep 127.0.0.1 unless behind a reverse proxy or firewall.")
            val host: String = "127.0.0.1",
            val port: Int = 8194,
            @YamlComment("Required authentication for incoming requests: bearer, header, basic, or hmac-sha256 (none is refused when enabled).")
            val auth: Auth = Auth(type = AuthType.BEARER),
            @SerialName("max-timestamp-skew-seconds")
            @YamlComment("Maximum clock skew accepted for hmac-sha256 X-XaliRefer-Timestamp headers.")
            val maxTimestampSkewSeconds: Long = 300,
        )
    }

    /** Signed Velocity join-address forwarding settings. */
    @Serializable
    data class Proxy(
        val enabled: Boolean = true,
    )

    /** Fails with the key named when a setting is unreadable or out of range, so a typo is found when the file loads. */
    fun validate() {
        referral.window()
        require(playtime.requirement() > Duration.ZERO) { "playtime.requirement must be more than 0s" }
        require(leaderboard.refresh() > Duration.ZERO) { "leaderboard.refresh must be more than 0s" }
        leaderboard.clock()
        require(leaderboard.perPage >= 1) { "leaderboard.per-page must be at least 1" }
        require(domain.isNotBlank() && !domain.startsWith('.')) { "domain must be a host name such as xalitoria.com" }
        require(redis.port in 1..65535) { "redis.port must be between 1 and 65535" }
        require(redis.prefix.isNotBlank()) { "redis.prefix must not be blank" }
        require(webhooks.outgoing.timeoutSeconds >= 1) { "webhooks.outgoing.timeout-seconds must be at least 1" }
        require(webhooks.outgoing.maxRetries in 0..10) { "webhooks.outgoing.max-retries must be between 0 and 10" }
        require(webhooks.incoming.port in 1..65535) { "webhooks.incoming.port must be between 1 and 65535" }
        require(webhooks.incoming.maxTimestampSkewSeconds >= 1) { "webhooks.incoming.max-timestamp-skew-seconds must be at least 1" }
    }

    companion object {
        /** YAML codec without column-80 scalar wrapping. */
        val YAML: Yaml = Yaml(
            configuration = YamlConfiguration(
                strictMode = false,
                encodeDefaults = true,
                breakScalarsAt = Int.MAX_VALUE,
                multiLineStringStyle = MultiLineStringStyle.Literal,
            ),
        )
    }
}
