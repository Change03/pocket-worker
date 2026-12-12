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
    fun unchanged(other: RewardRow) =
        area == other.area && labels == other.labels && pixels.contentEquals(other.pixels)

    fun closeAt(point: Point, target: Rect, window: Rect): Boolean {
        val width = window.width()
        if (point.x < window.left + width * 2 / 3 || point.x < target.centerX() - width / 60 ||
            point.y > target.top + maxOf(width / 9, target.height() / 2)) return false
        fun grey(x: Int, y: Int): Int {
            val rgb = pixels[(y-area.top)*area.width() + x-area.left]
            return ((rgb ushr 16 and 255)*3 + (rgb ushr 8 and 255)*6 + (rgb and 255))/10
        }
        fun cross(x: Int, y: Int, r: Int): Boolean {
            val margin = r + maxOf(3, r/2)
            if (!area.contains(x-margin,y-margin,x+margin+1,y+margin+1) ||
                !target.contains(x-r,y-r,x+r+1,y+r+1)) return false
            val ink = grey(x,y)
            val background = grey(x+r,y)
            if (abs(ink-background) < 75) return false
            fun blank(a: Int, b: Int) = abs(grey(x+a,y+b)-background) <= 40
            for (d in r/2..r) {
                if (!blank(0,d) || !blank(0,-d) || !blank(d,0) || !blank(-d,0)) return false
            }
            for (d in -margin..margin step 2) {
                if (!blank(d,margin) || !blank(d,-margin) || !blank(margin,d) || !blank(-margin,d)) return false
            }
            for (d in -r..r) {
                if (abs(grey(x+d,y+d)-ink) > 55 || abs(grey(x+d,y-d)-ink) > 55) return false
            }
            return true
        }
        val tolerance = (width/70).coerceIn(5,24)
        for (dy in -tolerance..tolerance) for (dx in -tolerance..tolerance) {
            for (r in maxOf(5,width/125)..minOf(42,width/34) step 2) {
                if (maxOf(abs(dx),abs(dy)) <= r && cross(point.x+dx,point.y+dy,r)) return true
            }
        }
        return false
    }

    suspend fun verified(): Boolean = withContext(Dispatchers.Default) {
        val words = withTimeoutOrNull(6_000) { recognize() } ?: return@withContext false
        verifiedRewardRow(words, labels)
    }

    private suspend fun recognize(): String? {
        val reader = try {
            TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        } catch (_: RuntimeException) { return null }
        val bitmap = Bitmap.createBitmap(pixels, area.width(), area.height(), Bitmap.Config.ARGB_8888)
        return try {
            suspendCancellableCoroutine { continuation ->
                reader.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { result ->
                    val text = if (result.isSuccessful) result.result.text else null
                    reader.close()
                    bitmap.recycle()
                    if (continuation.isActive) continuation.resume(text)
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
        if (area.width().toLong() * area.height() > remaining || !labels.all(::clearRewardContext)) return null
        val pixels = IntArray(area.width() * area.height())
        remaining -= pixels.size
        source.getPixels(pixels, 0, area.width(), area.left - destination.left, area.top - destination.top,
            area.width(), area.height())
        return RewardRow(Rect(area), labels, pixels)
    }
}
