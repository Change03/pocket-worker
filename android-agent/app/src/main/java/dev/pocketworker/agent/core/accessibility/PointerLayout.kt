package dev.pocketworker.agent.core.accessibility

import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import dev.pocketworker.agent.R
import kotlin.math.abs

private data class TapAnchor(val role: String, val resource: String?, val label: String?, val bounds: Rect, val interactive: Boolean) {
    fun samePlace(other: TapAnchor, tolerance: Int): Boolean {
        if (role != other.role || abs(bounds.left - other.bounds.left) > tolerance || abs(bounds.top - other.bounds.top) > tolerance ||
            abs(bounds.right - other.bounds.right) > tolerance || abs(bounds.bottom - other.bounds.bottom) > tolerance) return false
        return when {
            resource != null || other.resource != null -> resource == other.resource
            else -> label == other.label
        }
    }
}

private data class TapGuard(val bounds: Rect, val role: String, val risk: ControlRisk)

internal class PointerBlocked(risk: ControlRisk, role: String, bounds: Rect, live: Boolean) :
    ManualAction(when (risk) {
        ControlRisk.READOUT -> R.string.pointer_readout
        ControlRisk.AMOUNT -> R.string.pointer_amount
        ControlRisk.INCOMPLETE -> R.string.pointer_frame_unavailable
        ControlRisk.PROMPT, ControlRisk.PROTECTED -> R.string.direct_local_step
    }) {
    private val source = role.substringAfterLast('.').takeIf { it.matches(Regex("[a-zA-Z][a-zA-Z0-9_$]{0,35}")) } ?: "View"
    val detail = "${if (live) "LIVE" else "PREVIEW"}/${risk.name} · $source ${bounds.toShortString()}"
}

internal class PointerLayout private constructor(
    private val anchors: List<TapAnchor>, private val blocked: List<TapGuard>, private val colors: IntArray
) {
    companion object {
        private const val columns = 18
        private const val rows = 32

        fun read(root: AccessibilityNodeInfo, view: Observation, bitmap: Bitmap): PointerLayout? {
            val anchors = mutableListOf<TapAnchor>()
            val blocked = mutableListOf<TapGuard>()
            var visited = 0
            val composer = view.allowsPublishConfirmation()
            val confirm = view.confirmPrompts()
            fun visit(node: AccessibilityNodeInfo, path: String, parentButton: Rect?, parentReward: Boolean, depth: Int): Boolean {
                if (++visited > 2400 || depth > 52 || node.packageName?.toString() != view.pkg) return false
                if (!node.isVisibleToUser) return true
                val bounds = node.screenBounds()
                val interactive = node.isClickable || node.isCheckable || node.isInputField() || node.isPlaybackSurface()
                val startsButton = (node.isClickable || node.isCheckable) && !node.isScrollable
                val button = if (startsButton) bounds else parentButton
                val reward = if (startsButton) {
                    node.text?.toString()?.let(::isRewardAction) == true ||
                        node.contentDescription?.toString()?.let(::isRewardAction) == true ||
                        view.nodes[path] == node && view.clickControl(path)?.label?.let(::isRewardAction) == true
                } else parentReward
                val role = node.className?.toString().orEmpty()
                val resource = node.viewIdResourceName?.substringAfterLast('/')
                val label = (node.contentDescription ?: node.text ?: node.hintText)?.toString()?.trim()?.takeIf(String::isNotEmpty)
                if (!bounds.isEmpty && (interactive || resource != null || label != null || node.isScrollable)) {
                    anchors.add(TapAnchor(role, resource, label, bounds, interactive))
                    val risk = node.controlRisk(composer, confirm, reward)
                    if (risk != null) {
                        val area = if (risk == ControlRisk.READOUT) bounds else button ?: bounds
                        blocked.add(TapGuard(area, role, risk))
                    }
                }
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i)
                    if (child != null && !visit(child, "$path.$i", button, reward, depth + 1)) return false
                    if (child == null && view.body.optBoolean("truncated")) blocked.add(TapGuard(bounds, role, ControlRisk.INCOMPLETE))
                }
                return true
            }
            if (root.windowId != view.window || !visit(root, "r", null, false, 0)) return null
            val thumbnail = Bitmap.createScaledBitmap(bitmap, columns, rows, true)
            val pixels = IntArray(columns * rows)
            try { thumbnail.getPixels(pixels, 0, columns, 0, 0, columns, rows) }
            finally { if (thumbnail !== bitmap) thumbnail.recycle() }
            return PointerLayout(anchors, blocked, pixels)
        }
    }

    fun requireAllowed(point: Point, live: Boolean) {
        val guard = blocked.filter { it.bounds.contains(point.x, point.y) }.maxByOrNull { it.risk } ?: return
        throw PointerBlocked(guard.risk, guard.role, guard.bounds, live)
    }

    fun stillShows(other: PointerLayout, point: Point, display: Rect): Boolean {
        val tolerance = maxOf(6, minOf(display.width(), display.height()) / 50)
        fun hits(list: List<TapAnchor>) = list.filter { it.interactive && it.bounds.contains(point.x, point.y) }
        val before = hits(anchors)
        val after = hits(other.anchors)
        fun sameTarget(a: TapAnchor, b: TapAnchor) = a.samePlace(b, tolerance) &&
            (a.label == null || b.label == null || a.label == b.label || a.role.endsWith("EditText"))
        if (before.isNotEmpty() && after.isNotEmpty() &&
            (before.none { a -> after.any { sameTarget(a, it) } } || after.any { b -> before.none { sameTarget(it, b) } })) return false
        if (before.any { a -> after.none { sameTarget(a, it) } && anchors.count { it.role == a.role && it.label == a.label } == 1 && other.anchors.any { b ->
                b.interactive && !b.bounds.contains(point.x, point.y) && a.role == b.role && a.label != null && a.label == b.label
            } }) return false

        val col = ((point.x - display.left).toLong() * columns / display.width()).toInt().coerceIn(0, columns - 1)
        val row = ((point.y - display.top).toLong() * rows / display.height()).toInt().coerceIn(0, rows - 1)
        var same = 0
        var nearby = 0
        var nearbySame = 0
        for (i in colors.indices) {
            val a = colors[i]
            val b = other.colors[i]
            val alike = (0..16 step 8).all { shift -> abs((a ushr shift and 255) - (b ushr shift and 255)) <= 48 }
            if (alike) same++
            if (abs(i % columns - col) <= 2 && abs(i / columns - row) <= 1) {
                nearby++
                if (alike) nearbySame++
            }
        }
        val localMatch = nearbySame * 3 >= nearby * 2
        val pictureMatch = same * 3 >= colors.size * 2
        val regions = mutableSetOf<Pair<Int, Int>>()
        val positioned = anchors.filter { it.bounds.width() < display.width() * 9 / 10 || it.bounds.height() < display.height() / 2 }
        val current = other.anchors.groupBy { it.role to (it.resource ?: it.label) }
        val matches = positioned.count { a ->
            val found = current[a.role to (a.resource ?: a.label)].orEmpty().any { a.samePlace(it, tolerance) }
            if (found) regions.add(a.bounds.centerX() * 4 / display.width() to a.bounds.centerY() * 8 / display.height())
            found
        }
        val layoutMatch = matches >= 2 && matches * 2 >= positioned.size && regions.size >= 2
        if (!layoutMatch && !pictureMatch) return false
        if (before.isNotEmpty() && after.isNotEmpty()) return true
        return localMatch || (layoutMatch && before.isEmpty() && after.isEmpty())
    }
}
