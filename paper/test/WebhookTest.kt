import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mc.xalitoria.refer.paper.data.config.MainConfig.Webhooks
import mc.xalitoria.refer.paper.data.config.MainConfig.Webhooks.Auth
import mc.xalitoria.refer.paper.data.config.MainConfig.Webhooks.AuthType
import mc.xalitoria.refer.paper.data.config.MainConfig.Webhooks.Format
import mc.xalitoria.refer.paper.webhook.HttpWebhookTransport
import mc.xalitoria.refer.paper.webhook.IncomingActionRequest
import mc.xalitoria.refer.paper.webhook.IncomingActionResponse
import mc.xalitoria.refer.paper.webhook.IncomingWebhookHandler
import mc.xalitoria.refer.paper.webhook.IncomingWebhookServer
import mc.xalitoria.refer.paper.webhook.WebhookAuth
import mc.xalitoria.refer.paper.webhook.WebhookDispatcher
import mc.xalitoria.refer.paper.webhook.WebhookPayload
import mc.xalitoria.refer.paper.webhook.WebhookReply
import mc.xalitoria.refer.paper.webhook.WebhookTransport
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebhookTest {
    private val logger = Logger.getLogger("WebhookTest")

    @Test
    fun `authentication supports bearer, custom header, basic, and hmac-sha256 and refuses none or tampering`() {
        val body = """{"action":"redeem","player":"Bob"}"""
        val now = 1_700_000_000_000L

        val bearer = Auth(type = AuthType.BEARER, token = "secret-token-123")
        val bearerHeaders = WebhookAuth.headersFor(bearer, body, now)
        assertEquals("Bearer secret-token-123", bearerHeaders["Authorization"])
        assertTrue(WebhookAuth.verify(bearer, bearerHeaders::get, body, nowMillis = now))
        assertFalse(WebhookAuth.verify(bearer, { "Bearer wrong" }, body, nowMillis = now))

        val header = Auth(type = AuthType.HEADER, headerName = "X-Refer-Key", token = "api-key-99")
        val customHeaders = WebhookAuth.headersFor(header, body, now)
        assertTrue(WebhookAuth.verify(header, customHeaders::get, body, nowMillis = now))
        assertFalse(WebhookAuth.verify(header, { "other" }, body, nowMillis = now))

        val basic = Auth(type = AuthType.BASIC, username = "admin", password = "pw!")
        val basicHeaders = WebhookAuth.headersFor(basic, body, now)
        assertTrue(basicHeaders["Authorization"]!!.startsWith("Basic "))
        assertTrue(WebhookAuth.verify(basic, basicHeaders::get, body, nowMillis = now))
        assertFalse(WebhookAuth.verify(basic, { "Basic d3Jvbmc6d3Jvbmc=" }, body, nowMillis = now))

        val hmac = Auth(type = AuthType.HMAC_SHA256, secret = "hmac-secret")
        val hmacHeaders = WebhookAuth.headersFor(hmac, body, now)
        assertTrue(hmacHeaders.getValue(WebhookAuth.HEADER_SIGNATURE).startsWith("sha256="))
        assertTrue(WebhookAuth.verify(hmac, hmacHeaders::get, body, maxSkewSeconds = 60, nowMillis = now + 30_000))
        assertFalse(WebhookAuth.verify(hmac, hmacHeaders::get, body, maxSkewSeconds = 60, nowMillis = now + 90_000), "expired timestamp")
        assertFalse(WebhookAuth.verify(hmac, hmacHeaders::get, """{"action":"tampered"}""", maxSkewSeconds = 60, nowMillis = now), "tampered body")

        assertFalse(WebhookAuth.verify(Auth(type = AuthType.NONE), { null }, body), "NONE is never accepted for incoming")
        assertFalse("secret-token-123" in bearer.toString(), "secret must be redacted in toString")
        assertFalse("hmac-secret" in hmac.toString(), "secret must be redacted in toString")
    }

    @Test
    fun `outgoing dispatcher signs requests, formats discord embeds, filters events, and retries 429 and 5xx`() = runBlocking<Unit> {
        val attempts = AtomicInteger()
        val received = CopyOnWriteArrayList<Pair<Map<String, String>, String>>()
        val transport = WebhookTransport { _, headers, body, _ ->
            val n = attempts.incrementAndGet()
            received.add(headers to body)
            when (n) {
                1 -> WebhookReply(429, retryAfterMillis = 50)
                2 -> WebhookReply(502)
                else -> WebhookReply(204)
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val cfg = Webhooks.Outgoing(
                enabled = true,
                url = "https://example.test/refer",
                format = Format.JSON,
                auth = Auth(type = AuthType.HMAC_SHA256, secret = "top-secret"),
                events = ["referral_completed"],
                maxRetries = 3,
            )
            WebhookDispatcher(cfg, scope, logger, transport).use { dispatcher ->
                dispatcher.start()
                // Filtered out event should never be sent.
                dispatcher.emit("referral_claimed", referredName = "Bob", referrerName = "Alice")
                dispatcher.emit("referral_completed", referredUuid = "u1", referredName = "Bob", referrerUuid = "u2", referrerName = "Alice", total = 5)
                val deadline = System.currentTimeMillis() + 5_000L
                while (attempts.get() < 3 && System.currentTimeMillis() < deadline) delay(20)
                assertEquals(3, attempts.get())
                val [headers, body] = received.last()
                assertTrue(WebhookAuth.verify(cfg.auth, headers::get, body))
                val obj = Json.parseToJsonElement(body).jsonObject
                assertEquals("referral_completed", obj["event"]?.jsonPrimitive?.content)
                assertEquals("5", obj["total"]?.jsonPrimitive?.content)
            }

            // Discord embed serialization check.
            val discordCfg = Webhooks.Outgoing(enabled = true, url = "https://discord.com/api/webhooks/1/abc", format = Format.DISCORD)
            val discordDispatcher = WebhookDispatcher(discordCfg, scope, logger, transport)
            val discordBody = discordDispatcher.serializeBody(WebhookPayload(
                event = "referral_completed",
                timestamp = Instant.now().toString(),
                referredName = "Bob",
                referrerName = "Alice",
                total = 3,
            ))
            assertTrue("\"embeds\"" in discordBody && "XaliRefer: Referral completed" in discordBody, discordBody)
            discordDispatcher.close()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `uri validation and retry-after parsing behave safely`() {
        assertEquals(URI("https://example.test/hook"), WebhookDispatcher.parseEndpointUri("  https://example.test/hook  ", allowHttp = false))
        assertNull(WebhookDispatcher.parseEndpointUri("https:///no-host", allowHttp = false))
        assertNull(WebhookDispatcher.parseEndpointUri("http://example.test/hook", allowHttp = false))
        assertNotNull(WebhookDispatcher.parseEndpointUri("http://127.0.0.1:8080/hook", allowHttp = true))

        val now = 1_700_000_000_000L
        assertEquals(120_000L, HttpWebhookTransport.parseRetryAfterMillis("120", now))
        val futureDate = DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(now + 90_000L))
        assertEquals(90_000L, HttpWebhookTransport.parseRetryAfterMillis(futureDate, now))
    }

    @Test
    fun `incoming webhook server requires auth and serves profile, online, leaderboard, stats, and action endpoints`() {
        val dummyHandler = object : IncomingWebhookHandler {
            override suspend fun profile(player: String) = if (player == "Alice") """{"name":"Alice","total":4}""" else null
            override suspend fun online(includeAll: Boolean) = """{"count":1,"all":$includeAll}"""
            override suspend fun leaderboard(period: String, limit: Int) = """{"period":"$period","limit":$limit}"""
            override suspend fun stats() = """{"players":10,"completed":5}"""
            override suspend fun action(request: IncomingActionRequest) = IncomingActionResponse(true, "did:${request.action}:${request.player}:${request.amount}")
        }

        // Refuses AuthType.NONE.
        val noAuthServer = IncomingWebhookServer(
            Webhooks.Incoming(enabled = true, host = "127.0.0.1", port = 0, auth = Auth(type = AuthType.NONE)),
            dummyHandler,
            logger,
        )
        assertFalse(noAuthServer.start())
        noAuthServer.close()

        val auth = Auth(type = AuthType.HMAC_SHA256, secret = "incoming-secret")
        IncomingWebhookServer(
            Webhooks.Incoming(enabled = true, host = "127.0.0.1", port = 0, auth = auth),
            dummyHandler,
            logger,
        ).use { server ->
            assertTrue(server.start())
            val base = "http://127.0.0.1:${server.boundPort}"
            val client = HttpClient.newHttpClient()

            // Health is public.
            val health = client.send(HttpRequest.newBuilder(URI("$base/health")).GET().build(), HttpResponse.BodyHandlers.ofString())
            assertEquals(200, health.statusCode())

            // Unauthenticated profile is rejected.
            val unauth = client.send(HttpRequest.newBuilder(URI("$base/refer/profile?player=Alice")).GET().build(), HttpResponse.BodyHandlers.ofString())
            assertEquals(401, unauth.statusCode())

            fun signedGet(target: String): HttpResponse<String> {
                val b = HttpRequest.newBuilder(URI("$base$target")).GET()
                WebhookAuth.headersForRequest(auth, "GET", target).forEach { [k, v] -> b.header(k, v) }
                return client.send(b.build(), HttpResponse.BodyHandlers.ofString())
            }

            val profileOk = signedGet("/refer/profile?player=Alice")
            assertEquals(200, profileOk.statusCode())
            assertTrue(""""total":4""" in profileOk.body())

            assertEquals(404, signedGet("/refer/profile?player=Missing").statusCode())
            assertEquals(400, signedGet("/refer/profile").statusCode())

            val onlineOk = signedGet("/refer/online?all=true")
            assertEquals(200, onlineOk.statusCode())
            assertTrue(""""all":true""" in onlineOk.body())

            val boardOk = signedGet("/refer/leaderboard?period=week&limit=5")
            assertEquals(200, boardOk.statusCode())
            assertTrue(""""period":"week"""" in boardOk.body())

            val statsOk = signedGet("/refer/stats")
            assertEquals(200, statsOk.statusCode())
            assertTrue(""""players":10""" in statsOk.body())

            val actionBody = """{"action":"give_bonus","player":"Alice","amount":3}"""
            val actionReq = HttpRequest.newBuilder(URI("$base/refer/action"))
                .POST(HttpRequest.BodyPublishers.ofString(actionBody))
            WebhookAuth.headersForRequest(auth, "POST", "/refer/action", actionBody).forEach { [k, v] -> actionReq.header(k, v) }
            val actionResp = client.send(actionReq.build(), HttpResponse.BodyHandlers.ofString())
            assertEquals(200, actionResp.statusCode())
            assertTrue("did:give_bonus:Alice:3" in actionResp.body())

            // Reusing signature on a different query target fails.
            val tampered = HttpRequest.newBuilder(URI("$base/refer/profile?player=Bob")).GET()
            WebhookAuth.headersForRequest(auth, "GET", "/refer/profile?player=Alice").forEach { [k, v] -> tampered.header(k, v) }
            assertEquals(401, client.send(tampered.build(), HttpResponse.BodyHandlers.ofString()).statusCode())
        }
    }

    @Test
    fun `stalled incoming request body times out cleanly with 408`() {
        val auth = Auth(type = AuthType.BEARER, token = "tok")
        val handler = object : IncomingWebhookHandler {
            override suspend fun profile(player: String) = null
            override suspend fun online(includeAll: Boolean) = "{}"
            override suspend fun leaderboard(period: String, limit: Int) = "{}"
            override suspend fun stats() = "{}"
            override suspend fun action(request: IncomingActionRequest) = IncomingActionResponse(true, "ok")
        }
        IncomingWebhookServer(
            Webhooks.Incoming(enabled = true, host = "127.0.0.1", port = 0, auth = auth),
            handler,
            logger,
            bodyReadTimeoutMillis = 250L,
        ).use { server ->
            assertTrue(server.start())
            Socket("127.0.0.1", server.boundPort).use { socket ->
                socket.soTimeout = 3_000
                val req = "POST /refer/action HTTP/1.1\r\nHost: localhost\r\nAuthorization: Bearer tok\r\nContent-Length: 100\r\n\r\npartial"
                socket.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().flush()
                val response = socket.getInputStream().readAllBytes().toString(Charsets.US_ASCII)
                assertTrue(response.startsWith("HTTP/1.1 408"), response)
            }
        }
    }

    @Test
    fun `canonical hmac timestamps block leading-zero replay bypass and conflicting TE plus CL is rejected with 400`() {
        val now = 1_700_000_000_000L
        val secret = "hmac-replay-secret"
        val auth = Auth(type = AuthType.HMAC_SHA256, secret = secret)
        val target = "/refer/action"
        val body = """{"action":"give_bonus","player":"Alice","amount":1}"""
        val signedHeaders = WebhookAuth.headersForRequest(auth, "POST", target, body, now)
        val sig = signedHeaders.getValue(WebhookAuth.HEADER_SIGNATURE)

        assertTrue(WebhookAuth.verifyRequest(auth, signedHeaders::get, "POST", target, body, maxSkewSeconds = 300L, nowMillis = now))
        // Leading-zero or +-prefixed representations of the same epoch timestamp must be rejected so seenHmacs cannot be bypassed.
        assertFalse(WebhookAuth.verifyRequest(
            auth,
            { name ->
                when {
                    name.equals(WebhookAuth.HEADER_TIMESTAMP, ignoreCase = true) -> "0$now"
                    name.equals(WebhookAuth.HEADER_SIGNATURE, ignoreCase = true) -> sig
                    else -> null
                }
            },
            "POST",
            target,
            body,
            maxSkewSeconds = 300L,
            nowMillis = now,
        ))
        assertFalse(WebhookAuth.verifyRequest(
            auth,
            { name ->
                when {
                    name.equals(WebhookAuth.HEADER_TIMESTAMP, ignoreCase = true) -> "+$now"
                    name.equals(WebhookAuth.HEADER_SIGNATURE, ignoreCase = true) -> sig
                    else -> null
                }
            },
            "POST",
            target,
            body,
            maxSkewSeconds = 300L,
            nowMillis = now,
        ))

        val bearer = Auth(type = AuthType.BEARER, token = "tok")
        val handler = object : IncomingWebhookHandler {
            override suspend fun profile(player: String) = null
            override suspend fun online(includeAll: Boolean) = "{}"
            override suspend fun leaderboard(period: String, limit: Int) = "{}"
            override suspend fun stats() = "{}"
            override suspend fun action(request: IncomingActionRequest) = IncomingActionResponse(true, "ok")
        }
        IncomingWebhookServer(
            Webhooks.Incoming(enabled = true, host = "127.0.0.1", port = 0, auth = bearer),
            handler,
            logger,
        ).use { server ->
            assertTrue(server.start())
            Socket("127.0.0.1", server.boundPort).use { socket ->
                socket.soTimeout = 3_000
                val smuggled =
                    "POST /refer/action HTTP/1.1\r\n" +
                        "Host: localhost\r\n" +
                        "Authorization: Bearer tok\r\n" +
                        "Transfer-Encoding: chunked\r\n" +
                        "Content-Length: 5\r\n" +
                        "\r\n" +
                        "0\r\n\r\n"
                socket.getOutputStream().write(smuggled.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().flush()
                val response = socket.getInputStream().readAllBytes().toString(Charsets.US_ASCII)
                assertTrue(response.startsWith("HTTP/1.1 400"), response)
            }
        }
    }
}
