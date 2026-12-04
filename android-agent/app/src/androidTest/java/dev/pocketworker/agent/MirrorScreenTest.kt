package dev.pocketworker.agent

import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.mirror.MirrorLink
import dev.pocketworker.agent.core.mirror.ScreenShareService
import dev.pocketworker.agent.core.network.RelayApi
import dev.pocketworker.agent.ui.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.webrtc.VideoSink

class MirrorScreenTest {
    private fun nodes(root:AccessibilityNodeInfo?):List<AccessibilityNodeInfo> {
        if(root==null) return emptyList()
        val queue=ArrayDeque<AccessibilityNodeInfo>()
        val found=mutableListOf<AccessibilityNodeInfo>()
        queue+=root
        while(queue.isNotEmpty() && found.size<180) {
            val current=queue.removeFirst()
            found+=current
            for(i in 0 until current.childCount) current.getChild(i)?.let(queue::add)
        }
        return found
    }

    private fun click(node: AccessibilityNodeInfo):Boolean {
        var target:AccessibilityNodeInfo?=node
        while(target!=null) {
            if(target.isVisibleToUser && target.isClickable && target.isEnabled &&
                target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            target=target.parent
        }
        return false
    }

    private suspend fun allowTestDisplay(ui:UiAutomation,context:Context) {
        val deadline=SystemClock.elapsedRealtime()+25_000
        var requested=false
        var choseDisplay=false
        var labels=listOf<String>()
        while(SystemClock.elapsedRealtime()<deadline && !ScreenShareService.active.value) {
            delay(240)
            val root=ui.rootInActiveWindow ?: continue
            val list=nodes(root)
            if(root.packageName==context.packageName && !requested) {
                val button=list.firstOrNull {it.text?.toString()==tr(R.string.mirror_start_share) && it.isVisibleToUser}
                if(button!=null && click(button)) requested=true
                else list.firstOrNull {it.isScrollable}?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            } else if(root.packageName?.toString() in setOf("com.android.systemui","com.android.permissioncontroller","com.google.android.permissioncontroller")) {
                labels=list.filter {it.isVisibleToUser}.mapNotNull{it.text?.toString()}.distinct().take(24)
                fun match(pattern:Regex)=list.firstOrNull {it.isVisibleToUser && pattern.matches(it.text?.toString().orEmpty())}
                val entire=match(Regex("(?:Entire screen|Share entire screen|전체 화면|화면 전체)",RegexOption.IGNORE_CASE))
                val single=match(Regex("(?:A single app|Share one app|An app|단일 앱|앱 하나)",RegexOption.IGNORE_CASE))
                val start=match(Regex("(?:Start now|Start|Share screen|Share|Allow|지금 시작|시작|공유|허용)",RegexOption.IGNORE_CASE))
                when {
                    !choseDisplay && entire!=null -> choseDisplay=click(entire)
                    !choseDisplay && single!=null -> click(single)
                    start!=null -> click(start)
                }
            }
        }
        assertTrue("Visible Android screen-share consent: "+labels,ScreenShareService.active.value)
    }

    @Test fun optInShareProjectsRealChangingFramesAndStopsOnViewerExit():Unit=runBlocking {
        val args=InstrumentationRegistry.getArguments()
        val test=InstrumentationRegistry.getInstrumentation()
        val context=test.targetContext
        assumeTrue(args.getString("pocketWorkerDisposable")=="true" && args.getString("pocketWorkerLiveMirror")=="true" &&
            BuildConfig.FIXTURE_TARGET==test.context.packageName && BuildConfig.DEFAULT_RELAY_ORIGIN.isNotBlank())
        val store=SecureStore(context)
        assertTrue(store.get("relay.worker").isEmpty() && store.get("relay.controller").isEmpty())
        val original=listOf("role","relay.base","relay.worker","relay.controller","relay.pair","relay.nativePair","relay.enroll","relay.draft","relay.job","relay.ledger").associateWith {store.get(it)}
        val api=RelayApi(store)
        val automation=test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        var device:String?=null
        var viewer:Job?=null
        val frameCount=java.util.concurrent.atomic.AtomicInteger()
        val expectBlue=java.util.concurrent.atomic.AtomicBoolean()
        val viewerState=java.util.concurrent.atomic.AtomicInteger()
        val red=CompletableDeferred<Unit>()
        val blue=CompletableDeferred<Unit>()
        try {
            api.configure(BuildConfig.DEFAULT_RELAY_ORIGIN)
            val offer=api.startPair()
            val claim=api.startNativePair(offer.getString("code"))
            device=api.pairStatus(confirm=true).getString("deviceId")
            assertTrue(api.finishNativePair(claim))
            store.put("role","worker")
            context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            val sink=VideoSink {frame->
                val buffer=frame.buffer.toI420() ?: return@VideoSink
                try {
                    frameCount.incrementAndGet()
                    val x=buffer.width/4
                    val y=buffer.height/4
                    val u=buffer.dataU.get(y*buffer.strideU+x).toInt() and 255
                    val v=buffer.dataV.get(y*buffer.strideV+x).toInt() and 255
                    if(v-u>85) red.complete(Unit)
                    if(expectBlue.get() && u-v>85) blue.complete(Unit)
                } finally {buffer.release()}
            }
            dev.pocketworker.agent.core.mirror.MirrorRtc.initialize(context)
            val link=MirrorLink(context,api,device,sink=sink)
            viewer=launch(Dispatchers.IO) { viewerState.set(link.run {viewerState.set(it)}) }
            allowTestDisplay(automation,context)
            fun show(second:Boolean) {
                val command="am start -W --activity-clear-top --activity-single-top -n "+test.context.packageName+"/dev.pocketworker.agent.MirrorColorsActivity --ez blue "+second
                android.os.ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use {it.readBytes()}
            }
            show(false)
            fun state()="worker="+ScreenShareService.message.value+" viewer="+viewerState.get()+" frames="+frameCount.get()
            val gotRed=withTimeoutOrNull(35_000) {red.await();true} ?: false
            assertTrue(state()+" red frame",gotRed)
            expectBlue.set(true)
            show(true)
            val gotBlue=withTimeoutOrNull(15_000) {blue.await();true} ?: false
            assertTrue(state()+" blue frame",gotBlue)
            viewer.cancelAndJoin()
            withTimeout(8000) {ScreenShareService.active.first{!it}}
            Log.i("PocketWorkerFixture","Live mirror verified Android consent, decoded red and blue screen frames, and stopped projection on viewer exit")
        } finally {
            viewer?.cancelAndJoin()
            context.stopService(Intent(context,ScreenShareService::class.java))
            try {
                if(device!=null && store.get("relay.controller").isNotEmpty()) api.controller("/v1/devices/"+device,method="DELETE")
            } finally {
                store.putAll(original)
                context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                withTimeoutOrNull(5000) {while(automation.rootInActiveWindow?.packageName!=context.packageName) delay(100)}
            }
        }
    }
}
