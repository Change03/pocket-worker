package dev.pocketworker.agent.core.accessibility

import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Region
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.abs

internal class RewardRow(
    private val area: Rect, private val labels: List<String>, private val pixels: IntArray
) {
    fun sameRow(other: RewardRow) = area == other.area && labels == other.labels
    fun unchanged(other: RewardRow) =
        sameRow(other) && pixels.contentEquals(other.pixels)

    fun closeAt(point: Point, target: Rect, window: Rect): Boolean {
        val width = window.width()
        if (point.x < window.left + width * 2 / 3 || point.x < target.centerX() - width / 60 ||
            target.height() > width / 4 && point.y > target.centerY()) return false
        fun grey(x: Int, y: Int): Int {
            val rgb = pixels[(y-area.top)*area.width() + x-area.left]
            return ((rgb ushr 16 and 255)*3 + (rgb ushr 8 and 255)*6 + (rgb and 255))/10
        }
        fun cross(x: Int, y: Int, r: Int): Boolean {
            if (!area.contains(x-r-2,y-r-2,x+r+3,y+r+3) ||
                !target.contains(x-r,y-r,x+r+1,y+r+1)) return false
            val ink = grey(x,y)
            val background = grey(x+r,y)
            val contrast = abs(ink-background)
            if (contrast < 54) return false
            fun blank(a: Int, b: Int) = abs(grey(x+a,y+b)-background) <= minOf(44,contrast/2)
            for (d in maxOf(r/2,4)..r) {
                if (!blank(0,d) || !blank(0,-d) || !blank(d,0) || !blank(-d,0)) return false
            }
            fun stroke(dx: Int, dy: Int) = (-1..1).any { abs(grey(x+dx,y+dy+it)-ink) <= minOf(85,contrast/2) }
            for (d in 1..r) {
                if (!stroke(d,d) || !stroke(-d,-d) || !stroke(-d,d) || !stroke(d,-d)) return false
            }
            return true
        }
        val tolerance = (width/36).coerceIn(7,36)
        for (dy in -tolerance..tolerance) for (dx in -tolerance..tolerance) {
            val distance = maxOf(abs(dx),abs(dy))
            for (r in maxOf(5,width/150,(distance+1)/2)..minOf(42,width/30) step 2) {
                if (cross(point.x+dx,point.y+dy,r)) return true
            }
        }
        return false
    }

    private class Reading(val text: String, val dismissals: List<Pair<Rect,String>>)

    suspend fun evidence(point: Point, benefits: Boolean, couponOnly: Boolean): String? = withContext(Dispatchers.Default) {
        val reading = withTimeoutOrNull(6_000) { recognize() } ?: return@withContext null
        val text = reading.text.replace(Regex("""[\s\p{Z}\u200B]+"""), "")
        val dismiss = reading.dismissals.singleOrNull { (box, label) ->
            val padding = minOf(box.height()/2, area.height()/5)
            val checkbox = if (hidePopup(label)) box.height()*3/2 else 0
            val hit = Rect(box).apply { inset(-padding, -padding); left -= checkbox }
            hit.contains(point.x - area.left, point.y - area.top)
        }
        if (dismiss != null) return@withContext "dismiss/" + dismiss.second
        if (verifiedRewardRow(reading.text, labels, benefits, couponOnly)) "reward/" + text else null
    }

    private suspend fun recognize(): Reading? {
        val reader = try {
            TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        } catch (_: RuntimeException) { return null }
        val bitmap = Bitmap.createBitmap(pixels, area.width(), area.height(), Bitmap.Config.ARGB_8888)
        return try {
            suspendCancellableCoroutine { continuation ->
                reader.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { result ->
                    val reading = if (result.isSuccessful) {
                        val recognized = result.result
                        val dismissals = recognized.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                            val bounds = line.boundingBox ?: return@mapNotNull null
                            val label = line.text.trim().trimStart('□','☐','☑','✓','✔','○','◯').trim()
                            if (label.length > 1 && dismissPopup(label)) Rect(bounds) to label else null
                        }
                        Reading(recognized.text, dismissals)
                    } else null
                    reader.close()
                    bitmap.recycle()
                    if (continuation.isActive) continuation.resume(reading)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: RuntimeException) {
            reader.close()
            bitmap.recycle()
            null
        }
    }
}

internal class RewardCapture(
    private val source: Bitmap, private val destination: Rect, val window: Rect, private val visible: Region
) {
    private var remaining = 2_000_000

    fun crop(area: Rect, labels: List<String>): RewardRow? {
        if (!destination.contains(area) || !window.contains(area) || area.isEmpty ||
            Region(area).op(visible, Region.Op.DIFFERENCE)) return null
        if (area.width().toLong() * area.height() > remaining) return null
        val pixels = IntArray(area.width() * area.height())
        remaining -= pixels.size
        source.getPixels(pixels, 0, area.width(), area.left - destination.left, area.top - destination.top,
            area.width(), area.height())
        return RewardRow(Rect(area), labels, pixels)
    }
}
