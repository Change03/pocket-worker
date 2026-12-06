package dev.pocketworker.agent.core.accessibility

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Region
import android.graphics.RegionIterator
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

internal data class AppPreview(val token: String, val turn: String, val pkg: String, val window: Int,
    val area: Rect, val jpeg: String, val takenAt: Long)

@RequiresApi(33)
private fun AgentAccessibilityService.pointerArea(o: Observation): Pair<Rect,Rect>? {
    val root = rootInActiveWindow ?: return null
    val all = windows
    val app = all.singleOrNull { it.id == o.window && it.type == AccessibilityWindowInfo.TYPE_APPLICATION } ?: return null
    if (root.windowId != o.window || root.packageName?.toString() != o.pkg || app.displayId != android.view.Display.DEFAULT_DISPLAY) return null
    val window = Rect().also(app::getBoundsInScreen)
    val area = root.screenBounds()
    if (!area.intersect(window)) return null
    val visible = Region(area)
    for (other in all.filter { it.displayId == app.displayId && it.layer > app.layer }) {
        val region = Region().also(other::getRegionInScreen)
        if (region.quickReject(area)) continue
        if (other.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD && other.type != AccessibilityWindowInfo.TYPE_SYSTEM) return null
        visible.op(region, Region.Op.DIFFERENCE)
    }
    val pieces = RegionIterator(visible)
    val rect = Rect()
    var largest = Rect()
    while (pieces.next(rect)) if (rect.width().toLong()*rect.height() > largest.width().toLong()*largest.height()) largest = Rect(rect)
    return if (largest.width() >= 64 && largest.height() >= 64) window to largest else null
}

@RequiresApi(33)
internal suspend fun AgentAccessibilityService.capturePointer(o: Observation, token: String): AppPreview? = withContext(Dispatchers.Main.immediate) {
    if (!pointerAvailable(o)) return@withContext null
    kotlinx.coroutines.delay((550 - (SystemClock.elapsedRealtime()-pointerCaptureAt)).coerceAtLeast(0))
    val latest = observe()
    if (latest.pkg != o.pkg || latest.window != o.window || latest.panes != o.panes || !pointerAvailable(latest)) return@withContext null
    val geometry = pointerArea(o) ?: return@withContext null
    pointerCaptureAt = SystemClock.elapsedRealtime()
    val raw = captureAppWindow(o.window) ?: return@withContext null
    try {
        val (window, area) = geometry
        val after = observe()
        if (after.pkg != o.pkg || after.window != o.window || after.panes != latest.panes || !pointerAvailable(after) || pointerArea(o) != geometry) return@withContext null
        val local = Rect(area)
        if (Build.VERSION.SDK_INT >= 34) {
            if (raw.width != window.width() || raw.height != window.height()) return@withContext null
            local.offset(-window.left,-window.top)
        }
        if (!Rect(0,0,raw.width,raw.height).contains(local)) return@withContext null
        val cropped = Bitmap.createBitmap(raw,local.left,local.top,local.width(),local.height())
        val scale = minOf(1f, 880f / maxOf(cropped.width,cropped.height))
        val small = Bitmap.createScaledBitmap(cropped,maxOf(1,(cropped.width*scale).toInt()),maxOf(1,(cropped.height*scale).toInt()),true)
        try {
            if (Build.VERSION.SDK_INT == 33 && small.isBlackFrame()) return@withContext null
            val out = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG,65,out)
            if (out.size() > 120000) { out.reset(); small.compress(Bitmap.CompressFormat.JPEG,40,out) }
            if (out.size() > 120000) return@withContext null
            AppPreview(token,o.id,o.pkg,o.window,area,Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP),SystemClock.elapsedRealtime())
        } finally { if (small !== cropped) small.recycle(); if (cropped !== raw) cropped.recycle() }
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
            val resized = old.area != current.area
            if (!resized && (a.width != b.width || a.height != b.height)) return false
            val cx = x*(a.width-1)/9999; val cy = y*(a.height-1)/9999
            var changed = 0; var samples = 0
            for (dy in -24..24 step 2) for (dx in -24..24 step 2) {
                val px=cx+dx; val py=cy+dy
                if (px !in 0 until a.width || py !in 0 until a.height) continue
                val bx = if (resized) scaleSample(px,a.width,old.area.width(),b.width,current.area.width()) else px
                val by = if (resized) scaleSample(py,a.height,old.area.height(),b.height,current.area.height()) else py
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

private fun scaleSample(pixel: Int, oldPixels: Int, oldSize: Int, newPixels: Int, newSize: Int): Int =
    kotlin.math.round(pixel.toDouble() * (oldSize-1) * (newPixels-1) / ((oldPixels-1).toDouble() * (newSize-1))).toInt()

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
    if (old.area != frame.area) {
        val before = old.area
        val after = frame.area
        val bottomCropped = before.left == after.left && before.top == after.top && before.right == after.right && after.bottom < before.bottom
        if (!allowKeyboardCrop || !bottomCropped || windows.none { win ->
            win.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && win.displayId == android.view.Display.DEFAULT_DISPLAY &&
                Rect().also(win::getBoundsInScreen).let { ime -> ime.top <= after.bottom+1 && ime.bottom > after.bottom }
        }) throw ManualAction(R.string.pointer_changed)
    }
    if (!nearPointUnchanged(old,frame,x,y)) throw ManualAction(R.string.pointer_changed)
    val point=Point(old.area.left+x*(old.area.width()-1)/9999,old.area.top+y*(old.area.height()-1)/9999)
    if (!bodyPointVisible(source.window,point)) throw ManualAction(R.string.body_covered)
    return point
}

@RequiresApi(33)
internal suspend fun AgentAccessibilityService.resolvePreviewPoint(view: Observation, raw: JSONObject): JSONObject {
    val frame=pointerFrame ?: throw ManualAction(R.string.pointer_changed)
    if (frame.turn != view.id) throw ManualAction(R.string.pointer_changed)
    val p=checkedPreviewPoint(view,raw)
    if (raw.getString("type")=="POINTER_TAP") {
        val fields=view.nodes.filter { (id,n) -> n.isEnabled && n.isInputField() && !n.isPassword &&
            n.screenBounds().contains(p.x,p.y) && view.clearPoint(id,p.x,p.y) }
        val field=fields.keys.filter { parent -> fields.keys.none { it.startsWith(parent+".") } }.singleOrNull()
        if(field!=null) return JSONObject(raw.toString()).put("type","FOCUS_FIELD").put("nodeId",field)
        val hits=view.nodes.filter { (id,n) -> n.isEnabled && n.isClickable && !n.isInputField() &&
            n.screenBounds().contains(p.x,p.y) && view.clearPoint(id,p.x,p.y) && view.clickControl(id)!=null }
        val top=hits.keys.filter { parent -> hits.keys.none { it.startsWith(parent+".") } }.singleOrNull()
        if (top!=null) return JSONObject().put("type","CLICK").put("nodeId",top)
    }
    if (view.cursorBody==null) throw ManualAction(R.string.pointer_changed)
    selectedBodyTarget(view,p)
    return JSONObject(raw.toString()).put("type",if(raw.getString("type")=="TYPE_BODY") "TYPE_BODY" else "FOCUS_BODY")
}
