package dev.pocketworker.agent.core.accessibility

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Region
import android.os.Build
import android.os.SystemClock
import android.util.Base64
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import dev.pocketworker.agent.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.abs

internal data class PreviewControl(val id: String, val identity: ControlIdentity, val label: String?, val bounds: Rect, val row: List<String>?)
internal data class AppPreview(val token: String, val turn: String, val pkg: String, val window: Int,
    val area: Rect, val jpeg: String, val takenAt: Long, val controls: List<PreviewControl>)

internal fun android.view.accessibility.AccessibilityNodeInfo.isPlaybackSurface(): Boolean {
    val role=className?.toString()?.substringAfterLast('.')
    return role=="VideoView" || role in setOf("SurfaceView","TextureView","PlayerView") &&
        (role=="PlayerView" || listOf(viewIdResourceName,contentDescription).any { label ->
            label?.toString()?.contains("video",true)==true || label?.toString()?.contains("player",true)==true })
}

internal fun Observation.mediaAt(p: Point): String? {
    val media=nodes.entries.singleOrNull { (id,n) -> n.isPlaybackSurface() && n.isEnabled && n.isVisibleToUser &&
        n.screenBounds().contains(p.x,p.y) && clearPoint(id,p.x,p.y) } ?: return null
    if (nodes.any { (id,n) -> id!=media.key && n.screenBounds().contains(p.x,p.y) &&
            (n.isCheckable || n.isInputField() || n.isClickable && !n.isScrollable) }) return null
    return media.key
}

private fun Observation.previewControls() = nodes.mapNotNull { (id,n) ->
    if (!n.isEnabled || n.isPassword || !n.isVisibleToUser) return@mapNotNull null
    val label = if (n.isClickable) clickControl(id)?.label else null
    if (label==null && !n.isInputField() && !n.isPlaybackSurface()) return@mapNotNull null
    PreviewControl(id,n.identity(),label,n.screenBounds(),rowLabels(id))
}

private fun AppPreview.controlAt(p: Point): PreviewControl? {
    val hits = controls.filter { it.bounds.contains(p.x,p.y) }
    return hits.singleOrNull { host -> hits.none { it.id.startsWith(host.id + ".") } }
}

@RequiresApi(33)
private data class PreviewGeometry(val display: Rect, val window: Rect, val visible: Region, val wholeDisplay: Boolean) {
    fun matches(other: PreviewGeometry?) = other!=null && display==other.display && window==other.window &&
        wholeDisplay==other.wholeDisplay && !Region(visible).op(other.visible,Region.Op.XOR)
}

@Suppress("DEPRECATION")
@RequiresApi(33)
private fun AgentAccessibilityService.pointerGeometry(o: Observation): PreviewGeometry? {
    val root = rootInActiveWindow ?: return null
    val all = windows
    val app = all.singleOrNull { it.id == o.window && it.type == AccessibilityWindowInfo.TYPE_APPLICATION } ?: return null
    if (root.windowId != o.window || root.packageName?.toString() != o.pkg || app.displayId != android.view.Display.DEFAULT_DISPLAY) return null
    val display = getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(app.displayId) ?: return null
    val size = Point().also(display::getRealSize)
    val screen = Rect(0,0,size.x,size.y)
    val window = Rect().also(app::getBoundsInScreen)
    val layers=all.filter { it.displayId==app.displayId }.sortedBy { it.layer }
    val related=layers.filter { it.type==AccessibilityWindowInfo.TYPE_APPLICATION && it.id!=app.id &&
        it.root?.packageName?.toString()==o.pkg && !window.contains(Rect().also(it::getBoundsInScreen)) }
    val whole=Build.VERSION.SDK_INT==33 || related.isNotEmpty()
    val visible=Region(window)
    if (whole) {
        visible.setEmpty()
        for (layer in layers) {
            val region=Region().also(layer::getRegionInScreen)
            val safe=layer.id==app.id || layer in related && layer.root?.let { safePreviewWindow(it,o.pkg) }==true
            visible.op(region,if(safe) Region.Op.UNION else Region.Op.DIFFERENCE)
        }
    }
    visible.op(screen,Region.Op.INTERSECT)
    return if (visible.isEmpty) null else PreviewGeometry(screen,window,visible,whole)
}

