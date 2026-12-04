package dev.pocketworker.agent.core.llm

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Context
import android.util.Base64
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.network.BrowserLogin
import dev.pocketworker.agent.core.network.LoginFailure
import dev.pocketworker.agent.core.network.LoginProblem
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

    suspend fun login(context: Context, awaitReturn: suspend () -> Unit, fresh: Boolean = false) {
        val host = store.get("plan.host").ifEmpty { ("urn:uuid:" + UUID.randomUUID()).also { store.put("plan.host", it) } }
        val old = registration(fresh)
        val issued = old.optString("client_id")
        val params = mutableMapOf("client_id" to issued.ifEmpty { "dynamic_agent_client" },
            "ext_agent_host_id" to host, "scope" to "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct", "resource" to resource)
        if (issued.isEmpty()) params["agent_name_hint"] = tr(R.string.app_name)
        else if (old.has("id_token")) params["id_token_hint"] = old.getString("id_token")
        if (issued.isNotEmpty() && old.optBoolean("needs_consent")) params["prompt"]="consent"
        val grant = BrowserLogin.start(context, issuer + "/api/accounts/authorize", "/auth/callback", params)
        withContext(Dispatchers.IO) { exchangePlanGrant(grant, issued, old, awaitReturn = awaitReturn) }
    }

    internal suspend fun exchangePlanGrant(grant: BrowserLogin.Grant, issued: String, old: JSONObject,
        exchange: suspend (FormBody) -> JSONObject = { Transport.issuerJson(LoginStage.TOKEN_EXCHANGE, tokenUrl, it) },
        loadKeys: suspend () -> JSONObject = ::identityKeys, awaitReturn: suspend () -> Unit = {}) {
        val supplied = grant.query.getQueryParameters("client_id")
        val client = supplied.singleOrNull() ?: issued
        if (supplied.size > 1 || client.isBlank() || client.length > 512 || client == "dynamic_agent_client" ||
            (issued.isNotEmpty() && client != issued)) throw LoginFailure(LoginStage.REGISTRATION)
        loginStep(LoginStage.STORAGE) { store.put("plan.pending_client",client) }
        awaitReturn()
        val tokens = loginStep(LoginStage.TOKEN_EXCHANGE) {
            val body = FormBody.Builder().add("grant_type","authorization_code").add("client_id",client).add("resource",resource)
                .add("redirect_uri",grant.redirect).add("code_verifier",grant.verifier).add("code",grant.query.getQueryParameter("code")!!).build()
            exchange(body)
        }
        val identity = (tokens.opt("id_token") as? String)?.takeIf { it.isNotBlank() }
            ?: throw LoginFailure(LoginStage.ID_FORMAT, problem = LoginProblem.ID_TOKEN_MISSING)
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
        val expires = validateBearer(tokens)
        tokens.put("client_id",client).put("sub",subject).put("expires_at",expires)
        loginStep(LoginStage.STORAGE) {
            store.putAll(mapOf("plan.profile" to tokens.toString(), "plan.registration" to record.toString(),
                "plan.pending_client" to "", "plan.reauth" to ""))
        }
    }

    private fun validateBearer(tokens: JSONObject): Long {
        if ((tokens.opt("access_token") as? String).isNullOrBlank()) {
            throw LoginFailure(LoginStage.TOKEN_RESPONSE, problem = LoginProblem.ACCESS_TOKEN_MISSING)
        }
        if (tokens.has("token_type") && !(tokens.opt("token_type") as? String).equals("Bearer", ignoreCase = true)) {
            throw LoginFailure(LoginStage.TOKEN_RESPONSE, problem = LoginProblem.TOKEN_TYPE)
        }
        val seconds = if (tokens.isNull("expires_in")) 3600L else tokens.opt("expires_in")?.toString()?.toLongOrNull()
        if (seconds == null || seconds <= 0) throw LoginFailure(LoginStage.TOKEN_RESPONSE, problem = LoginProblem.INVALID_EXPIRY)
        return System.currentTimeMillis() + seconds.coerceAtMost(86_400) * 1000
    }

    suspend fun checkSignInNetwork() {
        val metadata = Transport.issuerJson(LoginStage.DISCOVERY, issuer + "/.well-known/openid-configuration")
        loginStep(LoginStage.DISCOVERY) {
            require(metadata.optString("issuer") == issuer && metadata.optString("token_endpoint") == tokenUrl &&
                metadata.optString("jwks_uri") == issuer + "/.well-known/jwks.json")
        }
        val keys = identityKeys().optJSONArray("keys")
        if (keys == null || (0 until keys.length()).none { keys.optJSONObject(it)?.optString("kty") == "RSA" })
            throw LoginFailure(LoginStage.IDENTITY_KEYS)
    }

    private suspend fun identityKeys(): JSONObject {
        val url = issuer + "/.well-known/jwks.json"
        return try { Transport.issuerJson(LoginStage.IDENTITY_KEYS, url) } catch (e: LoginFailure) {
            if (e.http !in 500..599 && e.problem !in setOf(LoginProblem.CONNECTION_LOST, LoginProblem.TIMEOUT)) throw e
            Transport.issuerJson(LoginStage.IDENTITY_KEYS, url)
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
        return (c.opt("sub") as? String)?.takeIf { it.isNotBlank() } ?: throw LoginFailure(LoginStage.ID_FORMAT)
    }

    private suspend fun access(force: Boolean): String {
        val p = JSONObject(store.get("plan.profile","{}"))
        if (!p.has("access_token")) throw Reauth()
        if (!force && p.getLong("expires_at") > System.currentTimeMillis() + 60_000) return p.getString("access_token")
        if (p.optString("refresh_token").isBlank()) throw Reauth()
        val b = FormBody.Builder().add("grant_type","refresh_token").add("client_id",p.getString("client_id"))
            .add("resource",resource).add("refresh_token",p.optString("refresh_token")).build()
        val t = try { Transport.issuerJson(LoginStage.TOKEN_EXCHANGE, tokenUrl, b) } catch (e: LoginFailure) {
            if (e.safeCode in setOf("invalid_grant","invalid_refresh_token","token_expired","refresh_token_expired","refresh_token_invalidated","refresh_token_reused") || e.http == 401) throw Reauth()
            if (e.http == 403) error(tr(R.string.plan_restricted))
            throw e
        }
        if (t.has("scope") && "chatgpt.tokens.use.direct" !in t.getString("scope").split(" ")) throw Reauth()
        val expires = validateBearer(t)
        listOf("access_token","refresh_token","scope").filter { !t.isNull(it) }.forEach { p.put(it,t.get(it)) }
        p.put("expires_at",expires)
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
