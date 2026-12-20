package mc.xalitoria.refer.paper.webhook

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import mc.xalitoria.refer.paper.data.config.MainConfig.Webhooks
import mc.xalitoria.refer.paper.data.config.MainConfig.Webhooks.Auth
import mc.xalitoria.refer.paper.data.config.MainConfig.Webhooks.AuthType
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Collections
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Logger
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/** Structured JSON payload sent to outgoing webhooks. */
@Serializable
data class WebhookPayload(
    val event: String,
    val timestamp: String,
    val referredUuid: String = "",
    val referredName: String = "",
    val referrerUuid: String = "",
    val referrerName: String = "",
    val detail: String = "",
    val total: Int? = null,
)

/** Result of one outgoing webhook HTTP call. */
data class WebhookReply(val status: Int, val retryAfterMillis: Long = 0L)

/** Pluggable HTTP transport for [WebhookDispatcher] so tests run without external network calls. */
fun interface WebhookTransport {
    suspend fun post(uri: URI, headers: Map<String, String>, body: String, timeoutSeconds: Int): WebhookReply
}

/** Authentication header builder and constant-time verifier shared by outgoing and incoming webhooks. */
object WebhookAuth {
    const val HEADER_SIGNATURE = "X-XaliRefer-Signature"
    const val HEADER_TIMESTAMP = "X-XaliRefer-Timestamp"
    const val SIGNING_VERSION = "v1"