@RequiresApi(33)
internal suspend fun AgentAccessibilityService.capturePointer(o: Observation, token: String): AppPreview? = withContext(Dispatchers.Main.immediate) {
    if (!pointerAvailable(o)) return@withContext null
    kotlinx.coroutines.delay((550 - (SystemClock.elapsedRealtime()-pointerCaptureAt)).coerceAtLeast(0))
    val latest = observe()
    if (latest.pkg != o.pkg || latest.window != o.window || latest.panes != o.panes || !pointerAvailable(latest)) return@withContext null
    val geometry = pointerGeometry(o) ?: return@withContext null
    pointerCaptureAt = SystemClock.elapsedRealtime()
    val raw = captureAppWindow(o.window,geometry.wholeDisplay) ?: return@withContext null
    try {
        val (screen, window, visible) = geometry
        val after = observe()
        if (after.pkg != o.pkg || after.window != o.window || after.panes != latest.panes || !pointerAvailable(after) || !geometry.matches(pointerGeometry(o))) return@withContext null
        val destination = when {
            !geometry.wholeDisplay && raw.width == window.width() && raw.height == window.height() -> window
            raw.width == screen.width() && raw.height == screen.height() -> screen
            else -> return@withContext null
        }
        var longest = minOf(960, maxOf(screen.width(),screen.height()))
        while (longest >= 240) {
            val scale = longest.toFloat()/maxOf(screen.width(),screen.height())
            val small = Bitmap.createBitmap(maxOf(1,(screen.width()*scale).toInt()),maxOf(1,(screen.height()*scale).toInt()),Bitmap.Config.ARGB_8888)
            try {
                val canvas = android.graphics.Canvas(small)
                canvas.drawColor(android.graphics.Color.BLACK)
                canvas.scale(small.width.toFloat()/screen.width(),small.height.toFloat()/screen.height())
                canvas.clipPath(visible.boundaryPath)
                canvas.drawBitmap(raw,null,destination,android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                if (geometry.wholeDisplay && small.isBlackFrame()) return@withContext null
                val out = ByteArrayOutputStream()
                small.compress(Bitmap.CompressFormat.JPEG,65,out)
                if (out.size() > 120000) { out.reset(); small.compress(Bitmap.CompressFormat.JPEG,42,out) }
                if (out.size() <= 120000) return@withContext AppPreview(token,o.id,o.pkg,o.window,screen,
                    Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP),SystemClock.elapsedRealtime(),after.previewControls())
            } finally { small.recycle() }
            longest = longest * 3 / 4
        }
        null
    } finally { raw.recycle() }
}

private fun Bitmap.isBlackFrame(): Boolean {
    val row = IntArray(width)
    for (y in 0 until height) {
        getPixels(row, 0, width, 0, y, width, 1)
        if (row.any { color -> (color and 0x00ffffff) != 0 }) return false
    }
    return true
}

private fun pixel(jpeg: String): Bitmap {
    val bytes = Base64.decode(jpeg,Base64.NO_WRAP)
    return BitmapFactory.decodeByteArray(bytes,0,bytes.size) ?: throw ScreenChanged()
}

private fun nearPointUnchanged(old: AppPreview, current: AppPreview, x: Int, y: Int): Boolean {
    val a = pixel(old.jpeg)
    try {
        val b = pixel(current.jpeg)
        try {
            val cx = x*(a.width-1)/9999; val cy = y*(a.height-1)/9999
            var changed = 0; var samples = 0
            for (dy in -24..24 step 2) for (dx in -24..24 step 2) {
                val px=cx+dx; val py=cy+dy
                if (px !in 0 until a.width || py !in 0 until a.height) continue
                val bx = px*(b.width-1)/maxOf(1,a.width-1)
                val by = py*(b.height-1)/maxOf(1,a.height-1)
                if (bx !in 0 until b.width || by !in 0 until b.height) return false
                val first=a.getPixel(px,py); val second=b.getPixel(bx,by)
                val difference = listOf(0,8,16).maxOf { shift -> abs((first ushr shift and 255) - (second ushr shift and 255)) }
                if (difference > 26) changed++
                samples++
            }
            return samples>0 && changed*100 <= samples*2
        } finally { b.recycle() }
    } finally { a.recycle() }
}

