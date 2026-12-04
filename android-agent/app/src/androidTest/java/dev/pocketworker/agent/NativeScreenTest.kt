package dev.pocketworker.agent

import android.app.UiAutomation
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.accessibility.AgentAccessibilityService
import dev.pocketworker.agent.core.accessibility.Observation
import dev.pocketworker.agent.core.accessibility.ApprovalBinding
import dev.pocketworker.agent.core.accessibility.StaleApproval
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeScreenTest {
    @Test fun actualTreeInputClickAndScrollOnFixture() = runBlocking {
        assumeTrue(BuildConfig.FIXTURE_TARGET.isNotEmpty())
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val automation=instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val disposable=InstrumentationRegistry.getArguments().getString("pocketWorkerDisposable")=="true"
        val resolver=instrumentation.targetContext.contentResolver
        val setting=Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        val component=ComponentName(instrumentation.targetContext,AgentAccessibilityService::class.java)
        val previousServices=Settings.Secure.getString(resolver,setting)
        val previousEnabled=Settings.Secure.getInt(resolver,Settings.Secure.ACCESSIBILITY_ENABLED,0)
        val job = "native-screen"
        try {
            if(disposable) automation.adoptShellPermissionIdentity(android.Manifest.permission.WRITE_SECURE_SETTINGS)
            if(disposable && AgentAccessibilityService.current?.serviceInfo == null){
                val others=previousServices.orEmpty().split(':').filter { it.isNotBlank() && ComponentName.unflattenFromString(it)!=component }
                Settings.Secure.putString(resolver,setting,others.joinToString(":"))
                delay(450)
                Settings.Secure.putString(resolver,setting,(others+component.flattenToString()).joinToString(":"))
                Settings.Secure.putInt(resolver,Settings.Secure.ACCESSIBILITY_ENABLED,1)
            }
            val service=withTimeout(30_000){while(AgentAccessibilityService.current?.serviceInfo==null)delay(200);AgentAccessibilityService.current!!}
            assertTrue(service.selectApps(job,"Open an uninstalled app",false).isEmpty())
            assertEquals("",service.observe().pkg)
            assertTrue(service.selectApps(job,"Open Notebook Lab and write a draft",true).isNotEmpty())
            service.settle()
            instrumentation.targetContext.startActivity(Intent.makeRestartActivityTask(ComponentName(instrumentation.context, FixtureActivity::class.java)))
            val before=service.observe()
            service.perform(JSONObject().put("type","LAUNCH_APP").put("package",BuildConfig.FIXTURE_TARGET),before)
            suspend fun screen():Observation = withTimeout(12_000){
                var o=service.observe()
                while(o.pkg!=BuildConfig.FIXTURE_TARGET || !o.body.has("nodes")){delay(200);o=service.observe()}
                o
            }
            fun find(o:Observation,key:String,value:String):String {
                val arr=o.body.getJSONArray("nodes")
                return (0 until arr.length()).map(arr::getJSONObject).first {it.optString(key)==value}.getString("id")
            }
            suspend fun settledFixture(text:String):Observation = withTimeout(8000) {
                var fresh=screen()
                var prior:String
                do {
                    prior=fresh.fingerprint
                    delay(250)
                    fresh=screen()
                } while(fresh.fingerprint!=prior || !fresh.body.toString().contains(text))
                fresh
            }
            var o=settledFixture("시작 상태")
            service.perform(JSONObject().put("type","TYPE").put("nodeId",find(o,"description","검증 입력")).put("text","native-test"),o)
            o=settledFixture("native-test")
            val click=JSONObject().put("type","CLICK").put("nodeId",find(o,"text","검증 버튼"))
            val real=ApprovalBinding("검증 버튼",System.currentTimeMillis()+30000,android.os.SystemClock.elapsedRealtime()+30000)
            assertTrue(runCatching {service.perform(click,o,real.copy(rawLabel="replaced"))}.exceptionOrNull() is StaleApproval)
            assertTrue(runCatching {service.perform(click,o,real.copy(expiresAt=0))}.exceptionOrNull() is StaleApproval)
            assertFalse(screen().body.toString().contains("클릭 성공"))
            service.perform(click,o,real)
            o=settledFixture("클릭 성공")
            service.perform(JSONObject().put("type","SCROLL").put("dir","DOWN"),o)
            service.settle()
            assertNotEquals(o.fingerprint,screen().fingerprint)
            if(android.os.Build.VERSION.SDK_INT>=30){
                service.showStop(3)
                withTimeout(8000) {
                    while(service.windows.none {it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY})delay(100)
                }
                service.settle()
                val encoded = service.vision(screen())
                assertNotNull("Selected-app screenshot with the stop pill visible",encoded)
                val jpeg=android.util.Base64.decode(encoded,android.util.Base64.NO_WRAP)
                val bitmap=android.graphics.BitmapFactory.decodeByteArray(jpeg,0,jpeg.size)
                assertNotNull(bitmap);assertTrue(bitmap.width in 1..640 && bitmap.height in 1..640);bitmap.recycle()
                android.util.Log.i("PocketWorkerFixture","Selected Android window capture with stop pill verified")
            }
            service.releaseApps(job)
            assertEquals("",service.observe().pkg)
            assertTrue(service.selectApps("followup","이어서 거기서 내용을 편집해 줘",true).isNotEmpty())
            service.releaseApps("followup")
        } finally {
            AgentAccessibilityService.current?.showStop(null)
            AgentAccessibilityService.current?.releaseApps(job)
            if(disposable){
                Settings.Secure.putString(resolver,setting,previousServices)
                Settings.Secure.putInt(resolver,Settings.Secure.ACCESSIBILITY_ENABLED,previousEnabled)
                automation.dropShellPermissionIdentity()
            }
        }
    }
}