    /** Computes `sha256=<lowercase hex>` over `"<timestamp>.<payload>"`. */
    fun signHmac(secret: String, timestamp: Long, payload: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal("$timestamp.$payload".toByteArray(Charsets.UTF_8))
        return "sha256=" + digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Versioned canonical signing string for incoming HTTP requests so HMAC covers the HTTP method,
     * full request target (raw path + raw query), and body.
     */
    fun canonicalRequest(method: String, target: String, body: String): String =
        "$SIGNING_VERSION\n${method.uppercase()}\n$target\n$body"

    /** Produces the HTTP headers required to authenticate an outgoing webhook request. */
    fun headersFor(auth: Auth, body: String, nowMillis: Long = System.currentTimeMillis()): Map<String, String> =
        when (auth.type) {
            NONE -> emptyMap()
            BEARER -> {
                require(auth.token.isNotBlank()) { "webhooks auth.token is required for bearer authentication" }
                mapOf("Authorization" to "Bearer ${auth.token}")
            }
            HEADER -> {
                require(auth.headerName.isNotBlank() && auth.token.isNotBlank()) {
                    "webhooks auth.header-name and auth.token are required for header authentication"
                }
                mapOf(auth.headerName to auth.token)
            }
            BASIC -> {
                require(auth.username.isNotBlank() || auth.password.isNotBlank()) {
                    "webhooks auth.username/password are required for basic authentication"
                }
                val encoded = Base64.getEncoder().encodeToString("${auth.username}:${auth.password}".toByteArray(Charsets.UTF_8))
                mapOf("Authorization" to "Basic $encoded")
            }
            HMAC_SHA256 -> {
                require(auth.secret.isNotBlank()) { "webhooks auth.secret is required for hmac-sha256 authentication" }
                mapOf(
                    HEADER_TIMESTAMP to nowMillis.toString(),
                    HEADER_SIGNATURE to signHmac(auth.secret, nowMillis, body),
                )
            }
        }

    /**
     * Produces the HTTP headers required to call an incoming webhook endpoint ([method] + [target] + [body]).
     * For [AuthType.HMAC_SHA256], signs [canonicalRequest] under [SIGNING_VERSION].
     */
    fun headersForRequest(
        auth: Auth,
        method: String,
        target: String,
        body: String = "",
        nowMillis: Long = System.currentTimeMillis(),
    ): Map<String, String> = when (auth.type) {
        HMAC_SHA256 -> headersFor(auth, canonicalRequest(method, target, body), nowMillis)
        else -> headersFor(auth, body, nowMillis)
    }

    /**
     * Constant-time authentication verification for outgoing-style body-only signatures or non-HMAC schemes.
     * Refuses [AuthType.NONE] or blank secrets so an enabled endpoint is never accidentally unauthenticated.
     */
    fun verify(
        auth: Auth,
        headerLookup: (String) -> String?,
        body: String,
        maxSkewSeconds: Long = 300L,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean = when (auth.type) {
        NONE -> false
        BEARER -> {
            val expected = auth.token.takeIf { it.isNotBlank() } ?: return false
            val raw = headerLookup("Authorization") ?: return false
            if (!raw.startsWith("Bearer ", ignoreCase = true)) return false
            constantTimeEquals(raw.substring(7).trim(), expected)
        }
        HEADER -> {
            val header = auth.headerName.takeIf { it.isNotBlank() } ?: return false
            val expected = auth.token.takeIf { it.isNotBlank() } ?: return false
            val actual = headerLookup(header) ?: return false
            constantTimeEquals(actual.trim(), expected)
        }
        BASIC -> {
            if (auth.username.isBlank() && auth.password.isBlank()) return false
            val raw = headerLookup("Authorization") ?: return false
            if (!raw.startsWith("Basic ", ignoreCase = true)) return false
            val expected = Base64.getEncoder().encodeToString("${auth.username}:${auth.password}".toByteArray(Charsets.UTF_8))
            constantTimeEquals(raw.substring(6).trim(), expected)
        }
        HMAC_SHA256 -> {
            val secret = auth.secret.takeIf { it.isNotBlank() } ?: return false
            val rawTimestamp = headerLookup(HEADER_TIMESTAMP)?.trim() ?: return false
            if (!CANONICAL_TIMESTAMP.matches(rawTimestamp)) return false
            val timestamp = rawTimestamp.toLongOrNull() ?: return false
            val skewMs = maxSkewSeconds.coerceAtLeast(0L) * 1000L
            val diff = nowMillis - timestamp
            if (diff == Long.MIN_VALUE || abs(diff) > skewMs) return false
            val signature = headerLookup(HEADER_SIGNATURE)?.trim() ?: return false
            constantTimeEquals(signature.lowercase(), signHmac(secret, timestamp, body))
        }
    }

    private val CANONICAL_TIMESTAMP = Regex("^(?:0|[1-9][0-9]{0,18})$")
    private val seenHmacs = Collections.synchronizedMap(LinkedHashMap<String, Long>())
    private const val MAX_SEEN_HMACS = 4096

    /**
     * Constant-time authentication verification for incoming HTTP requests, binding [AuthType.HMAC_SHA256]
     * to [method], full [target] (path + query), and [body] via [canonicalRequest] with replay deduplication.
     */
    fun verifyRequest(
        auth: Auth,
        headerLookup: (String) -> String?,
        method: String,
        target: String,
        body: String,
        maxSkewSeconds: Long = 300L,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean = when (auth.type) {
        HMAC_SHA256 -> {
            if (!verify(auth, headerLookup, canonicalRequest(method, target, body), maxSkewSeconds, nowMillis)) return false
            val tsLong = headerLookup(HEADER_TIMESTAMP)?.trim()?.toLongOrNull() ?: return false
            val sig = headerLookup(HEADER_SIGNATURE)?.trim()?.lowercase().orEmpty()
            val key = "$tsLong:$sig"
            val ttlMs = maxSkewSeconds.coerceAtLeast(1L) * 2000L
            synchronized(seenHmacs) {
                val iter = seenHmacs.entries.iterator()
                while (iter.hasNext()) if (nowMillis - iter.next().value > ttlMs) iter.remove() else break
                if (seenHmacs.containsKey(key)) return false
                seenHmacs[key] = nowMillis
                while (seenHmacs.size > MAX_SEEN_HMACS) seenHmacs.remove(seenHmacs.keys.first())
            }
            true
        }
        else -> verify(auth, headerLookup, body, maxSkewSeconds, nowMillis)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
}

/** Standard JDK HttpClient transport for outgoing webhooks. */
class HttpWebhookTransport : WebhookTransport {
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    override suspend fun post(uri: URI, headers: Map<String, String>, body: String, timeoutSeconds: Int): WebhookReply {
        val builder = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(timeoutSeconds.coerceAtLeast(1).toLong()))
            .header("Content-Type", "application/json; charset=utf-8")
            .header("User-Agent", "XaliRefer")
            .POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8))
        for ([name, value] in headers) builder.header(name, value)
        val response = client.sendAsync(builder.build(), HttpResponse.BodyHandlers.discarding()).await()
        val retryAfter = if (response.statusCode() == 429) {
            parseRetryAfterMillis(response.headers().firstValue("Retry-After").orElse(null))
        } else 0L
        return WebhookReply(response.statusCode(), retryAfter)
    }

    companion object {
        /**
         * Parses both RFC 9110 forms of `Retry-After`: delay-seconds (integer/decimal) and HTTP-date (RFC 1123).
         */
        fun parseRetryAfterMillis(header: String?, nowMillis: Long = System.currentTimeMillis()): Long {
            val raw = header?.trim()?.takeIf { it.isNotEmpty() } ?: return 1_000L
            raw.toDoubleOrNull()?.let { seconds ->
                if (!seconds.isNaN() && !seconds.isInfinite()) return (seconds * 1_000.0).toLong().coerceAtLeast(0L)
            }
            return runCatching {
                val target = ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                (target - nowMillis).coerceAtLeast(0L)
            }.getOrDefault(1_000L)
        }
    }
}

/**
 * Asynchronous outgoing webhook dispatcher with bounded queue, authentication headers, Discord embed formatting,
 * RFC 9110 HTTP 429 cooldown & rate-limit respect, and exponential retry backoff.
 */
class WebhookDispatcher(
    private val config: Webhooks.Outgoing,
    private val scope: CoroutineScope,
    private val logger: Logger,
    private val transport: WebhookTransport = HttpWebhookTransport(),
    private val clock: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    private val json = Json { encodeDefaults = true }
    private val queue = Channel<WebhookPayload>(QUEUE_CAPACITY)
    private var worker: Job? = null
    private val allowedEvents: Set<String> = config.events.mapTo(HashSet()) { it.trim().lowercase() }
    private val endpointUri: URI? = parseEndpointUri(config.url, config.allowInsecureHttp)

    @Volatile
    private var cooldownUntilMillis: Long = 0L

    val active: Boolean
        get() = config.enabled && endpointUri != null

    fun start() {
        if (!config.enabled) return
        val uri = endpointUri
        if (uri == null) {
            logger.warning(
                "Outgoing webhook is enabled but webhooks.outgoing.url is invalid " +
                    "(must be a valid https:// URI with a host, or http:// when allow-insecure-http is true)"
            )
            return
        }
        worker = scope.launch(Dispatchers.IO) {
            for (payload in queue) sendWithRetry(uri, payload)
        }
    }

    fun emit(
        event: String,
        referredUuid: String = "",
        referredName: String = "",
        referrerUuid: String = "",
        referrerName: String = "",
        detail: String = "",
        total: Int? = null,
    ) {
        if (!active) return
        val normalized = event.lowercase()
        if (allowedEvents.isNotEmpty() && normalized !in allowedEvents) return
        val payload = WebhookPayload(
            event = normalized,
            timestamp = Instant.now().toString(),
            referredUuid = referredUuid,
            referredName = referredName,
            referrerUuid = referrerUuid,
            referrerName = referrerName,
            detail = detail,
            total = total,
        )
        if (queue.trySend(payload).isFailure) logger.warning("Outgoing webhook queue is full; dropped '$normalized' event")
    }

    internal fun serializeBody(payload: WebhookPayload): String = when (config.format) {
        JSON -> json.encodeToString(WebhookPayload.serializer(), payload)
        DISCORD -> buildDiscordEmbed(payload)
    }

    private fun buildDiscordEmbed(payload: WebhookPayload): String {
        val color = when (payload.event) {
            "referral_completed", "referral_restored" -> 0x57F287
            "referral_removed", "referral_reset" -> 0xED4245
            "referral_switched", "bonus_changed" -> 0xFEE75C
            "raffle_drawn" -> 0xEB459E
            else -> 0x5865F2
        }
        val title = payload.event.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
        val root = buildJsonObject {
            put("embeds", buildJsonArray {
                add(buildJsonObject {
                    put("title", "XaliRefer: $title")
                    put("color", color)
                    put("timestamp", payload.timestamp)
                    put("fields", buildJsonArray {
                        if (payload.referredName.isNotBlank() || payload.referredUuid.isNotBlank()) {
                            add(buildJsonObject {
                                put("name", "Player")
                                put("value", payload.referredName.ifBlank { payload.referredUuid })
                                put("inline", true)
                            })
                        }
                        if (payload.referrerName.isNotBlank() || payload.referrerUuid.isNotBlank()) {
                            add(buildJsonObject {
                                put("name", "Referrer")
                                put("value", payload.referrerName.ifBlank { payload.referrerUuid })
                                put("inline", true)
                            })
                        }
                        if (payload.total != null) {
                            add(buildJsonObject {
                                put("name", "Total")
                                put("value", payload.total.toString())
                                put("inline", true)
                            })
                        }
                        if (payload.detail.isNotBlank()) {
                            add(buildJsonObject {
                                put("name", "Detail")
                                put("value", payload.detail.take(1024))
                                put("inline", false)
                            })
                        }
                    })
                    putJsonObject("footer") { put("text", "XaliRefer") }
                })
            })
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    private suspend fun sendWithRetry(uri: URI, payload: WebhookPayload) {
        val nowBefore = clock()
        val cooldownRemaining = if (cooldownUntilMillis > nowBefore) cooldownUntilMillis - nowBefore else 0L
        if (cooldownRemaining > MAX_INLINE_RETRY_WAIT_MILLIS) {
            logger.warning("Outgoing webhook is rate-limited for ${cooldownRemaining / 1000L}s; dropped '${payload.event}'")
            return
        }
        if (cooldownRemaining > 0L) delay(cooldownRemaining)

        val body = serializeBody(payload)
        val attempts = config.maxRetries.coerceIn(0, 10) + 1
        var backoffMs = 500L
        for (attempt in 1..attempts) {
            val headers = try {
                WebhookAuth.headersFor(config.auth, body, clock())
            } catch (e: IllegalArgumentException) {
                logger.warning("Outgoing webhook auth misconfigured: ${e.message}")
                return
            }
            val reply = try {
                transport.post(uri, headers, body, config.timeoutSeconds)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt == attempts) {
                    logger.warning("Outgoing webhook failed after $attempts attempts (${payload.event}): ${e.message}")
                    return
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(10_000L)
                continue
            }
            when {
                reply.status in 200..299 -> return
                reply.status == 429 -> {
                    val fullRetryAfterMs = reply.retryAfterMillis.coerceAtLeast(MIN_RETRY_AFTER_MILLIS)
                    val now = clock()
                    val deadline = if (Long.MAX_VALUE - now < fullRetryAfterMs) Long.MAX_VALUE else now + fullRetryAfterMs
                    cooldownUntilMillis = maxOf(cooldownUntilMillis, deadline)
                    if (attempt < attempts && fullRetryAfterMs <= MAX_INLINE_RETRY_WAIT_MILLIS) {
                        delay(fullRetryAfterMs)
                    } else {
                        logger.warning(
                            "Outgoing webhook rate-limited (HTTP 429, retry-after=${fullRetryAfterMs}ms) for '${payload.event}'; stopping retries for this event"
                        )
                        return
                    }
                }
                reply.status in 500..599 && attempt < attempts -> {
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(10_000L)
                }
                else -> {
                    logger.warning("Outgoing webhook returned HTTP ${reply.status} for '${payload.event}'")
                    return
                }
            }
        }
    }

    override fun close() {
        queue.close()
        worker?.cancel()
    }

    companion object {
        private const val QUEUE_CAPACITY = 256
        private const val MIN_RETRY_AFTER_MILLIS = 50L
        internal const val MAX_INLINE_RETRY_WAIT_MILLIS = 60_000L

        /** Normalizes and parses an outgoing webhook URL once; requires an allowed scheme and a non-blank host. */
        fun parseEndpointUri(url: String, allowHttp: Boolean): URI? {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return null
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val schemeAllowed = scheme == "https" || (allowHttp && scheme == "http")
            if (!schemeAllowed) return null
            if (uri.host.isNullOrBlank()) return null
            return uri
        }

        fun isValidUrl(url: String, allowHttp: Boolean): Boolean = parseEndpointUri(url, allowHttp) != null
    }
}

/** Incoming authenticated webhook action DTO. */
@Serializable
data class IncomingActionRequest(
    val action: String,
    val player: String = "",
    val referrer: String = "",
    val amount: Int = 1,
    val by: String = "webhook",
)

/** Incoming webhook JSON response DTO. */
@Serializable
data class IncomingActionResponse(
    val ok: Boolean,
    val message: String,
)

/** Handler invoked by [IncomingWebhookServer] once authentication and JSON decoding succeed. */
interface IncomingWebhookHandler {
    suspend fun profile(player: String): String?
    suspend fun online(includeAll: Boolean): String
    suspend fun leaderboard(period: String, limit: Int): String
    suspend fun stats(): String
    suspend fun action(request: IncomingActionRequest): IncomingActionResponse
}

/**
 * Optional incoming authenticated HTTP/1.1 webhook server built directly on JDK's [ServerSocket].
 *
 * Refuses to start with `auth.type == NONE` or empty credentials so an enabled endpoint is always protected.
 * Enforces socket-level per-request deadlines without draining unread bodies on rejection or timeout, runs up to
 * [MAX_WORKERS] concurrent requests with a bounded queue, and binds HMAC signing to method + exact raw target + body.
 */
class IncomingWebhookServer(
    private val config: Webhooks.Incoming,
    private val handler: IncomingWebhookHandler,
    private val logger: Logger,
    private val bodyReadTimeoutMillis: Long = DEFAULT_BODY_READ_TIMEOUT_MILLIS,
) : AutoCloseable {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val running = AtomicBoolean(false)
    private val activeSockets = ConcurrentHashMap.newKeySet<Socket>()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var executor: ThreadPoolExecutor? = null

    @Volatile
    private var acceptThread: Thread? = null

    val boundPort: Int get() = serverSocket?.localPort ?: -1

    fun start(): Boolean {
        if (!config.enabled) return false
        if (!hasValidAuth(config.auth)) {
            logger.warning("Incoming webhook server is enabled but authentication is not configured (type=${config.auth.type}); refusing to start.")
            return false
        }
        val ss = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(InetAddress.getByName(config.host), config.port), SOCKET_BACKLOG)
        }
        val workerFactory = ThreadFactory { runnable ->
            Thread(runnable, "xalirefer-webhook-http").apply { isDaemon = true }
        }
        val pool = ThreadPoolExecutor(
            MAX_WORKERS,
            MAX_WORKERS,
            30L,
            TimeUnit.SECONDS,
            ArrayBlockingQueue(MAX_PENDING_REQUESTS),
            workerFactory,
            ThreadPoolExecutor.AbortPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }

        val acceptor = Thread({ acceptLoop(ss, pool) }, "xalirefer-webhook-accept").apply { isDaemon = true }
        serverSocket = ss
        executor = pool
        acceptThread = acceptor
        running.set(true)
        try {
            acceptor.start()
        } catch (e: Throwable) {
            close()
            throw e
        }
        logger.info("Incoming authenticated webhook server listening on ${config.host}:${ss.localPort} (auth=${config.auth.type})")
        return true
    }

    private fun acceptLoop(ss: ServerSocket, pool: ThreadPoolExecutor) {
        while (running.get() && !ss.isClosed) {
            val socket = try {
                ss.accept()
            } catch (_: SocketException) {
                break
            } catch (e: IOException) {
                if (!running.get() || ss.isClosed) break
                logger.warning("Incoming webhook accept error: ${e.message}")
                continue
            }
            activeSockets.add(socket)
            try {
                pool.execute { handleConnection(socket) }
            } catch (_: RejectedExecutionException) {
                activeSockets.remove(socket)
                try {
                    socket.soTimeout = WRITE_TIMEOUT_MILLIS
                    respond(socket.getOutputStream(), 503, errorJson("Server busy"))
                } catch (_: Exception) {}
                try { socket.close() } catch (_: Exception) {}
            }
        }
    }

    private fun handleConnection(socket: Socket) {
        try {
            socket.use { conn ->
                conn.tcpNoDelay = true
                val out = conn.getOutputStream()
                val input = BufferedInputStream(conn.getInputStream(), 8192)
                val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(bodyReadTimeoutMillis.coerceAtLeast(100L))
                try {
                    val requestLine = readLineLimited(input, conn, deadlineNanos, MAX_REQUEST_LINE_BYTES) ?: return
                    val parts = requestLine.split(' ')
                    if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) {
                        return respond(out, 400, errorJson("Malformed HTTP request line"))
                    }
                    val method = parts[0].uppercase()
                    val rawTarget = parts[1].substringBefore('#')
                    val headers = readHeaders(input, conn, deadlineNanos)
                    val target = if (rawTarget.startsWith('/')) rawTarget else runCatching { URI(rawTarget) }.getOrNull()?.let { uri ->
                        val p = uri.rawPath?.takeIf { it.startsWith('/') } ?: return@let null
                        uri.rawQuery?.let { "$p?$it" } ?: p
                    } ?: return respond(out, 400, errorJson("Malformed request target"))
                    val qIdx = target.indexOf('?')
                    val path = if (qIdx >= 0) target.substring(0, qIdx) else target
                    val rawQuery = if (qIdx >= 0) target.substring(qIdx + 1) else null

                    when (path) {
                        "/health" -> {
                            if (method != "GET") respond(out, 405, errorJson("Method not allowed"))
                            else respond(out, 200, """{"ok":true,"status":"ok"}""")
                        }
                        "/refer/profile" -> handleProfile(method, target, rawQuery, headers, out)
                        "/refer/online" -> handleOnline(method, target, rawQuery, headers, out)
                        "/refer/leaderboard" -> handleLeaderboard(method, target, rawQuery, headers, out)
                        "/refer/stats" -> handleStats(method, target, headers, out)
                        "/refer/action" -> handleAction(method, target, headers, input, conn, deadlineNanos, out)
                        else -> respond(out, 404, errorJson("Not found"))
                    }
                } catch (_: SocketTimeoutException) {
                    try { conn.soTimeout = WRITE_TIMEOUT_MILLIS } catch (_: Exception) {}
                    respond(out, 408, errorJson("Request body timeout"))
                } catch (_: PayloadTooLargeException) {
                    try { conn.soTimeout = WRITE_TIMEOUT_MILLIS } catch (_: Exception) {}
                    respond(out, 413, errorJson("Payload too large"))
                } catch (e: BadRequestException) {
                    try { conn.soTimeout = WRITE_TIMEOUT_MILLIS } catch (_: Exception) {}
                    respond(out, 400, errorJson(e.message ?: "Bad request"))
                } catch (_: IOException) {
                    // Client disconnected mid-request.
                }
            }
        } finally {
            activeSockets.remove(socket)
        }
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> =
        rawQuery.orEmpty().split('&')
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else {
                    val decoded = runCatching { URLDecoder.decode(part.substring(idx + 1), Charsets.UTF_8) }.getOrNull()
                        ?: throw BadRequestException("Invalid query encoding")
                    part.substring(0, idx) to decoded
                }
            }
            .toMap()

