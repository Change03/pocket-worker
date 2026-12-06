package dev.pocketworker.agent.core.network

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

object NetworkPolicy {
    fun reconnect(attempt: Int, random: Random = Random.Default): Long {
        val ceiling = minOf(300_000L, 2_000L shl attempt.coerceIn(0,8))
        return random.nextLong(maxOf(2000,ceiling / 2),ceiling + 1)
    }
    fun poll(unchanged: Int, hint: Int): Long = 1000L * maxOf(hint.coerceIn(15,60), when (unchanged) { 0 -> 15; 1 -> 30; else -> 60 })
}

private class CredentialRenewed : IOException()

class RelayClient(private val api: RelayApi, private val role: String = "worker") {
    private val http = OkHttpClient.Builder().retryOnConnectionFailure(false).pingInterval(120,TimeUnit.SECONDS).build()
    suspend fun run(log: (String) -> Unit, receive: suspend (WebSocket, ReceiveChannel<String>) -> Unit) {
        var attempt = 0
        val origin = api.base
        while (currentCoroutineContext().isActive && api.base == origin) {
            var openedAt = 0L
            val renewing = java.util.concurrent.atomic.AtomicBoolean(false)
            val backoff = try {
                val token = api.access(role,origin)
                val messages = Channel<String>(32)
                val ws = http.newWebSocket(Request.Builder().url(origin.replaceFirst("https://","wss://") + "/v1/" + role + "/socket")
                    .apply { if (role=="worker") { header("X-Pocket-Direct","1"); header("X-Pocket-Phone-Control","1"); header("X-Pocket-Operator","1"); header("X-Pocket-Resume","1"); header("X-Pocket-Persistent","1"); header("X-Pocket-Editor","1") } }
                    .header("Authorization","Bearer " + token).build(), object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) { openedAt = SystemClock.elapsedRealtime(); log(tr(R.string.relay_connected)) }
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (text != "pong" && (text.length > 24576 || messages.trySend(text).isFailure)) { messages.close(IOException(tr(R.string.buffer_full))); webSocket.cancel() }
                    }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        messages.close(when {
                            code == 4001 -> HttpFailure(403)
                            code == 1000 && renewing.get() -> CredentialRenewed()
                            else -> IOException(tr(R.string.connection_end))
                        })
                    }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        messages.close(if (response != null) HttpFailure(response.code,Transport.retryDelay(response.header("Retry-After"))) else IOException(tr(R.string.connection_failed),t))
                    }
                })
                try { coroutineScope {
                    val renewal = launch {
                        val expiry = JSONObject(api.store.get("relay."+role)).getLong("expires_at")
                        delay((expiry-System.currentTimeMillis()-15_000).coerceAtLeast(1000))
                        renewing.set(true)
                        ws.close(1000,"renew session")
                    }
                    try { receive(ws,messages) } finally { renewal.cancel() }
                } } finally { ws.cancel(); messages.cancel() }
                0L
            } catch (e: CancellationException) { throw e } catch (_: CredentialRenewed) { attempt = 0; continue } catch (e: HttpFailure) {
                if (e.status in listOf(400,401,403,404)) throw e
                e.retryAfter
            } catch (_: IOException) { 0L }
            if (openedAt != 0L && SystemClock.elapsedRealtime() - openedAt >= 60_000) attempt = 0
            val wait = maxOf(backoff,NetworkPolicy.reconnect(attempt++))
            log(tr(R.string.retry_in,wait / 1000))
            delay(wait)
        }
    }
}
