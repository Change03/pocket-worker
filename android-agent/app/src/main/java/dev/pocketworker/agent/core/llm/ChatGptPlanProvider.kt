package dev.pocketworker.agent.core.llm

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import android.content.Context
import android.util.Base64
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.network.BrowserLogin
import dev.pocketworker.agent.core.network.LoginFailure
import dev.pocketworker.agent.core.network.LoginStage
import dev.pocketworker.agent.core.network.loginStep
import dev.pocketworker.agent.core.network.HttpFailure
import dev.pocketworker.agent.core.network.Transport
import okhttp3.FormBody
import org.json.JSONObject
import java.math.BigInteger
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.UUID

class Reauth : Exception(tr(R.string.need_reauth))
class ChatGptPlanProvider(private val store: SecureStore, private val countCall: suspend () -> Unit = {}) : LLMProvider {
    private val issuer = "https://auth.openai.com"
    private val tokenUrl = issuer + "/api/accounts/oauth/token"
    private val resource = "https://api.openai.com/v1"
    private fun decode(s: String) = Base64.decode(s, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    internal fun registration(fresh: Boolean = false): JSONObject {
        if (fresh) return JSONObject()
        val verified = JSONObject(store.get("plan.registration", store.get("plan.profile","{}")))
        val pendingId = store.get("plan.pending_client")
        return if (pendingId.isEmpty() || pendingId == verified.optString("client_id")) verified
            else JSONObject().put("client_id",pendingId)
    }

    suspend fun login(context: Context, fresh: Boolean = false) {
        val host = store.get("plan.host").ifEmpty { ("urn:uuid:" + UUID.randomUUID()).also { store.put("plan.host", it) } }
        val old = registration(fresh)
        val issued = old.optString("client_id")
        val params = mutableMapOf("client_id" to issued.ifEmpty { "dynamic_agent_client" },
            "ext_agent_host_id" to host, "scope" to "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct", "resource" to resource)
        if (issued.isEmpty()) params["agent_name_hint"] = tr(R.string.app_name)
        else if (old.has("id_token")) params["id_token_hint"] = old.getString("id_token")
        if (issued.isNotEmpty() && old.optBoolean("needs_consent")) params["prompt"]="consent"
        BrowserLogin.start(context, issuer + "/api/accounts/authorize", "/auth/callback", params, R.string.plan_connected) { grant ->
            exchangePlanGrant(grant, issued, old)
        }
    }

    internal suspend fun exchangePlanGrant(grant: BrowserLogin.Grant, issued: String, old: JSONObject,
        exchange: suspend (FormBody) -> JSONObject = { Transport.json(tokenUrl,body=it) },
        loadKeys: suspend () -> JSONObject = ::identityKeys) {
        val supplied = grant.query.getQueryParameters("client_id")
        val client = supplied.singleOrNull() ?: issued
        if (supplied.size > 1 || client.isBlank() || client.length > 512 || client == "dynamic_agent_client" ||
            (issued.isNotEmpty() && client != issued)) throw LoginFailure(LoginStage.REGISTRATION)
        loginStep(LoginStage.STORAGE) { store.put("plan.pending_client",client) }
        val tokens = loginStep(LoginStage.TOKEN_EXCHANGE) {
            val body = FormBody.Builder().add("grant_type","authorization_code").add("client_id",client).add("resource",resource)
                .add("redirect_uri",grant.redirect).add("code_verifier",grant.verifier).add("code",grant.query.getQueryParameter("code")!!).build()
            exchange(body)
        }
        val identity = tokens.optString("id_token")
        val subject = loginStep(LoginStage.ID_FORMAT) { verifyIdentity(identity,client,grant.nonce,loadKeys) }
        if (old.optString("sub").let { it.isNotEmpty() && it != subject }) throw LoginFailure(LoginStage.ACCOUNT_CHANGED)
        val record = JSONObject().put("client_id",client).put("sub",subject).put("id_token",identity)
        if ("chatgpt.tokens.use.direct" !in tokens.optString("scope").split(' ')) {
            loginStep(LoginStage.STORAGE) {
                store.put("plan.registration",record.put("needs_consent",true).toString())
                if (JSONObject(store.get("plan.profile","{}")).optString("client_id",client)==client) store.put("plan.reauth","required")
            }
            throw LoginFailure(LoginStage.PLAN_SCOPE)
        }
        loginStep(LoginStage.TOKEN_EXCHANGE) {
            require(tokens.optString("access_token").isNotBlank() && tokens.optString("token_type","Bearer").equals("Bearer",true))
            tokens.put("client_id",client).put("sub",subject).put("expires_at",expiresAt(tokens))
        }
        loginStep(LoginStage.STORAGE) {
            store.put("plan.profile",tokens.toString())
            store.put("plan.registration",record.toString())
            store.put("plan.pending_client","")
            store.put("plan.reauth","")
        }
    }

    private fun expiresAt(tokens: JSONObject): Long {
        val seconds = if (tokens.has("expires_in")) tokens.getLong("expires_in") else 3600L
        require(seconds > 0)
        return System.currentTimeMillis() + seconds.coerceAtMost(86_400) * 1000
    }

    private suspend fun identityKeys(): JSONObject {
        val url = issuer + "/.well-known/jwks.json"
        return try { Transport.json(url) } catch(e: java.io.IOException) {
            if(e is HttpFailure && e.status !in 500..599) throw e
            Transport.json(url)
        }
    }

    private suspend fun verifyIdentity(jwt: String, client: String, nonce: String, loadKeys: suspend () -> JSONObject): String {
        val parts = jwt.split(".")
        require(parts.size==3)
        val header = JSONObject(decode(parts[0]).decodeToString())
        if (header.optString("alg") != "RS256" || header.optString("kid").isBlank()) throw LoginFailure(LoginStage.ID_SIGNATURE)
        val key = loginStep(LoginStage.IDENTITY_KEYS) {
            val keys = loadKeys().getJSONArray("keys")
            val k = (0 until keys.length()).map(keys::getJSONObject).first { it.optString("kid")==header.getString("kid") && it.optString("kty")=="RSA" }
            KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(BigInteger(1,decode(k.getString("n"))),BigInteger(1,decode(k.getString("e")))))
        }
        loginStep(LoginStage.ID_SIGNATURE) {
            require(Signature.getInstance("SHA256withRSA").run { initVerify(key); update((parts[0]+"."+parts[1]).toByteArray()); verify(decode(parts[2])) })
        }
        val c = JSONObject(decode(parts[1]).decodeToString())
        val aud = c.optJSONArray("aud")?.let { a -> (0 until a.length()).map(a::getString) } ?: listOf(c.optString("aud"))
        if (c.optString("iss") != issuer) throw LoginFailure(LoginStage.ID_ISSUER)
        if (client !in aud || ((aud.size>1 || c.has("azp")) && c.optString("azp")!=client)) throw LoginFailure(LoginStage.ID_AUDIENCE)
        if (c.optString("nonce") != nonce) throw LoginFailure(LoginStage.ID_NONCE)
        if (c.optLong("exp") <= System.currentTimeMillis()/1000) throw LoginFailure(LoginStage.ID_EXPIRED)
        return c.getString("sub").also { require(it.isNotBlank()) }
    }

