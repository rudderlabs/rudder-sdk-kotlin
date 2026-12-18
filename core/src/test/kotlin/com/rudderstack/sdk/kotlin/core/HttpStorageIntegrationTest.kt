package com.rudderstack.sdk.kotlin.core

import com.rudderstack.sdk.kotlin.core.internals.models.DEFAULT_SENT_AT_TIMESTAMP
import com.rudderstack.sdk.kotlin.core.internals.models.connectivity.ConnectivityState
import com.rudderstack.sdk.kotlin.core.internals.platform.PlatformType
import com.rudderstack.sdk.kotlin.core.internals.storage.BasicStorage
import com.rudderstack.sdk.kotlin.core.internals.storage.StorageKeys
import com.sun.net.httpserver.Headers
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

@OptIn(ExperimentalCoroutinesApi::class)
class HttpStorageIntegrationTest {

    private val dispatcher = StandardTestDispatcher()
    private val scheduler = dispatcher.scheduler
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val requests = CopyOnWriteArrayList<Request>()
    private val writeKey = "loopback-${server.address.port}"
    private val authorization = "Basic " + Base64.getEncoder().encodeToString("$writeKey:".toByteArray())
    private lateinit var analytics: Analytics

    @BeforeEach
    fun setUp(@TempDir directory: File) {
        val url = "http://127.0.0.1:${server.address.port}"
        val config = Configuration(
            writeKey = writeKey,
            dataPlaneUrl = url,
            controlPlaneUrl = url,
            gzipEnabled = true,
            flushPolicies = emptyList(),
            storageType = StorageType.FILE
        )
        val runtime = provideAnalyticsConfiguration(config) { key, logger ->
            BasicStorage(key, PlatformType.Server, logger, storageDirectory = directory)
        }
        // Keep SDK work on one virtual clock. Only the loopback server runs on a separate thread.
        val testRuntime = object : AnalyticsConfiguration by runtime {
            override val analyticsScope = CoroutineScope(runtime.analyticsJob + dispatcher)
            override val analyticsDispatcher = dispatcher
            override val fileStorageDispatcher = dispatcher
            override val keyValueStorageDispatcher = dispatcher
            override val networkDispatcher = dispatcher
            override val integrationsDispatcher = dispatcher
        }
        analytics = object : Analytics(config, testRuntime) {}
        analytics.connectivityState.dispatch(ConnectivityState.SetDefaultStateAction())
    }

