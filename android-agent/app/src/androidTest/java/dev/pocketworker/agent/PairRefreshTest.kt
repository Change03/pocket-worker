package dev.pocketworker.agent

import android.content.Intent
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.network.HttpFailure
import dev.pocketworker.agent.core.network.RelayApi
import dev.pocketworker.agent.ui.MainActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class PairRefreshTest {
    @Test fun renewDisplayedCodeAndScanItsQrOnTheSameRelay(): Unit = runBlocking {
        val args=InstrumentationRegistry.getArguments()
        val origin=args.getString("pairTestOrigin").orEmpty()
        assumeTrue(args.getString("pocketWorkerDisposable")=="true" && origin.matches(Regex("https://127[.]0[.]0[.]1:[0-9]{1,5}")))
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val ui=instrumentation.uiAutomation
        val store=SecureStore(context)
        check(store.get("relay.worker").isEmpty() && store.get("relay.controller").isEmpty())
        val keys=listOf("role","relay.base","relay.pair","relay.nativePair","relay.worker","relay.controller")
        val before=keys.associateWith { store.get(it) }
        val api=RelayApi(store)
        var activity: MainActivity?=null

        fun find(root: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
            root ?: return null
            if (root.text?.toString()==label || root.contentDescription?.toString()==label) return root
            for (i in 0 until root.childCount) find(root.getChild(i),label)?.let { return it }
            return null
        }
        suspend fun node(label: String): AccessibilityNodeInfo = withTimeout(20_000) {
            var hit=find(ui.rootInActiveWindow,label)
            while (hit==null) { delay(150); hit=find(ui.rootInActiveWindow,label) }
            hit
        }
        suspend fun tap(label: String) {
            var target: AccessibilityNodeInfo?=node(label)
            while (target!=null && !target.isClickable) target=target.parent
            check(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true)
        }
        try {
            api.configure(origin)
            store.put("role","worker")
            val old=api.startPair()
            store.put("relay.pair",old.put("expiresAt","1970-01-01T00:00:00Z").toString())
            activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            tap(tr(R.string.show_code))
            node(old.getString("code").chunked(3).joinToString(" "))
            tap(tr(R.string.new_code))
            val current=withTimeout(15_000) {
                var invite=api.pendingPair()
                while(invite==null || invite.getString("pairingId")==old.getString("pairingId")) {
                    delay(100); invite=api.pendingPair()
                }
                invite
            }
            val code=current.getString("code")
            assertTrue(code!=old.getString("code"))
            node(code.chunked(3).joinToString(" "))
            val bounds=Rect()
            val scanned=withTimeout(10_000) {
                var decoded: String?=null
                while(decoded==null) {
                    node(tr(R.string.qr_description)).getBoundsInScreen(bounds)
                    val image=ui.takeScreenshot()
                    decoded=try {
                        val w=bounds.width(); val h=bounds.height()
                        val pixels=IntArray(w*h)
                        image.getPixels(pixels,0,w,bounds.left,bounds.top,w,h)
                        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w,h,pixels)))).text
                    } catch (_: com.google.zxing.ReaderException) { null } finally { image.recycle() }
                    if (decoded==null) delay(150)
                }
                decoded
            }
            assertTrue(scanned==origin+"/#pair="+current.getString("ticket"))
            val rejected=runCatching { api.startNativePair(old.getString("code")) }.exceptionOrNull()
            assertTrue(rejected is HttpFailure && rejected.status==404)
            val claim=api.startNativePair(scanned)
            store.put("relay.nativePair",claim.put("deadline",0L).toString())
            assertFalse(api.finishNativePair(claim))
            node(claim.getString("phrase"))
            tap(tr(R.string.confirm_pair))
            withTimeout(15_000) { while(store.get("relay.worker").isEmpty()) delay(100) }
            assertTrue(api.finishNativePair(claim))
            assertEquals(1,api.controller("/v1/devices").getJSONArray("devices").length())
        } finally {
            instrumentation.runOnMainSync { activity?.finish() }
            store.putAll(before)
        }
    }
}