    private fun handleProfile(method: String, target: String, rawQuery: String?, headers: Map<String, List<String>>, out: OutputStream) {
        if (method != "GET") return respond(out, 405, errorJson("Method not allowed"))
        if (!authorize(method, headers, target, "")) return respond(out, 401, errorJson("Unauthorized"))
        val player = parseQuery(rawQuery)["player"]?.trim().orEmpty()
        if (player.isEmpty()) return respond(out, 400, errorJson("Missing 'player' query parameter"))
        val body = runCatching { runBlocking { handler.profile(player) } }
            .onFailure { logger.warning("Incoming webhook /refer/profile error: ${it.message}") }
            .getOrElse { return respond(out, 500, errorJson("Internal server error")) }
        if (body == null) respond(out, 404, errorJson("Player not found"))
        else respond(out, 200, body)
    }

    private fun handleOnline(method: String, target: String, rawQuery: String?, headers: Map<String, List<String>>, out: OutputStream) {
        if (method != "GET") return respond(out, 405, errorJson("Method not allowed"))
        if (!authorize(method, headers, target, "")) return respond(out, 401, errorJson("Unauthorized"))
        val includeAll = parseQuery(rawQuery)["all"]?.equals("true", ignoreCase = true) == true
        val body = runCatching { runBlocking { handler.online(includeAll) } }
            .onFailure { logger.warning("Incoming webhook /refer/online error: ${it.message}") }
            .getOrElse { return respond(out, 500, errorJson("Internal server error")) }
        respond(out, 200, body)
    }

