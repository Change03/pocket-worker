package dev.pocketworker.agent

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.llm.ChatGptPlanProvider
import dev.pocketworker.agent.core.network.BrowserLogin
import dev.pocketworker.agent.core.network.HttpFailure
import dev.pocketworker.agent.core.network.LoginFailure
import dev.pocketworker.agent.core.network.LoginStage
import androidx.lifecycle.SavedStateHandle
import dev.pocketworker.agent.ui.LoginState
import dev.pocketworker.agent.core.network.Transport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey

class PlanGrantTest {
    private val store = SecureStore(InstrumentationRegistry.getInstrumentation().targetContext)
    private val provider = ChatGptPlanProvider(store)
    private val client = "oaiapp_local_test"
    private val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val keyring = (key.public as RSAPublicKey).let { k -> JSONObject().put("keys",JSONArray().put(JSONObject()
        .put("kid","test").put("kty","RSA").put("n",BrowserLogin.encode(k.modulus.toByteArray())).put("e",BrowserLogin.encode(k.publicExponent.toByteArray())))) }
    private val names = listOf("plan.profile","plan.registration","plan.pending_client","plan.reauth")
    private val previous = mutableMapOf<String,String>()
    @Before fun isolate() { for (name in names) { previous[name]=store.get(name); store.put(name,"") } }
    @After fun restore() { previous.forEach { (name,value) -> store.put(name,value) } }

    private fun grant(first: Boolean): BrowserLogin.Grant {
        val callback="http://127.0.0.1:5678/auth/callback"
        return BrowserLogin.Grant(Uri.parse(callback+"?code=fixture"+if(first)"&client_id="+client else ""),callback,"proof","nonce")
    }
    private fun response(nonce: String = "nonce", scope: String = "chatgpt.tokens.use.direct"): JSONObject {
        val payload=JSONObject().put("iss","https://auth.openai.com").put("sub","subject").put("aud",client)
            .put("nonce",nonce).put("exp",System.currentTimeMillis()/1000+1800)
        val signed=BrowserLogin.encode("""{"alg":"RS256","kid":"test"}""".toByteArray())+"."+BrowserLogin.encode(payload.toString().toByteArray())
        val sig=Signature.getInstance("SHA256withRSA").run { initSign(key.private); update(signed.toByteArray()); sign() }
        return JSONObject().put("id_token",signed+"."+BrowserLogin.encode(sig)).put("access_token","fixture-access").put("scope",scope)
    }

    @Test fun freshCodeAfterFailedExchangeReusesRegistration() = runBlocking {
        val bad=runCatching { provider.exchangePlanGrant(grant(true),"",JSONObject(),{throw HttpFailure(400,oauthError="invalid_grant")},{keyring}) }.exceptionOrNull()
        assertEquals("TOKEN_EXCHANGE / HTTP 400 / invalid_grant",(bad as LoginFailure).diagnostic)
        assertTrue(store.get("plan.profile").isEmpty())
        val old=provider.registration()
        assertEquals(client,old.getString("client_id"))
        provider.exchangePlanGrant(grant(false),client,old,{response()},{keyring})
        assertEquals("subject",JSONObject(store.get("plan.profile")).getString("sub"))
        assertTrue(store.get("plan.pending_client").isEmpty())
    }
    @Test fun planPermissionAndAccountAreVerifiedBeforeUse() = runBlocking {
        val failure=runCatching { provider.exchangePlanGrant(grant(true),"",JSONObject(),{response(scope="openid")},{keyring}) }.exceptionOrNull()
        assertEquals(LoginStage.PLAN_SCOPE,(failure as LoginFailure).stage)
        assertTrue(provider.registration().getBoolean("needs_consent"))
        assertTrue(store.get("plan.profile").isEmpty())
        val wrong=runCatching { provider.exchangePlanGrant(grant(false),client,provider.registration(),{response(nonce="wrong")},{keyring}) }.exceptionOrNull()
        assertEquals(LoginStage.ID_NONCE,(wrong as LoginFailure).stage)
        val changed=runCatching {provider.exchangePlanGrant(grant(false),client,JSONObject().put("sub","different"),{response()},{keyring})}.exceptionOrNull()
        assertEquals(LoginStage.ACCOUNT_CHANGED,(changed as LoginFailure).stage)
        assertTrue(store.get("plan.profile").isEmpty())
    }
    @Test fun exchangeWaitsForForegroundAndSendsExactGrantOnceOverTls() = runBlocking {
        withIssuerServer { server, http ->
            server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(response().toString()))
            val login = LoginState(SavedStateHandle())
            val waiting = CompletableDeferred<Unit>()
            val grant = grant(true)
            val result = async {
                provider.exchangePlanGrant(grant, "", JSONObject(), { body ->
                    Transport.issuerJson(LoginStage.TOKEN_EXCHANGE, server.url("/token").toString(), body, http)
                }, { keyring }, {
                    waiting.complete(Unit)
                    login.awaitReturn()
                })
            }
            withTimeout(4000) { waiting.await() }
            assertEquals(client, provider.registration().getString("client_id"))
            assertEquals(0, server.requestCount)
            assertTrue(store.get("plan.profile").isEmpty())
            login.setResumed(true)
            withTimeout(8000) { result.await() }
            val posted = server.takeRequest()
            assertEquals("/token", posted.path)
            assertEquals("POST", posted.method)
            assertEquals("application/x-www-form-urlencoded", posted.getHeader("Content-Type"))
            assertEquals("application/json", posted.getHeader("Accept"))
            val params = Uri.parse("https://fixture.invalid/?" + posted.body.readUtf8())
            assertEquals(setOf("client_id","grant_type","code","redirect_uri","resource","code_verifier"), params.queryParameterNames)
            assertEquals("authorization_code",params.getQueryParameter("grant_type"))
            assertEquals(client,params.getQueryParameter("client_id"))
            assertEquals(grant.redirect,params.getQueryParameter("redirect_uri"))
            assertEquals(grant.verifier,params.getQueryParameter("code_verifier"))
            assertEquals("fixture",params.getQueryParameter("code"))
            assertEquals("https://api.openai.com/v1",params.getQueryParameter("resource"))
            assertEquals(1, server.requestCount)
            assertEquals("subject",JSONObject(store.get("plan.profile")).getString("sub"))
        }
    }

    @Test fun responseShapeAndNullExpiryDoNotBecomeNetworkErrors() = runBlocking {
        for ((field, value, detail) in listOf(
            Triple("access_token", JSONObject.NULL, "ACCESS_TOKEN_MISSING"),
            Triple("token_type", "unknown", "TOKEN_TYPE"),
            Triple("expires_in", "bad", "INVALID_EXPIRY")
        )) {
            val failure = runCatching { provider.exchangePlanGrant(grant(true), "", JSONObject(),
                { response().put(field,value) }, { keyring }) }.exceptionOrNull() as LoginFailure
            assertEquals("TOKEN_RESPONSE / " + detail, failure.diagnostic)
            assertTrue(store.get("plan.profile").isEmpty())
        }
        provider.exchangePlanGrant(grant(true), "", JSONObject(), { response().put("expires_in",JSONObject.NULL) }, { keyring })
        assertTrue(JSONObject(store.get("plan.profile")).getLong("expires_at") > System.currentTimeMillis())
    }
}
