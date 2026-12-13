package dev.pocketworker.agent

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.accessibility.*
import dev.pocketworker.agent.core.agent.AgentEngine
import dev.pocketworker.agent.core.llm.LLMProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AgentGuardTest {
    private class Screen : AgentDevice {
        override suspend fun selectApps(commandId: String, ownerText: String, continuation: Boolean) = mapOf("com.nhn.android.search" to "NAVER")
        var foregroundConfirmed = true
        var launches = 0
        override suspend fun openAndConfirm(packageName: String, checkActive: () -> Unit): Boolean {
            checkActive(); assertEquals("com.nhn.android.search",packageName); launches++
            return foregroundConfirmed
        }
        override suspend fun releaseApps(commandId: String) = Unit
        var amount=100
        var touches=0
        var label="원문 결제"
        var lockedByOwner = false
        override fun unlocked() { if (lockedByOwner) throw Locked(R.string.locked) }
        override suspend fun settle() = Unit
        override fun observe() = Observation(UUID.randomUUID().toString(),"com.coupang.mobile",1,JSONObject(),"amount="+amount,emptyMap())
        override fun approvalSummary(action:JSONObject,o:Observation) = "테스트 상품 " + amount + "원 결제"
        override fun buttonLabel(action:JSONObject,o:Observation) = if(action.optString("type")=="CLICK")label else null
        override suspend fun perform(action:JSONObject,o:Observation,approval:ApprovalBinding?,beforeTap:()->Unit) { approval?.verify(observe().fingerprint==o.fingerprint,label);beforeTap();touches++ }
        override suspend fun vision(o:Observation):String? = null
    }
    @Test fun personalGoalCanUseTheForegroundAndSwitchAppsWithoutNamingThem() = runBlocking {
        val apps = mapOf("lab.reader" to "Reader","lab.writer" to "Writer")
        var pkg = "lab.reader"
        val testDevice = object : AgentDevice by Screen() {
            override suspend fun selectPhoneApps(commandId: String, operator: Boolean): Map<String,String> {
                assertFalse(operator)
                return apps
            }
            override suspend fun selectApps(commandId: String,ownerText: String,continuation: Boolean): Map<String,String> =
                error("The owner should not need to name an app")
            override fun observe() = Observation(UUID.randomUUID().toString(),pkg,1,
                JSONObject().put("allowedApps",JSONObject(apps)).put("package",pkg),pkg,emptyMap())
            override fun approvalSummary(action: JSONObject,o: Observation): String? = null
            override suspend fun openAndConfirm(packageName: String,checkActive: () -> Unit): Boolean {
                checkActive(); pkg=packageName; return true
            }
        }
        var calls = 0
        val model = object : LLMProvider {
            override suspend fun next(input: JSONObject,jpeg: String?): JSONObject {
                val screen = input.getJSONObject("screen")
                assertEquals("automatic",screen.getString("appSelection"))
                return if (++calls==1) {
                    assertEquals("lab.reader",screen.getString("package"))
                    JSONObject().put("type","LAUNCH_APP").put("package","lab.writer").put("display_status","Open editor")
                } else {
                    assertEquals("lab.writer",screen.getString("package"))
                    JSONObject().put("type","DONE").put("result","Found editor").put("display_status","Editor ready")
                }
            }
        }
        val cmd = JSONObject().put("commandId",UUID.randomUUID().toString()).put("type","COMMAND").put("goal","Find an editor")
            .put("appSelection","automatic").put("deadline",Instant.now().plusSeconds(10).toString())
        lateinit var engine: AgentEngine
        val states = mutableListOf<String>()
        engine=AgentEngine(SecureStore(InstrumentationRegistry.getInstrumentation().targetContext),cmd,{ raw ->
            val frame=JSONObject(raw);states+=frame.getString("state")
            engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq"))); true
        },{}, { testDevice },model)
        engine.run()
        assertEquals("DONE",states.last())
        assertEquals(2,calls)
        assertFalse("PENDING_INPUT" in states)
    }

    private fun exercise(screen:Screen, goal:String = "로컬 테스트", think:(Int)->JSONObject, respond:(JSONObject,AgentEngine)->Unit):List<JSONObject> {
        val store=SecureStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val id=UUID.randomUUID().toString()
        val command=JSONObject().put("commandId",id).put("type","COMMAND").put("goal",goal).put("deadline",Instant.now().plusSeconds(60).toString())
        val reports=mutableListOf<JSONObject>()
        lateinit var engine:AgentEngine
        var calls=0
        val model=object:LLMProvider {override suspend fun next(input:JSONObject,jpeg:String?): JSONObject {
            assertTrue(input.getString("ui_language") in listOf("en","ko"))
            return think(++calls).put("display_status","Test action")
        }}
        engine=AgentEngine(store,command,{ raw ->
            val frame=JSONObject(raw)
            if(frame.optString("type")=="REPORT"){
                reports+=frame
                engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq")))
                respond(frame,engine)
            }
            true
        },{}, {screen},model)
        runBlocking { engine.run() }
        return reports
    }
    private fun decision(p:JSONObject,value:String)=JSONObject(p.toString()).put("type","APPROVAL_DECISION")
        .put("decision",value).put("expiresAt",Instant.now().plusSeconds(60).toString())
    private fun click()=JSONObject().put("type","CLICK").put("nodeId","r.1")
    private fun done()=JSONObject().put("type","DONE").put("result","테스트 완료")

    @Test fun aCredentialLockKeepsTheJobUntilTheOwnerUnlocks() {
        val screen=Screen().apply { lockedByOwner=true }
        val reports=exercise(screen,"네이버 열어줘",{ error("Unexpected model call") }) { frame,_ ->
            if (frame.getString("state")=="DEVICE_LOCKED") {
                assertEquals(0,screen.launches)
                assertEquals(0,screen.touches)
                screen.lockedByOwner=false
            }
        }
        assertEquals(1,reports.count { it.getString("state")=="DEVICE_LOCKED" })
        assertEquals(1,screen.launches)
        assertEquals("DONE",reports.last().getString("state"))
    }

    @Test fun failedDirectOpensOfferFreshTurnsForRetryAndSwitchingApps() = runBlocking {
        val apps=mapOf("lab.reader" to "Reader","lab.target" to "Target","lab.other" to "Other")
        var foreground="lab.reader"
        val attempts=mutableListOf<String>()
        val device=object : AgentDevice by Screen() {
            override suspend fun selectPhoneApps(commandId:String,operator:Boolean)=apps
            override fun observe()=Observation(UUID.randomUUID().toString(),foreground,1,
                JSONObject().put("allowedApps",JSONObject(apps)).put("nodes",org.json.JSONArray()),foreground,emptyMap())
            override fun approvalSummary(action:JSONObject,o:Observation):String?=null
            override suspend fun openAndConfirm(packageName:String,checkActive:()->Unit):Boolean {
                checkActive()
                attempts+=packageName
                when(attempts.size) {
                    1,2,3,4 -> return false
                    5 -> throw android.content.ActivityNotFoundException()
                    6 -> throw SecurityException("launch denied")
                    7 -> throw ManualAction(R.string.install_app)
                    8 -> kotlinx.coroutines.withTimeout(5) { kotlinx.coroutines.delay(500) }
                    9 -> { foreground=packageName; return true }
                }
                error("Unexpected automatic retry")
            }
        }
        val id=UUID.randomUUID().toString()
        val cmd=JSONObject().put("type","COMMAND").put("commandId",id).put("goal","Open an app")
            .put("controlScope","phone").put("operator",true).put("directSession",true).put("language","en")
            .put("deadline",Instant.now().plusSeconds(40).toString())
        val states=mutableListOf<String>()
        val turns=linkedSetOf<String>()
        lateinit var engine:AgentEngine
        engine=AgentEngine(SecureStore(InstrumentationRegistry.getInstrumentation().targetContext),cmd,{ raw ->
            val frame=JSONObject(raw)
            assertEquals(id,frame.getString("commandId"))
            states+=frame.getString("state")
            assertFalse(frame.has("pending"))
            engine.receive(JSONObject().put("type","ACK").put("seq",frame.getInt("seq")))
            frame.optJSONObject("directTurn")?.let { turn ->
                val turnId=turn.getString("turnId")
                assertTrue(turns.add(turnId))
                val hint=frame.getString("display_status")
                if (turns.size in 2..9) {
                    assertTrue(hint,"Target" in hint && "Try again" in hint)
                    assertEquals("Reader",turn.getString("currentApp"))
                }
                if (turns.size==10) assertFalse(hint,hint.contains("Target") || hint.contains("Reader"))
                val action=when(turns.size) {
                    in 1..8 -> JSONObject().put("type","OPEN_APP").put("name","Target")
                    9 -> JSONObject().put("type","OPEN_APP").put("name","Unknown")
                    10 -> JSONObject().put("type","OPEN_APP").put("name","Other")
                    11 -> {
                        assertEquals("Other",turn.getString("currentApp"))
                        done()
                    }
                    else -> error("Unexpected turn")
                }
                engine.receive(JSONObject().put("type","DIRECT_ACTION").put("turnId",turnId).put("action",action))
            }
            true
        },{}, {device})
        engine.run()
        assertEquals(states.toString(),11,turns.size)
        assertTrue(states.dropLast(1).all { it=="RUNNING" })
        assertEquals("DONE",states.last())
        assertEquals(List(8) { "lab.target" } + "lab.other", attempts)
    }

    @Test fun plainLaunchResolvesLocallyAndRequiresForegroundConfirmation() {
        for (confirmed in listOf(true,false)) {
            val screen=Screen().apply { foregroundConfirmed=confirmed }
            val events=exercise(screen,"네이버 열어줘",{ error("Unexpected model call") }) { _,_ -> }
            assertEquals(1,screen.launches)
            assertEquals(if(confirmed) "DONE" else "OUTCOME_UNKNOWN",events.last().getString("state"))
            assertEquals(confirmed,events.last().has("result"))
            assertTrue(events.any { it.getString("display_status").contains("NAVER") })
        }
    }

    @Test fun multiActionRequestStillUsesTheModel() {
        val screen=Screen()
        var calls=0
        val events=exercise(screen,"네이버 열고 날씨 검색해줘",{ calls++;done() }) { _,_ -> }
        assertEquals(1,calls)
        assertEquals(0,screen.launches)
        assertEquals("DONE",events.last().getString("state"))
    }

    @Test fun twoUnverifiableTargetsPauseUntilHumanReplyAndThenResume() {
        val screen = Screen()
        var calls = 0
        var questions = 0
        val events = exercise(screen, think = {
            calls++
            if (it <= 2) { screen.amount++; click() } else done()
        }) { frame, engine ->
            if (frame.getString("state") == "PENDING_INPUT") {
                questions++
                assertEquals(2, calls)
                assertEquals(0, screen.touches)
                engine.receive(JSONObject().put("type", "INPUT_ANSWER")
                    .put("questionId", frame.getJSONObject("pending").getString("questionId")).put("answer", "continue"))
            }
        }
        assertEquals(1, questions)
        assertEquals(3, calls)
        assertEquals("DONE", events.last().getString("state"))
        assertEquals(0, screen.touches)
    }
    @Test fun changedPriceTerminatesBeforeTouch(){
        val screen=Screen();var gates=0
        val events=exercise(screen,think={ if(it<=2)click() else done() }) { frame,engine ->
            if(frame.getString("state")=="PENDING_APPROVAL"){
                gates++;assertEquals(0,screen.touches)
                val answer=decision(frame.getJSONObject("pending"),"APPROVE")
                if(gates==1) screen.amount=200
                engine.receive(answer);engine.receive(answer)
            }
        }
        assertEquals(1,gates);assertEquals(0,screen.touches);assertEquals("CANCELLED",events.last().getString("state"))
    }
    @Test fun duplicateApprovalTouchesOnce(){
        val screen=Screen()
        val events=exercise(screen,think={if(it==1)click() else done()}) {frame,engine->
            if(frame.getString("state")=="PENDING_APPROVAL"){
                val p=frame.getJSONObject("pending");assertEquals(screen.label,p.getString("button_label"))
                val grant=decision(p,"APPROVE");engine.receive(grant);engine.receive(grant)
            }
        }
        assertEquals(1,screen.touches);assertEquals("DONE",events.last().getString("state"))
    }
    @Test fun replacedRawButtonWithSameFingerprintCancels(){
        val screen=Screen()
        val events=exercise(screen,think={click()}) {frame,engine->
            if(frame.getString("state")=="PENDING_APPROVAL"){
                screen.label="새 버튼";engine.receive(decision(frame.getJSONObject("pending"),"APPROVE"))
            }
        }
        assertEquals(0,screen.touches);assertEquals("CANCELLED",events.last().getString("state"))
    }
    @Test fun approvalArrivingAfterExpiryNeverTouches(){
        val screen=Screen()
        val events=exercise(screen,think={click()}) {frame,engine->
            if(frame.getString("state")=="PENDING_APPROVAL")engine.receive(decision(frame.getJSONObject("pending"),"APPROVE").put("expiresAt",Instant.now().minusSeconds(1).toString()))
        }
        assertEquals(0,screen.touches);assertEquals("CANCELLED",events.last().getString("state"))
    }
    @Test fun rejectionNeverTouches(){
        val screen=Screen()
        val events=exercise(screen,think={click()}) { frame,engine ->
            if(frame.getString("state")=="PENDING_APPROVAL")engine.receive(decision(frame.getJSONObject("pending"),"DENY"))
        }
        assertEquals("CANCELLED",events.last().getString("state"));assertEquals(0,screen.touches)
    }
    @Test fun twentyQuestionsConsumeTwentySteps(){
        val screen=Screen()
        val events=exercise(screen,think={JSONObject().put("type","ASK_USER").put("question","질문 "+it)}) { frame,engine ->
            if(frame.getString("state")=="PENDING_INPUT")engine.receive(JSONObject().put("type","INPUT_ANSWER")
                .put("questionId",frame.getJSONObject("pending").getString("questionId")).put("answer","계속"))
        }
        assertEquals(20,events.last().getInt("step"));assertEquals("FAILED",events.last().getString("state"));assertEquals(0,screen.touches)
    }
    @Test fun extraActionFieldsFailClosed(){
        val screen=Screen()
        val events=exercise(screen,think={click().put("approved",true)}) { _,_ -> }
        assertEquals("FAILED",events.last().getString("state"));assertEquals(0,screen.touches)
    }
}
