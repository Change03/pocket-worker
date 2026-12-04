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
        override suspend fun selectApps(commandId: String, ownerText: String, continuation: Boolean) = true
        override suspend fun releaseApps(commandId: String) = Unit
        var amount=100
        var touches=0
        var label="원문 결제"
        override fun unlocked() = Unit
        override suspend fun settle() = Unit
        override fun observe() = Observation(UUID.randomUUID().toString(),"com.coupang.mobile",1,JSONObject(),"amount="+amount,emptyMap())
        override fun approvalSummary(action:JSONObject,o:Observation) = "테스트 상품 " + amount + "원 결제"
        override fun buttonLabel(action:JSONObject,o:Observation) = if(action.optString("type")=="CLICK")label else null
        override suspend fun perform(action:JSONObject,o:Observation,approval:ApprovalBinding?) { approval?.verify(observe().fingerprint==o.fingerprint,label);touches++ }
        override suspend fun vision(o:Observation):String? = null
    }
    private fun exercise(screen:Screen, think:(Int)->JSONObject, respond:(JSONObject,AgentEngine)->Unit):List<JSONObject> {
        val store=SecureStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val id=UUID.randomUUID().toString()
        val command=JSONObject().put("commandId",id).put("type","COMMAND").put("goal","로컬 테스트").put("deadline",Instant.now().plusSeconds(60).toString())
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

    @Test fun changedPriceTerminatesBeforeTouch(){
        val screen=Screen();var gates=0
        val events=exercise(screen,{ if(it<=2)click() else done() }) { frame,engine ->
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
        val events=exercise(screen,{if(it==1)click() else done()}) {frame,engine->
            if(frame.getString("state")=="PENDING_APPROVAL"){
                val p=frame.getJSONObject("pending");assertEquals(screen.label,p.getString("button_label"))
                val grant=decision(p,"APPROVE");engine.receive(grant);engine.receive(grant)
            }
        }
        assertEquals(1,screen.touches);assertEquals("DONE",events.last().getString("state"))
    }
    @Test fun replacedRawButtonWithSameFingerprintCancels(){
        val screen=Screen()
        val events=exercise(screen,{click()}) {frame,engine->
            if(frame.getString("state")=="PENDING_APPROVAL"){
                screen.label="새 버튼";engine.receive(decision(frame.getJSONObject("pending"),"APPROVE"))
            }
        }
        assertEquals(0,screen.touches);assertEquals("CANCELLED",events.last().getString("state"))
    }
    @Test fun approvalArrivingAfterExpiryNeverTouches(){
        val screen=Screen()
        val events=exercise(screen,{click()}) {frame,engine->
            if(frame.getString("state")=="PENDING_APPROVAL")engine.receive(decision(frame.getJSONObject("pending"),"APPROVE").put("expiresAt",Instant.now().minusSeconds(1).toString()))
        }
        assertEquals(0,screen.touches);assertEquals("CANCELLED",events.last().getString("state"))
    }
    @Test fun rejectionNeverTouches(){
        val screen=Screen()
        val events=exercise(screen,{click()}) { frame,engine ->
            if(frame.getString("state")=="PENDING_APPROVAL")engine.receive(decision(frame.getJSONObject("pending"),"DENY"))
        }
        assertEquals("CANCELLED",events.last().getString("state"));assertEquals(0,screen.touches)
    }
    @Test fun twentyQuestionsConsumeTwentySteps(){
        val screen=Screen()
        val events=exercise(screen,{JSONObject().put("type","ASK_USER").put("question","질문 "+it)}) { frame,engine ->
            if(frame.getString("state")=="PENDING_INPUT")engine.receive(JSONObject().put("type","INPUT_ANSWER")
                .put("questionId",frame.getJSONObject("pending").getString("questionId")).put("answer","계속"))
        }
        assertEquals(20,events.last().getInt("step"));assertEquals("FAILED",events.last().getString("state"));assertEquals(0,screen.touches)
    }
    @Test fun extraActionFieldsFailClosed(){
        val screen=Screen()
        val events=exercise(screen,{click().put("approved",true)}) { _,_ -> }
        assertEquals("FAILED",events.last().getString("state"));assertEquals(0,screen.touches)
    }
}