    private fun handleLeaderboard(method: String, target: String, rawQuery: String?, headers: Map<String, List<String>>, out: OutputStream) {
        if (method != "GET") return respond(out, 405, errorJson("Method not allowed"))
        if (!authorize(method, headers, target, "")) return respond(out, 401, errorJson("Unauthorized"))
        val params = parseQuery(rawQuery)
        val period = params["period"]?.trim()?.ifEmpty { "all" } ?: "all"
        val limit = (params["limit"]?.toIntOrNull() ?: 10).coerceIn(1, 100)
        val body = runCatching { runBlocking { handler.leaderboard(period, limit) } }
            .onFailure { logger.warning("Incoming webhook /refer/leaderboard error: ${it.message}") }
            .getOrElse { return respond(out, 500, errorJson("Internal server error")) }
        respond(out, 200, body)
    }

    private fun handleStats(method: String, target: String, headers: Map<String, List<String>>, out: OutputStream) {
        if (method != "GET") return respond(out, 405, errorJson("Method not allowed"))
        if (!authorize(method, headers, target, "")) return respond(out, 401, errorJson("Unauthorized"))
        val body = runCatching { runBlocking { handler.stats() } }
            .onFailure { logger.warning("Incoming webhook /refer/stats error: ${it.message}") }
            .getOrElse { return respond(out, 500, errorJson("Internal server error")) }
        respond(out, 200, body)
    }