    private suspend fun access(force: Boolean): String {
        val p = JSONObject(store.get("plan.profile","{}"))
        if (!p.has("access_token")) throw Reauth()
        if (!force && p.getLong("expires_at") > System.currentTimeMillis() + 60_000) return p.getString("access_token")
        if (p.optString("refresh_token").isBlank()) throw Reauth()
        val b = FormBody.Builder().add("grant_type","refresh_token").add("client_id",p.getString("client_id"))
            .add("resource",resource).add("refresh_token",p.optString("refresh_token")).build()
        val t = try { Transport.json(tokenUrl,body=b) } catch (e: HttpFailure) {
            if (e.status in listOf(400,401)) throw Reauth()
            if (e.status == 403) error(tr(R.string.plan_restricted))
            throw e
        }
        if (t.has("scope") && "chatgpt.tokens.use.direct" !in t.getString("scope").split(" ")) throw Reauth()
        check(t.optString("access_token").isNotBlank())
        listOf("access_token","refresh_token","scope").filter(t::has).forEach { p.put(it,t.get(it)) }
        p.put("expires_at",expiresAt(t))
        store.put("plan.profile",p.toString())
        return p.getString("access_token")
    }

    private var discovered = ""
    private suspend fun discover(token: String): String {
        val models = Transport.json(resource + "/models",token).getJSONArray("models")
        val selected = store.get("model.plan")
        val visible = (0 until models.length()).map(models::getJSONObject).firstOrNull {
            it.optString("visibility") == "list" && (selected.isEmpty() || it.optString("slug") == selected)
        } ?: error(tr(R.string.model_unavailable))
        return visible.getString("slug")
    }

    private suspend fun <T> authenticated(call: suspend (String) -> T): T {
        try {
            return call(access(false))
        } catch (e: HttpFailure) {
            if (e.status == 403) error(tr(R.string.plan_restricted))
            if (e.status != 401) throw e
        }
        return try { call(access(true)) } catch (e: HttpFailure) {
            if (e.status == 403) error(tr(R.string.plan_restricted))
            if (e.status == 401) throw Reauth()
            throw e
        }
    }

    suspend fun checkConnection(): String = authenticated(::discover)

    override suspend fun next(input: JSONObject, jpeg: String?) = authenticated { token ->
        if (discovered.isEmpty()) discovered = discover(token)
        countCall()
        responses(token,discovered,input,jpeg,true)
    }
}
