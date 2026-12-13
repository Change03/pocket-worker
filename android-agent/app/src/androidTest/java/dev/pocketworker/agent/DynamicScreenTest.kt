package dev.pocketworker.agent

import android.app.UiAutomation
import android.content.ComponentName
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
import kotlinx.coroutines.launch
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
    private fun editorReady(body: JSONObject): Boolean {
        val items=entries(body)
        val names=items.map { it.optString("resourceId").substringAfterLast('/') }.toSet()
        return names.containsAll(setOf("button1","button2","button3","custom")) &&
            items.count { it.optBoolean("editable") }==2 && items.any { it.optString("text")=="Editor ready" } &&
            items.any { it.optString("text")=="등록" } && items.none { it.optString("text")=="삭제" }
    }

    private fun marker(body: JSONObject) = entries(body).firstOrNull { it.optString("text").startsWith("Banner ") }?.optString("text")
    private fun click(body: JSONObject) = JSONObject().put("type", "CLICK").put("nodeId",
        entries(body).first { it.optString("text") == "Search" }.getString("id"))
    private suspend fun awaitScreen(service: AgentAccessibilityService, stage: String = "fixture", timeoutMs: Long = 8000, matches: (JSONObject) -> Boolean): Observation {
        var o = service.observe()
        return withTimeoutOrNull(timeoutMs) {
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
            suspend fun bindFixtureService() {
                Settings.Secure.putString(resolver, setting, others.joinToString(":"))
                withTimeout(8_000) { while (AgentAccessibilityService.current != null) delay(60) }
                Settings.Secure.putString(resolver, setting, (others + component.flattenToString()).joinToString(":"))
                Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            }
            bindFixtureService()
            show("")
            suspend fun ready(): AgentAccessibilityService? {
                val bound = AgentAccessibilityService.current ?: return null
                return bound.takeIf { runCatching {
                    it.selectApps(job, "Search Notebook Lab", false).isNotEmpty() && it.observe().pkg == BuildConfig.FIXTURE_TARGET
                }.getOrDefault(false) }
            }
            val service = withTimeoutOrNull(60_000) {
                var bound = ready()
                var lastBind = SystemClock.elapsedRealtime()
                var lastLaunch = SystemClock.elapsedRealtime()
                while (bound == null) {
                    val now = SystemClock.elapsedRealtime()
                    if (AgentAccessibilityService.current == null && now - lastBind >= 10_000) {
                        bindFixtureService()
                        lastBind = now
                    } else if (AgentAccessibilityService.current != null && now - lastLaunch >= 3000) {
                        show("")
                        lastLaunch = now
                    }
                    delay(200)
                    bound = ready()
                }
                bound
            } ?: error("Notebook fixture did not become the active window, service bound: "+(AgentAccessibilityService.current!=null))
            awaitScreen(service) { marker(it) != null && entries(it).any { n -> n.optString("text") == "Search" } }
            block(service, ::show)
        } finally {
            AgentAccessibilityService.current?.releaseApps(job)
            val home = ComponentName(context, MainActivity::class.java).flattenToShortString()
            ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand("am start -W -n $home")).use { it.readBytes() }
            if (Settings.Secure.getString(resolver, setting) != previous) Settings.Secure.putString(resolver, setting, previous)
            if (Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != enabled)
                Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, enabled)
            automation.dropShellPermissionIdentity()
        }
    }

    @Test fun phoneLinkMovesBetweenInstalledAppsAndHome() = fixture { service, _ ->
        val other = InstrumentationRegistry.getArguments().getString("pocketWorkerSecondFixture")
        assumeTrue(!other.isNullOrBlank())
        val apps = service.selectPhoneApps(job)
        assertTrue("Second fixture installed", other in apps)
        assertFalse("Settings excluded", "com.android.settings" in apps)
        assertFalse("Controller excluded", test.targetContext.packageName in apps)
        val store = SecureStore(test.targetContext)
        val command = JSONObject().put("type","COMMAND").put("commandId",job).put("goal","Use two apps")
            .put("controlScope","phone").put("operator",true).put("deadline",Instant.now().plusSeconds(90).toString())
        val seen = mutableListOf<String>()
        lateinit var engine: AgentEngine
        val model = object : LLMProvider {
            override suspend fun next(input: JSONObject, jpeg: String?): JSONObject = error("Unexpected model call")
        }
        engine = AgentEngine(store,command,{ raw ->
            val frame = JSONObject(raw)
            assertEquals("REPORT",frame.getString("type"))
            engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq")))
            val turn = frame.optJSONObject("directTurn")
            if (turn != null) {
                seen += turn.optString("currentApp")
                val action = when (seen.size) {
                    1 -> { assertEquals("Notebook Lab",seen.last()); JSONObject().put("type","OPEN_APP").put("name",apps.getValue(other!!)) }
                    2 -> { assertEquals(apps.getValue(other!!),seen.last()); JSONObject().put("type","HOME") }
                    3 -> {
                        assertFalse(turn.getBoolean("inApp"))
                        assertTrue(turn.getJSONArray("apps").toString().contains("Notebook Lab"))
                        JSONObject().put("type","OPEN_APP").put("name","Notebook Lab")
                    }
                    4 -> { assertEquals("Notebook Lab",seen.last()); JSONObject().put("type","DONE").put("result","Returned to Notebook Lab") }
                    else -> error("Unexpected turn")
                }
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",turn.getString("turnId")).put("action",action))
            }
            if (frame.optString("state") !in setOf("RUNNING","DONE")) throw AssertionError(frame.optString("summary"))
            true
        },{}, { service },model)
        engine.run()
        assertEquals(listOf("Notebook Lab",apps.getValue(other!!),"","Notebook Lab"),seen)
        assertEquals("",service.observe().pkg)
    }

    @Test fun movingBannerAndShiftedControlCompleteWithoutReplanning() = fixture { service, show ->
        var calls = 0
        var dispatches = 0
        val statuses = mutableListOf<String>()
        val diagnostics = mutableListOf<String>()
        val device = object : AgentDevice by service {
            override suspend fun perform(action: JSONObject, o: Observation, approval: ApprovalBinding?, beforeTap: () -> Unit) {
                awaitScreen(service, "banner before dispatch") { marker(it) != marker(o.body) }
                service.perform(action, o, approval, beforeTap)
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

    @Test fun semanticWebBodyAndOpaqueFocusedBodyKeepTheTitleIntact() = fixture { service, show ->
        val apps=service.selectPhoneApps(job,true)
        for (variant in listOf("web-body","delayed-web-body","opaque-body","native-body","refuse-body")) {
            show(variant)
            awaitScreen(service, "loaded $variant", if (variant.contains("web")) 35000 else 8000) { sc -> entries(sc).any { it.optString("text") == "Rich editor ready · ${variant.hashCode()}" } }
            val title="Title kept "+variant
            val body="첫 줄\nSecond line"
            suspend fun field(titleField: Boolean): Pair<Observation,String> {
                return withTimeoutOrNull(12000) {
                    while(true){
                        val view=service.observe()
                        val controls=dev.pocketworker.agent.core.agent.DirectTurn(view,null,apps).packet().getJSONArray("controls")
                        for(i in 0 until controls.length()){
                            val c=controls.getJSONObject(i)
                            val id=c.getString("id")
                            if(c.getString("kind")=="field" && view.nodes.getValue(id).titleField()==titleField) return@withTimeoutOrNull view to id
                        }
                        delay(100)
                    }
                    error("Missing fixture field")
                } ?: error("$variant titleField=$titleField; controls=" + dev.pocketworker.agent.core.agent.DirectTurn(service.observe(),null,apps).packet().optJSONArray("controls"))
            }
            suspend fun type(titleField:Boolean,value:String) {
                val (view,id)=field(titleField)
                val action=JSONObject().put("type","TYPE").put("nodeId",id).put("text",value)
                assertNull(service.approvalSummary(action,view))
                if (!titleField && variant == "native-body") {
                    val visual = dev.pocketworker.agent.core.agent.DirectTurn(view,null,apps,pointAtBody = true)
                    val packet = visual.packet()
                    assertTrue(packet.getBoolean("bodyInput"))
                    val controls = packet.getJSONArray("controls")
                    assertFalse((0 until controls.length()).any { controls.getJSONObject(it).getString("id") == id })
                    val routed = visual.action(JSONObject().put("type","TYPE_BODY").put("text",value)) { it.toString() }
                    assertEquals("TYPE",routed.getString("type"))
                    assertEquals(id,routed.getString("nodeId"))
                }
                if (!titleField && variant=="delayed-web-body") {
                    assertTrue(view.nodes.getValue(id).isEditorSurface())
                    show("activate-rich-web")
                    awaitScreen(service,"late web textbox") { screen -> entries(screen).count { it.optBoolean("editable") }>=2 }
                }
                try {
                    service.perform(action,view)
                } catch (error: Exception) {
                    if (variant=="refuse-body" && !titleField) throw error
                    val node=view.nodes.getValue(id)
                    val current=runCatching { service.observe() }.getOrNull()
                    val inputs=current?.nodes?.values?.filter { it.isInputField() }?.map { it.text?.toString() to it.hintText?.toString() }
                    show("inspect-rich")
                    val stored=awaitScreen(service,"fixture editor inspection"){ entries(it).any { n-> n.optString("text").contains(" |") } }
                    val result=entries(stored.body).first { it.optString("text").contains(" |") }.getString("text")
                    throw AssertionError("$variant titleField=$titleField class=${node.className} inputs=$inputs stored=$result",error)
                }
            }
            type(true,title)
            if (variant=="refuse-body") {
                assertTrue(runCatching { type(false,body) }.exceptionOrNull() is ManualAction)
            } else type(false,body)
            show("inspect-rich")
            awaitScreen(service,"stored draft "+variant) { screen -> entries(screen).any {
                val value=it.optString("text")
                if(variant=="refuse-body") value.trimEnd()==title+" |"
                else value.startsWith(title+" | ") && value.contains("첫 줄") && value.contains("Second line")
            } }
            android.util.Log.i("PocketWorkerFixture","Verified body target: "+variant)
        }
    }

    @Test fun titleOnlyComposerUsesTheActualBodyCursor() = fixture { service, show ->
        val apps = service.selectPhoneApps(job, true)
        for (variant in listOf("unlisted-body", "unlisted-focused", "unlisted-scrolled", "unlisted-labelled", "unlisted-refused", "unlisted-single", "unlisted-password", "unlisted-covered")) {
            show(variant)
            val title = "제목은 그대로"
            val body = if (variant == "unlisted-labelled") "이름이 있는 본문" else "첫 문단입니다.\nSecond paragraph."
            val start = awaitScreen(service, variant) { screen ->
                entries(screen).any { it.optString("text") == "Rich editor ready · ${variant.hashCode()}" } && entries(screen).count { it.optBoolean("editable") } == 1
            }
            val titleId = start.nodes.entries.single { it.value.isInputField() }.key
            val onlyTitle = start.copy(pkg = "com.nhn.android.blog", nodes = mapOf(titleId to start.nodes.getValue(titleId)))
            assertNotNull("Known blog document title without labelled chrome", onlyTitle.cursorBody)
            assertNull(onlyTitle.copy(pkg = "unrelated.example").cursorBody)
            service.perform(JSONObject().put("type", "TYPE").put("nodeId", titleId).put("text", title), start)
            if (variant == "unlisted-focused") show("focus-unlisted")
            if (variant == "unlisted-scrolled") { service.observe(); show("scroll-to-cursor") }
            val current = if (variant == "unlisted-scrolled") awaitScreen(service, "body in view, title scrolled out") { sc ->
                entries(sc).none { it.optBoolean("editable") } && entries(sc).any { it.optString("text") == "작성취소" }
            } else service.observe()
            assertNull(current.bodyAnchor)
            val turn = dev.pocketworker.agent.core.agent.DirectTurn(current, null, apps)
            val packet = turn.packet()
            assertTrue(variant, packet.optBoolean("bodyInput"))
            val offered = packet.getJSONArray("controls")
            assertEquals(if (variant == "unlisted-scrolled") 0 else 1, (0 until offered.length()).count { offered.getJSONObject(it).getString("kind") == "field" })
            val action = turn.action(JSONObject().put("type","TYPE_BODY").put("text",body)) { "Entering body" }
            assertNull(service.approvalSummary(action, current))
            val error = runCatching { service.perform(action, current) }.exceptionOrNull()
            val shouldWrite = variant in setOf("unlisted-body", "unlisted-focused", "unlisted-scrolled", "unlisted-labelled")
            if (shouldWrite && error != null) {
                val binding = service.inputMethod?.currentInputEditorInfo
                show("inspect-focus")
                val focus = awaitScreen(service,variant) { sc -> entries(sc).any { it.optString("text").startsWith("Title focus") } }
                throw AssertionError("$variant tap=${current.cursorBody?.point}, inputType=${binding?.inputType}, " +
                    entries(focus.body).single { it.optString("text").startsWith("Title focus") }.getString("text"), error)
            }
            if (!shouldWrite) {
                assertTrue("$variant: ${error?.javaClass?.simpleName}", error is ManualAction && error.bodyFocusFailed())
                assertFalse(service.observe().body.toString().contains("Wrong cover"))
            }
            show("inspect-rich")
            awaitScreen(service, "stored text for $variant") { screen ->
                entries(screen).any { it.optString("text").trimEnd() == (title + " | " + if (shouldWrite) body else "").trimEnd() }
            }
            android.util.Log.i("PocketWorkerFixture","Verified cursor body: $variant")
        }
        show("unlisted-body")
        val stale = awaitScreen(service, "before navigation") { screen -> entries(screen).any { it.optString("text")=="작성취소" } }
        assertNotNull(stale.cursorBody)
        show("editor-risk")
        val changed = awaitScreen(service, "different context") { screen -> entries(screen).any { it.optString("text").contains("송금 금액") } }
        assertFalse(dev.pocketworker.agent.core.agent.DirectTurn(changed, null, apps).packet().optBoolean("bodyInput"))
        val attempt = JSONObject().put("type","TYPE_BODY").put("text","Never entered")
        assertTrue(runCatching { service.perform(attempt, stale) }.exceptionOrNull() is ScreenChanged)
    }

    private suspend fun awaitRichTitle(service: AgentAccessibilityService, variant: String): Pair<Observation, String> {
        fun isTitle(node: JSONObject) = node.optBoolean("editable") && node.optString("resourceId").substringAfterLast('/') == "document_title"
        val screen = awaitScreen(service, "loaded title for $variant", if (variant.contains("web")) 35000 else 10000) { body ->
            val visible = entries(body)
            visible.any { it.optString("text") == "Rich editor ready · ${variant.hashCode()}" } && visible.count(::isTitle) == 1
        }
        val id = entries(screen.body).single(::isTitle).getString("id")
        assertTrue("Fixture title recognized", screen.nodes.getValue(id).titleField())
        return screen to id
    }

    @Test fun cursorFindsTheBodyAcrossMarginsPlaceholdersKeyboardMovesAndNext() = fixture { service, show ->
        val apps = service.selectPhoneApps(job, true)
        val title = "기존 제목"
        val body = "첫째 줄\n본문 둘째 줄"
        val failures = mutableListOf<AssertionError>()
        for (variant in listOf("unlisted-gap", "unlisted-placeholder", "unlisted-moving", "unlisted-tall", "unlisted-next", "unlisted-web-gap")) {
            show(variant)
            val (original, titleId) = awaitRichTitle(service, variant)
            service.perform(JSONObject().put("type","TYPE").put("text",title).put("nodeId",titleId), original)
            val view = service.observe()
            val turn = dev.pocketworker.agent.core.agent.DirectTurn(view, null, apps)
            assertTrue("$variant must expose cursor input", turn.packet().optBoolean("bodyInput"))
            val action = turn.action(JSONObject().put("type","TYPE_BODY").put("text",body)) { "Enter post body" }
            try { service.perform(action, view) } catch (e: Exception) {
                android.util.Log.i("PocketWorkerFixture", "Body attempt failed $variant: ${e.javaClass.simpleName} serviceCurrent=${AgentAccessibilityService.current === service} root=${service.rootInActiveWindow?.packageName}", e)
                val editor = service.inputMethod?.currentInputEditorInfo
                val planned = runCatching { service.detailedBodyTarget(view) }.getOrNull()
                val focused = service.rootInActiveWindow?.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT)
                val detail = "target=${planned?.point} native=${planned?.field != null} " +
                    "sameTitle=${focused == view.cursorBody?.title} titleFocused=${focused?.isFocused} " +
                    "inputType=${editor?.inputType} imeOptions=${editor?.imeOptions} actionLabel=${editor?.actionLabel} " +
                    "connected=${service.inputMethod?.currentInputConnection != null}"
                show("inspect-focus")
                val actual = awaitScreen(service, "focus after $variant") { sc -> entries(sc).any { it.optString("text").startsWith("Title focus") } }
                val focus = entries(actual.body).single { it.optString("text").startsWith("Title focus") }.getString("text")
                failures += AssertionError("$variant actual=$focus $detail", e)
                continue
            }
            show("inspect-rich")
            awaitScreen(service, "stored $variant") { sc ->
                entries(sc).any { n ->
                    val value = n.optString("text")
                    value == "$title | $body" || variant == "unlisted-web-gap" &&
                        value.startsWith("$title | ") && runCatching { org.json.JSONTokener(value.substringAfter(" | ")).nextValue().toString().trim() }.getOrNull() == body
                }
            }
            android.util.Log.i("PocketWorkerFixture", "Verified precise focus: $variant")
        }
        if (failures.isNotEmpty()) throw failures.first().apply { failures.drop(1).forEach(::addSuppressed) }
    }

    private suspend fun pickParagraph(service: AgentAccessibilityService, view: Observation, text: String): JSONObject {
        return withTimeoutOrNull(7500) {
            var result: JSONObject? = null
            while (result == null) {
                val token=UUID.randomUUID().toString()
                result=service.preview(view,token)?.let { paragraphAction(it,token,text) }
                if (result == null) delay(100)
            }
            result
        } ?: error("The fixture paragraph did not appear in the phone picture")
    }

    private fun paragraphAction(jpeg: String,token: String,text: String): JSONObject? {
        val bytes=android.util.Base64.decode(jpeg,android.util.Base64.NO_WRAP)
        val image=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size)
        try {
            val x=image.width/2
            val row=(0 until image.height).firstOrNull { y->
                val c=image.getPixel(x,y)
                android.graphics.Color.green(c)>130 && android.graphics.Color.red(c)<55 && android.graphics.Color.blue(c) in 60..130
            } ?: return null
            val y=(row+15).coerceAtMost(image.height-1)
            return JSONObject().put("type","TYPE_BODY").put("text",text).put("previewId",token)
                .put("x",x*9999/(image.width-1)).put("y",y*9999/(image.height-1))
        } finally { image.recycle() }
    }

    @Test fun selectedParagraphUsesTheKeyboardWhenTheCaretIsNotExposed() = fixture { service, show ->
        service.selectPhoneApps(job,true)
        for (layout in listOf("unlisted-proxy-active","unlisted-proxy-moving","unlisted-proxy-from-title","unlisted-proxy-ignore","unlisted-proxy-no-readback")) {
            show(layout)
            val (original,title)=awaitRichTitle(service,layout)
            service.perform(JSONObject().put("type","TYPE").put("nodeId",title).put("text","성공"),original)
            if (layout!="unlisted-proxy-from-title") {
                show(if (layout=="unlisted-proxy-moving") "focus-proxy-start" else "focus-unlisted")
                withTimeout(6000) {
                    while (service.inputMethod?.currentInputEditorInfo?.let { it.packageName==original.pkg && it.fieldId==android.R.id.edit } != true) delay(70)
                }
            }
            val view=service.observe()
            val text="이어지는 문단"
            val point=pickParagraph(service,view,text)
            val attempt=runCatching { service.perform(service.resolvePointer(view,point),view) }
            when(layout) {
                "unlisted-proxy-ignore" -> assertTrue("A tap without a keyboard handoff must not insert text",attempt.exceptionOrNull() is ManualAction)
                "unlisted-proxy-no-readback" -> assertEquals("A sent edit without readback has an unknown result",
                    R.string.body_unverified,(attempt.exceptionOrNull() as? ManualAction)?.resource)
                else -> attempt.getOrThrow()
            }
            show("inspect-rich")
            val stored="성공 | 기존 글 "+if(layout.endsWith("ignore")) "" else text
            awaitScreen(service,"stored "+layout) { body -> entries(body).any { it.optString("text")==stored } }
            android.util.Log.i("PocketWorkerFixture","Verified opaque paragraph: "+layout)
        }
    }

    @Test fun selectedBodyCanReuseTheTitleKeyboardOrSitBesideATagField() = fixture { service, show ->
        service.selectPhoneApps(job,true)
        for (layout in listOf("unlisted-proxy-shared-empty","unlisted-proxy-shared-existing","unlisted-proxy-shared-keyboard","unlisted-proxy-shared-ignore","unlisted-proxy-tag","unlisted-proxy-tag-redirect")) {
            show(layout)
            val (original,title) = awaitRichTitle(service,layout)
            service.perform(JSONObject().put("type","TYPE").put("nodeId",title).put("text","성공"),original)
            show("focus-unlisted")
            withTimeout(6000) {
                while (service.inputMethod?.currentInputEditorInfo?.let { it.packageName == original.pkg && it.fieldId == android.R.id.edit } != true) delay(70)
            }
            val view = service.observe()
            val text = if (layout.endsWith("-empty")) "성공" else "본문 한 번"
            val point = pickParagraph(service,view,text)
            val initialArea = requireNotNull(service.pointerFrame).area
            val result = runCatching { service.perform(service.resolvePointer(view,point),view) }
            val refused = layout.endsWith("-ignore") || layout.endsWith("-redirect")
            if (refused) assertTrue("Unexpected destination should receive no text: "+layout,result.exceptionOrNull() is ManualAction)
            else result.getOrThrow()
            if (layout.endsWith("-keyboard")) {
                val fresh = service.observe()
                assertNotNull(service.preview(fresh,UUID.randomUUID().toString()))
                val crop = requireNotNull(service.pointerFrame).area
                assertEquals("The keyboard must preserve the original full-display coordinates",initialArea,crop)
            }
            show("inspect-rich")
            val prior = if (layout.endsWith("-empty")) "" else "기존 글 "
            val tag = if (layout.startsWith("unlisted-proxy-tag")) " | 기존 태그" else ""
            val expected = "성공 | "+prior+(if (refused) "" else text)+tag
            awaitScreen(service,layout) { body -> entries(body).any { it.optString("text") == expected } }
            android.util.Log.i("PocketWorkerFixture","Verified keyboard routing: "+layout)
        }
    }

    @Test fun mouseSelectsTheBodyFromPixelsAndRejectsAnOldPicture() = fixture { service, show ->
        service.selectPhoneApps(job,true)
        suspend fun prepareTitle(variant: String, value: String) {
            show(variant)
            withTimeout(15000) {
                while (true) {
                    val (page, id) = awaitRichTitle(service, variant)
                    val title = page.nodes.getValue(id).text?.toString().orEmpty()
                    if (title == value) break
                    assertTrue("Unexpected fixture title in $variant: $title", title.isEmpty())
                    try { service.perform(JSONObject().put("type","TYPE").put("nodeId",id).put("text",value),page) }
                    catch (_: ScreenChanged) { delay(100); continue }
                    delay(100)
                }
            }
        }
        prepareTitle("unlisted-two-paragraphs","성공")
        var view=service.observe()
        val text="본문 첫 줄\n마우스로 입력"
        val automatic=JSONObject().put("type","TYPE_BODY").put("text",text)
        val ambiguous=runCatching { service.perform(automatic,view) }.exceptionOrNull()
        assertTrue("An unselected paragraph must not be guessed: $ambiguous",ambiguous is ManualAction && ambiguous.bodyFocusFailed())
        suspend fun pick(): JSONObject {
            view=service.observe()
            return pickParagraph(service,view,text)
        }
        val stale=pick()
        show("repaint-body")
        val display = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        withTimeout(8000) {
            while (true) {
                val image = display.takeScreenshot()
                if (image != null) {
                    val color = try {
                        image.getPixel(stale.getInt("x") * (image.width-1) / 9999, stale.getInt("y") * (image.height-1) / 9999)
                    } finally { image.recycle() }
                    if (android.graphics.Color.red(color)>200 && android.graphics.Color.green(color)<60 &&
                        android.graphics.Color.blue(color)>200) break
                }
                delay(100)
            }
        }
        val staleError=runCatching { service.resolvePointer(view,stale) }.exceptionOrNull()
        assertTrue("Repainted paragraph under a stale receipt: $staleError", staleError is ManualAction)
        show("inspect-rich")
        awaitScreen(service,"untouched paragraph after repaint"){ sc->entries(sc).any { it.optString("text")=="성공 |  | 기존 문단" } }
        prepareTitle("unlisted-two-paragraphs","성공")
        val chosen=pick()
        val action=service.resolvePointer(view,chosen)
        service.perform(action,view)
        show("inspect-rich")
        awaitScreen(service,"contents after the chosen mouse point"){ sc->entries(sc).any { it.optString("text")=="성공 | "+text+" | 기존 문단" } }
        for (layout in listOf("unlisted-recreated","unlisted-redirected")) {
            prepareTitle(layout,"성공")
            val point=pick()
            val result=runCatching { service.perform(service.resolvePointer(view,point),view) }
            if (layout=="unlisted-recreated") result.getOrThrow()
            else assertTrue("Redirected focus must not write into the next paragraph",result.exceptionOrNull() is ManualAction)
            show("inspect-rich")
            val expected=if(layout=="unlisted-recreated") "기존 글 "+text else ""
            awaitScreen(service,layout){ sc->entries(sc).any { it.optString("text")=="성공 | "+expected+" | 기존 문단" } }
            android.util.Log.i("PocketWorkerFixture","Verified pointed field: "+layout)
        }
        for (layout in listOf("unlisted-web-gap","unlisted-web-shift")) {
            prepareTitle(layout,"웹 제목")
            val webPoint=pick()
            val webError = runCatching { service.perform(service.resolvePointer(view,webPoint),view) }.exceptionOrNull()
            val feedback = if (webError != null) service.inputMethod?.currentInputConnection?.getSurroundingText(120,4,0) else null
            show("inspect-rich")
            if (webError != null) {
                val saved=awaitScreen(service,"inspect selected WebView"){ sc -> entries(sc).any { it.optString("text").contains("웹 제목 |") } }
                val actual=entries(saved.body).first { it.optString("text").contains("웹 제목 |") }.optString("text")
                throw AssertionError("$layout after commit: $actual, keyboard offset ${feedback?.offset}, selection ${feedback?.selectionStart}, matching suffix ${feedback?.text?.toString()?.endsWith(text)}",webError)
            }
            awaitScreen(service,"selected WebView body"){ sc -> entries(sc).any { n ->
                val contents=n.optString("text")
                contents.startsWith("웹 제목 | ") && contents.contains("본문 첫 줄") && contents.contains("마우스로 입력")
            } }
        }
        android.util.Log.i("PocketWorkerFixture","Verified visual pointer into unlisted WebView contenteditable")
        show("editor")
        var page=awaitScreen(service,"standard editor controls",matches=::editorReady)
        val button=withTimeout(8500) {
            var resolved: JSONObject? = null
            while (resolved == null) {
                page=service.observe()
                val save=page.nodes.values.single { it.viewIdResourceName=="android:id/button1" }
                val token=UUID.randomUUID().toString()
                assertNotNull(service.preview(page,token))
                val area=requireNotNull(service.pointerFrame).area
                val bounds=save.screenBounds()
                val press=JSONObject().put("type","POINTER_TAP").put("previewId",token)
                    .put("x",(bounds.centerX()-area.left)*9999/(area.width()-1)).put("y",(bounds.centerY()-area.top)*9999/(area.height()-1))
                try { resolved=service.resolvePointer(page,press) } catch (e: ManualAction) {
                    if (e.resource != R.string.pointer_changed) throw e
                    delay(100)
                }
            }
            resolved
        }
        service.perform(button,page)
        awaitScreen(service,"button invoked from picture"){ sc->entries(sc).any { it.optString("text")=="Draft saved" } }
        android.util.Log.i("PocketWorkerFixture","Verified visual pointer from pixels, unchanged title and neighbouring paragraph, stale picture rejection and button click")
    }

    @Test fun pairedWorkerStartsWithoutModelOrVideoAndRemembersPause() = fixture { service, _ ->
        val context = test.targetContext
        val store=SecureStore(context)
        val keys=listOf("relay.worker","relay.base","worker.pausedFor","plan.profile","key.openai","key.gemini")
        val backup=keys.associateWith { store.get(it) }
        val component=dev.pocketworker.agent.core.network.WorkerForegroundService::class.java
        val running=dev.pocketworker.agent.core.network.WorkerForegroundService.running
        val id=UUID.randomUUID().toString()
        val origin="https://127.0.0.1:9"
        val token=JSONObject().put("origin",origin).put("deviceId",id).put("access_token","fixture")
            .put("refresh_token","fixture").put("expires_at",System.currentTimeMillis()+60000*5)
        val main=android.content.Intent(context,MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
        try {
            store.putAll(keys.associateWith { "" }+mapOf("relay.worker" to token.toString(),"relay.base" to origin))
            context.startActivity(main)
            withTimeout(15000){while(!running.value)delay(100)}
            assertFalse(dev.pocketworker.agent.core.mirror.ScreenShareService.active.value)
            context.startService(android.content.Intent(context,component).setAction("STOP"))
            withTimeout(7000){while(running.value || store.get("worker.pausedFor")!=id)delay(100)}
            context.startActivity(main)
            delay(1200)
            assertFalse(running.value)
            android.util.Log.i("PocketWorkerFixture","Verified paired auto-start without model or media projection, and persisted pause")
        } finally {
            context.stopService(android.content.Intent(context,component));store.putAll(backup)
        }
    }

    @Test fun focusedNativeInputWithoutAKeyboardOnlyFillsAnEmptyBody() = fixture { service, show ->
        service.selectPhoneApps(job, true)
        for (variant in listOf("unlisted-no-ime-empty","unlisted-no-ime-existing")) {
            show(variant)
            val (initial, title) = awaitRichTitle(service, variant)
            service.perform(JSONObject().put("type","TYPE").put("nodeId",title).put("text","원래 제목"), initial)
            val view = service.observe()
            val error = runCatching { service.perform(JSONObject().put("type","TYPE_BODY").put("text","새 본문"), view) }.exceptionOrNull()
            val existing = variant.endsWith("existing")
            if (existing) assertTrue("Existing draft: $error", error is ManualAction && error.bodyFocusFailed())
            else if (error != null) throw AssertionError(variant, error)
            show("inspect-rich")
            awaitScreen(service, variant) { sc -> entries(sc).any { it.optString("text") == "원래 제목 | " + if (existing) "기존 본문" else "새 본문" } }
        }
    }

    @Test fun operatorCanInspectTheDraftWhenTheEditorDoesNotReadBackText() = fixture { service, show ->
        val layout="unlisted-proxy-no-readback"
        show(layout)
        service.selectPhoneApps(job,true)
        val (view,title)=awaitRichTitle(service,layout)
        service.perform(JSONObject().put("type","TYPE").put("nodeId",title).put("text","성공"),view)
        val value="한 번만"
        val command=JSONObject().put("type","COMMAND").put("commandId",job).put("goal","초안 작성").put("language","ko")
            .put("controlScope","phone").put("operator",true).put("directSession",true).put("supportsPointer",true)
            .put("supportsBodyInspection",true).put("supportsBodyRetry",true).put("deadline",Instant.now().plusSeconds(60).toString())
        var turns=0
        var pictures=0
        var firstTurn=""
        var state=""
        lateinit var engine: AgentEngine
        engine=AgentEngine(SecureStore(test.targetContext),command,{ raw ->
            val frame=JSONObject(raw)
            if (frame.getString("type")=="POINTER_FRAME") {
                assertTrue(frame.getString("jpeg").isNotEmpty())
                val action=if (++pictures==1) requireNotNull(paragraphAction(frame.getString("jpeg"),frame.getString("requestId"),value))
                    else JSONObject().put("type","DONE").put("result","초안 확인")
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",frame.getString("turnId")).put("action",action))
            } else {
                state=frame.getString("state")
                assertTrue(frame.optString("summary"),state=="RUNNING" || state=="DONE")
                engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq")))
                frame.optJSONObject("directTurn")?.let { turn ->
                    val id=turn.getString("turnId")
                    assertFalse(turn.has("retryBodyTurnId"))
                    if (++turns==1) firstTurn=id else {
                        assertEquals(2,turns)
                        assertEquals(firstTurn,turn.getString("inspectBodyTurnId"))
                        assertTrue(frame.getString("display_status").contains("한 번"))
                    }
                    engine.receive(JSONObject().put("type","PREVIEW_REQUEST").put("commandId",job).put("turnId",id).put("requestId",UUID.randomUUID().toString()))
                }
            }
            true
        },{}, { service })
        withTimeout(45000) { engine.run() }
        assertEquals("DONE",state);assertEquals(2,pictures)
        service.selectPhoneApps(job,true)
        show("inspect-rich")
        awaitScreen(service,"one insertion after visual inspection"){ body->entries(body).any { it.optString("text")=="성공 | 기존 글 "+value } }
        android.util.Log.i("PocketWorkerFixture","Verified one body submission and visual inspection in the same direct session")
    }

    private fun feedPoint(jpeg: String, token: String, top: Boolean): JSONObject {
        val bytes = android.util.Base64.decode(jpeg, android.util.Base64.NO_WRAP)
        val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        try {
            val x = bitmap.width * 4 / 5
            val rows = (0 until bitmap.height).filter { y ->
                val color = bitmap.getPixel(x, y)
                val green = android.graphics.Color.green(color)
                val blue = android.graphics.Color.blue(color)
                android.graphics.Color.red(color) < 40 && if (top) blue > 210 && green < 50 else green > 210 && blue < 50
            }
            require(rows.isNotEmpty()) { "Feed target is missing from the picture" }
            return JSONObject().put("type", "POINTER_TAP").put("previewId", token)
                .put("x", x * 9999 / (bitmap.width - 1)).put("y", rows[rows.size / 2] * 9999 / (bitmap.height - 1))
        } finally { bitmap.recycle() }
    }

    @Test fun pictureReceiptsRejectExpiryReplacementAndProtectedButtons() = fixture { service, show ->
        service.selectPhoneApps(job, true)
        show("pointer-feed")
        val view = awaitScreen(service, "first feed") { b -> entries(b).any { it.optString("text") == "Feed ready" } }
        val oldToken = UUID.randomUUID().toString()
        val raw = feedPoint(requireNotNull(service.preview(view, oldToken)), oldToken, false)
        assertTrue(runCatching { service.resolvePointer(service.observe(), raw) }.isFailure)
        service.pointerFrame = requireNotNull(service.pointerFrame).copy(takenAt = SystemClock.elapsedRealtime() - 91_000)
        assertTrue(runCatching { service.perform(service.resolvePointer(view, raw), view) }.isFailure)
        val token = UUID.randomUUID().toString()
        assertNotNull(service.preview(view, token))
        assertTrue(runCatching { service.resolvePointer(view, raw) }.isFailure)
        val action = service.resolvePointer(view, JSONObject(raw.toString()).put("previewId", token))
        show("replace-feed")
        assertTrue(runCatching { service.perform(action, view) }.isFailure)
        assertTrue(service.observe().nodes.values.none { it.text == "Wrong destination" })

        show("")
        show("catalog")
        val catalog = awaitScreen(service, "product") { b -> entries(b).any { it.optString("text") == "구매하기" } }
        val purchase = catalog.nodes.values.single { it.text == "구매하기" }.screenBounds()
        val buyToken = UUID.randomUUID().toString()
        assertNotNull(service.preview(catalog, buyToken))
        val area = requireNotNull(service.pointerFrame).area
        val buy = JSONObject().put("type","POINTER_TAP").put("previewId",buyToken)
            .put("x",purchase.centerX()*9999/(area.width()-1)).put("y",purchase.centerY()*9999/(area.height()-1))
        val failure = runCatching { service.perform(service.resolvePointer(catalog, buy), catalog) }.exceptionOrNull()
        assertTrue(failure is PointerBlocked && failure.resource == R.string.pointer_protected &&
            !failure.stopSession && "PREVIEW/PROTECTED" in failure.detail)
        assertNull(service.pointerFrame)
        assertTrue(service.observe().nodes.values.none { it.text == "Wrong purchase" })
    }

    @Test fun directTurnSendsAPictureTapOutsideTheControlList() = fixture { service, show ->
        service.selectPhoneApps(job, true)
        show("pointer-feed")
        awaitScreen(service, "feed controls") { b -> entries(b).any { it.optString("text") == "Feed ready" } }
        val command = JSONObject().put("type","COMMAND").put("commandId",job).put("goal","Open create")
            .put("controlScope","phone").put("operator",true).put("directSession",true).put("supportsPointer",true)
            .put("deadline",Instant.now().plusSeconds(65).toString())
        val token = UUID.randomUUID().toString()
        var turns = 0
        var final = ""
        lateinit var engine: AgentEngine
        engine = AgentEngine(SecureStore(test.targetContext), command, { raw ->
            val message = JSONObject(raw)
            val turn = message.optJSONObject("directTurn")
            if (message.getString("type") == "POINTER_FRAME") {
                val action = feedPoint(message.getString("jpeg"), token, false)
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",message.getString("turnId")).put("action",action))
            } else {
                final = message.getString("state")
                engine.receive(JSONObject().put("type","ACK").put("seq",message.getInt("seq")))
                if (turn != null && ++turns == 1) {
                    assertTrue(turn.getBoolean("pointer"))
                    assertFalse(turn.getJSONArray("controls").toString().contains("Create"))
                    engine.receive(JSONObject().put("type","PREVIEW_REQUEST").put("commandId",job)
                        .put("turnId",turn.getString("turnId")).put("requestId",token))
                } else if (turn != null) {
                    assertTrue(service.observe().body.toString().contains("Create touches 1"))
                    engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",turn.getString("turnId"))
                        .put("action",JSONObject().put("type","DONE").put("result","Create touched")))
                }
            }
            true
        }, {}, { service })
        withTimeout(35000) { engine.run() }
        assertEquals("DONE", final)
        assertEquals(2, turns)
    }

    @Test fun feedPictureTapsTheExactPixelEvenWhenTheControlIsMissing() = fixture { service, show ->
        service.selectPhoneApps(job, true)
        show("pointer-feed")
        val origin = awaitScreen(service, "feed") { b -> entries(b).any { it.optString("text") == "Feed ready" } }
        assertTrue(origin.nodes.values.none { it.contentDescription == "Create" })
        for ((index, top) in listOf(false, true).withIndex()) {
            val view = service.observe()
            val token = UUID.randomUUID().toString()
            val jpeg = requireNotNull(service.preview(view, token))
            val raw = feedPoint(jpeg, token, top)
            show(if (top) "drop-search-node" else "next-video-frame")
            val action = service.resolvePointer(view, raw)
            service.perform(action, view)
            val expected = (if (top) "Feed search" else "Create") + " touches " + (index + 1)
            awaitScreen(service, expected) { b -> entries(b).any { it.optString("text") == expected } }
            assertTrue("The same picture must not dispatch twice", runCatching {
                service.perform(action, view)
            }.isFailure)
        }
    }

    @Test fun fullPreviewKeepsAnAnimatedControlAndRejectsAReplacedControl() = fixture { service,show ->
        service.selectPhoneApps(job,true)
        val view=service.observe()
        val id=click(view.body).getString("nodeId")
        val rect=view.nodes.getValue(id).screenBounds()
        val token=UUID.randomUUID().toString()
        val frame=requireNotNull(service.preview(view,token))
        val area=requireNotNull(service.pointerFrame).area
        val bounds=android.graphics.Point()
        @Suppress("DEPRECATION")
        test.targetContext.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY).getRealSize(bounds)
        assertEquals(android.graphics.Rect(0,0,bounds.x,bounds.y),area)
        val bytes=android.util.Base64.decode(frame,android.util.Base64.NO_WRAP)
        val picture=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size)
        try { assertTrue(kotlin.math.abs(picture.width*bounds.y-picture.height*bounds.x)<=maxOf(bounds.x,bounds.y)) } finally { picture.recycle() }
        val point=JSONObject().put("type","POINTER_TAP").put("previewId",token)
            .put("x",rect.centerX()*9999/(area.width()-1)).put("y",rect.centerY()*9999/(area.height()-1))
        show("repaint-search")
        val tapped = service.resolvePointer(view, point)
        service.perform(tapped, view)
        awaitScreen(service,"search repainted"){ b->entries(b).any { it.optString("text")=="Clicks 1" } }
        val beforePopup = service.observe()
        val popupToken = UUID.randomUUID().toString()
        assertNotNull(service.preview(beforePopup, popupToken))
        val beforeTap = service.resolvePointer(beforePopup, JSONObject(point.toString()).put("previewId", popupToken))
        show("popup")
        assertTrue(runCatching { service.perform(beforeTap,beforePopup) }.exceptionOrNull() is ManualAction)
        show("uncover")
        show("video-surface")
        val player=awaitScreen(service,"video surface"){ b->entries(b).any { it.optString("description")=="Video player" } }
        val media=player.nodes.values.single { it.contentDescription=="Video player" }.screenBounds()
        val videoToken=UUID.randomUUID().toString()
        assertNotNull(service.preview(player,videoToken))
        val videoPoint=JSONObject().put("type","POINTER_TAP").put("previewId",videoToken)
            .put("x",media.centerX()*9999/(area.width()-1)).put("y",media.centerY()*9999/(area.height()-1))
        show("next-video-frame")
        val tap=service.resolvePointer(player,videoPoint)
        service.perform(tap,player)
        awaitScreen(service,"tap on repainted video"){ b->entries(b).any { it.optString("text")=="Playback touched" } }
    }

    private suspend fun checkWrappedInput(service: AgentAccessibilityService, show: (String) -> Unit, variant: String, kind: String, pictured: Boolean) {
        service.selectPhoneApps(job,true)
        show(variant)
        val (page,titleId) = awaitRichTitle(service,variant)
        service.perform(JSONObject().put("type","TYPE").put("nodeId",titleId).put("text","Keep this title"),page)
        val current = awaitScreen(service,"typed title"){ b->entries(b).any { it.optString("text")=="Keep this title" } }
        val contents = "Only this paragraph"
        val action = if (pictured) {
            val point = pickParagraph(service,current,contents).put("type",kind)
            service.resolvePointer(current,point)
        } else JSONObject().put("type",kind).put("text",contents)
        service.perform(action,current)
        show("inspect-rich")
        awaitScreen(service,"one body insertion, intact title"){ b->entries(b).any {
            val readout = it.optString("text")
            if (!readout.startsWith("Keep this title | ")) false else {
                val body = readout.substringAfter(" | ")
                val value = if (variant=="unlisted-web-wrapped") org.json.JSONTokener(body).nextValue().toString().trim() else body
                value == contents
            }
        } }
    }

    @Test fun automaticBodyIgnoresClickableAncestors() = fixture { service,show ->
        checkWrappedInput(service,show,"unlisted-wrapped","TYPE_BODY",false)
    }

    @Test fun selectedBodyPromptIgnoresClickableAncestors() = fixture { service,show ->
        checkWrappedInput(service,show,"unlisted-wrapped-prompt","TYPE_BODY",true)
    }

    @Test fun genericPointIgnoresClickableAncestors() = fixture { service,show ->
        checkWrappedInput(service,show,"unlisted-wrapped","TYPE_AT_POINT",true)
    }

    @Test fun aWrappedWebViewReceivesTextAtTheSelectedPoint() = fixture { service,show ->
        checkWrappedInput(service,show,"unlisted-web-wrapped","TYPE_AT_POINT",true)
    }

    @Test fun unrelatedOverlappingButtonStopsAllBodyPathsAndIdentifiesTheBlocker() = fixture { service, show ->
        service.selectPhoneApps(job,true)
        show("unlisted-wrapped-covered")
        val (view,_) = awaitRichTitle(service,"unlisted-wrapped-covered")
        val blocker = view.nodes.values.single { it.text == "Private overlay label" }
        val bounds = blocker.screenBounds()
        for (kind in listOf("automatic","TYPE_BODY","TYPE_AT_POINT")) {
            val raw = JSONObject().put("type",if (kind=="automatic") "TYPE_BODY" else kind).put("text","Private draft")
            if (kind!="automatic") {
                val token = UUID.randomUUID().toString()
                assertNotNull(service.preview(view,token))
                val display=requireNotNull(service.pointerFrame).area
                raw.put("previewId",token).put("x",bounds.centerX()*9999/(display.width()-1)).put("y",bounds.centerY()*9999/(display.height()-1))
            }
            val error=runCatching {
                val action = if (raw.has("previewId")) service.resolvePointer(view,raw) else raw
                service.perform(action,view)
            }.exceptionOrNull()
            assertTrue("$kind: $error",error is BodyCovered)
            assertEquals("body_covered source=node class=${blocker.className} bounds=${bounds.toShortString()}",(error as BodyCovered).diagnostic)
        }
        show("inspect-rich")
        awaitScreen(service,"covered editor stayed empty"){ b->entries(b).any { it.optString("text")==" | " } }
    }

    @Test fun coveredBodyReportsTheClassAndBoundsInTheDirectTimelineAndDeviceLog() = fixture { service, show ->
        service.selectPhoneApps(job,true)
        show("unlisted-wrapped-covered")
        val (view,_) = awaitRichTitle(service,"unlisted-wrapped-covered")
        val blocker = view.nodes.values.single { it.text == "Private overlay label" }
        val rect = blocker.screenBounds().toShortString()
        val lines = mutableListOf<String>()
        val reports = mutableListOf<JSONObject>()
        val command = JSONObject().put("type","COMMAND").put("commandId",job).put("goal","Write")
            .put("controlScope","phone").put("operator",true).put("directSession",true).put("supportsPointer",true)
            .put("supportsBodyRetry",true).put("deadline",Instant.now().plusSeconds(60).toString())
        lateinit var engine: AgentEngine
        var asked = false
        engine = AgentEngine(SecureStore(test.targetContext),command,{ raw ->
            val message = JSONObject(raw)
            reports.add(message)
            engine.receive(JSONObject().put("type","ACK").put("seq",message.getInt("seq")))
            message.optJSONObject("directTurn")?.let { turn ->
                val action = if (asked) JSONObject().put("type","DONE").put("result","Checked")
                    else JSONObject().put("type","TYPE_BODY").put("text","Private draft")
                asked = true
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",turn.getString("turnId")).put("action",action))
            }
            true
        },{ lines.add(it) },{ service })
        withTimeout(30000) { engine.run() }
        assertEquals("DONE",reports.last().getString("state"))
        assertTrue(lines.any { it.contains("source=node class=${blocker.className} bounds=$rect") })
        assertTrue(reports.any { it.optString("display_status").contains("class=Button bounds=$rect") })
        assertFalse(lines.any { "Private overlay label" in it || "Private draft" in it })
        service.selectPhoneApps(job,true)
        show("inspect-rich")
        awaitScreen(service,"no input behind overlay"){ b->entries(b).any { it.optString("text")==" | " } }
    }

    @Test fun aDifferentWindowAboveTheEditorReportsItsActualBounds() = fixture { service,show ->
        service.selectPhoneApps(job,true)
        val original=awaitScreen(service,"underlying app window") { marker(it)!=null }
        val known=service.windows.map { it.id }.toSet()
        show("popup-window-cover")
        val dialog=withTimeout(8000) {
            fun overlay(): android.view.accessibility.AccessibilityWindowInfo? {
                val windows=service.windows
                val app=windows.firstOrNull { it.id==original.window } ?: return null
                return windows.firstOrNull { it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
                    it.id !in known && it.layer>app.layer && it.root?.packageName==original.pkg }
            }
            var win=overlay()
            while (win==null) { delay(80); win=overlay() }
            requireNotNull(win)
        }
        val rect=android.graphics.Rect().also(dialog::getBoundsInScreen)
        val error=runCatching { service.requireBodyPointVisible(original.window,android.graphics.Point(rect.centerX(),rect.centerY())) }.exceptionOrNull()
        assertTrue("$error", error is BodyCovered)
        assertEquals("body_covered source=window(${dialog.type}) class=${dialog.root?.className} bounds=${rect.toShortString()}",(error as BodyCovered).diagnostic)
    }

    @Test fun pickedOpaqueParagraphNeedsNoTitleAndGoUsesTheFocusedEditor() = fixture { service,show ->
        service.selectPhoneApps(job,true)
        show("location-bar")
        val location=withTimeout(6000) {
            var view=service.observe()
            while (!service.canEnter(view)) { delay(100);view=service.observe() }
            view
        }
        val field=location.nodes.entries.single { it.value.isFocused && it.value.isEditable }.key
        service.perform(JSONObject().put("type","TYPE").put("nodeId",field).put("text","https://example.org"),location)
        service.perform(JSONObject().put("type","ENTER"),service.observe())
        awaitScreen(service,"IME_ACTION_GO on URL"){ b->entries(b).any { it.optString("text")=="Navigated 2 https://example.org" } }
        show("generic-body")
        val view=awaitScreen(service,"untitled editor"){ b->entries(b).any { it.optString("text").startsWith("Rich editor ready") } }
        assertNull(view.cursorBody)
        val point=pickParagraph(service,view,"Selected once").put("type","TYPE_AT_POINT")
        service.perform(service.resolvePointer(view,point),view)
        show("inspect-rich")
        awaitScreen(service,"only the selected paragraph changed"){ b->entries(b).any { it.optString("text").contains("Selected once") && it.optString("text").endsWith("기존 문단") } }
    }

    @Test fun immediateActivityExitCanBeRetriedFromHomeWithoutRestartingControl() = fixture { service,show ->
        val target=BuildConfig.FIXTURE_TARGET
        val label=service.selectPhoneApps(job,true).getValue(target)
        show("finish-next-launch")
        assertTrue(service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME))
        withTimeout(5000) { while(service.observe().pkg.isNotEmpty()) delay(100) }
        service.settle()
        val command=JSONObject().put("type","COMMAND").put("commandId",job).put("goal","Open Notebook")
            .put("controlScope","phone").put("operator",true).put("directSession",true).put("language","en")
            .put("deadline",Instant.now().plusSeconds(50).toString())
        val states=mutableListOf<String>()
        val turns=linkedSetOf<String>()
        lateinit var engine:AgentEngine
        engine=AgentEngine(SecureStore(test.targetContext),command,{ raw ->
            val frame=JSONObject(raw)
            assertEquals(job,frame.getString("commandId"))
            states+=frame.getString("state")
            engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq")))
            frame.optJSONObject("directTurn")?.let { turn ->
                val id=turn.getString("turnId")
                assertTrue(turns.add(id))
                val action=if(turns.size<=2) {
                    assertFalse(turn.getBoolean("inApp"))
                    if(turns.size==2) {
                        val hint=frame.getString("display_status")
                        assertTrue(hint,label in hint && "Try again" in hint)
                    }
                    JSONObject().put("type","OPEN_APP").put("name",label)
                } else {
                    assertEquals(label,turn.getString("currentApp"))
                    JSONObject().put("type","DONE").put("result","Opened on retry")
                }
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",id).put("action",action))
            }
            true
        },{}, {service})
        withTimeout(45000) { engine.run() }
        assertEquals(states.toString(),3,turns.size)
        assertTrue(states.dropLast(1).all { it=="RUNNING" })
        assertEquals("DONE",states.last())
    }

    @Test fun installedChromeReplacesTheSourceAppEvenWhenALinkOpensLate() = fixture { service,show ->
        assumeTrue(InstrumentationRegistry.getArguments().getString("pocketWorkerChrome")=="true")
        val chrome="com.android.chrome"
        val apps=service.selectPhoneApps(job,true)
        assertTrue(chrome in apps)
        show("chrome-link")
        val screen=awaitScreen(service,"delayed link") { it.toString().contains("혜택보기") }
        val link=screen.nodes.entries.single { it.value.text=="혜택보기" }.key
        tapControl(service,screen,link)
        service.settle()
        assertEquals(chrome,service.observe().pkg)

        show("")
        show("chrome-link")
        awaitScreen(service,"source screen") { it.toString().contains("혜택보기") }
        val source=object : AgentDevice by service {
            override suspend fun preview(o:Observation,token:String):String? {
                // Switch after the previous app's turn was already delivered.
                assertEquals(screen.pkg,o.pkg)
                assertTrue(service.openAndConfirm(chrome) {})
                return service.preview(o,token)
            }
        }
        val command=JSONObject().put("type","COMMAND").put("commandId",job).put("goal","Follow link")
            .put("controlScope","phone").put("operator",true).put("directSession",true).put("supportsPointer",true)
            .put("deadline",Instant.now().plusSeconds(50).toString())
        val names=mutableListOf<String>()
        var changed=false
        lateinit var engine:AgentEngine
        engine=AgentEngine(SecureStore(test.targetContext),command,{ raw ->
            val frame=JSONObject(raw)
            if(frame.getString("type")=="POINTER_FRAME") {
                assertFalse(frame.has("jpeg"))
                changed=frame.optBoolean("appChanged")
            } else {
                engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq")))
                frame.optJSONObject("directTurn")?.let { turn ->
                    names+=turn.optString("currentApp")
                    val id=turn.getString("turnId")
                    if(names.size==1)engine.receive(JSONObject().put("type","PREVIEW_REQUEST").put("turnId",id)
                        .put("commandId",job).put("requestId",UUID.randomUUID().toString()))
                    else engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",id)
                        .put("action",JSONObject().put("type","DONE").put("result","checked")))
                }
            }
            true
        },{}, {source})
        withTimeout(26000) { engine.run() }
        assertTrue(changed)
        assertEquals(listOf(apps.getValue(screen.pkg),apps.getValue(chrome)),names)
    }

    @Test fun installedChromeNavigatesToALocalPageWithTheEditorAction() = fixture { service,_ ->
        assumeTrue(InstrumentationRegistry.getArguments().getString("pocketWorkerChrome")=="true")
        val chrome="com.android.chrome"
        assumeTrue(chrome in service.selectPhoneApps(job,true))
        val automation=test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        fun shell(command:String) = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { it.readBytes().decodeToString() }
        val opened=shell("am start -W -a android.intent.action.VIEW -d http://127.0.0.1:8089/initial -p com.android.chrome")
        assertTrue("Chrome launch failed: "+opened,opened.contains("Status: ok"))
        suspend fun chromeView(testView:(Observation)->Boolean) = withTimeoutOrNull(14000) {
            var view=service.observe()
            while (view.pkg!=chrome || !testView(view)) { delay(120);view=service.observe() }
            view
        }
        fun location(o:Observation)=o.nodes.entries.firstOrNull { it.value.viewIdResourceName?.substringAfterLast('/') in setOf("url_bar","search_box_text","search_box") }
        val page=chromeView { location(it)!=null } ?: throw AssertionError("Chrome needs an initialized guest tab before this test")
        val point=location(page)!!.value.screenBounds()
        val token=UUID.randomUUID().toString()
        assertNotNull("Guest Chrome should provide a picture of its toolbar", service.preview(page,token))
        val display=requireNotNull(service.pointerFrame).area
        val tap=JSONObject().put("type","POINTER_TAP").put("previewId",token)
            .put("x",point.centerX()*9999/(display.width()-1)).put("y",point.centerY()*9999/(display.height()-1))
        service.perform(service.resolvePointer(page,tap),page)
        val editing=requireNotNull(chromeView { service.canEnter(it) && it.nodes.values.any { n->n.isFocused && n.isInputField() } }) { "Chrome did not offer a navigation action" }
        val field=editing.nodes.entries.single { it.value.isFocused && it.value.isInputField() }.key
        java.net.ServerSocket(0,4,java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout=12000
            val address="http://127.0.0.1:"+server.localPort+"/editor-go"
            service.perform(JSONObject().put("type","TYPE").put("nodeId",field).put("text",address),editing)
            service.perform(JSONObject().put("type","ENTER"),service.observe())
            val request=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                server.accept().use { client ->
                    client.soTimeout=5000
                    val first=client.getInputStream().bufferedReader().readLine()
                    client.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nOK".toByteArray())
                    first
                }
            }
            assertEquals("GET /editor-go HTTP/1.1",request)
        }
    }

    @Test fun persistentOperatorWaitsAndContinuesUntilStopped() = fixture { service, _ ->
        val idle = InstrumentationRegistry.getArguments().getString("pocketWorkerIdleMillis")?.toLong() ?: 0L
        val command = JSONObject().put("type","RESUME_DIRECT").put("commandId",job).put("controlScope","phone")
            .put("operator",true).put("directSession",true).put("persistentDirect",true).put("deadline",JSONObject.NULL)
            .put("goal","Direct control").put("step",20).put("seq",64)
        val turns = kotlinx.coroutines.channels.Channel<JSONObject>(4)
        val states = mutableListOf<String>()
        lateinit var engine: AgentEngine
        engine = AgentEngine(SecureStore(test.targetContext),command,{ raw ->
            val frame = JSONObject(raw)
            assertEquals(job,frame.getString("commandId"))
            states += frame.getString("state")
            engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq")))
            if (frame.has("directTurn")) turns.trySend(frame).getOrThrow()
            true
        },{}, { service })
        withTimeout(idle + 30000) {
            val running = launch { engine.run() }
            val first = turns.receive()
            assertEquals(21,first.getInt("step"))
            delay(idle)
            engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",first.getJSONObject("directTurn").getString("turnId"))
                .put("action",JSONObject().put("type","DONE").put("result","Draft ready")))
            assertEquals(22,turns.receive().getInt("step"))
            engine.receive(JSONObject().put("type","CANCEL"))
            running.join()
        }
        assertEquals("CANCELLED",states.last())
        assertFalse(states.contains("DONE"))
    }

    @Test fun resumedDirectSessionReadsANewScreenWithoutReplayingText() = fixture { service, show ->
        show("unlisted-two-paragraphs")
        service.selectPhoneApps(job,true)
        val (screen,title)=awaitRichTitle(service,"unlisted-two-paragraphs")
        service.perform(JSONObject().put("type","TYPE").put("nodeId",title).put("text","이미 쓴 제목"),screen)
        val store=SecureStore(test.targetContext)
        val original=store.get("relay.ledger","{}")
        try {
            store.put("relay.ledger",JSONObject().put("id",job).put("phase","acting").toString())
            val oldTurn=UUID.randomUUID().toString()
            val cmd=JSONObject().put("type","RESUME_DIRECT").put("commandId",job).put("controlScope","phone").put("language","ko")
                .put("operator",true).put("directSession",true).put("supportsBodyRetry",true).put("reuseStep",true)
                .put("step",20).put("seq",8).put("checkLastAction",true).put("goal","직접 제어").put("deadline",Instant.now().plusSeconds(60).toString())
            val frames=kotlinx.coroutines.channels.Channel<String>(16)
            frames.send(cmd.toString())
            val reports=mutableListOf<String>()
            withTimeout(18000) {
                dev.pocketworker.agent.core.network.runWorkerCommands(frames,{ input ->
                    AgentEngine(store,input,{ raw ->
                        val message=JSONObject(raw)
                        reports+=message.getString("state")
                        frames.trySend(JSONObject().put("commandId",job).put("type","ACK").put("seq",message.getInt("seq")).toString())
                        message.optJSONObject("directTurn")?.let { turn ->
                            assertEquals(20,message.getInt("step"))
                            assertTrue(message.getString("display_status").contains("직전"))
                            assertFalse(turn.has("retryBodyTurnId"))
                            val stale=JSONObject().put("type","TYPE_BODY").put("text","중복")
                            fun reply(id:String,action:JSONObject) = frames.trySend(JSONObject().put("commandId",job).put("type","DIRECT_ACTION")
                                .put("turnId",id).put("action",action).toString())
                            reply(oldTurn,stale)
                            reply(turn.getString("turnId"),JSONObject().put("type","DONE").put("result","재확인"))
                        }
                        true
                    },{}, { service })
                }) { engine -> engine.run();frames.close() }
            }
            assertEquals(listOf("RUNNING","DONE"),reports)
            service.selectPhoneApps(job,true)
            show("inspect-rich")
            awaitScreen(service,"original draft after reconnect"){ sc->entries(sc).any { it.optString("text")=="이미 쓴 제목 |  | 기존 문단" } }
            android.util.Log.i("PocketWorkerFixture","Verified same job resumes at step 20 with no replay")
        } finally { store.put("relay.ledger",original) }
    }

    @Test fun directSessionRetainsTheBodyRetryAndWritesOnce() = fixture { service, show ->
        show("unlisted-refused")
        val value = "직접 입력\n한 번만"
        val command = JSONObject().put("type","COMMAND").put("commandId",job).put("controlScope","phone").put("language","ko")
            .put("operator",true).put("directSession",true).put("supportsBodyRetry",true).put("goal","Write a draft").put("deadline",Instant.now().plusSeconds(90).toString())
        var turns = 0
        var firstTurn = ""
        var state = ""
        lateinit var engine: AgentEngine
        engine = AgentEngine(SecureStore(test.targetContext), command, { raw ->
            val frame = JSONObject(raw)
            assertEquals("REPORT", frame.getString("type"))
            state = frame.getString("state")
            assertTrue(frame.optString("summary"), state == "RUNNING" || state == "DONE")
            engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq")))
            frame.optJSONObject("directTurn")?.let { turn ->
                assertTrue(turn.optBoolean("bodyInput"))
                val action = when (++turns) {
                    1 -> {
                        assertFalse(turn.has("retryBodyTurnId"))
                        firstTurn = turn.getString("turnId")
                        JSONObject().put("type","TYPE_BODY").put("text",value)
                    }
                    2 -> {
                        assertEquals(firstTurn, turn.getString("retryBodyTurnId"))
                        assertTrue(frame.getString("display_status").contains("본문"))
                        show("focus-unlisted")
                        JSONObject().put("type","TYPE_BODY").put("text",value)
                    }
                    3 -> {
                        assertFalse(turn.has("retryBodyTurnId"))
                        JSONObject().put("type","DONE").put("result","Draft written")
                    }
                    else -> error("Unexpected direct turn")
                }
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",turn.getString("turnId")).put("action",action))
            }
            true
        }, {}, { service })
        engine.run()
        assertEquals("DONE", state)
        assertEquals(3, turns)
        service.selectPhoneApps(job, true)
        show("inspect-rich")
        awaitScreen(service, "one body insertion") { screen -> entries(screen).any { it.optString("text") == " | " + value } }
    }

    private fun pressPowerAndWaitForSleep(service: AgentAccessibilityService) {
        val power=service.getSystemService(android.os.PowerManager::class.java)
        assertTrue(power.isInteractive)
        val automation=test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        repeat(2) {
            val down = SystemClock.uptimeMillis()
            for (action in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
                val key = android.view.KeyEvent(down, SystemClock.uptimeMillis(), action, android.view.KeyEvent.KEYCODE_POWER, 0, 0,
                    android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, android.view.KeyEvent.FLAG_FROM_SYSTEM, android.view.InputDevice.SOURCE_KEYBOARD)
                assertTrue("Power key injection", automation.injectInputEvent(key, false))
            }
            val until = SystemClock.elapsedRealtime() + 3500
            while (power.isInteractive && SystemClock.elapsedRealtime() < until) SystemClock.sleep(30)
            if (!power.isInteractive) return
        }
        fail("Power button must turn the display off")
    }

    @Test fun activeWorkerWakesTheDisplayAndRespectsTheDisplaySetting() = fixture { service, _ ->
        val automation=test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val power=service.getSystemService(android.os.PowerManager::class.java)
        val keyguard=service.getSystemService(android.app.KeyguardManager::class.java)
        check(!keyguard.isDeviceSecure)
        fun shell(command:String) = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { it.readBytes().decodeToString() }
        try {
            shell("input keyevent KEYCODE_SLEEP")
            withTimeout(5000){while(power.isInteractive) delay(80)}
            service.prepareDisplay(job,System.currentTimeMillis()+60_000)
            service.ensureDisplayReady()
            withTimeout(7000){while(!power.isInteractive || keyguard.isKeyguardLocked) delay(100)}
            service.unlocked()
            awaitScreen(service,"original app restored"){true}
            assertTrue(shell("dumpsys power").contains("PocketWorker:active-display"))
            service.workerDisplay.setEnabled(false)
            pressPowerAndWaitForSleep(service)
            assertTrue(runCatching { service.ensureDisplayReady() }.exceptionOrNull() is Locked)
            delay(1100);assertFalse(power.isInteractive)
            service.workerDisplay.setEnabled(true)
            service.ensureDisplayReady()
            assertTrue(power.isInteractive)
            try { awaitScreen(service,"original app after power key"){true} } catch (problem: AssertionError) {
                val top=shell("dumpsys activity activities").lineSequence().firstOrNull { it.contains("topResumedActivity=") }
                throw AssertionError("After waking: $top; focus="+service.rootInActiveWindow?.packageName,problem)
            }
            shell("am start -W -a android.intent.action.MAIN -c android.intent.category.HOME")
            val homeIntent=android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME)
            val homes=service.packageManager.queryIntentActivities(homeIntent,0).map { it.activityInfo.packageName }.toSet()
            withTimeout(5000) { while(service.rootInActiveWindow?.packageName?.toString() !in homes) delay(80) }
            service.restoreAfterWake(job) { power.isInteractive && !keyguard.isKeyguardLocked }
            awaitScreen(service,"resume from Android home"){true}
            android.util.Log.i("PocketWorkerFixture","Verified return from Android home after wake")
            service.releaseApps(job)
            pressPowerAndWaitForSleep(service)
            assertTrue(runCatching { service.ensureDisplayReady() }.exceptionOrNull() is Locked)
            assertFalse(power.isInteractive)
            val locks=shell("dumpsys power").lineSequence().filter { it.contains("SCREEN_DIM_WAKE_LOCK") }
            assertTrue(locks.none { it.contains("PocketWorker:active-display") })
            android.util.Log.i("PocketWorkerFixture","Verified new-job wake, setting change and no wake after session end")
        } finally { shell("input keyevent KEYCODE_WAKEUP");shell("wm dismiss-keyguard") }
    }

    @Test fun connectedOperatorContinuesTheSameEditorJobAfterThePowerButton() = fixture { service, show ->
        show("long-editor")
        awaitScreen(service,"editor ready",matches = ::editorReady)
        val command = JSONObject().put("type","COMMAND").put("commandId",job).put("controlScope","phone")
            .put("operator",true).put("directSession",true).put("goal","Direct control").put("deadline",Instant.now().plusSeconds(60).toString())
        val reports = mutableListOf<String>()
        var choices = 0
        lateinit var engine: AgentEngine
        engine = AgentEngine(SecureStore(test.targetContext),command,{ raw ->
            val report = JSONObject(raw)
            assertEquals("REPORT",report.getString("type"))
            reports += report.getString("state")
            assertTrue("Expected direct control: "+report.optString("summary"),reports.last() in setOf("RUNNING","DONE"))
            engine.receive(JSONObject().put("type","ACK").put("seq",report.getInt("seq")))
            report.optJSONObject("directTurn")?.let { turn ->
                val controls = turn.getJSONArray("controls")
                fun id(label:String) = (0 until controls.length()).map(controls::getJSONObject).single { it.getString("label")==label }.getString("id")
                val action = when (++choices) {
                    1 -> {
                        assertTrue("Long editor was fully observed",entries(service.observe().body).size>100)
                        JSONObject().put("type","TYPE").put("nodeId",id("제목을 입력하세요")).put("text","드디어성공")
                    }
                    2 -> JSONObject().put("type","TYPE").put("nodeId",id("본문")).put("text","Local fixture only")
                    3 -> JSONObject().put("type","CLICK").put("nodeId",id("등록"))
                    4 -> {
                        assertTrue(turn.getJSONArray("text").toString().contains("Published in fixture"))
                        JSONObject().put("type","DONE").put("result","Published in fixture")
                    }
                    else -> error("Unexpected direct turn")
                }
                if (choices in 1..2) pressPowerAndWaitForSleep(service)
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",turn.getString("turnId")).put("action",action))
            }
            true
        },{}, { service })
        engine.run()
        assertEquals("DONE",reports.last())
        assertEquals(4,choices)
        android.util.Log.i("PocketWorkerFixture","Verified same direct job after power key: title, body, fixture publish, done")
    }

    @Test fun operatorCannotObserveRecoveryCodes() = fixture { service, show ->
        show("account")
        awaitScreen(service,"visible recovery heading") { it.toString().contains("Recovery codes") }
        service.selectPhoneApps(job, operator = true)
        val error = runCatching { service.observe() }.exceptionOrNull()
        assertEquals(R.string.sensitive_screen,(error as? ManualAction)?.resource)
    }

    @Test fun agentLinkControlsStayPrivateInBothLanguages() = fixture { service, show ->
        for ((variant, label) in mapOf("agent-link-en" to "Copy agent link", "agent-link-ko" to "AI 연결 링크 복사")) {
            service.selectApps(job, "Search Notebook Lab", false)
            show(variant)
            val view = awaitScreen(service, variant) { entries(it).any { node -> node.optString("text") == label } }
            assertFalse(service.safePreviewWindow(requireNotNull(service.rootInActiveWindow), view.pkg))
            service.selectPhoneApps(job, operator = true)
            val error = runCatching { service.observe() }.exceptionOrNull()
            assertEquals(R.string.sensitive_screen, (error as? ManualAction)?.resource)
        }
    }

    private suspend fun tapControl(service: AgentAccessibilityService, view: Observation, id: String) {
        val bounds = view.nodes.getValue(id).screenBounds()
        val token = UUID.randomUUID().toString()
        assertNotNull(service.preview(view, token))
        val area = requireNotNull(service.pointerFrame).area
        val raw = JSONObject().put("type", "POINTER_TAP").put("previewId", token)
            .put("x", (bounds.centerX() - area.left) * 9999 / (area.width() - 1))
            .put("y", (bounds.centerY() - area.top) * 9999 / (area.height() - 1))
        service.perform(service.resolvePointer(view, raw), view)
    }

    private suspend fun rewardPicture(service: AgentAccessibilityService, show: (String) -> Unit, variant: String): Pair<Observation,JSONObject> {
        show(variant)
        val view = awaitScreen(service, variant) { it.toString().contains(variant) }
        val tile = view.nodes.values.single { it.viewIdResourceName?.endsWith("/button1") == true }
        if (variant.startsWith("ocr-blank")) assertNull(tile.contentDescription)
        assertTrue(tile.text.isNullOrBlank())
        service.settle()
        val target = tile.screenBounds()
        val token = UUID.randomUUID().toString()
        assertNotNull(service.preview(view, token))
        val area = requireNotNull(service.pointerFrame).area
        val choice = JSONObject().put("type","POINTER_TAP").put("previewId",token)
            .put("x",(target.centerX()-area.left)*9999/(area.width()-1))
            .put("y",(target.centerY()-area.top)*9999/(area.height()-1))
        if (variant == "ocr-badge-percent" || variant.startsWith("ocr-badge-full")) {
            choice.put("x",(target.right-84-area.left)*9999/(area.width()-1))
        } else if (variant == "ocr-notice-icon") {
            choice.put("x",(target.right-81-area.left)*9999/(area.width()-1))
        } else if (variant == "ocr-icon-wide") {
            choice.put("x",(target.right-60-area.left)*9999/(area.width()-1))
                .put("y",(target.bottom-44-area.top)*9999/(area.height()-1))
        }
        return view to service.resolvePointer(view, choice)
    }

    @Test fun percentAndNotificationRowsUseTheirOwnCoinBadge() = fixture { service,show ->
        service.selectPhoneApps(job,operator=true)
        for ((index,variant) in listOf("ocr-badge-percent","ocr-badge-info").withIndex()) {
            val (view,action) = rewardPicture(service,show,variant)
            try { service.perform(action,view) }
            catch (e: PointerBlocked) { throw AssertionError("$variant ${e.detail}",e) }
            awaitScreen(service,variant) { it.toString().contains("Badge touches ${index+1}") }
        }
        for (variant in listOf("ocr-badge-adjacent","ocr-badge-high","ocr-badge-consent")) {
            val (view,action) = rewardPicture(service,show,variant)
            val held = runCatching { service.perform(action,view) }.exceptionOrNull()
            assertTrue("$variant $held",held is PointerBlocked && !held.stopSession)
            assertTrue(service.observe().body.toString().contains(variant))
        }
    }

    @Test fun fullWidthDetailsPromptsUseTheCoinAndIgnoreTheAdvertisingMaximum() = fixture { service,show ->
        service.selectPhoneApps(job,operator=true)
        for ((i,variant) in listOf("ocr-badge-full-info","ocr-badge-full-maximum").withIndex()) {
            val (view,action) = rewardPicture(service,show,variant)
            try { service.perform(action,view) }
            catch (e: PointerBlocked) { throw AssertionError("$variant ${e.detail}",e) }
            awaitScreen(service,variant) { it.toString().contains("Badge touches ${i+1}") }
        }
        val (view,action)=rewardPicture(service,show,"ocr-badge-full-maximum-empty")
        val held=runCatching { service.perform(action,view) }.exceptionOrNull()
        assertTrue("$held",held is PointerBlocked && !held.stopSession && "PREVIEW/PROMPT" in held.detail)
        assertTrue(service.observe().body.toString().contains("ocr-badge-full-maximum-empty"))
    }

    @Test fun protectedPictureSignalsNeverContainAnImageOrWarningText() = fixture { service,show ->
        assumeTrue(android.os.Build.VERSION.SDK_INT >= 34)
        show("security-popup")
        service.selectPhoneApps(job,operator=true)
        val view = awaitScreen(service,"warning") { it.toString().contains("디버깅 모드") }
        assertTrue(view.hasCaptureWarning())
        service.settle()
        for (reason in listOf("SECURE_WINDOW","SECURITY_WARNING")) {
            val commandId=UUID.randomUUID().toString()
            val source = if (reason=="SECURE_WINDOW") service else object : AgentDevice by service {
                override suspend fun preview(o: Observation,token: String): String? = null
            }
            val command=JSONObject().put("type","COMMAND").put("commandId",commandId).put("goal","Check capture")
                .put("controlScope","phone").put("operator",true).put("directSession",true).put("supportsPointer",true)
                .put("deadline",Instant.now().plusSeconds(50).toString())
            var blocked = false
            lateinit var engine: AgentEngine
            engine=AgentEngine(SecureStore(test.targetContext),command,{ raw ->
                val frame=JSONObject(raw)
                if (frame.getString("type")=="POINTER_FRAME") {
                    assertFalse(frame.has("jpeg"))
                    assertFalse(raw.contains("디버깅"))
                    assertEquals(reason,frame.optString("blocked"))
                    blocked=true
                    engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",frame.getString("turnId"))
                        .put("action",JSONObject().put("type","DONE").put("result","checked")))
                } else {
                    engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq")))
                    frame.optJSONObject("directTurn")?.let { turn ->
                        assertTrue(turn.getBoolean("pointer"))
                        engine.receive(JSONObject().put("type","PREVIEW_REQUEST").put("turnId",turn.getString("turnId"))
                            .put("commandId",commandId).put("requestId",UUID.randomUUID().toString()))
                    }
                }
                true
            },{}, { source })
            withTimeout(25_000) { engine.run() }
            assertTrue("Missing protected frame for $reason",blocked)
        }
    }

    @Test fun fullWidthNotificationActionsAreIndependentOfAmounts() = fixture { service,show ->
        service.selectPhoneApps(job,operator=true)
        for ((index,variant) in listOf("ocr-notice-icon","ocr-notice-hide","ocr-notice-close","ocr-notice-cancel").withIndex()) {
            val (view,action) = rewardPicture(service,show,variant)
            try { service.perform(action,view) }
            catch (e: PointerBlocked) { throw AssertionError("$variant ${e.detail}",e) }
            awaitScreen(service,variant) { it.toString().contains("Notice touches ${index+1}") }
        }
    }

    @Test fun promotionAndCouponUseOnlyTheirOwnCard() = fixture { service,show ->
        service.selectPhoneApps(job,operator=true)
        for ((index,variant) in listOf("ocr-ad","ocr-column","ocr-coupon-prompt").withIndex()) {
            val (view,action) = rewardPicture(service,show,variant)
            if (variant=="ocr-ad") {
                val id=view.nodes.entries.single { it.value.contentDescription?.startsWith("네스프레소")==true }.key
                assertNull(service.approvalSummary(JSONObject().put("type","CLICK").put("nodeId",id),view))
            }
            try { service.perform(action,view) }
            catch (e: PointerBlocked) { throw AssertionError("$variant ${e.detail}",e) }
            awaitScreen(service,variant) { it.toString().contains("Reward touches ${index+1}") }
        }
        for (variant in listOf("ocr-plain-prompt","ocr-register")) {
            val (view,action) = rewardPicture(service,show,variant)
            val held = runCatching { service.perform(action,view) }.exceptionOrNull()
            assertTrue("$variant $held",held is PointerBlocked && !held.stopSession && "PROMPT" in held.detail)
            assertTrue(service.observe().body.toString().contains(variant))
        }
    }

    @Test fun finalDispatchCheckCanStopAnAlreadyVerifiedTap() = fixture { service,show ->
        service.selectPhoneApps(job,operator=true)
        val (view,action) = rewardPicture(service,show,"ocr-coupon")
        var calls = 0
        val stopped = runCatching {
            service.perform(action,view) { calls++; throw IllegalStateException("cancel at dispatch") }
        }.exceptionOrNull()
        assertEquals(1,calls)
        assertEquals("cancel at dispatch",stopped?.message)
        assertNull(service.pointerFrame)
        assertTrue(runCatching { service.perform(action,view) }.exceptionOrNull() is ManualAction)
        delay(2200)
        assertTrue(service.observe().body.toString().contains("ocr-coupon"))
    }

    @Test fun dismissalControlsWorkAboveProtectedParentsButNeverOnThePurchaseItself() = fixture { service,show ->
        service.selectPhoneApps(job,operator = true)
        val variants = listOf("ocr-popup-close","ocr-popup-cancel","ocr-popup-hide","ocr-icon-parent",
            "ocr-icon-nested","ocr-icon-wide","ocr-dont-show")
        for ((index,variant) in variants.withIndex()) {
            val (view,action) = rewardPicture(service,show,variant)
            try { service.perform(action,view) }
            catch (e: PointerBlocked) { throw AssertionError("$variant ${e.detail}",e) }
            awaitScreen(service,variant) { it.toString().contains("Reward touches ${index+1}") }
        }
        val (view,action) = rewardPicture(service,show,"ocr-icon-payment")
        val rejected = runCatching { service.perform(action,view) }.exceptionOrNull()
        assertTrue(rejected is PointerBlocked && !rejected.stopSession && "PREVIEW/PROTECTED" in rejected.detail)
        assertTrue(service.observe().body.toString().contains("ocr-icon-payment"))
    }

    @Test fun couponAndVisitRecheckDecorationsAndBlockNewAmountsAndInsurance() = fixture { service,show ->
        service.selectPhoneApps(job,operator = true)
        for ((index,variant) in listOf("ocr-coupon","ocr-visit").withIndex()) {
            val (view,action) = rewardPicture(service,show,variant)
            if (variant=="ocr-coupon") { show("ocr-accent"); service.settle() }
            try { service.perform(action,view) }
            catch (e: PointerBlocked) { throw AssertionError("$variant ${e.detail}",e) }
            awaitScreen(service,variant) { it.toString().contains("Reward touches ${index+1}") }
        }
        val (original,action) = rewardPicture(service,show,"ocr-coupon")
        show("ocr-new-amount")
        service.settle()
        val changed = runCatching { service.perform(action,original) }.exceptionOrNull()
        assertTrue(changed is PointerBlocked && !changed.stopSession && "LIVE/AMOUNT" in changed.detail)
        assertNull(service.pointerFrame)
        val (insurance,attempt) = rewardPicture(service,show,"ocr-insurance")
        assertTrue(runCatching { service.perform(attempt,insurance) }.exceptionOrNull() is PointerBlocked)
        assertTrue(service.observe().body.toString().contains("ocr-insurance"))
    }

    @Test fun bottomPaymentTabRejectsBothPictureAndNamedTapsInTheSameJob() = fixture { service,show ->
        service.selectPhoneApps(job,true)
        show("protected-bottom")
        val initial=awaitScreen(service,"payment tab") { it.toString().contains("Bottom ready") }
        val bounds=initial.nodes.values.single { it.text=="결제" }.screenBounds()
        val cmd=JSONObject().put("type","COMMAND").put("commandId",job).put("goal","Try another button")
            .put("controlScope","phone").put("operator",true).put("directSession",true).put("supportsPointer",true)
            .put("language","en").put("deadline",Instant.now().plusSeconds(60).toString())
        val turns=linkedSetOf<String>()
        val states=mutableListOf<String>()
        val reports=kotlinx.coroutines.channels.Channel<JSONObject>(8)
        val engine=AgentEngine(SecureStore(test.targetContext),cmd,{ reports.trySend(JSONObject(it)).isSuccess },{}, { service })
        fun send(turn:String,action:JSONObject) {
            engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",turn).put("action",action))
        }
        withTimeout(45000) {
            launch { try { engine.run() } finally { reports.close() } }
            for (frame in reports) {
                assertEquals(job,frame.getString("commandId"))
                if (frame.getString("type")=="POINTER_FRAME") {
                    val area=requireNotNull(service.pointerFrame).area
                    send(frame.getString("turnId"),JSONObject().put("type","POINTER_TAP").put("previewId",frame.getString("requestId"))
                        .put("x",(bounds.centerX()-area.left)*9999/(area.width()-1))
                        .put("y",(bounds.centerY()-area.top)*9999/(area.height()-1)))
                    continue
                }
                states+=frame.getString("state")
                assertFalse(frame.has("pending"))
                engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq")))
                val turn=frame.optJSONObject("directTurn") ?: continue
                val id=turn.getString("turnId")
                assertTrue(turns.add(id))
                val controls=turn.getJSONArray("controls")
                fun click(label:String) {
                    val c=(0 until controls.length()).map(controls::getJSONObject).single { it.getString("label")==label }
                    send(id,JSONObject().put("type","CLICK").put("nodeId",c.getString("id")))
                }
                when(turns.size) {
                    1 -> engine.receive(JSONObject().put("type","PREVIEW_REQUEST").put("commandId",job)
                        .put("turnId",id).put("requestId",UUID.randomUUID().toString()))
                    2,3 -> {
                        val hint=frame.getString("display_status")
                        assertTrue(hint,"No tap sent" in hint && "PREVIEW/PROTECTED" in hint)
                        assertNull(service.pointerFrame)
                        delay(2100)
                        assertTrue(service.observe().body.toString().contains("Bottom ready"))
                        click(if(turns.size==2)"결제" else "혜택보기")
                    }
                    4 -> {
                        assertTrue(service.observe().body.toString().contains("Other touches 1"))
                        send(id,JSONObject().put("type","DONE").put("result","checked"))
                    }
                    else -> fail("Unexpected turn")
                }
            }
        }
        assertEquals(states.toString(),4,turns.size)
        assertTrue(states.dropLast(1).all { it=="RUNNING" })
        assertEquals("DONE",states.last())
    }

    @Test fun declinedPreviewLiveAndExpiredTapsLeaveTheSameSessionRunning() = fixture { service,show ->
        service.selectPhoneApps(job,operator=true)
        show("ocr-price")
        val original = awaitScreen(service,"offer") { it.toString().contains("ocr-price") }
        val tile = original.nodes.values.single { it.viewIdResourceName?.endsWith("/button1")==true }.screenBounds()
        val ad = original.nodes.values.single { it.text=="보험 구매하면 혜택보기" }.screenBounds()
        val purchase = original.nodes.values.single { it.text=="구매하기" }.screenBounds()
        val command = JSONObject().put("type","COMMAND").put("commandId",job).put("goal","Try another card")
            .put("controlScope","phone").put("operator",true).put("directSession",true).put("supportsPointer",true)
            .put("language","en").put("stepLimit",50).put("deadline",Instant.now().plusSeconds(110).toString())
        val turns = linkedSetOf<String>()
        val states = mutableListOf<String>()
        val reports = kotlinx.coroutines.channels.Channel<JSONObject>(8)
        val engine = AgentEngine(SecureStore(test.targetContext),command,{ raw ->
            reports.trySend(JSONObject(raw)).isSuccess
        },{}, { service })
        fun reply(turn: String, action: JSONObject) {
            engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",turn).put("action",action))
        }
        suspend fun handle(frame: JSONObject) {
            assertEquals(job,frame.getString("commandId"))
            if (frame.getString("type")=="POINTER_FRAME") {
                val area = requireNotNull(service.pointerFrame).area
                val target = when (turns.size) { 5 -> ad; 7 -> purchase; else -> tile }
                if (turns.size == 2) {
                    show("ocr-new-amount")
                    awaitScreen(service,"new amount") { it.toString().contains("ocr-price-live") }
                }
                if (turns.size == 3) service.pointerFrame = null
                reply(frame.getString("turnId"),JSONObject().put("type","POINTER_TAP")
                    .put("previewId",frame.getString("requestId"))
                    .put("x",(target.centerX()-area.left)*9999/(area.width()-1))
                    .put("y",(target.centerY()-area.top)*9999/(area.height()-1)))
            } else {
                states.add(frame.getString("state"))
                engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq")))
                frame.optJSONObject("directTurn")?.let { turn ->
                    val id=turn.getString("turnId")
                    assertTrue(turns.add(id))
                    val hint=frame.getString("display_status")
                    assertEquals("RUNNING",states.last())
                    if (turns.size in 2..8) {
                        val code=listOf("PREVIEW/AMOUNT/OCR","LIVE/AMOUNT","expired","LIVE/AMOUNT","PREVIEW/PROTECTED","LIVE/PROTECTED","PREVIEW/PROTECTED")[turns.size-2]
                        assertTrue("Turn ${turns.size} expected $code, received $hint", "No tap sent" in hint && code in hint)
                        assertNull(service.pointerFrame)
                        if (turns.size in listOf(2,3,6,8)) delay(2200)
                        assertTrue(service.observe().body.toString().contains("ocr-price"))
                    }
                    when (turns.size) {
                        1,2,3,5,7 -> {
                            if (turns.size==2) {
                                show("ocr-redraw")
                                awaitScreen(service,"coupon rendered") { it.toString().contains("ocr-price-preview") }
                            }
                            engine.receive(JSONObject().put("type","PREVIEW_REQUEST").put("commandId",job)
                                .put("turnId",id).put("requestId",UUID.randomUUID().toString()))
                        }
                        4,6,8 -> {
                            val controls=turn.getJSONArray("controls")
                            val label=when (turns.size) { 4 -> "15원"; 6 -> "보험 구매하면 혜택보기"; else -> "클릭 15원 혜택보기" }
                            val selected=(0 until controls.length()).map(controls::getJSONObject).single { it.getString("label")==label }
                            reply(id,JSONObject().put("type","CLICK").put("nodeId",selected.getString("id")))
                        }
                        9 -> {
                            assertTrue(service.observe().body.toString().contains("Other touches 1"))
                            reply(id,JSONObject().put("type","DONE").put("result","checked"))
                        }
                        else -> fail(hint)
                    }
                }
            }
        }
        withTimeout(90_000) {
            launch { try { engine.run() } finally { reports.close() } }
            for (frame in reports) handle(frame)
        }
        assertEquals(9,turns.size)
        assertEquals("DONE",states.last())
        assertTrue(states.dropLast(1).all { it=="RUNNING" })
    }

    @Test fun clickPillReadsTwoLinesOrTheAccessibleRowButNeverAnAdjacentLine() = fixture { service, show ->
        service.selectPhoneApps(job, operator = true)
        for ((index, variant) in listOf("ocr-line","ocr-line-label").withIndex()) {
            val (view, action) = rewardPicture(service, show, variant)
            service.perform(action,view)
            awaitScreen(service,variant) { it.toString().contains("Reward touches ${index+1}") }
        }
        val (view, action) = rewardPicture(service, show, "ocr-line-adjacent")
        val error = runCatching { service.perform(action,view) }.exceptionOrNull()
        assertTrue(error is PointerBlocked && error.detail.contains("PREVIEW/AMOUNT/OCR"))
        assertTrue(service.observe().body.toString().contains("ocr-line-adjacent"))
    }

    @Test fun closeCancelAndBottomTabAreIndependentOfParentAmounts() = fixture { service, show ->
        service.selectPhoneApps(job, operator = true)
        for ((index,variant) in listOf("ocr-close","ocr-cancel","ocr-nav","ocr-icon-x").withIndex()) {
            val (view, action) = rewardPicture(service,show,variant)
            service.perform(action,view)
            awaitScreen(service,variant) { it.toString().contains("Reward touches ${index+1}") }
        }
        val (view, action) = rewardPicture(service,show,"ocr-icon-plus")
        val error = runCatching { service.perform(action,view) }.exceptionOrNull()
        assertTrue(error is PointerBlocked && error.detail.contains("PREVIEW/AMOUNT/OCR"))
        assertTrue(service.observe().body.toString().contains("ocr-icon-plus"))
    }

    @Test fun directWorkerReachesFiftyAndReportsTheConfiguredLimit() = fixture { service, show ->
        service.selectPhoneApps(job, operator = true)
        show("benefit-feed")
        awaitScreen(service, "benefit list") { it.toString().contains("Benefits ready") }
        val command = JSONObject().put("type","RESUME_DIRECT").put("commandId",job).put("goal","Check budget")
            .put("controlScope","phone").put("operator",true).put("directSession",true).put("language","en")
            .put("stepLimit",50).put("step",49).put("seq",99).put("deadline",Instant.now().plusSeconds(60).toString())
        lateinit var engine: AgentEngine
        val turns = mutableListOf<Int>()
        var last = JSONObject()
        engine = AgentEngine(SecureStore(test.targetContext),command,{ raw ->
            last = JSONObject(raw)
            engine.receive(JSONObject().put("type","ACK").put("seq",last.getInt("seq")))
            last.optJSONObject("directTurn")?.let { turn ->
                turns.add(last.getInt("step"))
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",turn.getString("turnId"))
                    .put("action",JSONObject().put("type","REFRESH")))
            }
            true
        },{}, {service})
        withTimeout(12000) { engine.run() }
        assertEquals(listOf(50),turns)
        assertEquals("FAILED",last.getString("state"))
        assertEquals("Reached the 50-step limit.",last.getString("display_status"))
    }

    @Test fun onDeviceOcrReadsBlankPartialAndNarrowBenefitTiles() = fixture { service, show ->
        service.selectPhoneApps(job, operator = true)
        for ((index,variant) in listOf("ocr-amount","ocr-blank","ocr-small").withIndex()) {
            val (view, action) = rewardPicture(service,show,variant)
            assertTrue(view.ownerConfirmation)
            service.perform(action,view)
            awaitScreen(service,variant) { it.toString().contains("Reward touches ${index+1}") }
        }
    }

    @Test fun rewardOcrRejectsPriceOnlyConflictingAmountsAndVisualPayments() = fixture { service, show ->
        service.selectPhoneApps(job,operator = true)
        for (variant in listOf("ocr-price","ocr-mismatch","ocr-debit","ocr-blank-debit")) {
            val (view,action) = rewardPicture(service,show,variant)
            val blocked = runCatching { service.perform(action,view) }.exceptionOrNull()
            assertTrue("$variant $blocked ${(blocked as? PointerBlocked)?.detail}",
                blocked is PointerBlocked && blocked.detail.contains("PREVIEW/AMOUNT/OCR"))
            assertTrue(service.observe().body.toString().contains(variant))
        }
    }

    @Test fun changedArtworkWithIdenticalAccessibilityMetadataRejectsOldOcr() = fixture { service, show ->
        service.selectPhoneApps(job,operator = true)
        val (view,action) = rewardPicture(service,show,"ocr-amount")
        val tile = view.nodes.values.single { it.viewIdResourceName?.endsWith("/button1") == true }.screenBounds()
        assertNotNull(requireNotNull(service.pointerFrame?.layout).checkPreview(android.graphics.Point(tile.centerX(),tile.centerY())))
        show("ocr-replace")
        service.settle()
        val blocked = runCatching { service.perform(action,view) }.exceptionOrNull()
        assertTrue("$blocked ${(blocked as? PointerBlocked)?.detail}", blocked is PointerBlocked && blocked.detail.contains("LIVE/AMOUNT"))
        assertTrue(service.observe().body.toString().contains("ocr-amount"))
    }

    @Test fun checkoutHeadingPreventsRewardException() = fixture { service, show ->
        service.selectPhoneApps(job,operator = true)
        val (view,action) = rewardPicture(service,show,"ocr-spending")
        val blocked = runCatching { service.perform(action,view) }.exceptionOrNull()
        assertTrue(blocked.toString(), blocked is PointerBlocked && blocked.resource == R.string.pointer_amount)
        assertTrue(service.observe().body.toString().contains("ocr-spending"))
    }

    @Test fun passiveBalanceAndOfferAmountsDoNotCoverAnUnlistedBenefit() = fixture { service, show ->
        service.selectPhoneApps(job, operator = true)
        show("benefit-feed")
        val view = awaitScreen(service, "benefits feed") { it.toString().contains("스토어 알림받고") }
        assertTrue(view.ownerConfirmation)
        assertFalse(view.body.toString().contains("연말선물"))
        val token = UUID.randomUUID().toString()
        val raw = feedPoint(requireNotNull(service.preview(view, token)), token, false)
        service.perform(service.resolvePointer(view, raw), view)
        val clicked = awaitScreen(service,"only selected benefit") { it.toString().contains("Benefit touches 1") }
        val purchase = clicked.nodes.entries.single { it.value.text == "구매하고 15원 받기" }.key
        val error = runCatching { tapControl(service, clicked, purchase) }.exceptionOrNull()
        assertTrue(error is PointerBlocked && !error.stopSession && error.resource == R.string.pointer_readout)
        assertTrue(service.observe().body.toString().contains("Benefit touches 1"))
    }

    @Test fun ambiguousAmountKeepsTheSessionWithoutSendingOrReplayingATap() = fixture { service, show ->
        service.selectPhoneApps(job, operator = true)
        show("benefit-feed")
        val feed = awaitScreen(service, "amount") { it.toString().contains("상품 1,000원") }
        val amount = feed.nodes.values.single { it.text == "상품 1,000원" }.screenBounds()
        val command = JSONObject().put("type","COMMAND").put("commandId",job).put("goal","Test benefit")
            .put("controlScope","phone").put("operator",true).put("directSession",true).put("supportsPointer",true)
            .put("deadline",Instant.now().plusSeconds(70).toString())
        lateinit var engine: AgentEngine
        val turns = mutableSetOf<String>()
        var final = ""
        engine = AgentEngine(SecureStore(test.targetContext), command, { raw ->
            val message = JSONObject(raw)
            if (message.getString("type") == "POINTER_FRAME") {
                val token = message.getString("requestId")
                val area = requireNotNull(service.pointerFrame).area
                val action = if (turns.size == 1) {
                    JSONObject().put("type", "POINTER_TAP").put("previewId", token)
                        .put("x", (amount.centerX()-area.left)*9999/(area.width()-1))
                        .put("y", (amount.centerY()-area.top)*9999/(area.height()-1))
                } else feedPoint(message.getString("jpeg"), token, false)
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",message.getString("turnId")).put("action",action))
            } else {
                final = message.getString("state")
                engine.receive(JSONObject().put("type","ACK").put("seq",message.getInt("seq")))
                message.optJSONObject("directTurn")?.let { turn ->
                    val id = turn.getString("turnId")
                    assertTrue(turns.add(id))
                    if (turns.size == 2) {
                        val hint = message.getString("display_status")
                        assertTrue(hint, hint.contains("PREVIEW/AMOUNT"))
                        assertFalse(hint.contains("1,000"))
                        assertTrue(service.observe().body.toString().contains("Benefits ready"))
                    }
                    if (turns.size <= 2) {
                        engine.receive(JSONObject().put("type","PREVIEW_REQUEST").put("commandId",job)
                            .put("turnId",id).put("requestId",UUID.randomUUID().toString()))
                    } else {
                        assertTrue(service.observe().body.toString().contains("Benefit touches 1"))
                        engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",id)
                            .put("action",JSONObject().put("type","DONE").put("result","Checked")))
                    }
                }
            }
            true
        }, {}, { service })
        withTimeout(45000) { engine.run() }
        assertEquals("DONE",final)
        assertEquals(3,turns.size)
    }

    @Test fun livePaymentLabelReplacesBenefitAndPreventsTap() = fixture { service, show ->
        service.selectPhoneApps(job, operator = true)
        show("open-benefit")
        val offer = awaitScreen(service, "offer") { it.toString().contains("혜택보기") }
        val target = offer.nodes.values.single { it.text == "혜택보기" }.screenBounds()
        val token = UUID.randomUUID().toString()
        assertNotNull(service.preview(offer, token))
        val area = requireNotNull(service.pointerFrame).area
        val action = service.resolvePointer(offer, JSONObject().put("type", "POINTER_TAP").put("previewId", token)
            .put("x", (target.centerX()-area.left)*9999/(area.width()-1))
            .put("y", (target.centerY()-area.top)*9999/(area.height()-1)))
        show("masked-payment")
        val live = awaitScreen(service, "payment") { it.toString().contains("포인트 사용") }
        assertEquals(offer.window,live.window)
        val blocked = runCatching { service.perform(action, offer) }.exceptionOrNull()
        assertTrue(blocked.toString(), blocked is PointerBlocked && blocked.detail.contains("LIVE/PROTECTED"))
        assertTrue(service.observe().body.toString().contains("Clicks 0"))
    }

    @Test fun freeBenefitsWorkByButtonAndPictureWithConfirmationOn() = fixture { service, show ->
        service.selectPhoneApps(job, operator = true)
        show("benefits")
        val view = awaitScreen(service, "benefit") { it.toString().contains("10원 적립 혜택보기") && it.toString().contains("+10원") }
        assertTrue(view.ownerConfirmation)
        fun id(screen: Observation, resource: String) = screen.nodes.entries.single {
            it.value.viewIdResourceName?.endsWith("/$resource") == true
        }.key
        val open = JSONObject().put("type","CLICK").put("nodeId",id(view,"button1"))
        assertNull(service.approvalSummary(open, view))
        val truncated = view.copy(body = JSONObject(view.body.toString()).put("truncated", true))
        assertNull(service.approvalSummary(open, truncated))
        service.perform(open, view)
        val next = awaitScreen(service, "opened") { it.toString().contains("Clicks 1") }
        val group = id(next,"button2")
        val claim = JSONObject().put("type","CLICK").put("nodeId",group)
        assertNotNull(next.clickControl(group))
        assertNull(service.approvalSummary(claim, next))
        tapControl(service, next, group)
        awaitScreen(service, "claimed") { it.toString().contains("Reward opened") }
    }

    @Test fun confirmationSettingIsLocalAndRecheckedBeforeActing() = fixture { service, show ->
        val store = SecureStore(test.targetContext)
        val previous = store.ownerConfirmation
        try {
            service.selectPhoneApps(job, operator = true)
            show("ordinary-confirm")
            val before = awaitScreen(service, "ordinary prompt") { it.toString().contains("확인") }
            val id = before.nodes.entries.single { it.value.text == "확인" }.key
            val confirm = JSONObject().put("type","CLICK").put("nodeId",id)
            assertNotNull(service.approvalSummary(confirm, before))
            store.ownerConfirmation = false
            assertFalse(SecureStore(test.targetContext).ownerConfirmation)
            val relaxed = service.observe()
            assertNull(service.approvalSummary(confirm, relaxed))
            store.ownerConfirmation = true
            assertTrue(runCatching { service.perform(confirm, relaxed) }.exceptionOrNull() is ScreenChanged)
            store.ownerConfirmation = false
            tapControl(service, service.observe(), id)
            awaitScreen(service, "ordinary prompt handled") { it.toString().contains("Clicks 1") }
            show("payment-confirm")
            val checkout = awaitScreen(service, "payment") { it.toString().contains("총 결제 금액") }
            assertNotNull(service.approvalSummary(confirm, checkout))
            show("")
            show("masked-payment")
            val masked = awaitScreen(service, "mixed label") { it.toString().contains("포인트 사용") }
            val maskedId = masked.nodes.entries.single { it.value.text == "혜택보기" }.key
            assertNotNull(service.approvalSummary(confirm.put("nodeId", maskedId), masked))
            val failure = runCatching { tapControl(service, masked, maskedId) }.exceptionOrNull()
            assertTrue(failure is PointerBlocked && failure.resource == R.string.pointer_protected &&
                !failure.stopSession && "PREVIEW/PROTECTED" in failure.detail)
            assertNull(service.pointerFrame)
            assertTrue(service.observe().body.toString().contains("Clicks 0"))
        } finally {
            store.ownerConfirmation = previous
        }
    }

    @Test fun operatorCanSearchBesideAnAdButCannotPurchaseWithoutOwnerReview() = fixture { service, show ->
        service.selectPhoneApps(job, operator = true)
        show("catalog")
        val catalog = awaitScreen(service,"catalog ad") { it.toString().contains("9,900원") }
        val search = click(catalog.body)
        assertNull(service.approvalSummary(search,catalog))
        service.perform(search,catalog)
        val updated = awaitScreen(service,"search clicked") { it.toString().contains("Clicks 1") }
        val buy = entries(updated.body).single { it.optString("text") == "구매하기" }.getString("id")
        val purchase = JSONObject().put("type","CLICK").put("nodeId",buy)
        assertNotNull(service.approvalSummary(purchase,updated))
        assertTrue(runCatching { service.perform(purchase,updated) }.exceptionOrNull() is ScreenChanged)
    }

    @Test fun directSessionStopsLocallyBeforePurchaseWithoutPostingAnApproval() = fixture { service, show ->
        show("catalog")
        awaitScreen(service,"catalog ready") { it.toString().contains("구매하기") }
        val command=JSONObject().put("type","COMMAND").put("commandId",job).put("controlScope","phone")
            .put("operator",true).put("directSession",true).put("goal","Direct control").put("deadline",Instant.now().plusSeconds(60).toString())
        val states=mutableListOf<String>()
        lateinit var engine: AgentEngine
        engine=AgentEngine(SecureStore(test.targetContext),command,{ raw ->
            val report=JSONObject(raw)
            states+=report.getString("state")
            assertFalse(report.has("pending"))
            engine.receive(JSONObject().put("type","ACK").put("seq",report.getInt("seq")))
            report.optJSONObject("directTurn")?.let { turn ->
                val controls=turn.getJSONArray("controls")
                val buy=(0 until controls.length()).map(controls::getJSONObject).single { it.getString("label")=="구매하기" }
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",turn.getString("turnId"))
                    .put("action",JSONObject().put("type","CLICK").put("nodeId",buy.getString("id"))))
            }
            true
        },{}, { service })
        engine.run()
        assertEquals("CANCELLED",states.last())
        service.selectPhoneApps(job,operator=true)
        assertFalse(service.observe().body.toString().contains("Wrong purchase"))
    }

    @Test fun titleAndBodyCanBeEditedBesidePublishWhileTransactionsAreReviewed() = fixture { service, show ->
        show("editor")
        val screen = awaitScreen(service,"editor fields",matches = ::editorReady)
        fun field(caption: String, view: Observation) = view.nodes.entries.single { it.value.hintText?.toString() == caption }.key
        val title = field("제목을 입력하세요",screen)
        val type = JSONObject().put("type","TYPE").put("nodeId",title).put("text","pocket worker 성공")
        assertNull(service.approvalSummary(type,screen))
        service.perform(type,screen)
        val written = awaitScreen(service,"draft title") { it.toString().contains("pocket worker 성공") }
        val body = JSONObject().put("type","TYPE").put("nodeId",field("본문",written)).put("text","초안 본문")
        assertNull(service.approvalSummary(body,written))
        service.perform(body,written)
        awaitScreen(service,"draft body") { it.toString().contains("초안 본문") }
        service.selectPhoneApps(job, operator = true)
        val active = service.observe()
        val publish = entries(active.body).single { it.optString("resourceId").endsWith("/button2") }.getString("id")
        val tap = JSONObject().put("type","CLICK").put("nodeId",publish)
        assertNull(service.approvalSummary(tap,active))
        service.perform(tap,active)
        awaitScreen(service,"operator button") { it.toString().contains("Published in fixture") }
        show("editor-risk")
        val risk = awaitScreen(service,"transfer context") { it.toString().contains("송금 금액") }
        assertNotNull(service.approvalSummary(JSONObject(type.toString()).put("nodeId",field("제목을 입력하세요",risk)),risk))
        assertNotNull(service.approvalSummary(tap,risk))
        assertTrue(runCatching { service.perform(tap,risk) }.exceptionOrNull() is ScreenChanged)
        service.releaseApps(job)
    }

    @Test fun editorSavesDraftAndRequiresBoundApprovalForTheWrappedPublishButton() = fixture { service, show ->
        show("editor")
        fun wrapper(o: Observation, name: String) = entries(o.body).single { it.optString("resourceId").endsWith("/$name") }.getString("id")
        fun clickId(id: String) = JSONObject().put("type", "CLICK").put("nodeId", id)
        val screen = awaitScreen(service, "editor", matches = ::editorReady)
        val saveId = wrapper(screen, "button1")
        val publishId = wrapper(screen, "button2")
        assertTrue(screen.nodes.getValue(saveId).text.isNullOrBlank() && screen.nodes.getValue(publishId).contentDescription.isNullOrBlank())
        val controls = dev.pocketworker.agent.core.agent.DirectTurn(screen, screen.pkg).packet().getJSONArray("controls")
        val offered = (0 until controls.length()).map(controls::getJSONObject).filter { it.getString("kind")=="tap" }.associate { it.getString("label") to it.getString("id") }
        assertEquals(mapOf("임시저장 버튼" to saveId, "등록" to publishId), offered)
        for (unknown in listOf("button3", "custom")) {
            val failure = runCatching { service.perform(clickId(wrapper(screen, unknown)), screen) }.exceptionOrNull()
            assertEquals(dev.pocketworker.agent.R.string.unlabelled, (failure as? ManualAction)?.resource)
        }
        val bounds = screen.nodes.getValue(saveId).screenBounds()
        val save = JSONObject().put("type", "CLICK").put("x", bounds.centerX()).put("y", bounds.centerY())
        assertEquals("임시저장 버튼", service.buttonLabel(save, screen))
        assertNull(service.approvalSummary(save, screen))
        service.perform(save, screen)
        val saved = awaitScreen(service) { it.toString().contains("Draft saved") }
        val caption = entries(saved.body).single { it.optString("text") == "등록" }.getString("id")
        assertNotEquals(publishId, caption)
        val publish = clickId(caption)
        assertEquals("등록", service.buttonLabel(publish, saved))
        assertNotNull(service.approvalSummary(publish, saved))
        assertTrue(runCatching { service.perform(publish, saved) }.exceptionOrNull() is ScreenChanged)
        val grant = ApprovalBinding("등록", System.currentTimeMillis() + 30000, SystemClock.elapsedRealtime() + 30000)
        show("rename-publish")
        val changed = awaitScreen(service) { it.toString().contains("삭제") }
        assertTrue(runCatching { service.perform(clickId(publishId), saved, grant) }.exceptionOrNull() is StaleApproval)
        assertNull(changed.nodes.values.find { it.text?.toString() == "Published in fixture" })
        show("editor")
        val fresh = withTimeout(6_000) {
            var current = awaitScreen(service, "restored editor", matches = ::editorReady)
            var consecutive = 0
            while (consecutive < 2) {
                delay(200)
                val next = service.observe()
                consecutive = if (current.fingerprint == next.fingerprint && editorReady(next.body)) consecutive + 1 else 0
                current = next
            }
            current
        }
        val freshCaption = entries(fresh.body).single { it.optString("text") == "등록" }.getString("id")
        service.perform(clickId(freshCaption), fresh, ApprovalBinding("등록", System.currentTimeMillis()+30000, SystemClock.elapsedRealtime()+30000))
        awaitScreen(service) { it.toString().contains("Published in fixture") }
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
        awaitScreen(service, "payment context still visible after stale approval") { body ->
            val texts = entries(body).map { it.optString("text") }
            assertFalse("A stale approval dispatched the search button", "Clicks 1" in texts)
            "결제 5000원" in texts
        }
    }
}