    private fun handleAction(
        method: String,
        target: String,
        headers: Map<String, List<String>>,
        input: InputStream,
        socket: Socket,
        deadlineNanos: Long,
        out: OutputStream,
    ) {
        if (method != "POST") return respond(out, 405, errorJson("Method not allowed"))
        // Reject non-HMAC unauthenticated requests before reading any request body bytes.
        if (config.auth.type != AuthType.HMAC_SHA256 && !authorize(method, headers, target, "")) {
            return respond(out, 401, errorJson("Unauthorized"))
        }
        val hasTransferEncoding = headers.containsKey("transfer-encoding")
        val chunked = headers["transfer-encoding"].orEmpty().any { h -> h.split(',').any { it.trim().equals("chunked", ignoreCase = true) } }
        val contentLength = parseContentLength(headers)
        if (hasTransferEncoding && (contentLength != null || !chunked)) {
            return respond(out, 400, errorJson("Conflicting or unsupported Transfer-Encoding"))
        }
        if (contentLength != null && contentLength > MAX_BODY_BYTES) return respond(out, 413, errorJson("Payload too large"))
        if (headers["expect"]?.any { it.equals("100-continue", ignoreCase = true) } == true) {
            out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
            out.flush()
        }
        val rawBytes = when {
            chunked -> readChunkedBody(input, socket, deadlineNanos)
            contentLength != null -> readFixedBody(input, socket, contentLength.toInt(), deadlineNanos)
            else -> ByteArray(0)
        }
        val body = String(rawBytes, Charsets.UTF_8)
        if (config.auth.type == AuthType.HMAC_SHA256 && !authorize(method, headers, target, body)) {
            return respond(out, 401, errorJson("Unauthorized"))
        }
        val request = try {
            json.decodeFromString(IncomingActionRequest.serializer(), body)
        } catch (e: Exception) {
            return respond(out, 400, errorJson("Invalid JSON: ${e.message}"))
        }
        val result = runCatching { runBlocking { handler.action(request) } }
            .onFailure { logger.warning("Incoming webhook /refer/action error: ${it.message}") }
            .getOrElse { return respond(out, 500, errorJson("Internal server error")) }
        respond(out, if (result.ok) 200 else 400, json.encodeToString(IncomingActionResponse.serializer(), result))
    }

