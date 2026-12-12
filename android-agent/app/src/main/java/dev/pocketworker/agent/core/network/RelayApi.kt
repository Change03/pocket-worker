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
import org.json.JSONObject
import java.util.UUID

class RelayApi(val store: SecureStore, internal val http: okhttp3.OkHttpClient = Transport.http) {
    companion object {
        private val refreshLock = Mutex()
        private val pairLock = Mutex()
    }
    val base: String get() = store.get("relay.base")
    fun pairedDeviceId(): String = JSONObject(store.get("relay.worker","{}")).let {
        if (it.optString("origin") == base && it.optString("refresh_token").isNotBlank()) it.optString("deviceId") else ""
    }

    fun configure(input: String) {
        val origin = runCatching { RelayAddress.origin(input) }.getOrElse { throw IllegalArgumentException(tr(R.string.bad_relay)) }
        if (origin != base) store.putAll(resetForOrigin(origin))
    }

    private fun resetForOrigin(origin: String) = mutableMapOf("relay.base" to origin,"relay.controller" to "","relay.worker" to "",
        "relay.pair" to "","relay.nativePair" to "","relay.job" to "","relay.ledger" to "","relay.draft" to "","relay.enroll" to "")

    suspend fun testConnection(input: String): String {
        val origin=runCatching { RelayAddress.origin(input) }.getOrElse { return tr(R.string.connection_address) }
        return try {
            val health=Transport.json(origin+"/health")
            when {
                health.optString("app")!="pocket-worker" -> tr(R.string.connection_deploy)
                health.optString("setup")=="required" -> tr(R.string.connection_setup)
                health.optString("setup")=="deployment_incomplete" -> tr(R.string.connection_proof)
                health.optString("setup")=="ready" -> tr(R.string.connection_ok)
                else -> tr(R.string.connection_deploy)
            }
        } catch(e:kotlinx.coroutines.CancellationException){ throw e }
        catch(e:HttpFailure){ tr(if(e.status==403) R.string.connection_denied else R.string.connection_deploy) }
        catch(e:javax.net.ssl.SSLException){ tr(R.string.connection_tls) }
        catch(e:java.io.IOException){ tr(R.string.connection_network) }
        catch(e:org.json.JSONException){ tr(R.string.connection_deploy) }
    }

    internal suspend fun enroll(invite: WorkerInvite) {
        val previous=base
        val old=JSONObject(store.get("relay.enroll","{}"))
        val proof=if(old.optString("origin")==invite.origin && old.optString("ticket")==invite.ticket) old.getString("verifier") else BrowserLogin.random()
        store.put("relay.enroll",JSONObject().put("origin",invite.origin).put("ticket",invite.ticket).put("verifier",proof).toString())
        val worker=Transport.json(invite.origin+"/device/register",body=Transport.jsonBody(JSONObject().put("name",android.os.Build.MODEL.take(80))
            .put("ticket",invite.ticket).put("verifier",proof)))
        require(base==previous && worker.getString("access_token").isNotBlank() && worker.getString("refresh_token").isNotBlank() &&
            worker.getString("deviceId").isNotBlank() && worker.getLong("expires_in")>0)
        worker.put("origin",invite.origin).put("expires_at",System.currentTimeMillis()+worker.getLong("expires_in")*1000)
        val records=if(previous!=invite.origin) resetForOrigin(invite.origin) else mutableMapOf()
        records.putAll(mapOf("relay.worker" to worker.toString(),"relay.enroll" to "","relay.pair" to "","relay.ledger" to ""))
        refreshLock.withLock {
            check(base == previous)
            store.putAll(records + workerResume())
        }
    }
    private fun workerResume(): Map<String,String> =
        if (store.get("worker.pauseReason").isNotBlank()) mapOf("worker.pausedFor" to "", "worker.pauseReason" to "")
        else emptyMap()

