package dev.pocketworker.agent

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.llm.ChatGptPlanProvider
import dev.pocketworker.agent.core.network.LoginFailure
import dev.pocketworker.agent.core.network.LoginStage
import dev.pocketworker.agent.core.network.Transport
import dev.pocketworker.agent.core.network.loginStep
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

internal suspend fun withIssuerServer(test: suspend (MockWebServer, OkHttpClient) -> Unit) {
    val certificate = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
    val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
    val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    MockWebServer().use { server ->
        server.useHttps(serverTls.sslSocketFactory(),false)
        server.start(InetAddress.getByName("localhost"),0)
        val client = Transport.http.newBuilder().sslSocketFactory(clientTls.sslSocketFactory(),clientTls.trustManager).build()
        try { test(server, client) } finally { client.connectionPool.evictAll() }
    }
}

class IssuerTransportTest {
    private val stage = LoginStage.TOKEN_EXCHANGE

    @Test fun aReceivedGrantIsNeverAutomaticallyPostedTwice() = runBlocking {
        withIssuerServer { server, client ->
            server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After","0")
                .setBody("""{"error":"temporarily_unavailable","detail":"SECRET_FIXTURE"}"""))
            server.enqueue(MockResponse().setBody("{}"))
            val failure = runCatching { Transport.issuerJson(stage, server.url("/token").toString(),
                FormBody.Builder().add("code","SECRET_FIXTURE").build(), client) }.exceptionOrNull() as LoginFailure
            assertEquals("TOKEN_EXCHANGE / HTTP 503 / temporarily_unavailable", failure.diagnostic)
            assertFalse(failure.message.contains("SECRET_FIXTURE"))
            assertEquals(1,server.requestCount)
        }
    }

    @Test fun successfulHttpWithUnreadableOrOversizedBodyRetainsStatusWithoutLeakingIt() = runBlocking {
        withIssuerServer { server, client ->
            for ((body, problem) in listOf("<html>PRIVATE_NETWORK_PAGE</html>" to "NON_JSON", "x".repeat(270000) to "RESPONSE_TOO_LARGE")) {
                server.enqueue(MockResponse().setBody(body))
                val failure = runCatching { Transport.issuerJson(stage, server.url("/token").toString(), client = client) }
                    .exceptionOrNull() as LoginFailure
                assertEquals("TOKEN_EXCHANGE / HTTP 200 / " + problem, failure.diagnostic)
                assertFalse(failure.message.contains("PRIVATE_NETWORK_PAGE"))
            }
        }
    }

    @Test fun deviceNetworkErrorsHaveDistinctPrivateDiagnostics() = runBlocking {
        for ((cause, detail) in listOf(UnknownHostException() to "DNS", SSLHandshakeException("private") to "TLS",
            SocketTimeoutException() to "TIMEOUT", EOFException() to "CONNECTION_LOST")) {
            val failure = runCatching { loginStep(stage) { throw IOException("SECRET_FIXTURE", cause) } }.exceptionOrNull() as LoginFailure
            assertEquals("TOKEN_EXCHANGE / " + detail, failure.diagnostic)
            assertFalse(failure.message.contains("SECRET_FIXTURE"))
        }
    }

    @Test fun optInPublicOpenAiConnectionFromThisAndroid(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("pocketWorkerLiveIssuer") == "true")
        val store = SecureStore(InstrumentationRegistry.getInstrumentation().targetContext)
        ChatGptPlanProvider(store).checkSignInNetwork()
        Log.i("PocketWorkerFixture", "Android verified the public OpenAI issuer and RSA signing keys")
        val noCredentials = FormBody.Builder().add("grant_type", "authorization_code").build()
        val rejected = runCatching {
            Transport.issuerJson(stage, "https://auth.openai.com/api/accounts/oauth/token", noCredentials)
        }.exceptionOrNull() as? LoginFailure
        assertTrue(rejected?.diagnostic ?: "Expected an OAuth client error", rejected?.http in setOf(400,401))
        Log.i("PocketWorkerFixture", "Public token endpoint rejected the credential-free probe with HTTP " + rejected?.http)
    }
}