    private fun readHeaders(input: InputStream, socket: Socket, deadlineNanos: Long): Map<String, List<String>> {
        val headers = LinkedHashMap<String, MutableList<String>>()
        var totalBytes = 0
        var count = 0
        while (true) {
            val line = readLineLimited(input, socket, deadlineNanos, MAX_HEADER_LINE_BYTES)
                ?: throw BadRequestException("Unexpected EOF while reading headers")
            if (line.isEmpty()) break
            count++
            totalBytes += line.length + 2
            if (count > MAX_HEADERS || totalBytes > MAX_HEADER_BYTES) throw BadRequestException("Request headers too large")
            val colon = line.indexOf(':')
            if (colon <= 0) throw BadRequestException("Malformed header")
            val name = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            headers.computeIfAbsent(name) { mutableListOf() }.add(value)
        }
        return headers
    }

    private fun parseContentLength(headers: Map<String, List<String>>): Long? {
        val values = headers["content-length"] ?: return null
        var parsed: Long? = null
        for (raw in values) {
            for (part in raw.split(',')) {
                val n = part.trim().toLongOrNull() ?: throw BadRequestException("Invalid Content-Length")
                if (n < 0L) throw BadRequestException("Invalid Content-Length")
                if (parsed != null && parsed != n) throw BadRequestException("Conflicting Content-Length")
                parsed = n
            }
        }
        return parsed
    }

