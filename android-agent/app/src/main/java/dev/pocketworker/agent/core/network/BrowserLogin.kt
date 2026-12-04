package dev.pocketworker.agent.core.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.text.TextUtils
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import dev.pocketworker.agent.AppLanguage
import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom

object BrowserLogin {
    fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    fun random(): String = encode(ByteArray(32).also(SecureRandom()::nextBytes))
    fun challenge(verifier: String): String = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
    data class Grant(val query: Uri, val redirect: String, val verifier: String, val nonce: String)

    internal fun resultPage(title: Int): String {
        fun escaped(res: Int) = TextUtils.htmlEncode(tr(res))
        val button = escaped(R.string.return_to_app)
        return """<!doctype html><html lang="${AppLanguage.active()}"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <meta name="referrer" content="no-referrer"><title>Pocket Worker</title>
            <style>html{color-scheme:light dark}body{font:17px/1.55 system-ui;margin:0;padding:12vh 24px}main{max-width:28rem;margin:auto}small{font-weight:700}h1{font-size:2rem;line-height:1.15}a{display:inline-block;padding:12px 20px;border-radius:12px;background:#185b4b;color:white;text-decoration:none}</style>
            <main><small>Pocket Worker</small><h1>${escaped(title)}</h1><p>${escaped(R.string.local_return_hint)}</p>
            <a href="intent://auth/return#Intent;scheme=pocketworker;package=dev.pocketworker.agent;end">$button</a></main></html>"""
    }

    private fun writePage(socket: Socket, status: String, title: Int) {
        val bytes = resultPage(title).toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "+bytes.size+
            "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; frame-ancestors 'none'\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply { write(headers.toByteArray(Charsets.US_ASCII)); write(bytes); flush() }
    }

    private fun readCallback(socket: Socket, port: Int, path: String, state: String): Uri? {
        socket.soTimeout = 2000
        val source = socket.getInputStream().buffered()
        val header = StringBuilder()
        while (header.length < 16384) {
            val next = source.read()
            if (next < 0) return null
            header.append(next.toChar())
            if (header.endsWith("\r\n\r\n")) break
        }
        if (!header.endsWith("\r\n\r\n")) return null
        val lines = header.toString().split("\r\n")
        val parts = lines.first().split(' ')
        if (parts.size != 3 || parts[0] != "GET" || !parts[1].startsWith("$path?")) return null
        if (lines.count { it.equals("Host: 127.0.0.1:$port", ignoreCase=true) } != 1) return null
        val uri = Uri.parse("http://127.0.0.1:$port"+parts[1])
        return uri.takeIf { it.path == path && it.getQueryParameters("state") == listOf(state) }
    }

    suspend fun start(context: Context, endpoint: String, path: String, parameters: Map<String, String>,
                      successTitle: Int, exchange: suspend (Grant) -> Unit) {
        authorize(endpoint, path, parameters, successTitle, { uri ->
            withContext(Dispatchers.Main) {
                val tab = CustomTabsIntent.Builder().build()
                if (context !is android.app.Activity) tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                tab.launchUrl(context, uri)
            }
        }, exchange)
    }

    internal suspend fun authorize(endpoint: String, path: String, parameters: Map<String, String>, successTitle: Int,
                                  launch: suspend (Uri) -> Unit, exchange: suspend (Grant) -> Unit) = withContext(Dispatchers.IO) {
        val verifier = random()
        val state = random()
        val nonce = random()
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { listener ->
            val port = listener.localPort
            val redirect = "http://127.0.0.1:$port$path"
            val uri = Uri.parse(endpoint).buildUpon().apply {
                (parameters + mapOf("response_type" to "code", "state" to state, "nonce" to nonce, "redirect_uri" to redirect,
                    "code_challenge" to challenge(verifier), "code_challenge_method" to "S256")).forEach { (k, v) -> appendQueryParameter(k, v) }
            }.build()
            launch(uri)
            val deadline = SystemClock.elapsedRealtime() + 180_000
            listener.soTimeout = 500
            while (SystemClock.elapsedRealtime() < deadline) {
                currentCoroutineContext().ensureActive()
                val client = try { listener.accept() } catch (_: SocketTimeoutException) { continue }
                client.use { socket ->
                    val callback = try { readCallback(socket, port, path, state) } catch (_: IOException) { null }
                    if (callback == null) {
                        runCatching { writePage(socket,"400 Bad Request",R.string.login_unverified) }
                    } else {
                        try {
                            currentCoroutineContext().ensureActive()
                            require(callback.getQueryParameter("error") == null && callback.getQueryParameters("code").singleOrNull()?.isNotBlank() == true) { tr(R.string.login_cancelled) }
                            exchange(Grant(callback, redirect, verifier, nonce))
                        } catch (e: Exception) {
                            runCatching { writePage(socket,"400 Bad Request",if (callback.getQueryParameter("error") == "access_denied" || e is CancellationException) R.string.login_cancelled else R.string.login_unverified) }
                            throw e
                        }
                        runCatching { writePage(socket,"200 OK",successTitle) }
                        return@withContext
                    }
                }
            }
            error(tr(R.string.login_timeout))
        }
    }
}