@RequiresApi(33)
internal suspend fun AgentAccessibilityService.checkedPreviewPoint(source: Observation, raw: JSONObject, allowKeyboardCrop: Boolean = false): Point {
    val old = pointerFrame ?: throw ManualAction(R.string.pointer_changed)
    val x=raw.getInt("x"); val y=raw.getInt("y")
    if (old.token != raw.getString("previewId") || x !in 0..9999 || y !in 0..9999 ||
        old.pkg != source.pkg || old.window != source.window || SystemClock.elapsedRealtime()-old.takenAt > 90000) throw ManualAction(R.string.pointer_changed)
    var captured = capturePointer(source,old.token)
    if (allowKeyboardCrop && captured == null) {
        repeat(2) {
            if (captured == null && pointerFrame === old) {
                kotlinx.coroutines.delay(120)
                captured = capturePointer(source,old.token)
            }
        }
    }
    val frame = captured ?: throw ManualAction(R.string.pointer_changed)
    if (pointerFrame !== old || SystemClock.elapsedRealtime()-old.takenAt > 90000) throw ManualAction(R.string.pointer_changed)
    if (old.area != frame.area) throw ManualAction(R.string.pointer_changed)
    val point=Point(old.area.left+x*(old.area.width()-1)/9999,old.area.top+y*(old.area.height()-1)/9999)
    val previous = old.controlAt(point)
    val current = frame.controlAt(point)
    if (previous != current || previous == null && !nearPointUnchanged(old,frame,x,y)) throw ManualAction(R.string.pointer_changed)
    if (!bodyPointVisible(source.window,point)) throw ManualAction(R.string.body_covered)
    return point
}

@RequiresApi(33)
internal suspend fun AgentAccessibilityService.resolvePreviewPoint(view: Observation, raw: JSONObject): JSONObject {
    val frame=pointerFrame ?: throw ManualAction(R.string.pointer_changed)
    if (frame.turn != view.id) throw ManualAction(R.string.pointer_changed)
    val p=checkedPreviewPoint(view,raw)
    if (raw.getString("type")=="TYPE_AT_POINT") {
        view.checkTextPoint(p)
        return JSONObject(raw.toString())
    }
    if (raw.getString("type")=="POINTER_TAP") {
        val fields=view.nodes.filter { (id,n) -> n.isEnabled && n.isInputField() && !n.isPassword &&
            n.screenBounds().contains(p.x,p.y) && view.clearPoint(id,p.x,p.y) }
        val field=fields.keys.filter { parent -> fields.keys.none { it.startsWith(parent+".") } }.singleOrNull()
        if(field!=null) return JSONObject(raw.toString()).put("type","FOCUS_FIELD").put("nodeId",field)
        val hits=view.nodes.filter { (id,n) -> n.isEnabled && n.isClickable && !n.isInputField() &&
            n.screenBounds().contains(p.x,p.y) && view.clearPoint(id,p.x,p.y) && view.clickControl(id)!=null }
        val top=hits.keys.filter { parent -> hits.keys.none { it.startsWith(parent+".") } }.singleOrNull()
        if (top!=null) return JSONObject().put("type","CLICK").put("nodeId",top)
        view.mediaAt(p)?.let { return JSONObject(raw.toString()).put("type","TAP_MEDIA").put("nodeId",it) }
    }
    if (view.cursorBody==null) throw ManualAction(R.string.pointer_changed)
    selectedBodyTarget(view,p)
    return JSONObject(raw.toString()).put("type",if(raw.getString("type")=="TYPE_BODY") "TYPE_BODY" else "FOCUS_BODY")
}