    private fun readFixedBody(input: InputStream, socket: Socket, length: Int, deadlineNanos: Long): ByteArray {
        val result = ByteArray(length)
        var offset = 0
        while (offset < length) {
            applyRemainingTimeout(socket, deadlineNanos)
            val n = input.read(result, offset, length - offset)
            if (n == -1) throw BadRequestException("Truncated request body")
            offset += n
        }
        return result
    }

    private fun readChunkedBody(input: InputStream, socket: Socket, deadlineNanos: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (true) {
            val sizeLine = readLineLimited(input, socket, deadlineNanos, MAX_HEADER_LINE_BYTES)
                ?: throw BadRequestException("Truncated chunked body")
            val sizeHex = sizeLine.substringBefore(';').trim()
            val size = sizeHex.toIntOrNull(16) ?: throw BadRequestException("Invalid chunk size")
            if (size < 0) throw BadRequestException("Invalid chunk size")
            if (size == 0) {
                while (true) {
                    val trailer = readLineLimited(input, socket, deadlineNanos, MAX_HEADER_LINE_BYTES) ?: break
                    if (trailer.isEmpty()) break
                }
                return out.toByteArray()
            }
            if (size > MAX_BODY_BYTES - out.size()) throw PayloadTooLargeException()
            var remaining = size
            while (remaining > 0) {
                applyRemainingTimeout(socket, deadlineNanos)
                val n = input.read(buf, 0, minOf(buf.size, remaining))
                if (n == -1) throw BadRequestException("Truncated chunk data")
                out.write(buf, 0, n)
                remaining -= n
            }
            val crlf = readLineLimited(input, socket, deadlineNanos, 4)
            if (crlf == null || crlf.isNotEmpty()) throw BadRequestException("Malformed chunk terminator")
        }
    }

