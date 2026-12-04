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
    private fun exercise(denied: Boolean, failExchange: Boolean) = runBlocking {
        val opened=CompletableDeferred<Uri>()
        var exchanged=false
        val result=async {
            runCatching { BrowserLogin.authorize("https://example.invalid/authorize","/auth/callback",emptyMap(),
                R.string.plan_connected,{opened.complete(it)}) { grant ->
                assertEquals("example-code",grant.query.getQueryParameter("code"))
                if(failExchange) error("fixture rejected")
                exchanged=true
            } }
        }
        val auth=withTimeout(4000){opened.await()}
        val uri=Uri.parse(auth.getQueryParameter("redirect_uri"))
        assertTrue(request(uri,"state=wrong&code=do-not-echo").startsWith("HTTP/1.1 400"))
        val page=request(uri,"state="+auth.getQueryParameter("state")+(if(denied)"&error=access_denied" else "&code=example-code"))
        val expected=!denied && !failExchange
        assertEquals(expected,withTimeout(4000){result.await()}.isSuccess)
        assertEquals(expected,exchanged)
        assertTrue(page.contains("intent://auth/return"))
        assertFalse(page.contains("example-code"))
        assertEquals(expected,page.contains(tr(R.string.plan_connected)))
        assertEquals(expected,page.startsWith("HTTP/1.1 200"))
        if(denied) assertTrue(page.contains("CONSENT / access_denied"))
        if(failExchange) assertTrue(page.contains("TOKEN_EXCHANGE"))
    }
    @Test fun successAfterVerifiedExchange() = exercise(false,false)
    @Test fun deniedConsentShowsNoSuccess() = exercise(true,false)
    @Test fun failedExchangeShowsNoSuccess() = exercise(false,true)
}
