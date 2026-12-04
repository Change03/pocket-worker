package dev.pocketworker.agent.core.accessibility

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Region
import android.graphics.RegionIterator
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
data class Observation(val id: String, val pkg: String, val window: Int, val body: JSONObject, val fingerprint: String, val nodes: Map<String, AccessibilityNodeInfo>,
                       val rows: Map<String, String> = emptyMap(), val panes: List<String> = emptyList(),
                       val drawingOrder: Map<String,Int> = emptyMap())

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
    private val protectedText = Regex("비밀번호|본인\\s*인증|일회용\\s*(번호|코드)|인증\\s*번호|보안\\s*키패드|보안문자|로봇이 아닙니다|captcha|\\bpassword\\b|passcode|one.time.(password|code)|verification code|security code|카드\\s*번호|card number", RegexOption.IGNORE_CASE)
    private val risky = Regex("결제|송금|이체|구매|주문|탈퇴|삭제|보내기|전송|등록|구독|신청|동의|승인|허용|확정|확인|제출|예약|공유|purchase|buy|pay|send|delete|transfer|confirm|submit|approve|authorize|consent|allow|place order|checkout|withdraw|subscribe|remove account", RegexOption.IGNORE_CASE)
    private val price = Regex("""(?:\d[\d,.]*\s*원|[₩$€£]\s*\d)""")
    private val routineButton = Regex("""(?:검색(?:창|하기)?|닫기|광고\s*(?:닫기|건너뛰기)|건너뛰기|search|close|dismiss|skip(?: ad)?|×|✕)""", RegexOption.IGNORE_CASE)
    private val transaction = Regex("""(?:결제|주문|송금|이체|삭제|탈퇴)\s*(?:[₩\d]|금액|확인|정보|수단|예정|하시|할까요)|받는\s*(?:사람|분|계좌)|총\s*결제|checkout|order summary|payment method|amount due|recipient|are you sure|confirm (?:payment|transfer|deletion)""", RegexOption.IGNORE_CASE)
    override fun onServiceConnected() { restrictTo(emptyMap()); current = this }
    private fun restrictTo(apps: Map<String, String>) {
        val info = serviceInfo
        if (info == null) {
            targets = emptyMap()
            return
        }
        targets = apps
        serviceInfo = info.apply { packageNames = apps.keys.ifEmpty { setOf(packageName) }.toTypedArray() }
    }
    override suspend fun selectApps(commandId: String, ownerText: String, continuation: Boolean) = withContext(Dispatchers.Main.immediate) {
        if (serviceInfo == null) throw ManualAction(R.string.enable_service)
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
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        when (event?.eventType) {
            AccessibilityEvent.TYPE_WINDOWS_CHANGED, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> lastEvent = SystemClock.elapsedRealtime()
        }
    }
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
        if (Build.VERSION.SDK_INT >= 33) clearCache()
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
        val rows = mutableMapOf<String, String>()
        val order = mutableMapOf<String,Int>()
        val panes = mutableListOf(root.className?.toString().orEmpty())
        val screen = Rect().also(root::getBoundsInScreen)
        var visited = 0
        var chars = 0
        var truncated = false
        fun walk(n: AccessibilityNodeInfo, path: String, depth: Int, itemRoot: String?) {
            if (++visited > 400 || nodes.length() >= 100 || chars >= 7500 || depth > 25) { truncated = true; return }
            if (Build.VERSION.SDK_INT < 33 && !n.refresh()) { truncated = true; return }
            if (!n.isVisibleToUser) return
            if (n.drawingOrder>0) order[path]=n.drawingOrder
            val row = if (n.collectionItemInfo != null) path else itemRoot
            n.paneTitle?.let { panes.add(it.toString()) }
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
                if (row != null) rows[path] = row
                chars += label.length + desc.length + rid.length
            }
            val collection = n.collectionInfo != null || n.className?.toString()?.substringAfterLast('.') in setOf("RecyclerView", "ListView", "GridView")
            for (i in 0 until n.childCount) {
                if (visited >= 400 || nodes.length() >= 100 || chars >= 7500) { truncated = true; break }
                val childPath = "$path.$i"
                n.getChild(i)?.let { walk(it, childPath, depth + 1, if (collection) childPath else row) }
            }
        }
        walk(root, "r", 0, null)
        body.put("package", pkg).put("window", root.windowId).put("nodes", nodes).put("truncated", truncated)
            .put("screenBounds", JSONArray(listOf(screen.left, screen.top, screen.right, screen.bottom)))
        val fingerprint = hash(pkg + "|" + root.windowId + "|" + screen.flattenToString() + "|" + panes + "|" + nodes + "|" + order)
        return Observation(observationId, pkg, root.windowId, body, fingerprint, byId, rows, panes, order)
    }

    fun target(action: JSONObject, o: Observation): AccessibilityNodeInfo? {
        if (!action.has("nodeId") && action.optString("type") != "CLICK") return null
        val id = intendedNodeId(action, o) ?: throw ManualAction(R.string.unknown_target)
        return o.nodes[id] ?: throw ManualAction(R.string.missing_item)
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
        val nodeId = intendedNodeId(action,o)
        val branch = if (nodeId==null) emptyList() else o.nodes.filter { (id,n) ->
            id==nodeId || (n.isClickable && nodeId.startsWith("$id."))
        }.values
        val text = branch.flatMap { listOfNotNull(it.text,it.contentDescription,it.viewIdResourceName?.substringAfterLast('/')) }.joinToString(" ")
        val items = o.body.getJSONArray("nodes")
        val labels = (0 until items.length()).map { items.getJSONObject(it) }
            .flatMap { listOf(it.optString("text"), it.optString("description")) }.filter { it.isNotBlank() }.distinct()
        val context = labels.filter { risky.containsMatchIn(it) || price.containsMatchIn(it) || it.contains("받는") || it.contains("수신") }
        val routine = when (type) {
            "SCROLL" -> true
            "CLICK" -> routineButton.matches(rawLabel(node).orEmpty().trim())
            "TYPE" -> node != null && listOf(node.hintText,node.contentDescription,node.viewIdResourceName?.substringAfterLast('/')).any {
                it?.contains("검색")==true || it?.contains("search",ignoreCase=true)==true
            }
            else -> false
        }
        val reviewContext = labels.any(transaction::containsMatchIn) || (context.isNotEmpty() && !routine)
        val publishing = type == "CLICK" && Regex("발행|게시|포스팅|올리기|publish|\\bpost\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
        if (!publishing && !reviewContext && !risky.containsMatchIn(text) && !(type == "CLICK" && (text.isBlank() || o.pkg == "com.kakao.talk")) &&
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
        val currentView = if (approval == null) observe() else try { observe() }
            catch (e: ManualAction) { throw StaleApproval() } catch (e: Locked) { throw StaleApproval() }
        val live = if (approval == null) {
            revalidateAction(action, o, currentView).also {
                if (approvalSummary(it, currentView) != null) throw ScreenChanged()
            }
        } else {
            approval.verify(currentView.fingerprint == o.fingerprint, runCatching { buttonLabel(action, currentView) }.getOrNull())
            action
        }
        val type = live.getString("type")
        if (type == "LAUNCH_APP") {
            launchSelected(live.getString("package"))
            return@withContext
        }
        fun changed(reason: String = "Active window or target changed"): Nothing = if (approval == null) throw ScreenChanged(reason) else throw StaleApproval()
        val active = rootInActiveWindow ?: changed()
        if (currentView.pkg !in targets || active.windowId != currentView.window || active.packageName?.toString() != currentView.pkg) changed()
        previousApp = currentView.pkg
        previousAt = SystemClock.elapsedRealtime()
        fun liveTarget(): AccessibilityNodeInfo {
            val id = intendedNodeId(live, currentView) ?: changed()
            val node = currentView.nodes[id] ?: changed()
            val expected = node.identity()
            if (!node.refresh() || !node.isVisibleToUser || !node.isEnabled) changed("Target unavailable")
            if (node.windowId != currentView.window || node.packageName?.toString() != currentView.pkg || node.identity() != expected) changed("Target identity changed")
            if (!currentView.clearCenter(id)) changed("Another control covers the target")
            if (visiblePoint(currentView.window, node.screenBounds()) == null) changed("Another window covers the target")
            return node
        }
        when (type) {
            "BACK" -> check(performGlobalAction(GLOBAL_ACTION_BACK))
            "CLICK" -> {
                val n = liveTarget()
                if (approval != null) {
                    approval.verify(true, rawLabel(n))
                    if (!n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) throw StaleApproval()
                } else if (!n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    val last = observe()
                    val click = revalidateAction(live, currentView, last)
                    val id = intendedNodeId(click, last) ?: changed()
                    val target = last.nodes[id] ?: changed()
                    if (approvalSummary(click, last) != null || last.body.optBoolean("truncated") || !last.clearCenter(id)) changed()
                    val bounds = target.screenBounds()
                    val point = visiblePoint(last.window, bounds) ?: changed()
                    if (target != n || !target.isEnabled || !last.clearPoint(id, point.x, point.y)) changed()
                    val host = last.nodes.any { (key, candidate) -> (id == key || id.startsWith("$key.")) && candidate.isClickable && candidate.isEnabled }
                    if (!host) throw ManualAction(R.string.unknown_target)
                    gesture(Path().apply { moveTo(point.x.toFloat(), point.y.toFloat()) }, 75)
                }
            }
            "TYPE" -> {
                val n = liveTarget()
                check(n.isEditable && !n.isPassword)
                val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, live.getString("text")) }
                check(n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
                val expected = live.getString("text")
                val limit = SystemClock.elapsedRealtime() + 2200
                while (rootInActiveWindow?.windowId == o.window && n.refresh() && !n.isPassword && n.text?.toString() != expected && SystemClock.elapsedRealtime() < limit) delay(100)
                if (rootInActiveWindow?.windowId != o.window || !n.refresh() || n.isPassword || n.text?.toString() != expected)
                    throw ManualAction(R.string.text_unconfirmed)
            }
            "SCROLL" -> {
                val id = currentView.primaryScrollId()
                val container = id?.let { currentView.nodes.getValue(it) }
                if (container != null && (!container.refresh() || !container.isVisibleToUser || !container.isEnabled ||
                        !container.isScrollable || !currentView.clearCenter(id))) changed()
                val r = container?.screenBounds() ?: active.screenBounds()
                if (visiblePoint(currentView.window, r) == null) changed()
                val d = live.getString("dir")
                val native = when (d) {
                    "LEFT" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT
                    "RIGHT" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT
                    "UP" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP
                    else -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN
                }
                if (container != null && native in container.actionList && container.performAction(native.id)) return@withContext
                val x = r.exactCenterX(); val y = r.exactCenterY()
                val dx = when (d) { "LEFT" -> r.width() * .23f; "RIGHT" -> -r.width() * .23f; else -> 0f }
                val dy = when (d) { "UP" -> r.height() * .23f; "DOWN" -> -r.height() * .23f; else -> 0f }
                val path = Path().apply { moveTo(x - dx, y - dy); cubicTo(x - dx * .4f, y - dy * .5f, x + dx * .4f, y + dy * .5f, x + dx, y + dy) }
                gesture(path, 380)
            }
        }
    }

    private fun visiblePoint(windowId: Int, bounds: Rect): Point? {
        val windows = this.windows
        val target = windows.firstOrNull { it.id == windowId } ?: return null
        fun region(window: AccessibilityWindowInfo) = if (Build.VERSION.SDK_INT >= 30) Region().also(window::getRegionInScreen)
            else Region(Rect().also(window::getBoundsInScreen))
        val visible = Region(bounds)
        visible.op(region(target), Region.Op.INTERSECT)
        val center = Point(bounds.centerX(), bounds.centerY())
        for (other in windows.filter { it.layer > target.layer }) {
            val cover = region(other)
            if (other.type != AccessibilityWindowInfo.TYPE_SYSTEM && cover.contains(center.x, center.y)) return null
            visible.op(cover, Region.Op.DIFFERENCE)
        }
        if (visible.contains(center.x, center.y)) return center
        val pieces = RegionIterator(visible)
        val piece = Rect()
        var largest = 0L
        var point: Point? = null
        while (pieces.next(piece)) {
            val area = piece.width().toLong() * piece.height()
            if (area > largest) { largest = area; point = Point(piece.centerX(), piece.centerY()) }
        }
        return point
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
