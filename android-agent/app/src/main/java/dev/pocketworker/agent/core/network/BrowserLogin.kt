package dev.pocketworker.agent.core.network

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom

object BrowserLogin {
    fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    fun random(): String = encode(ByteArray(32).also(SecureRandom()::nextBytes))
    fun challenge(verifier: String): String = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
    data class Grant(val query: Uri, val redirect: String, val verifier: String, val nonce: String)

    suspend fun start(context: Context, endpoint: String, path: String, parameters: Map<String, String>): Grant = withContext(Dispatchers.IO) {
        val verifier = random()
        val state = random()
        val nonce = random()
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { listener ->
            val redirect = "http://127.0.0.1:" + listener.localPort + path
            val uri = Uri.parse(endpoint).buildUpon().apply {
                (parameters + mapOf("response_type" to "code", "state" to state, "nonce" to nonce, "redirect_uri" to redirect,
                    "code_challenge" to challenge(verifier), "code_challenge_method" to "S256")).forEach { (k, v) -> appendQueryParameter(k, v) }
            }.build()
            withContext(Dispatchers.Main) { CustomTabsIntent.Builder().build().launchUrl(context, uri) }
            val deadline = android.os.SystemClock.elapsedRealtime() + 180_000
            while (android.os.SystemClock.elapsedRealtime() < deadline) {
                listener.soTimeout = (deadline - android.os.SystemClock.elapsedRealtime()).toInt().coerceAtLeast(1)
                val callback = listener.accept().use { socket ->
                    socket.soTimeout = 3000
                    val input = socket.getInputStream()
                    val line = StringBuilder()
                    while (line.length < 8192) {
                        val c = input.read()
                        if (c < 0 || c == 10) break
                        line.append(c.toChar())
                    }
                    val parts = line.trim().split(" ")
                    val q = Uri.parse("http://127.0.0.1" + parts.getOrNull(1))
                    val ok = parts.firstOrNull() == "GET" && q.path == path && q.getQueryParameter("state") == state
                    val result = if (ok) "200 OK" else "400 Bad Request"
                    socket.getOutputStream().write(("HTTP/1.1 " + result + "\r\nContent-Type: text/plain; charset=utf-8\r\nCache-Control: no-store\r\nConnection: close\r\n\r\nReturn to Pocket Worker.").toByteArray())
                    if (ok) q else null
                }
                if (callback != null) {
                    require(!callback.getQueryParameter("code").isNullOrBlank()) { tr(R.string.login_cancelled) }
                    return@withContext Grant(callback, redirect, verifier, nonce)
                }
            }
            error(tr(R.string.login_timeout))
        }
    }
}