    private fun readLineLimited(input: InputStream, socket: Socket, deadlineNanos: Long, maxBytes: Int): String? {
        val bytes = ByteArrayOutputStream(128)
        while (true) {
            applyRemainingTimeout(socket, deadlineNanos)
            val b = input.read()
            if (b == -1) return if (bytes.size() == 0) null else bytes.toString(Charsets.ISO_8859_1)
            if (b == '\n'.code) {
                val raw = bytes.toByteArray()
                val len = if (raw.isNotEmpty() && raw[raw.size - 1] == '\r'.code.toByte()) raw.size - 1 else raw.size
                return String(raw, 0, len, Charsets.ISO_8859_1)
            }
            if (bytes.size() >= maxBytes) throw BadRequestException("Line exceeds limit")
            bytes.write(b)
        }
    }

    private fun applyRemainingTimeout(socket: Socket, deadlineNanos: Long) {
        val remainingNanos = deadlineNanos - System.nanoTime()
        if (remainingNanos <= 0L) throw SocketTimeoutException("Request deadline exceeded")
        socket.soTimeout = ((remainingNanos + 999_999L) / 1_000_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private fun authorize(method: String, headers: Map<String, List<String>>, target: String, body: String): Boolean =
        WebhookAuth.verifyRequest(
            auth = config.auth,
            headerLookup = { name -> headers[name.lowercase()]?.firstOrNull() },
            method = method,
            target = target,
            body = body,
            maxSkewSeconds = config.maxTimestampSkewSeconds.coerceAtLeast(1L),
        )

    private fun errorJson(message: String): String =
        json.encodeToString(IncomingActionResponse.serializer(), IncomingActionResponse(ok = false, message = message))

    private fun respond(out: OutputStream, status: Int, jsonBody: String) {
        val phrase = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            408 -> "Request Timeout"
            413 -> "Payload Too Large"
            500 -> "Internal Server Error"
            503 -> "Service Unavailable"
            else -> "Status"
        }
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(phrase).append("\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.US_ASCII)
        try {
            out.write(header)
            out.write(bytes)
            out.flush()
        } catch (_: IOException) {
            // Peer closed before reading response.
        }
    }

    override fun close() {
        running.set(false)
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        for (socket in activeSockets) try { socket.close() } catch (_: Exception) {}
        activeSockets.clear()
        executor?.shutdownNow()
        executor = null
    }

    private class PayloadTooLargeException : RuntimeException()
    private class BadRequestException(message: String) : RuntimeException(message)

    companion object {
        private const val MAX_BODY_BYTES = 65_536
        private const val MAX_REQUEST_LINE_BYTES = 4_096
        private const val MAX_HEADER_LINE_BYTES = 8_192
        private const val MAX_HEADER_BYTES = 32_768
        private const val MAX_HEADERS = 64
        private const val MAX_WORKERS = 4
        private const val MAX_PENDING_REQUESTS = 32
        private const val SOCKET_BACKLOG = 32
        private const val WRITE_TIMEOUT_MILLIS = 2_000
        private const val DEFAULT_BODY_READ_TIMEOUT_MILLIS = 5_000L

        fun hasValidAuth(auth: Auth): Boolean = when (auth.type) {
            NONE -> false
            BEARER -> auth.token.isNotBlank()
            HEADER -> auth.headerName.isNotBlank() && auth.token.isNotBlank()
            BASIC -> auth.username.isNotBlank() || auth.password.isNotBlank()
            HMAC_SHA256 -> auth.secret.isNotBlank()
        }
    }
}
