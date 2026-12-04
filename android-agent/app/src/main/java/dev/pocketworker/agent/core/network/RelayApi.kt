package dev.pocketworker.agent.core.network

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import android.content.Context
import dev.pocketworker.agent.AppLanguage
import okhttp3.Request
import dev.pocketworker.agent.core.SecureStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.util.UUID

class RelayApi(val store: SecureStore) {
    companion object { private val refreshLock = Mutex() }
    val base: String get() = store.get("relay.base")
    fun configure(input: String) {
        val u = input.trim().toHttpUrl()
        require(u.isHttps && u.username.isEmpty() && u.password.isEmpty() && u.query == null && u.fragment == null && u.encodedPath == "/") { tr(R.string.bad_relay) }
        val origin = u.toString().trimEnd('/')
        if (origin != base) {
            listOf("relay.controller","relay.worker","relay.pair","relay.job","relay.ledger").forEach { store.put(it,"") }
            store.put("relay.base",origin)
        }
    }
    private fun save(role: String, origin: String, value: JSONObject) {
        check(origin == base)
        value.put("origin",origin).put("expires_at",System.currentTimeMillis() + value.getLong("expires_in") * 1000)
        store.put("relay." + role,value.toString())
    }
    suspend fun controllerLogin(context: Context) {
        val origin = base
        BrowserLogin.start(context,origin + "/oauth/authorize","/relay-callback",
            mapOf("client_id" to "pocket-worker-android","scope" to "devices.read commands.read commands.write approvals.write","ui_locales" to AppLanguage.active()), R.string.relay_signed) { grant ->
            val form = FormBody.Builder().add("client_id","pocket-worker-android").add("grant_type","authorization_code")
                .add("code",grant.query.getQueryParameter("code")!!).add("redirect_uri",grant.redirect).add("code_verifier",grant.verifier).build()
            save("controller",origin,Transport.json(origin + "/oauth/token",body=form))
        }
    }
    suspend fun access(role: String, origin: String = base): String = refreshLock.withLock {
        val p = JSONObject(store.get("relay." + role,"{}"))
        require(p.optString("origin") == origin && p.has("access_token")) { tr(R.string.need_login) }
        if (p.getLong("expires_at") > System.currentTimeMillis() + 60_000) return@withLock p.getString("access_token")
        val next = if (role == "worker") Transport.json(origin + "/device/token",p.getString("refresh_token"),Transport.jsonBody(JSONObject()))
        else Transport.json(origin + "/oauth/token",body=FormBody.Builder().add("client_id","pocket-worker-android")
            .add("grant_type","refresh_token").add("refresh_token",p.getString("refresh_token")).build())
        if (p.has("deviceId")) next.put("deviceId",p.getString("deviceId"))
        save(role,origin,next)
        next.getString("access_token")
    }
    suspend fun controller(path: String, data: JSONObject? = null, method: String = if (data == null) "GET" else "POST"): JSONObject {
        val origin = base
        return Transport.json(origin + path,access("controller",origin),data?.let(Transport::jsonBody),method)
    }
    suspend fun startPair(): JSONObject {
        val origin = base
        val proof = if (store.get("relay.worker").isEmpty()) null else try {
            access("worker",origin)
        } catch (e: HttpFailure) { if (e.status in listOf(401,403,404)) null else throw e }
        val body = Transport.jsonBody(JSONObject().put("name",android.os.Build.MODEL.take(80)))
        val p = try { Transport.json(origin + "/device/pairings",proof,body) }
        catch(e: HttpFailure) {
            if(proof==null || e.status !in listOf(401,403)) throw e
            Transport.json(origin + "/device/pairings",body=body)
        }
        check(origin == base)
        store.put("relay.pair",p.toString())
        return p
    }
    suspend fun pairStatus(confirm: Boolean = false): JSONObject {
        val origin = base
        val p = JSONObject(store.get("relay.pair"))
        val result = Transport.json(origin + "/device/pairings/" + p.getString("pairingId") + if (confirm) "/confirm" else "",
            p.getString("secret"), if (confirm) Transport.jsonBody(JSONObject()) else null)
        if (confirm) { save("worker",origin,result); store.put("relay.pair","") }
        return result
    }
    suspend fun status(role: String): JSONObject {
        val origin = base
        val request = Request.Builder().url(origin + "/status").header("Authorization","Bearer " + access(role,origin))
            .header("X-Pocket-Role", role).build()
        return Transport.read(request) { JSONObject(it.body!!.string()) }
    }
    suspend fun claim(value: String): JSONObject {
        val input = value.trim()
        val ticket = if (input.startsWith(base + "/#pair=")) input.substringAfter("#pair=") else input
        return controller("/controller/pairings/claim",JSONObject().put(if (ticket.length == 6) "code" else "ticket",ticket))
    }
    suspend fun command(device: String, goal: String, requestId: String = UUID.randomUUID().toString()): String {
        val result = controller("/v1/commands",JSONObject().put("deviceId",device).put("goal",goal).put("requestId",requestId).put("language",AppLanguage.active()))
        return result.getString("commandId").also { store.put("relay.job",it) }
    }
}