    @AfterEach
    fun tearDown() {
        try {
            if (::analytics.isInitialized) {
                analytics.shutdown()
                scheduler.runCurrent()
                assertTrue(analytics.storeClosed.isCompleted)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `source config fetch authenticates and stores the server response`() {
        val body = """
            {"source":{"id":"source-id","name":"test","writeKey":"$writeKey","enabled":true,
            "workspaceId":"workspace","updatedAt":"2025-01-01T00:00:00Z"}}
        """.trimIndent()
        val received = serve(200, body = body)

        provideSourceConfigManager(analytics, analytics.sourceConfigState).fetchSourceConfigAtLaunchAndNotifyObservers()
        scheduler.runCurrent()

        assertTrue(received.await(2, TimeUnit.SECONDS))
        val request = requests.single()
        assertEquals("GET", request.method)
        assertEquals("/sourceConfig", request.uri.path)
        assertTrue("writeKey=$writeKey" in request.uri.query.split("&"))
        assertEquals(authorization, request.headers.getFirst("Authorization"))
        assertEquals("source-id", analytics.sourceConfigState.value.source.sourceId)
        val cached = analytics.storage.readString(StorageKeys.SOURCE_CONFIG_PAYLOAD, "")
        assertEquals(Json.parseToJsonElement(body), Json.parseToJsonElement(cached))
    }

    @Test
    fun `flush uploads pending events as one authenticated gzip batch and removes the file`() {
        val received = serve(200)
        analytics.track("first")
        analytics.track("second")
        scheduler.runCurrent()
        assertTrue(requests.isEmpty())

        analytics.flush()
        scheduler.runCurrent()

        assertTrue(received.await(2, TimeUnit.SECONDS))
        val request = requests.single()
        assertEquals("POST", request.method)
        assertEquals("/v1/batch", request.uri.path)
        assertEquals(authorization, request.headers.getFirst("Authorization"))
        assertEquals("application/json", request.headers.getFirst("Content-Type"))
        assertEquals("gzip", request.headers.getFirst("Content-Encoding"))
        val payload = Json.parseToJsonElement(request.body).jsonObject
        assertNotEquals(DEFAULT_SENT_AT_TIMESTAMP, payload.getValue("sentAt").jsonPrimitive.content)
        val events = payload.getValue("batch").jsonArray
        assertEquals(listOf("first", "second"), events.map { it.jsonObject.getValue("event").jsonPrimitive.content })
        assertTrue(analytics.storage.readFileList().isEmpty())
    }

    @Test
    fun `503 and 429 retain the batch and retry with increasing backoff until success`() {
        val received = serve(503, 429, 200)
        analytics.track("retry")
        scheduler.runCurrent()
        analytics.flush()
        scheduler.runCurrent()

        val path = analytics.storage.readFileList().single()
        val stored = requireNotNull(analytics.storage.readBatchContent(path))
        assertEquals(1, requests.size)
        val headers = requests.first().headers
        assertNull(headers.getFirst("Rsa-Retry-Attempt"))
        assertNull(headers.getFirst("Rsa-Retry-Reason"))
        assertNull(headers.getFirst("Rsa-Since-Last-Attempt"))

        // Jitter adds less than one base interval to each delay (3s, then 6s).
        scheduler.advanceTimeBy(18_000)
        assertTrue(received.await(2, TimeUnit.SECONDS))
        assertEquals(3, requests.size)
        val (first, second, third) = requests
        assertTrue(second.virtualTime - first.virtualTime in 3_000L until 6_000L)
        assertTrue(third.virtualTime - second.virtualTime in 6_000L until 12_000L)
        assertRetryHeaders(second, "1", "server-503")
        assertRetryHeaders(third, "2", "server-429")
        requests.forEach { request ->
            val payload = Json.parseToJsonElement(request.body).jsonObject
            val sentAt = payload.getValue("sentAt").jsonPrimitive.content
            assertEquals(Json.parseToJsonElement(stored.replace(DEFAULT_SENT_AT_TIMESTAMP, sentAt)), payload)
        }
        assertFalse(File(path).exists())
        assertEquals("", analytics.storage.readString(StorageKeys.RETRY_METADATA, ""))
    }

    @Test
    fun `400 discards the invalid batch without retrying`() {
        val received = serve(400)
        analytics.track("invalid")
        scheduler.runCurrent()
        analytics.flush()
        scheduler.advanceTimeBy(18_000)

        assertTrue(received.await(2, TimeUnit.SECONDS))
        assertEquals(1, requests.size)
        assertTrue(analytics.storage.readFileList().isEmpty())
        assertEquals("", analytics.storage.readString(StorageKeys.RETRY_METADATA, ""))
    }

    private fun assertRetryHeaders(request: Request, attempt: String, reason: String) {
        assertEquals(attempt, request.headers.getFirst("Rsa-Retry-Attempt"))
        assertEquals(reason, request.headers.getFirst("Rsa-Retry-Reason"))
        assertTrue(request.headers.getFirst("Rsa-Since-Last-Attempt").toLong() >= 0)
    }

    private fun serve(vararg statuses: Int, body: String = "OK"): CountDownLatch {
        val received = CountDownLatch(statuses.size)
        server.createContext("/") { exchange ->
            exchange.use {
                val headers = exchange.requestHeaders
                val stream = when (headers.getFirst("Content-Encoding")) {
                    "gzip" -> GZIPInputStream(exchange.requestBody)
                    else -> exchange.requestBody
                }
                val requestBody = stream.bufferedReader().use { reader -> reader.readText() }
                val status = statuses.getOrNull(requests.size) ?: 400
                requests.add(Request(exchange.requestMethod, exchange.requestURI, headers, requestBody, scheduler.currentTime))
                received.countDown()
                val bytes = body.toByteArray()
                exchange.sendResponseHeaders(status, bytes.size.toLong())
                exchange.responseBody.write(bytes)
            }
        }
        server.start()
        return received
    }

    private data class Request(
        val method: String,
        val uri: URI,
        val headers: Headers,
        val body: String,
        val virtualTime: Long
    )
}
