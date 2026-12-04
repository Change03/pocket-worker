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

    internal fun resultPage(title: Int, detail: String = ""): String {
        fun escaped(res: Int) = TextUtils.htmlEncode(tr(res))
        val button = escaped(R.string.return_to_app)
        val description = if(detail.isBlank()) escaped(R.string.local_return_hint) else TextUtils.htmlEncode(detail).replace("\n","<br>")
        return """<!doctype html><html lang="${AppLanguage.active()}"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <meta name="referrer" content="no-referrer"><title>Pocket Worker</title>
            <style>html{color-scheme:light dark}body{font:17px/1.55 system-ui;margin:0;padding:12vh 24px}main{max-width:28rem;margin:auto}small{font-weight:700}h1{font-size:2rem;line-height:1.15}a{display:inline-block;padding:12px 20px;border-radius:12px;background:#185b4b;color:white;text-decoration:none}</style>
            <main><small>Pocket Worker</small><h1>${escaped(title)}</h1><p>${description}</p>
            <a href="intent://auth/return#Intent;scheme=pocketworker;package=dev.pocketworker.agent;end">$button</a></main></html>"""
    }

    private fun writePage(socket: Socket, status: String, title: Int, detail: String = "") {
        val bytes = resultPage(title,detail).toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "+bytes.size+
            "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; frame-ancestors 'none'\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply { write(headers.toByteArray(Charsets.US_ASCII)); write(bytes); flush() }
    }

    private class OtherPath : Exception()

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
        if (parts.size != 3 || parts[0] != "GET") throw OtherPath()
        val authority = "127.0.0.1:$port"
        val hosts = lines.drop(1).filter { it.substringBefore(':').equals("Host",ignoreCase=true) }
        if (hosts.size != 1 || hosts.single().substringAfter(':').trim(' ','\t') != authority) return null
        val target = parts[1]
        val uri = when {
            target.startsWith("/") && !target.startsWith("//") -> Uri.parse("http://$authority$target")
            target.startsWith("http://$authority/") -> Uri.parse(target)
            else -> return null
        }
        if (uri.encodedAuthority != authority || uri.fragment != null) return null
        if (uri.encodedPath != path) throw OtherPath()
        return uri.takeIf { it.getQueryParameters("state") == listOf(state) }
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
            val deadline = SystemClock.elapsedRealtime() + 600_000
            listener.soTimeout = 500
            while (SystemClock.elapsedRealtime() < deadline) {
                currentCoroutineContext().ensureActive()
                val client = try { listener.accept() } catch (_: SocketTimeoutException) { continue }
                client.use socketUse@{ socket ->
                    val callback = try { readCallback(socket, port, path, state) } catch (_: OtherPath) {
                        runCatching { socket.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray()) }
                        return@socketUse
                    } catch (_: IOException) { null }
                    if (callback == null) {
                        runCatching { writePage(socket,"400 Bad Request",R.string.signin_incomplete,LoginFailure(LoginStage.CALLBACK).message) }
                    } else {
                        try {
                            currentCoroutineContext().ensureActive()
                            if (callback.getQueryParameter("error") != null)
                                throw LoginFailure(LoginStage.CONSENT,providerCode=callback.getQueryParameter("error"))
                            if (callback.getQueryParameters("code").singleOrNull()?.isNotBlank() != true)
                                throw LoginFailure(LoginStage.CALLBACK)
                            exchange(Grant(callback, redirect, verifier, nonce))
                        } catch (e: Exception) {
                            val failure = when(e) {
                                is CancellationException -> { runCatching {writePage(socket,"400 Bad Request",R.string.login_cancelled)}; throw e }
                                is LoginFailure -> e
                                is HttpFailure -> LoginFailure(LoginStage.TOKEN_EXCHANGE,e.status,e.oauthError)
                                else -> LoginFailure(LoginStage.TOKEN_EXCHANGE)
                            }
                            runCatching { writePage(socket,"400 Bad Request",R.string.signin_incomplete,failure.message) }
                            throw failure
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
