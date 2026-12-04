package dev.pocketworker.agent

import android.app.UiAutomation
import android.content.ComponentName
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.accessibility.*
import dev.pocketworker.agent.core.agent.AgentEngine
import dev.pocketworker.agent.core.llm.LLMProvider
import dev.pocketworker.agent.ui.MainActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DynamicScreenTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val job = UUID.randomUUID().toString()

    private fun entries(body: JSONObject): List<JSONObject> {
        val nodes = body.optJSONArray("nodes") ?: return emptyList()
        return (0 until nodes.length()).map(nodes::getJSONObject)
    }
    private fun marker(body: JSONObject) = entries(body).firstOrNull { it.optString("text").startsWith("Banner ") }?.optString("text")
    private fun click(body: JSONObject) = JSONObject().put("type", "CLICK").put("nodeId",
        entries(body).first { it.optString("text") == "Search" }.getString("id"))
    private suspend fun awaitScreen(service: AgentAccessibilityService, stage: String = "fixture", matches: (JSONObject) -> Boolean): Observation {
        var o = service.observe()
        return withTimeoutOrNull(8000) {
            while (o.pkg != BuildConfig.FIXTURE_TARGET || !matches(o.body)) { delay(60); o = service.observe() }
            o
        } ?: throw AssertionError("$stage: ${o.pkg} ${entries(o.body).take(10).map { it.optString("text") }}")
    }

    private fun fixture(block: suspend (AgentAccessibilityService, (String) -> Unit) -> Unit) = runBlocking {
        assumeTrue(BuildConfig.FIXTURE_TARGET.isNotEmpty() && InstrumentationRegistry.getArguments().getString("pocketWorkerDisposable") == "true")
        val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val context = test.targetContext
        val resolver = context.contentResolver
        val setting = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        val previous = Settings.Secure.getString(resolver, setting)
        val enabled = Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
        val component = ComponentName(context, AgentAccessibilityService::class.java)
        val activity = test.context.packageName + "/dev.pocketworker.agent.DynamicNotebookActivity"
        fun show(change: String) {
            val flags = if (change.isEmpty()) "-f 0x10008000" else "--activity-single-top --es change $change"
            val command = "am start -W $flags -n $activity"
            val output = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { it.readBytes().decodeToString() }
            assertTrue(output, output.contains("Status: ok"))
        }
        try {
            automation.adoptShellPermissionIdentity(android.Manifest.permission.WRITE_SECURE_SETTINGS)
            val others = previous.orEmpty().split(':').filter { it.isNotBlank() && ComponentName.unflattenFromString(it) != component }
            if (AgentAccessibilityService.current?.serviceInfo == null) {
                Settings.Secure.putString(resolver, setting, others.joinToString(":"))
                delay(450)
                Settings.Secure.putString(resolver, setting, (others + component.flattenToString()).joinToString(":"))
                Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            }
            suspend fun ready(): AgentAccessibilityService? {
                val bound = AgentAccessibilityService.current ?: return null
                return bound.takeIf { runCatching { it.selectApps(job, "Search Notebook Lab", false).isNotEmpty() }.getOrDefault(false) }
            }
            val service = withTimeout(30_000) {
                var bound = ready()
                while (bound == null) { delay(100); bound = ready() }
                bound
            }
            show("")
            awaitScreen(service) { marker(it) != null && entries(it).any { n -> n.optString("text") == "Search" } }
            block(service, ::show)
        } finally {
            AgentAccessibilityService.current?.releaseApps(job)
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Settings.Secure.putString(resolver, setting, previous)
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, enabled)
            automation.dropShellPermissionIdentity()
        }
    }

    @Test fun movingBannerAndShiftedControlCompleteWithoutReplanning() = fixture { service, show ->
        var calls = 0
        var dispatches = 0
        val statuses = mutableListOf<String>()
        val diagnostics = mutableListOf<String>()
        val device = object : AgentDevice by service {
            override suspend fun perform(action: JSONObject, o: Observation, approval: ApprovalBinding?) {
                awaitScreen(service, "banner before dispatch") { marker(it) != marker(o.body) }
                service.perform(action, o, approval)
                dispatches++
            }
        }
        val model = object : LLMProvider {
            override suspend fun next(input: JSONObject, jpeg: String?): JSONObject {
                val body = input.getJSONObject("screen")
                val action = when (++calls) {
                    1 -> {
                        val bounds = entries(body).first { it.optString("text") == "Search" }.getJSONArray("bounds")
                        val oldId = click(body).getString("nodeId")
                        show("shift")
                        val shifted = awaitScreen(service, "shifted controls") { it.toString().contains("Weather") }
                        assertNotEquals(oldId, click(shifted.body).getString("nodeId"))
                        JSONObject().put("type","CLICK").put("x",(bounds.getInt(0)+bounds.getInt(2))/2).put("y",(bounds.getInt(1)+bounds.getInt(3))/2)
                    }
                    2 -> {
                        assertTrue(body.toString().contains("Clicks 1"))
                        val field = entries(body).first { it.optString("description") == "Search field" }
                        awaitScreen(service, "banner before plan") { marker(it) != marker(body) }
                        JSONObject().put("type","TYPE").put("nodeId",field.getString("id")).put("text","local query")
                    }
                    3 -> {
                        assertTrue(body.toString().contains("local query"))
                        awaitScreen(service) { marker(it) != marker(body) }
                        JSONObject().put("type","SCROLL").put("dir","DOWN")
                    }
                    4 -> {
                        assertFalse(entries(body).any { it.optString("text") == "Search" })
                        JSONObject().put("type","DONE").put("result","Verified")
                    }
                    else -> error("Unexpected replan")
                }
                return action.put("display_status","Fixture step $calls")
            }
        }
        val command = JSONObject().put("commandId", job).put("goal","Search Notebook Lab for a local article").put("type","COMMAND")
            .put("language","en").put("deadline", Instant.now().plusSeconds(60).toString())
        lateinit var engine: AgentEngine
        engine = AgentEngine(SecureStore(test.targetContext), command, { raw ->
            val frame = JSONObject(raw)
            if (frame.optString("type") == "REPORT") {
                statuses.add(frame.getString("state"))
                engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq")))
                if (frame.getString("state").startsWith("PENDING")) engine.receive(JSONObject().put("type","CANCEL"))
            }
            true
        }, { diagnostics.add(it) }, { device }, model)
        engine.run()
        assertEquals(diagnostics.joinToString("\n"), listOf("RUNNING","RUNNING","RUNNING","RUNNING","DONE"), statuses)
        assertEquals(4,calls)
        assertEquals(3,dispatches)
        android.util.Log.i("PocketWorkerFixture","Moving banner: coordinate click, text and scroll completed without a replan")
    }

    @Test fun directBrowserHandlesTwoTargetChangesThenClosesPopupAndSearches() = fixture { service, show ->
        show("catalog")
        awaitScreen(service) { it.toString().contains("9,900") }
        val reports=mutableListOf<String>()
        var turns=0
        val secretText="local draft"
        val command=JSONObject().put("type","COMMAND").put("commandId",job).put("goal","Search for an article")
            .put("directApp","Notebook Lab").put("deadline",Instant.now().plusSeconds(90).toString())
        lateinit var engine:AgentEngine
        engine=AgentEngine(SecureStore(test.targetContext),command,{ raw ->
            val f=JSONObject(raw)
            assertEquals("REPORT",f.getString("type"))
            reports+=f.getString("state")
            val turn=f.optJSONObject("directTurn")
            if (turn!=null) {
                assertTrue(turn.getBoolean("inApp"))
                assertFalse(turn.toString().contains(secretText))
                val controls=turn.getJSONArray("controls")
                val items=(0 until controls.length()).map(controls::getJSONObject)
                fun tap(label:String)=JSONObject().put("type","CLICK").put("nodeId",items.single { it.getString("label")==label }.getString("id"))
                val action=when (++turns) {
                    1 -> tap("Search").also { show("rename") }
                    2 -> tap("Open sponsor").also { show("popup") }
                    3 -> tap("Close")
                    4 -> JSONObject().put("type","TYPE").put("nodeId",items.single { it.getString("kind")=="field" }.getString("id")).put("text",secretText)
                    5 -> tap("Search")
                    6 -> {
                        assertTrue(service.observe().body.toString().contains("Clicks 1"))
                        JSONObject().put("type","DONE").put("result","Search completed")
                    }
                    else -> error("Unexpected browser turn $turns")
                }
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",turn.getString("turnId")).put("action",action))
            }
            if (f.getString("state").startsWith("PENDING")) engine.receive(JSONObject().put("type","CANCEL"))
            engine.receive(JSONObject().put("type","ACK").put("seq",f.getInt("seq")))
            true
        }, {}, {service}, object:LLMProvider{
            override suspend fun next(input:JSONObject,jpeg:String?):JSONObject = error("Direct control called a model")
        })
        engine.run()
        assertEquals(reports.toString(),"DONE",reports.last())
        assertEquals(6,turns)
        assertFalse(reports.any { it.startsWith("PENDING") })
        android.util.Log.i("PocketWorkerFixture","Direct browser recovered two changes, dismissed a popup, typed and searched without human input or model calls")
    }

    @Test fun directPurchaseStillRequiresTheController() = fixture { service,show ->
        show("catalog")
        awaitScreen(service) { it.toString().contains("구매하기") }
        var approvals=0
        val command=JSONObject().put("type","COMMAND").put("commandId",job).put("goal","Look at a product")
            .put("directApp","Notebook Lab").put("deadline",Instant.now().plusSeconds(60).toString())
        lateinit var engine:AgentEngine
        engine=AgentEngine(SecureStore(test.targetContext),command,{ raw ->
            val f=JSONObject(raw)
            engine.receive(JSONObject().put("type","ACK").put("seq",f.getInt("seq")))
            f.optJSONObject("directTurn")?.let { turn ->
                val controls=turn.getJSONArray("controls")
                val buy=(0 until controls.length()).map(controls::getJSONObject).single { it.getString("label")=="구매하기" }
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",turn.getString("turnId"))
                    .put("action",JSONObject().put("type","CLICK").put("nodeId",buy.getString("id"))))
            }
            if (f.getString("state")=="PENDING_APPROVAL") {
                assertEquals("구매하기",f.getJSONObject("pending").getString("button_label"))
                approvals++
                engine.receive(JSONObject().put("type","CANCEL"))
            }
            true
        },{},{service})
        engine.run()
        assertEquals(1,approvals)
        service.selectApps(job,"Notebook Lab",false)
        assertTrue(service.observe().body.toString().contains("Clicks 0"))
    }

    @Test fun replacedDuplicatedAndCoveredTargetsReceiveNoClick() = fixture { service, show ->
        for (change in listOf("rename", "duplicate", "cover")) {
            show("")
            val old = awaitScreen(service) { entries(it).count { n -> n.optString("text") == "Search" } == 1 }
            show(change)
            awaitScreen(service) { body -> when (change) {
                "rename" -> body.toString().contains("Open sponsor")
                "cover" -> body.toString().contains("Sponsor overlay")
                else -> entries(body).count { it.optString("text") == "Search" } == 2
            } }
            assertTrue(runCatching { service.perform(click(old.body), old) }.exceptionOrNull() is ScreenChanged)
            if (change == "cover") show("uncover")
            awaitScreen(service) { it.toString().contains("Clicks 0") }
        }
    }

    @Test fun newPaymentContextAndStaleApprovalStopBeforeDispatch() = fixture { service, show ->
        val before = service.observe()
        val action = click(before.body)
        assertNull(service.approvalSummary(action, before))
        show("risk")
        val risk = awaitScreen(service, "payment context") { it.toString().contains("5000원") }
        assertNotNull(service.approvalSummary(action, risk))
        assertTrue(runCatching { service.perform(action, before) }.exceptionOrNull() is ScreenChanged)
        awaitScreen(service, "banner after approval") { marker(it) != marker(risk.body) }
        val grant = ApprovalBinding("Search", System.currentTimeMillis()+30_000, SystemClock.elapsedRealtime()+30_000)
        assertTrue(runCatching { service.perform(action, risk, grant) }.exceptionOrNull() is StaleApproval)
        assertTrue(service.observe().body.toString().contains("5000원"))
    }
}
