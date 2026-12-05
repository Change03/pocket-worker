package dev.pocketworker.agent

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import android.view.accessibility.AccessibilityWindowInfo
import android.app.UiAutomation
import android.content.ComponentName
import android.content.Intent
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.accessibility.AgentAccessibilityService
import dev.pocketworker.agent.core.network.RelayApi
import dev.pocketworker.agent.core.network.WorkerForegroundService
import dev.pocketworker.agent.ui.MainActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

class LiveDirectTest {
    @Test fun optInExternalSessionDrivesThePairedAndroidWorker(): Unit = runBlocking {
        val args=InstrumentationRegistry.getArguments()
        val test=InstrumentationRegistry.getInstrumentation()
        assumeTrue(args.getString("pocketWorkerLiveDirect")=="true" && args.getString("pocketWorkerDisposable")=="true" &&
            BuildConfig.FIXTURE_TARGET==test.context.packageName && BuildConfig.DEFAULT_RELAY_ORIGIN.isNotBlank())
        val context=test.targetContext
        val automation=test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        if (Build.VERSION.SDK_INT >= 33) automation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val notices = context.getSystemService(NotificationManager::class.java)
        suspend fun progressNotice(step: Int): Notification = withTimeout(6_000) {
            var notice: Notification?
            do {
                notice = notices.activeNotifications.map { it.notification }.firstOrNull {
                    it.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() == tr(R.string.worker_step, step)
                }
                if (notice == null) delay(100)
            } while (notice == null)
            notice
        }
        val store=SecureStore(context)
        require(store.get("relay.worker").isEmpty() && store.get("relay.controller").isEmpty())
        val original=listOf("relay.base","relay.worker","relay.pair","relay.ledger").associateWith { store.get(it) }
        val api=RelayApi(store)
        val root=BuildConfig.DEFAULT_RELAY_ORIGIN.toHttpUrl()
        val remote=OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false).build()
        val browser=remote.newBuilder().cookieJar(object:CookieJar {
            val cookies=mutableMapOf<Triple<String,String,String>,Cookie>()
            override fun saveFromResponse(url:HttpUrl,newCookies:List<Cookie>) {
                for (c in newCookies) cookies[Triple(c.name,c.domain,c.path)]=c
            }
            override fun loadForRequest(url:HttpUrl)=cookies.values.filter { it.expiresAt>System.currentTimeMillis() && it.matches(url) }
        }).build()
        var key:String?=null
        fun call(path:String,expected:Int=200,body:RequestBody?=null,method:String=if(body==null)"GET" else "POST",delegate:Boolean=false):Pair<String?,String> {
            val url=root.resolve(path)!!
            require(url.scheme==root.scheme && url.host==root.host && url.port==root.port)
            val req=Request.Builder().url(url).method(method,body)
            if(delegate) req.header("Authorization","Bearer "+requireNotNull(key))
            else req.header("Origin",BuildConfig.DEFAULT_RELAY_ORIGIN.trimEnd('/'))
            return (if(delegate)remote else browser).newCall(req.build()).execute().use {
                assertEquals(url.encodedPath,expected,it.code)
                it.header("Location") to it.body!!.string()
            }
        }
        fun json(o:JSONObject)=o.toString().toRequestBody("application/json".toMediaType())
        val worker=Intent(context,WorkerForegroundService::class.java)
        var grantId:String?=null
        var device:String?=null
        var signedIn=false
        try {
            context.startActivity(Intent.makeRestartActivityTask(ComponentName(test.context, FixtureActivity::class.java)))
            withTimeout(15_000) { while(automation.rootInActiveWindow?.findAccessibilityNodeInfosByText("시작 상태").isNullOrEmpty()) delay(100) }
            context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            withTimeout(15_000) { while(automation.rootInActiveWindow?.packageName!=context.packageName) delay(100) }
            api.configure(BuildConfig.DEFAULT_RELAY_ORIGIN)
            val offer=api.startPair()
            call(call("/web/login?lang=en",303).first!!)
            call("/oauth/pair",302,FormBody.Builder().add("digits",offer.getString("code")).add("ticket",offer.getString("ticket")).build())
            assertTrue(call("/oauth/pair/status").second.contains(api.pairStatus().getString("phrase")))
            device=api.pairStatus(confirm=true).getString("deviceId")
            assertEquals("/#paired",call(call("/oauth/pair/status",302).first!!,303).first)
            signedIn=true
            val grant=JSONObject(call("/delegates",201,json(JSONObject().put("deviceIds",JSONArray().put(device)).put("duration","1h").put("directApp","Notebook Lab"))).second)
            key=grant.getString("token");grantId=grant.getString("id")
            context.startForegroundService(worker)
            withTimeout(20_000){WorkerForegroundService.connected.first { it }}
            val before=api.status("worker").getInt("daily_gpt_calls")
            val request=JSONObject().put("deviceId",device).put("requestId",UUID.randomUUID().toString()).put("goal","Use the notebook fixture").put("language","en")
            val job=JSONObject(call("/jobs",202,json(request),delegate=true).second).getString("commandId")
            for (step in 1..4) {
                withTimeout(18_000) { WorkerForegroundService.timeline.first { list -> list.any {
                    it.optString("commandId")==job && it.optInt("step")==step && it.optString("display_status").contains("external agent")
                } } }
                delay(500)
                fun latest()=JSONObject(call("/jobs/"+job,delegate=true).second).optJSONObject("directTurn")
                val turn=latest() ?: run { delay(1000); requireNotNull(latest()) }
                val controls=turn.getJSONArray("controls")
                val entries=(0 until controls.length()).map(controls::getJSONObject)
                val action=when(step){
                    1 -> { assertFalse(turn.getBoolean("inApp")); JSONObject().put("type","OPEN") }
                    2 -> {
                        assertTrue(turn.getJSONArray("text").toString().contains("시작 상태"))
                        JSONObject().put("type","TYPE").put("nodeId",entries.single { it.getString("kind")=="field" }.getString("id")).put("text","fixture query")
                    }
                    3 -> {
                        assertTrue(requireNotNull(AgentAccessibilityService.current).windows.none { it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY })
                        assertTrue(progressNotice(step).flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
                        assertFalse(turn.toString().contains("fixture query"))
                        JSONObject().put("type","CLICK").put("nodeId",entries.single { it.getString("label")=="검증 버튼" }.getString("id"))
                    }
                    else -> {
                        assertTrue(turn.getJSONArray("text").toString().contains("클릭 성공"))
                        JSONObject().put("type","DONE").put("result","Verified native click")
                    }
                }
                call("/jobs/"+job+"/actions",202,json(JSONObject().put("turnId",turn.getString("turnId")).put("action",action)),delegate=true)
            }
            withTimeout(10_000) { WorkerForegroundService.timeline.first { list -> list.any { it.optString("commandId")==job && it.optString("state")=="DONE" } } }
            assertEquals(before,api.status("worker").getInt("daily_gpt_calls"))
            Log.i("PocketWorkerFixture","Live direct grant opened the Android fixture, entered text and clicked a verified button with zero worker model calls")
            val next = JSONObject(request.toString()).put("requestId", UUID.randomUUID().toString())
            val nextJob = JSONObject(call("/jobs", 202, json(next), delegate = true).second).getString("commandId")
            withTimeout(18_000) { WorkerForegroundService.timeline.first { list -> list.any {
                it.optString("commandId") == nextJob && it.optInt("step") == 1 && it.optString("display_status").contains("external agent")
            } } }
            progressNotice(1).actions.single { it.title.toString() == tr(R.string.stop) }.actionIntent.send()
            withTimeout(6_000) { WorkerForegroundService.running.first { !it } }
            Log.i("PocketWorkerFixture", "Unobstructed editor, quiet progress notification and manual stop verified during direct jobs")
        } finally {
            context.stopService(worker)
            try {
                if(grantId!=null)call("/delegates/"+grantId,method="DELETE")
            } finally {
                try {
                    if(signedIn && device!=null)call("/v1/devices/"+device,method="DELETE")
                    if(signedIn)call("/web/logout",204,json(JSONObject()))
                } finally { store.putAll(original) }
            }
        }
    }
}
