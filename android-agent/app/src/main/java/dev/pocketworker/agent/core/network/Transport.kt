package dev.pocketworker.agent.core.network

import dev.pocketworker.agent.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okio.BufferedSink
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class HttpFailure(val status: Int, val retryAfter: Long = 0, message: String = "HTTP " + status, val oauthError: String? = null) : IOException(message)

object Transport {
    val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(70, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS).followRedirects(false).build()
    fun jsonBody(value: JSONObject) = value.toString().toRequestBody("application/json; charset=utf-8".toMediaType())

    suspend fun <T> read(request: Request, client: Call.Factory = http, consume: (Response) -> T): T = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        if (!it.isSuccessful) {
                            val data = runCatching { JSONObject(it.peekBody(4096).string()) }.getOrNull()
                            val relayCode = data?.optString("code")?.takeIf { s -> s.matches(Regex("[A-Z_]{1,60}")) }
                            val oauthCode = listOfNotNull(data?.optJSONObject("error")?.optString("code"),
                                data?.opt("error") as? String, data?.optString("code")).firstOrNull { s -> s in LoginFailure.allowed }
                            throw HttpFailure(it.code,retryDelay(it.header("Retry-After")),relayCode ?: "HTTP "+it.code,oauthCode)
                        }
                        val result = consume(it)
                        if (cont.isActive) cont.resume(result)
                    } catch (e: Exception) { if (cont.isActive) cont.resumeWithException(e) }
                }
            }
        })
    }

    internal suspend fun issuerJson(stage: LoginStage, url: String, form: FormBody? = null, client: Call.Factory = http): JSONObject {
        val request = Request.Builder().url(url).header("Accept", "application/json")
            .header("User-Agent", "PocketWorker/" + BuildConfig.VERSION_NAME + " (Android)")
        if (form != null) request.post(object : RequestBody() {
            override fun contentType() = form.contentType()
            override fun contentLength() = form.contentLength()
            override fun writeTo(sink: BufferedSink) = form.writeTo(sink)
            override fun isOneShot() = true
        })
        return loginStep(stage) { read(request.build(), client) { parseIssuerResponse(it, stage) } }
    }

    internal fun parseIssuerResponse(response: Response, stage: LoginStage): JSONObject {
        val limit = 256L * 1024
        val body = response.body ?: throw LoginFailure(stage, response.code, problem = LoginProblem.NON_JSON)
        val source = body.source()
        if (body.contentLength() > limit || source.request(limit + 1)) {
            throw LoginFailure(stage, response.code, problem = LoginProblem.RESPONSE_TOO_LARGE)
        }
        return try { JSONObject(source.readUtf8().removePrefix("\uFEFF")) }
        catch (_: JSONException) { throw LoginFailure(stage, response.code, problem = LoginProblem.NON_JSON) }
    }

    fun retryDelay(header: String?): Long {
        if (header == null) return 0
        header.toLongOrNull()?.let { return it.coerceIn(0, 86400) * 1000 }
        return runCatching { (java.time.ZonedDateTime.parse(header, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
            .toInstant().toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0) }.getOrDefault(0)
    }

    suspend fun json(url: String, token: String? = null, body: RequestBody? = null, method: String = if (body == null) "GET" else "POST"): JSONObject {
        val request = Request.Builder().url(url).apply {
            if (token != null) header("Authorization", "Bearer " + token)
            method(method, body)
        }.build()
        return read(request) { JSONObject(it.body!!.string()) }
    }
}
