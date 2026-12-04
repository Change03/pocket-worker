package dev.pocketworker.agent.core.accessibility

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ManualAction(val resource: Int) : Exception(tr(resource))
class StaleApproval : Exception()
data class ApprovalBinding(val rawLabel: String?,val expiresAt: Long,val elapsedDeadline: Long) {
    fun verify(fingerprintMatches: Boolean, label: String?) {
        if (System.currentTimeMillis() >= expiresAt || SystemClock.elapsedRealtime() >= elapsedDeadline || !fingerprintMatches || label != rawLabel) throw StaleApproval()
    }
}
class Locked : Exception(tr(R.string.locked))
fun hash(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
data class Observation(val id: String, val pkg: String, val window: Int, val body: JSONObject, val fingerprint: String, val nodes: Map<String, AccessibilityNodeInfo>)

interface AgentDevice {
    suspend fun selectApps(commandId: String, ownerText: String, continuation: Boolean): Map<String, String>
    suspend fun openAndConfirm(packageName: String, checkActive: () -> Unit): Boolean
    suspend fun releaseApps(commandId: String)
    fun unlocked()
    suspend fun settle()
    fun observe(): Observation
    fun approvalSummary(action: JSONObject, o: Observation): String?
    fun buttonLabel(action: JSONObject,o: Observation): String?
    suspend fun perform(action: JSONObject, o: Observation, approval: ApprovalBinding? = null)
    suspend fun vision(o: Observation): String?
}

class AgentAccessibilityService : AccessibilityService(), AgentDevice {
    companion object { @Volatile var current: AgentAccessibilityService? = null; private set }
    @Volatile private var targets: Map<String, String> = emptyMap()
    private var scopedCommand: String? = null
    private var previousApp: String? = null
    private var previousAt = 0L
    @Volatile private var lastEvent = 0L
    private val protectedText = Regex("비밀번호|본인\\s*인증|일회용\\s*(번호|코드)|인증\\s*번호|보안\\s*키패드|보안문자|로봇이 아닙니다|captcha|one.time.password|verification code", RegexOption.IGNORE_CASE)
    private val risky = Regex("결제|송금|이체|구매|주문|탈퇴|삭제|보내기|전송|등록|구독|신청|동의|확정|확인|제출|예약|공유|purchase|buy|pay|send|delete|transfer|confirm|submit", RegexOption.IGNORE_CASE)
    override fun onServiceConnected() { current = this; restrictTo(emptyMap()) }
    private fun restrictTo(apps: Map<String, String>) {
        targets = apps
        serviceInfo = serviceInfo.apply { packageNames = apps.keys.ifEmpty { setOf(packageName) }.toTypedArray() }
    }
    override suspend fun selectApps(commandId: String, ownerText: String, continuation: Boolean) = withContext(Dispatchers.Main.immediate) {
        val installed = NamedApps.installed(this@AgentAccessibilityService)
        val previous = previousApp.takeIf { continuation && SystemClock.elapsedRealtime() - previousAt < 600_000 }
        val matches = NamedApps.match(ownerText, installed, previous)
        scopedCommand = commandId
        restrictTo(installed.filterKeys { it in matches })
        targets
    }
    override suspend fun releaseApps(commandId: String) = withContext(Dispatchers.Main.immediate) {
        if (scopedCommand == commandId) {
            scopedCommand = null
            restrictTo(emptyMap())
        }
    }
    fun endSession() {
        scopedCommand = null
        previousApp = null
        restrictTo(emptyMap())
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { lastEvent = SystemClock.elapsedRealtime() }
    override fun onInterrupt() { lastEvent = SystemClock.elapsedRealtime() }
    private var stopButton: android.widget.Button? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    fun showStop(step: Int?) {
        main.post {
            if (current !== this) return@post
            val manager = getSystemService(android.view.WindowManager::class.java)
            if (step == null) {
                stopButton?.let { runCatching { manager.removeView(it) } }; stopButton = null
            } else {
                val button = stopButton ?: android.widget.Button(this).apply {
                    isAllCaps = false
                    setTextColor(android.graphics.Color.WHITE)
                    background = android.graphics.drawable.GradientDrawable().apply { setColor(0xee175d50.toInt()); cornerRadius = 50f }
                    setPadding(24,4,24,4)
                    setOnClickListener {
                        startService(android.content.Intent(this@AgentAccessibilityService,dev.pocketworker.agent.core.network.WorkerForegroundService::class.java).setAction("STOP"))
                    }
                    val params = android.view.WindowManager.LayoutParams(-2,-2,android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                        android.graphics.PixelFormat.TRANSLUCENT)
                    params.gravity = android.view.Gravity.TOP or android.view.Gravity.END
                    manager.addView(this,params)
                    stopButton = this
                }
                button.text = tr(R.string.stop_pill,step)
            }
        }
    }
    override fun onDestroy() {
        stopButton?.let { runCatching { getSystemService(android.view.WindowManager::class.java).removeView(it) } }; stopButton=null
        if (current === this) current = null
        super.onDestroy()
    }

    override fun unlocked() {
        if (getSystemService(KeyguardManager::class.java).isDeviceLocked ||
            !getSystemService(android.os.PowerManager::class.java).isInteractive) throw Locked()
    }
    override suspend fun settle() {
        val start = SystemClock.elapsedRealtime()
        delay(220)
        while (SystemClock.elapsedRealtime() - lastEvent < 200 && SystemClock.elapsedRealtime() - start < 1800) delay(100)
    }

    override fun observe(): Observation {
        unlocked()
        val root = rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()
        val observationId = UUID.randomUUID().toString()
        val apps = targets
        val body = JSONObject().put("observationId", observationId).put("allowedApps", JSONObject(apps))
        if (pkg !in apps || root == null) {
            body.put("screen", "APP_SELECTION").put("allowedActions", JSONArray(listOf("LAUNCH_APP", "ASK_USER", "DONE")))
            return Observation(observationId, "", -1, body, "APP_SELECTION", emptyMap())
        }
        val byId = linkedMapOf<String, AccessibilityNodeInfo>()
        val nodes = JSONArray()
        val screen = Rect().also(root::getBoundsInScreen)
        var visited = 0
        var chars = 0
        var truncated = false
        fun walk(n: AccessibilityNodeInfo, path: String, depth: Int) {
            if (++visited > 400 || nodes.length() >= 100 || chars >= 7500 || depth > 25) { truncated = true; return }
            if (!n.isVisibleToUser) return
            val label = n.text?.toString().orEmpty().take(180)
            val desc = n.contentDescription?.toString().orEmpty().take(120)
            val rid = n.viewIdResourceName.orEmpty().takeLast(96)
            if (n.isPassword || protectedText.containsMatchIn(label + " " + desc + " " + rid))
                throw ManualAction(R.string.sensitive_screen)
            val rect = Rect().also(n::getBoundsInScreen)
            if (!rect.isEmpty && (label.isNotBlank() || desc.isNotBlank() || n.isClickable || n.isEditable || n.isScrollable)) {
                val item = JSONObject().put("id", path).put("bounds", JSONArray(listOf(rect.left, rect.top, rect.right, rect.bottom)))
                if (label.isNotBlank()) item.put("text", label)
                if (desc.isNotBlank()) item.put("description", desc)
                if (rid.isNotBlank()) item.put("resourceId", rid)
                item.put("clickable", n.isClickable)
                if (n.isEditable) item.put("editable", true)
                if (n.isScrollable) item.put("scrollable", true)
                nodes.put(item)
                byId[path] = n
                chars += label.length + desc.length + rid.length
            }
            for (i in 0 until n.childCount) {
                if (visited >= 400 || nodes.length() >= 100 || chars >= 7500) { truncated = true; break }
                n.getChild(i)?.let { walk(it, path + "." + i, depth + 1) }
            }
        }
        walk(root, "r", 0)
        body.put("package", pkg).put("window", root.windowId).put("nodes", nodes).put("truncated", truncated)
            .put("screenBounds", JSONArray(listOf(screen.left, screen.top, screen.right, screen.bottom)))
        val fingerprint = hash(pkg + "|" + root.windowId + "|" + screen.flattenToString() + "|" + nodes)
        return Observation(observationId, pkg, root.windowId, body, fingerprint, byId)
    }

    fun target(action: JSONObject, o: Observation): AccessibilityNodeInfo? {
        val named = action.optString("nodeId")
        if (named.isNotBlank()) return o.nodes[named] ?: throw ManualAction(R.string.missing_item)
        if (action.optString("type") != "CLICK") return null
        val x = action.getInt("x"); val y = action.getInt("y")
        return o.nodes.values.filter { it.isClickable && Rect().also(it::getBoundsInScreen).contains(x, y) }
            .minByOrNull { n -> Rect().also(n::getBoundsInScreen).let { it.width().toLong() * it.height() } }
            ?: throw ManualAction(R.string.unknown_target)
    }
    private fun rawLabel(node: AccessibilityNodeInfo?): String? =
        node?.let { listOf(it.text,it.contentDescription).firstOrNull { value -> !value.isNullOrBlank() }?.toString() }
    override fun buttonLabel(action: JSONObject,o: Observation): String? =
        if(action.optString("type")=="CLICK") rawLabel(target(action,o)) else null

    override fun approvalSummary(action: JSONObject, o: Observation): String? {
        val type = action.getString("type")
        if (type !in setOf("CLICK", "TYPE", "BACK", "SCROLL")) return null
        val node = target(action, o)
        if (type == "CLICK" && node != null && node.text.isNullOrBlank() && node.contentDescription.isNullOrBlank()) {
            throw ManualAction(R.string.unlabelled)
        }
        val text = node?.let { listOfNotNull(it.text, it.contentDescription, it.viewIdResourceName).joinToString(" ") }.orEmpty()
        val items = o.body.getJSONArray("nodes")
        val labels = (0 until items.length()).map { items.getJSONObject(it) }
            .flatMap { listOf(it.optString("text"), it.optString("description")) }.filter { it.isNotBlank() }.distinct()
        val context = labels.filter { risky.containsMatchIn(it) || it.contains("원") || it.contains("받는") || it.contains("수신") }
        val publishing = type == "CLICK" && Regex("발행|게시|포스팅|올리기|publish|\\bpost\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
        if (!publishing && context.isEmpty() && !risky.containsMatchIn(text) && !(type == "CLICK" && (text.isBlank() || o.pkg == "com.kakao.talk")) &&
            !(type == "TYPE" && o.pkg == "com.kakao.talk")) return null
        val details = (context + labels.take(5)).distinct().joinToString(" · ").take(320)
        return (targets[o.pkg] + " · " + type + " · " + text.take(100) + "\n" + details +
            if (type == "TYPE") "\n" + tr(R.string.target_text,action.getString("text").take(100)) else "").take(600)
    }

    private fun launchSelected(pkg: String) {
        require(pkg in targets)
        val intent = packageManager.getLaunchIntentForPackage(pkg) ?: throw ManualAction(R.string.install_app)
        startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        previousApp = pkg
        previousAt = SystemClock.elapsedRealtime()
    }

    private fun foregroundPackage(): String? {
        val root = rootInActiveWindow ?: return null
        return try { root.packageName?.toString() } finally { if (Build.VERSION.SDK_INT < 33) root.recycle() }
    }

    override suspend fun openAndConfirm(packageName: String, checkActive: () -> Unit): Boolean =
        withContext(Dispatchers.Main.immediate) {
            require(packageName in targets)
            var launched = false
            val until = SystemClock.elapsedRealtime() + 8000
            do {
                checkActive()
                val foreground = withContext(Dispatchers.IO) { foregroundPackage() }
                checkActive()
                if (current !== this@AgentAccessibilityService || packageName !in targets) return@withContext false
                try { unlocked() } catch (locked: Locked) {
                    if (launched) return@withContext false
                    throw locked
                }
                if (foreground == packageName) {
                    previousApp = packageName
                    previousAt = SystemClock.elapsedRealtime()
                    return@withContext true
                }
                if (!launched) {
                    launchSelected(packageName)
                    launched = true
                }
                delay(100)
            } while (SystemClock.elapsedRealtime() < until)
            false
        }

    override suspend fun perform(action: JSONObject, o: Observation, approval: ApprovalBinding?) = withContext(Dispatchers.Main.immediate) {
        val currentView = if(approval==null) observe() else try {observe()} catch(e:ManualAction){throw StaleApproval()} catch(e:Locked){throw StaleApproval()}
        if(approval!=null) approval.verify(currentView.fingerprint==o.fingerprint,runCatching{buttonLabel(action,currentView)}.getOrNull())
        if (currentView.fingerprint != o.fingerprint) throw ManualAction(R.string.wrong_screen)
        val type = action.getString("type")
        if (type == "LAUNCH_APP") {
            launchSelected(action.getString("package"))
            return@withContext
        }
        check(o.pkg in targets && rootInActiveWindow?.windowId == o.window && rootInActiveWindow?.packageName?.toString() == o.pkg)
        previousApp = o.pkg
        previousAt = SystemClock.elapsedRealtime()
        when (type) {
            "BACK" -> check(performGlobalAction(GLOBAL_ACTION_BACK))
            "CLICK" -> {
                val n = target(action, currentView) ?: throw ManualAction(R.string.no_target)
                if(approval!=null) {
                    val fresh=n.refresh() && n.isVisibleToUser && n.windowId==o.window && n.packageName?.toString()==o.pkg
                    approval.verify(fresh,rawLabel(n))
                    if(!n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) throw StaleApproval()
                    return@withContext
                }
                val r = Rect().also(n::getBoundsInScreen)
                if (!n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    val path = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
                    gesture(path, 75)
                }
            }
            "TYPE" -> {
                val n = target(action, currentView) ?: throw ManualAction(R.string.no_field)
                check(n.isEditable && !n.isPassword)
                val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, action.getString("text")) }
                check(n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
                val expected = action.getString("text")
                val limit = SystemClock.elapsedRealtime() + 2200
                while (rootInActiveWindow?.windowId == o.window && n.refresh() && !n.isPassword && n.text?.toString() != expected && SystemClock.elapsedRealtime() < limit) delay(100)
                if (rootInActiveWindow?.windowId != o.window || !n.refresh() || n.isPassword || n.text?.toString() != expected)
                    throw ManualAction(R.string.text_unconfirmed)
            }
            "SCROLL" -> {
                val r = Rect().also { rootInActiveWindow!!.getBoundsInScreen(it) }
                val d = action.getString("dir")
                val x = r.exactCenterX(); val y = r.exactCenterY()
                val dx = when (d) { "LEFT" -> r.width() * .23f; "RIGHT" -> -r.width() * .23f; else -> 0f }
                val dy = when (d) { "UP" -> r.height() * .23f; "DOWN" -> -r.height() * .23f; else -> 0f }
                val path = Path().apply { moveTo(x - dx, y - dy); cubicTo(x - dx * .4f, y - dy * .5f, x + dx * .4f, y + dy * .5f, x + dx, y + dy) }
                gesture(path, 380)
            }
        }
    }

    private suspend fun gesture(path: Path, duration: Long) = suspendCancellableCoroutine<Unit> { c ->
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, duration)).build()
        if (!dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { if (c.isActive) c.resume(Unit) }
            override fun onCancelled(g: GestureDescription?) { if (c.isActive) c.resumeWithException(ManualAction(R.string.gesture_interrupted)) }
        }, null) && c.isActive) c.resumeWithException(ManualAction(R.string.gesture_failed))
    }

    override suspend fun vision(o: Observation): String? {
        if (Build.VERSION.SDK_INT < 30 || o.pkg.isEmpty() || o.body.optBoolean("truncated")) return null
        val w = windows.firstOrNull { it.id == o.window } ?: return null
        val crop = Rect().also(w::getBoundsInScreen)
        suspend fun permittedMask(): Rect? = withContext(Dispatchers.Main.immediate) {
            val ownId = stopButton?.createAccessibilityNodeInfo()?.let { node ->
                try { node.windowId } finally { if(Build.VERSION.SDK_INT < 33) node.recycle() }
            }
            val mask = Rect()
            for (other in windows) {
                if (other.id == w.id || other.layer <= w.layer) continue
                val bounds = Rect().also(other::getBoundsInScreen)
                if (!bounds.intersect(crop)) continue
                if (other.id == ownId && other.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) {
                    mask.union(bounds)
                } else if (Build.VERSION.SDK_INT < 34 || other.type != AccessibilityWindowInfo.TYPE_SYSTEM) {
                    return@withContext null
                }
            }
            mask
        }
        val mask = permittedMask() ?: return null
        val raw = suspendCancellableCoroutine<Bitmap?> { c ->
            val callback = object : TakeScreenshotCallback {
                override fun onSuccess(s: ScreenshotResult) {
                    val copy = s.hardwareBuffer.use { buffer -> Bitmap.wrapHardwareBuffer(buffer, s.colorSpace)?.let { hw ->
                        try { hw.copy(Bitmap.Config.ARGB_8888, Build.VERSION.SDK_INT < 34) } finally { hw.recycle() }
                    } }
                    if (c.isActive) c.resume(copy) else copy?.recycle()
                }
                override fun onFailure(errorCode: Int) {
                    if (!c.isActive) return
                    if (Build.VERSION.SDK_INT >= 34 && errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW)
                        c.resumeWithException(ManualAction(R.string.secure_window))
                    else c.resume(null)
                }
            }
            if (Build.VERSION.SDK_INT >= 34) takeScreenshotOfWindow(w.id, mainExecutor, callback)
            else takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, callback)
        } ?: return null
        try {
            if (observe().fingerprint != o.fingerprint) return null
            mask.union(permittedMask() ?: return null)
            val image = if (Build.VERSION.SDK_INT >= 34) raw else {
                if (!crop.intersect(0, 0, raw.width, raw.height)) return null
                if (!mask.isEmpty) android.graphics.Canvas(raw).drawRect(mask,android.graphics.Paint().apply { color=android.graphics.Color.BLACK })
                Bitmap.createBitmap(raw, crop.left, crop.top, crop.width(), crop.height())
            }
            val scale = minOf(1f, 640f / maxOf(image.width, image.height))
            val small = Bitmap.createScaledBitmap(image, maxOf(1,(image.width * scale).toInt()), maxOf(1,(image.height * scale).toInt()), true)
            return try { ByteArrayOutputStream().use { out ->
                small.compress(Bitmap.CompressFormat.JPEG, 68, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            } } finally { if (small !== image) small.recycle(); if (image !== raw) image.recycle() }
        } finally { raw.recycle() }
    }
}