    private fun save(role: String, origin: String, value: JSONObject, paired: Boolean = false) {
        check(origin == base)
        value.put("origin",origin).put("expires_at",System.currentTimeMillis() + value.getLong("expires_in") * 1000)
        val session = mapOf("relay." + role to value.toString())
        store.putAll(if (paired) session + workerResume() else session)
    }
    suspend fun controllerLogin(context: Context, awaitReturn: suspend () -> Unit) {
        val origin = base
        val grant = BrowserLogin.start(context,origin + "/oauth/authorize","/relay-callback",
            mapOf("client_id" to "pocket-worker-android","scope" to "devices.read commands.read commands.write approvals.write","ui_locales" to AppLanguage.active()))
        awaitReturn()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val form = FormBody.Builder().add("client_id","pocket-worker-android").add("grant_type","authorization_code")
                .add("code",grant.query.getQueryParameter("code")!!).add("redirect_uri",grant.redirect).add("code_verifier",grant.verifier).build()
            loginStep(LoginStage.TOKEN_EXCHANGE) { save("controller",origin,Transport.json(origin + "/oauth/token",body=form)) }
        }
    }
    suspend fun access(role: String, origin: String = base, personalViewer: Boolean = false, rejectedToken: String? = null): String = refreshLock.withLock {
        val p = JSONObject(store.get("relay." + role,"{}"))
        require(p.optString("origin") == origin && p.has("access_token")) { tr(R.string.need_login) }
        val currentToken=p.getString("access_token")
        val canView = !personalViewer || runCatching {
            val payload=android.util.Base64.decode(currentToken.substringBefore('.'),android.util.Base64.URL_SAFE)
            JSONObject(payload.decodeToString()).optString("client")=="pocket-worker-android"
        }.getOrDefault(false)
        if (canView && currentToken != rejectedToken && p.getLong("expires_at") > System.currentTimeMillis() + 60_000) return@withLock currentToken
        val next = if (role == "worker") {
            val request = Request.Builder().url(origin + "/device/token")
                .header("Authorization","Bearer " + p.getString("refresh_token")).post(Transport.jsonBody(JSONObject())).build()
            Transport.read(request,http) { JSONObject(it.body!!.string()) }.also {
                require(it.getString("access_token").isNotBlank() && it.getString("refresh_token").isNotBlank() && it.getLong("expires_in") > 60)
            }
        }
        else Transport.json(origin + "/oauth/token",body=FormBody.Builder().add("client_id","pocket-worker-android")
            .add("grant_type","refresh_token").add("refresh_token",p.getString("refresh_token")).build())
        for (key in listOf("deviceId","generation","owner")) if (p.has(key)) next.put(key,p.getString(key))
        save(role,origin,next)
        next.getString("access_token")
    }
    suspend fun controller(path: String, data: JSONObject? = null, method: String = if (data == null) "GET" else "POST"): JSONObject {
        val origin = base
        return Transport.json(origin + path,access("controller",origin),data?.let(Transport::jsonBody),method)
    }
    fun pendingNativePair(): JSONObject? {
        val saved = store.get("relay.nativePair")
        if (saved.isEmpty()) return null
        val pending = JSONObject(saved)
        if (pending.optString("initialOrigin",pending.getString("origin")) == base) return pending
        store.put("relay.nativePair","")
        return null
    }

    fun forgetNativePair(handle: String? = null) {
        if (handle == null || pendingNativePair()?.optString("handle") == handle) store.put("relay.nativePair","")
    }

    suspend fun startNativePair(input: String): JSONObject {
        val original = base
        val link = input.trim().takeIf { it.startsWith("https://",ignoreCase=true) }?.let {
            val uri=java.net.URI(it)
            require(uri.rawPath in listOf("","/") && uri.rawQuery==null && uri.rawFragment?.startsWith("pair=")==true)
            RelayAddress.origin("https://"+uri.rawAuthority) to uri.rawFragment.removePrefix("pair=")
        }
        val origin = link?.first ?: original
        require(origin.isNotEmpty() && (origin==original || store.get("relay.worker").isEmpty())) { tr(R.string.bad_relay) }
        val value = link?.second ?: input.trim()
        val code = value.replace(" ", "")
        val (field, invitation) = when {
            code.matches(Regex("[0-9]{6}")) -> "code" to code
            value.matches(Regex("[0-9]{6}\\.[A-Za-z0-9_-]{43}")) -> "ticket" to value
            else -> throw IllegalArgumentException(tr(R.string.native_code_invalid))
        }
        val pending = pendingNativePair()?.takeIf { it.optString("invitation") == invitation && it.optString("origin")==origin }
            ?: JSONObject().put("origin", origin).put("initialOrigin",original)
                .put("invitation", invitation).put("handle", BrowserLogin.random()).put("verifier", BrowserLogin.random())
        store.put("relay.nativePair",pending.toString())
        val body = JSONObject().put("handle",pending.getString("handle"))
            .put("codeChallenge", BrowserLogin.challenge(pending.getString("verifier")))
            .put(field,invitation).put("language",AppLanguage.active())
        val response = Transport.json(origin + "/controller/pairings/native/start",body=Transport.jsonBody(body))
        check(base == original && pendingNativePair()?.optString("handle") == pending.getString("handle"))
        pending.put("phrase",response.getString("phrase")).put("name",response.getString("name"))
            .put("expiresAt",response.getString("expiresAt"))
        store.put("relay.nativePair",pending.toString())
        return pending
    }

    suspend fun finishNativePair(pending: JSONObject): Boolean {
        val origin = pending.getString("origin")
        val handle = pending.getString("handle")
        check(pendingNativePair()?.optString("handle") == handle) { tr(R.string.expired_code) }
        val body = JSONObject().put("handle",handle).put("verifier",pending.getString("verifier"))
        val result = Transport.json(origin + "/controller/pairings/native/finish",body=Transport.jsonBody(body))
        if (result.getString("state") == "WAITING") return false
        check(result.getString("state") == "CONNECTED" && pendingNativePair()?.optString("handle") == handle)
        require(result.getString("access_token").isNotBlank() && result.getString("refresh_token").isNotBlank())
        result.put("origin",origin).put("expires_at",System.currentTimeMillis()+result.getLong("expires_in")*1000)
        val updates=if (origin!=base) resetForOrigin(origin) else mutableMapOf()
        updates.putAll(mapOf("relay.controller" to result.toString(),"relay.nativePair" to "","relay.job" to "","relay.draft" to ""))
        store.putAll(updates)
        return true
    }

    fun pendingPair(): JSONObject? = store.get("relay.pair").takeIf { it.isNotEmpty() }?.let { raw ->
        runCatching { JSONObject(raw) }.getOrNull()?.takeIf { it.optString("origin",base) == base && it.has("pairingId") }
    }

    fun isCurrentPair(pair: JSONObject): Boolean =
        pendingPair()?.optString("pairingId") == pair.optString("pairingId")

    fun forgetPair(pair: JSONObject) {
        if (isCurrentPair(pair)) store.put("relay.pair","")
    }

    private suspend fun createPair(origin: String, keepDevice: Boolean): JSONObject {
        val proof = if (store.get("relay.worker").isEmpty()) null else try {
            access("worker",origin)
        } catch (e: HttpFailure) { if (!keepDevice && e.status in listOf(401,403,404)) null else throw e }
        check(!keepDevice || proof != null) { tr(R.string.need_login) }
        val body = Transport.jsonBody(JSONObject().put("name",android.os.Build.MODEL.take(80)))
        return try { Transport.json(origin + "/device/pairings",proof,body) }
        catch(e: HttpFailure) {
            if(keepDevice || proof==null || e.status !in listOf(401,403)) throw e
            Transport.json(origin + "/device/pairings",body=body)
        }
    }

    suspend fun startPair(previous: JSONObject? = pendingPair(), keepDevice: Boolean = false): JSONObject = pairLock.withLock {
        val origin = base
        val saved = pendingPair()
        if (saved?.optString("pairingId") != previous?.optString("pairingId")) {
            return@withLock checkNotNull(saved) { tr(R.string.expired_code) }
        }
        val next = if (saved == null) createPair(origin,keepDevice) else {
            saved.put("refreshPending",true)
            store.put("relay.pair",saved.toString())
            try {
                Transport.json(origin + "/device/pairings/" + saved.getString("pairingId") + "/refresh",
                    saved.getString("secret"),Transport.jsonBody(JSONObject()))
            } catch (e: HttpFailure) {
                check(origin == base && isCurrentPair(saved))
                when {
                    e.message == "PAIRING_CONFIRMED" -> {
                        val peer = requestPairStatus(origin,saved,true)
                        refreshLock.withLock { save("worker",origin,peer,paired=true) }
                        createPair(origin,true)
                    }
                    e.message in setOf("PAIRING_UNAVAILABLE","PAIRING_REPLACED") -> createPair(origin,keepDevice)
                    else -> {
                        if (e.status in 400..499) {
                            saved.remove("refreshPending")
                            store.put("relay.pair",saved.toString())
                        }
                        throw e
                    }
                }
            }
        }
        check(origin == base && (saved == null || isCurrentPair(saved)))
        next.put("origin",origin)
        store.put("relay.pair",next.toString())
        next
    }

    private suspend fun requestPairStatus(origin: String, pair: JSONObject, confirm: Boolean): JSONObject {
        val url = origin + "/device/pairings/" + pair.getString("pairingId") + if (confirm) "/confirm" else ""
        return Transport.json(url,pair.getString("secret"),if (confirm) Transport.jsonBody(JSONObject()) else null)
    }

    suspend fun pairStatus(confirm: Boolean = false, pair: JSONObject = checkNotNull(pendingPair())): JSONObject {
        val origin = base
        if (!confirm) {
            check(isCurrentPair(pair)) { tr(R.string.expired_code) }
            return requestPairStatus(origin,pair,false)
        }
        return pairLock.withLock {
            check(origin == base && isCurrentPair(pair) && pendingPair()?.optBoolean("refreshPending") != true) { tr(R.string.expired_code) }
            val result = requestPairStatus(origin,pair,true)
            check(origin == base && isCurrentPair(pair))
            refreshLock.withLock { save("worker",origin,result,paired=true) }
            forgetPair(pair)
            result
        }
    }
    suspend fun status(role: String): JSONObject {
        val origin = base
        val request = Request.Builder().url(origin + "/status").header("Authorization","Bearer " + access(role,origin))
            .header("X-Pocket-Role", role).build()
        return Transport.read(request) { JSONObject(it.body!!.string()) }
    }
    suspend fun claim(value: String): JSONObject {
        val input = value.trim()
        val ticket = if (input.startsWith(base + "/#pair=")) input.substringAfter("#pair=") else input.replace(" ","")
        return controller("/controller/pairings/claim",JSONObject().put(if (ticket.length == 6) "code" else "ticket",ticket))
    }
    suspend fun command(device: String, goal: String, requestId: String = UUID.randomUUID().toString()): String {
        val result = controller("/v1/commands",JSONObject().put("deviceId",device).put("goal",goal).put("requestId",requestId).put("language",AppLanguage.active()))
        return result.getString("commandId").also { store.put("relay.job",it) }
    }
}
