package dev.pocketworker.agent

import android.app.UiAutomation
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.accessibility.AgentAccessibilityService
import dev.pocketworker.agent.core.agent.AgentEngine
import dev.pocketworker.agent.core.network.RelayApi
import dev.pocketworker.agent.core.network.RelayClient
import dev.pocketworker.agent.core.network.WorkerForegroundService
import dev.pocketworker.agent.core.network.runWorkerCommands
import dev.pocketworker.agent.ui.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.Instant
import java.util.UUID

class PairedLaunchTest {
    @Test fun newCommandWaitsForPreviousCleanupWithoutBeingDropped() = runBlocking {
        val store = SecureStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val frames = Channel<String>(8)
        val first = UUID.randomUUID().toString()
        val second = UUID.randomUUID().toString()
        val releasing = CompletableDeferred<Unit>()
        val released = CompletableDeferred<Unit>()
        val executed = Channel<String>(2)
        val worker = launch {
            runWorkerCommands(frames, { frame -> AgentEngine(store,frame,{true},{}) }) { engine ->
                executed.send(engine.id)
                if (engine.id == first) { releasing.complete(Unit); released.await() }
            }
        }
        fun command(id: String) = JSONObject().put("type","COMMAND").put("commandId",id)
            .put("deadline",Instant.now().plusSeconds(60).toString()).toString()
        try {
            withTimeout(4000) {
                frames.send(command(first))
                releasing.await()
                assertEquals(first,executed.receive())
                frames.send(command(second))
                frames.send(command(second))
                yield()
                assertTrue(executed.tryReceive().isFailure)
                released.complete(Unit)
                assertEquals(second,executed.receive())
            }
        } finally { worker.cancelAndJoin(); frames.cancel() }
    }

    @Test fun optInPairedWorkerLaunchesInstalledFixtureAndStreamsConfirmation(): Unit = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("pocketWorkerLiveLaunch") == "true" && args.getString("pocketWorkerDisposable") == "true")
        val test = InstrumentationRegistry.getInstrumentation()
        val context = test.targetContext
        assumeTrue(BuildConfig.FIXTURE_TARGET == test.context.packageName && BuildConfig.DEFAULT_RELAY_ORIGIN.isNotBlank())
        val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val store = SecureStore(context)
        assertTrue("Clean test worker required", store.get("relay.worker").isEmpty() && store.get("relay.controller").isEmpty())
        val keys = listOf("relay.base","relay.worker","relay.controller","relay.pair","relay.nativePair","relay.job","relay.draft","relay.ledger")
        val original = keys.associateWith { store.get(it) }
        val api = RelayApi(store)
        val service = Intent(context,WorkerForegroundService::class.java)
        val updates = Channel<Pair<JSONObject,Long>>(32)
        var observer: Job? = null
        var device: String? = null
        try {
            context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            withTimeout(15000) {
                while (AgentAccessibilityService.current == null || automation.rootInActiveWindow?.packageName != context.packageName) delay(100)
            }
            api.configure(BuildConfig.DEFAULT_RELAY_ORIGIN)
            val offer = api.startPair()
            val claim = api.startNativePair(offer.getString("code"))
            assertEquals(claim.getString("phrase"),api.pairStatus().getString("phrase"))
            device = api.pairStatus(confirm = true).getString("deviceId")
            assertTrue(api.finishNativePair(claim))
            val calls = api.status("controller").getInt("daily_gpt_calls")
            val listening = CompletableDeferred<Unit>()
            observer = launch(Dispatchers.IO) {
                RelayClient(api,"controller").run({ if (it == tr(R.string.relay_connected)) listening.complete(Unit) }) { _,frames ->
                    for (raw in frames) JSONObject(raw).optJSONObject("job")?.let { updates.send(it to SystemClock.elapsedRealtime()) }
                }
            }
            context.startForegroundService(service)
            withTimeout(20000) { listening.await(); WorkerForegroundService.connected.first { it } }
            for (attempt in 1..2) {
                val started = SystemClock.elapsedRealtime()
                val jobId = api.command(device,"Notebook Lab 열어줘")
                val accepted = SystemClock.elapsedRealtime()
                var result: Pair<JSONObject,Long>? = null
                withTimeout(25000) {
                    while (result == null) {
                        val update = updates.receive()
                        val item = update.first
                        if (item.getString("commandId") == jobId && item.getString("state") in
                            setOf("DONE","FAILED","OUTCOME_UNKNOWN","EXPIRED","CANCELLED","PENDING_INPUT")) result = update
                    }
                }
                val (job, observed) = requireNotNull(result)
                val events = job.getJSONArray("history")
                val elapsed = (0 until events.length()).map { events.getJSONObject(it).getLong("elapsed_ms") }
                Log.i("PocketWorkerFixture","Launch stages " + attempt + " receipt " + (accepted-started) + " ms, relay transitions ms " + elapsed)
                assertEquals(job.optString("display_status"),"DONE",job.getString("state"))
                assertEquals(1,job.getInt("step"))
                assertEquals(BuildConfig.FIXTURE_TARGET,automation.rootInActiveWindow?.packageName?.toString())
                assertTrue(job.getString("result").contains("Notebook Lab"))
                Log.i("PocketWorkerFixture","Paired launch " + attempt + " submit-to-confirmation " + (observed-started) + " ms")
            }
            assertEquals(calls,api.status("controller").getInt("daily_gpt_calls"))
            Log.i("PocketWorkerFixture","Paired launches verified with zero model calls")
        } finally {
            observer?.cancelAndJoin()
            context.stopService(service)
            try {
                withTimeout(5000) { WorkerForegroundService.running.first { !it } }
                if (device != null && store.get("relay.controller").isNotEmpty()) api.controller("/v1/devices/" + device,method="DELETE")
            } finally { store.putAll(original); updates.cancel() }
        }
    }
}
