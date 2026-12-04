package dev.pocketworker.agent.core.llm

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import android.content.Context
import android.util.Base64
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.network.BrowserLogin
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

    suspend fun login(context: Context) {
        val host = store.get("plan.host").ifEmpty { ("urn:uuid:" + UUID.randomUUID()).also { store.put("plan.host", it) } }
        val old = JSONObject(store.get("plan.profile",store.get("plan.registration","{}")))
        val issued = old.optString("client_id")
        val params = mutableMapOf("client_id" to issued.ifEmpty { "dynamic_agent_client" },
            "ext_agent_host_id" to host, "scope" to "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct", "resource" to resource)
        if (issued.isEmpty()) params["agent_name_hint"] = tr(R.string.app_name)
        else if (old.has("id_token")) params["id_token_hint"] = old.getString("id_token")
        BrowserLogin.start(context, issuer + "/api/accounts/authorize", "/auth/callback", params, R.string.plan_connected) { grant ->
            exchangePlanGrant(grant, issued, old)
        }
    }

    private suspend fun exchangePlanGrant(grant: BrowserLogin.Grant, issued: String, old: JSONObject) {
        val client = grant.query.getQueryParameter("client_id") ?: issued
        require(client.isNotEmpty() && client != "dynamic_agent_client" && (issued.isEmpty() || client == issued))
        val body = FormBody.Builder().add("grant_type","authorization_code").add("client_id",client).add("resource",resource)
            .add("redirect_uri",grant.redirect).add("code_verifier",grant.verifier).add("code",grant.query.getQueryParameter("code")!!).build()
        val tokens = Transport.json(tokenUrl, body = body)
        val subject = verifyIdentity(tokens.getString("id_token"), client, grant.nonce)
        require(issued.isEmpty() || old.optString("sub") == subject)
        store.put("plan.registration",JSONObject().put("client_id",client).put("sub",subject).put("id_token",tokens.getString("id_token")).toString())
        if ("chatgpt.tokens.use.direct" !in tokens.optString("scope").split(" ")) {
            store.put("plan.reauth","required")
            error(tr(R.string.model_consent))
        }
        require(tokens.getString("access_token").isNotBlank() && tokens.getLong("expires_in") > 0)
        tokens.put("client_id",client).put("sub",subject).put("expires_at",System.currentTimeMillis() + tokens.getLong("expires_in") * 1000)
        store.put("plan.profile", tokens.toString())
        store.put("plan.reauth", "")
    }

    private suspend fun verifyIdentity(jwt: String, client: String, nonce: String): String {
        val parts = jwt.split("."); require(parts.size == 3)
        val header = JSONObject(decode(parts[0]).decodeToString())
        require(header.getString("alg") == "RS256")
        val keys = Transport.json(issuer + "/.well-known/jwks.json").getJSONArray("keys")
        val k = (0 until keys.length()).map(keys::getJSONObject).first { it.optString("kid") == header.getString("kid") && it.optString("kty") == "RSA" }
        val key = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(BigInteger(1,decode(k.getString("n"))),BigInteger(1,decode(k.getString("e")))))
        require(Signature.getInstance("SHA256withRSA").run { initVerify(key); update((parts[0] + "." + parts[1]).toByteArray()); verify(decode(parts[2])) })
        val c = JSONObject(decode(parts[1]).decodeToString())
        val aud = c.optJSONArray("aud")?.let { a -> (0 until a.length()).map(a::getString) } ?: listOf(c.optString("aud"))
        require(c.getString("iss") == issuer && client in aud && (aud.size == 1 || c.optString("azp") == client) &&
            c.getString("nonce") == nonce && c.getLong("exp") * 1000 > System.currentTimeMillis())
        return c.getString("sub")
    }

    private suspend fun access(force: Boolean): String {
        val p = JSONObject(store.get("plan.profile","{}"))
        if (!p.has("access_token")) throw Reauth()
        if (!force && p.getLong("expires_at") > System.currentTimeMillis() + 60_000) return p.getString("access_token")
        val b = FormBody.Builder().add("grant_type","refresh_token").add("client_id",p.getString("client_id"))
            .add("resource",resource).add("refresh_token",p.optString("refresh_token")).build()
        val t = try { Transport.json(tokenUrl,body=b) } catch (e: HttpFailure) {
            if (e.status in listOf(400,401)) throw Reauth()
            if (e.status == 403) error(tr(R.string.plan_restricted))
            throw e
        }
        if (t.has("scope") && "chatgpt.tokens.use.direct" !in t.getString("scope").split(" ")) throw Reauth()
        listOf("access_token","refresh_token","scope").filter(t::has).forEach { p.put(it,t.get(it)) }
        p.put("expires_at",System.currentTimeMillis() + t.getLong("expires_in") * 1000)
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
