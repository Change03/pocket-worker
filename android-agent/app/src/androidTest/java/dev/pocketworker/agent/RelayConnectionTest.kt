package dev.pocketworker.agent

import androidx.test.platform.app.InstrumentationRegistry
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.network.RelayApi
import dev.pocketworker.agent.core.network.RelayClient
import dev.pocketworker.agent.core.network.RelayIssue
import dev.pocketworker.agent.core.network.RelayStopped
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class RelayConnectionTest {
    private val logs = mutableListOf<String>()
    private val states = mutableListOf<Pair<Boolean,RelayIssue?>>()
    private val path = MutableStateFlow<Long?>(1L)

    private fun testRelay(block: suspend (MockWebServer, RelayApi) -> Unit) = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("pocketWorkerDisposable") == "true")
        val store = SecureStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val saved = listOf("relay.base","relay.worker").associateWith { store.get(it) }
        check(saved["relay.worker"].isNullOrEmpty())
        try {
            withIssuerServer { server, client ->
                val origin = server.url("/").toString().trimEnd('/')
                val record = JSONObject().put("origin",origin).put("deviceId","test-device").put("generation","first")
                    .put("access_token","old-access").put("refresh_token","old-refresh")
                    .put("expires_at",System.currentTimeMillis()+3_600_000)
                store.putAll(mapOf("relay.base" to origin, "relay.worker" to record.toString()))
                withTimeout(30_000) { block(server, RelayApi(store, client)) }
            }
        } finally { store.putAll(saved) }
    }

    private fun close(code: Int, reason: String) = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("ok")
            webSocket.close(code, reason)
        }
    })

    private fun fresh() = MockResponse().setBody("""{"access_token":"new-access","refresh_token":"new-refresh","expires_in":3600}""")

    private suspend fun stopped(api: RelayApi, onLog: (String) -> Unit = {}): RelayIssue {
        try {
            RelayClient(api).run({ logs.add(it); onLog(it) },{ online, issue -> states.add(online to issue) },path,{"CELLULAR"}) { _, frames ->
                for (frame in frames) assertEquals("ok", frame)
            }
            error("Unexpected end")
        } catch (e: RelayStopped) { return e.issue }
    }

    @Test fun staleAccessRefreshesOnceThenReportsSessionReplacement() = testRelay { server, api ->
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(fresh())
        server.enqueue(close(4001,"session replaced"))
        assertEquals(RelayIssue.REPLACED, stopped(api))
        assertEquals(3,server.requestCount)
        val first = server.takeRequest()
        assertEquals("/v1/worker/socket",first.path)
        assertEquals("Bearer old-access",first.getHeader("Authorization"))
        val refresh = server.takeRequest()
        assertEquals("/device/token",refresh.path)
        assertEquals("Bearer old-refresh",refresh.getHeader("Authorization"))
        val next = server.takeRequest()
        assertEquals("Bearer new-access",next.getHeader("Authorization"))
        assertEquals("1",next.getHeader("X-Pocket-Persistent"))
        assertEquals("50",next.getHeader("X-Pocket-Direct-Steps"))
        assertEquals("new-access", api.access("worker",rejectedToken="old-access"))
        assertEquals("test-device",api.pairedDeviceId())
        assertEquals(1, states.count { it.first })
        assertFalse(states.last().first)
        assertTrue(logs.any { "HANDSHAKE" in it && "HTTP 401" in it && "ProtocolException" in it })
        assertTrue(logs.any { "CELLULAR" in it && "wss://" in it && "/v1/worker/socket" in it })
        assertTrue(logs.any { "HTTP 101" in it })
        assertTrue(logs.any { "close=4001 reason=session replaced" in it })
        assertTrue(logs.none { "old-access" in it || "new-access" in it || "refresh_token" in it })
    }

    @Test fun rejectedRefreshAndRepeatedForbiddenDoNotSpinOrErasePairing() = testRelay { server, api ->
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":"DEVICE_REVOKED","extra":"never print me"}"""))
        assertEquals(RelayIssue.REPAIR,stopped(api))
        assertTrue(logs.any { "AUTH" in it && "/device/token" in it && "HTTP 401 DEVICE_REVOKED" in it })
        assertTrue(logs.none { "never print me" in it || "old-refresh" in it })
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(fresh())
        server.enqueue(MockResponse().setResponseCode(403))
        assertEquals(RelayIssue.DENIED,stopped(api))
        assertEquals(5,server.requestCount)
        assertTrue(states.none { it.first })
        assertEquals("test-device",api.pairedDeviceId())
    }

    @Test fun expiredSessionCanResumeButRevokedDeviceStops() = testRelay { server, api ->
        server.enqueue(close(1008,"session expired"))
        server.enqueue(fresh())
        server.enqueue(close(1008,"device revoked"))
        assertEquals(RelayIssue.REPAIR,stopped(api))
        assertEquals(3,server.requestCount)
        assertEquals(2,states.count { it.first })
        assertTrue(logs.any { "close=1008 reason=session expired" in it })
        assertTrue(logs.any { "close=1008 reason=device revoked" in it })
    }

    @Test fun handoverWakesBackoffAndOfflineWaitsWithoutRequests() = testRelay { server, api ->
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(close(4001,"session replaced"))
        path.value = null
        var switchedAt = 0L
        assertEquals(RelayIssue.REPLACED,stopped(api) {
            if (it == tr(R.string.relay_offline)) {
                assertEquals(0,server.requestCount)
                path.value = 1L
            }
            if (it == tr(R.string.retry_in,2L)) {
                switchedAt = android.os.SystemClock.elapsedRealtime()
                path.value = 2L
            }
        })
        assertEquals(2,server.requestCount)
        assertTrue(states.any { it.second == RelayIssue.OFFLINE })
        assertTrue(logs.any { "HTTP 503" in it })
        assertTrue(android.os.SystemClock.elapsedRealtime() - switchedAt < 2_000)
    }

    @Test fun serverRetryAfterSurvivesNetworkSwitch() = testRelay { server, api ->
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After","3"))
        server.enqueue(MockResponse().setResponseCode(426))
        val start = android.os.SystemClock.elapsedRealtime()
        assertEquals(RelayIssue.ADDRESS,stopped(api) {
            if (it == tr(R.string.retry_in,3L)) path.value = 2L
        })
        assertEquals(2,server.requestCount)
        assertTrue(android.os.SystemClock.elapsedRealtime() - start >= 3_000)
        assertTrue(states.any { it.second == RelayIssue.THROTTLED })
    }
}
