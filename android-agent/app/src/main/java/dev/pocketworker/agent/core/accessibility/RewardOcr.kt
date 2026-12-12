package dev.pocketworker.agent.core.accessibility

import android.graphics.Bitmap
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

internal class RewardRow(
    private val area: Rect, private val labels: List<String>, private val pixels: IntArray
) {
    fun unchanged(other: RewardRow) =
        area == other.area && labels == other.labels && pixels.contentEquals(other.pixels)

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
