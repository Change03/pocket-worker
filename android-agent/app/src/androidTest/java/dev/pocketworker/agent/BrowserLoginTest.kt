package dev.pocketworker.agent

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.pocketworker.agent.core.network.BrowserLogin
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.Socket

@RunWith(AndroidJUnit4::class)
class BrowserLoginTest {
    private suspend fun request(uri: Uri, query: String): String = withContext(Dispatchers.IO) {
        Socket("127.0.0.1",uri.port).use { socket ->
            val bytes=("GET "+uri.path+"?"+query+" HTTP/1.1\r\nhOsT:\t127.0.0.1:"+uri.port+"\r\nConnection: close\r\n\r\n").toByteArray()
            socket.getOutputStream().apply { write(bytes); flush() }
            socket.getInputStream().readBytes().decodeToString()
        }
    }
    private fun exercise(query: String, expectedDiagnostic: String?) = runBlocking {
        val opened = CompletableDeferred<Uri>()
        val received = async {
            runCatching {
                BrowserLogin.receiveGrant("https://example.invalid/authorize", "/auth/callback", emptyMap()) { opened.complete(it) }
            }
        }
        val auth = withTimeout(4000) { opened.await() }
        val uri = Uri.parse(auth.getQueryParameter("redirect_uri"))
        assertTrue(request(uri, "state=wrong&code=do-not-echo").startsWith("HTTP/1.1 400"))
        val page = request(uri, "state=" + auth.getQueryParameter("state") + query)
        val result = withTimeout(4000) { received.await() }
        assertTrue(page.contains("intent://auth/return"))
        assertFalse(page.contains("example-code"))
        assertFalse(page.contains(tr(R.string.plan_connected)))
        if (expectedDiagnostic == null) {
            assertTrue(page.startsWith("HTTP/1.1 200"))
            assertTrue(page.contains(tr(R.string.auth_received)))
            val grant = result.getOrThrow()
            assertEquals("example-code", grant.query.getQueryParameter("code"))
            assertEquals(auth.getQueryParameter("code_challenge"), BrowserLogin.challenge(grant.verifier))
            assertEquals(auth.getQueryParameter("redirect_uri"), grant.redirect)
        } else {
            assertTrue(page.startsWith("HTTP/1.1 400"))
            assertTrue(page.contains(expectedDiagnostic))
            assertTrue(result.isFailure)
        }
    }
    @Test fun verifiedCallbackReturnsToAppWithoutClaimingConnection() = exercise("&code=example-code", null)
    @Test fun deniedConsentShowsNoSuccess() = exercise("&error=access_denied", "CONSENT / access_denied")
    @Test fun duplicateCodesNeverReachExchange() = exercise("&code=example-code&code=other", "CALLBACK")
}
