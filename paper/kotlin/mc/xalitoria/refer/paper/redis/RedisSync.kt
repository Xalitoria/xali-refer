package mc.xalitoria.refer.paper.redis

import com.xalitoria.util.redis.Assigned
import com.xalitoria.util.redis.RedisConfig
import com.xalitoria.util.redis.RedisLink
import com.xalitoria.util.redis.RedisLog
import com.xalitoria.util.redis.VersionedHash
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/** Cross-server referral mutation broadcast over Redis pub/sub (`<prefix>:events`). */
@Serializable
data class RedisReferEvent(
    val origin: String,
    val kind: String,
    val referredUuid: String = "",
    val referredName: String = "",
    val referrerUuid: String = "",
    val referrerName: String = "",
    val previousReferrerUuid: String = "",
    val total: Int = 0,
) {
    companion object {
        const val CLAIMED = "CLAIMED"
        const val SWITCHED = "SWITCHED"
        const val COMPLETED = "COMPLETED"
        const val REMOVED = "REMOVED"
        const val RESTORED = "RESTORED"
        const val RESET = "RESET"
        const val BONUS_CHANGED = "BONUS_CHANGED"
    }
}

/**
 * Optional Redis pub/sub + newest-save-wins locale sync built on `com.xalitoria:redis` (`RedisLink` & `VersionedHash`).
 *
 * - Publishes cross-server cache invalidations, leaderboard refreshes, and instant completion notifications so a
 *   referrer online on another server is notified immediately without waiting until reconnect.
 * - Shares the language file across servers through [VersionedHash].
 */
class RedisSync(
    private val config: RedisConfig,
    private val log: RedisLog,
    private val onEvent: (RedisReferEvent) -> Unit,
    private val onLocale: (language: String, yaml: String) -> Unit,
    private val origin: String = UUID.randomUUID().toString(),
) : AutoCloseable {
    private val eventsChannel = "${config.prefix}:events"
    private val localeHash = VersionedHash("${config.prefix}:messages", "${config.prefix}:messages:changed")
    private val json = Json { ignoreUnknownKeys = true }

    private val link = RedisLink(
        config = config,
        channels = listOf(eventsChannel, localeHash.channel),
        log = log,
        threadName = "xalirefer-redis",
        whenDown = "referrals continue using the database and local cache until Redis is back",
        listener = object : RedisLink.Listener {
            override fun connected() = pullAllLocales()

            override fun message(channel: String, message: String) {
                when (channel) {
                    eventsChannel -> handleEvent(message)
                    localeHash.channel -> pullLocale(message)
                }
            }
        },
    )

    val connected: Boolean get() = link.connected

    fun start() {
        if (!config.enable) return
        link.start()
    }

    /** Publishes a referral mutation event to all other servers on the same Redis prefix. */
    fun publish(
        kind: String,
        referredUuid: UUID? = null,
        referredName: String = "",
        referrerUuid: UUID? = null,
        referrerName: String = "",
        total: Int = 0,
        previousReferrerUuid: UUID? = null,
    ) {
        val client = link.commands ?: return
        val event = RedisReferEvent(
            origin = origin,
            kind = kind,
            referredUuid = referredUuid?.toString().orEmpty(),
            referredName = referredName,
            referrerUuid = referrerUuid?.toString().orEmpty(),
            referrerName = referrerName,
            previousReferrerUuid = previousReferrerUuid?.toString().orEmpty(),
            total = total,
        )
        runCatching { client.publish(eventsChannel, json.encodeToString(RedisReferEvent.serializer(), event)) }
            .onFailure { log.warn("Failed to publish Redis referral event ($kind)", it) }
    }

    /** Offers a locale file to Redis's newest-save-wins hash; if Redis holds a newer copy, delivers it via [onLocale]. */
    fun publishLocale(language: String, yaml: String, ageMillis: Long = 0L) {
        val client = link.commands ?: return
        runCatching {
            when (val result = localeHash.assign(client, language, age = ageMillis, value = yaml)) {
                is Assigned.Taken -> log.debug("Published locale '$language' to Redis (modified=${result.modified})")
                is Assigned.Newer -> result.held?.value?.let { onLocale(language, it) }
            }
        }.onFailure { log.warn("Failed to sync locale '$language' with Redis", it) }
    }

    internal fun handleEvent(payload: String) {
        val event = runCatching { json.decodeFromString(RedisReferEvent.serializer(), payload) }
            .onFailure { log.warn("Ignored malformed Redis referral event", it) }
            .getOrNull() ?: return
        if (event.origin == origin) return
        onEvent(event)
    }

    private fun pullAllLocales() {
        val client = link.commands ?: return
        runCatching {
            for (entry in localeHash.readAll(client)) {
                val yaml = entry.value ?: continue
                onLocale(entry.key, yaml)
            }
        }.onFailure { log.warn("Failed to read shared locales from Redis", it) }
    }

    private fun pullLocale(language: String) {
        val client = link.commands ?: return
        runCatching {
            val yaml = localeHash.read(client, language)?.value ?: return
            onLocale(language, yaml)
        }.onFailure { log.warn("Failed to pull locale '$language' from Redis", it) }
    }

    override fun close() {
        link.close()
    }
}
