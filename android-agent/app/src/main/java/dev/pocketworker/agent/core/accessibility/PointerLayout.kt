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

private data class TapGuard(val bounds: Rect, val role: String, val risk: ControlRisk, val row: Rect? = null)

internal class PointerBlocked(risk: ControlRisk, role: String, bounds: Rect, live: Boolean, ocr: Boolean = false) :
    ManualAction(when (risk) {
        ControlRisk.READOUT -> R.string.pointer_readout
        ControlRisk.AMOUNT -> if (ocr) R.string.pointer_ocr_uncertain else R.string.pointer_amount
        ControlRisk.INCOMPLETE -> R.string.pointer_frame_unavailable
        ControlRisk.PROMPT, ControlRisk.PROTECTED -> R.string.direct_local_step
    }) {
    private val source = role.substringAfterLast('.').takeIf { it.matches(Regex("[a-zA-Z][a-zA-Z0-9_$]{0,35}")) } ?: "View"
    val detail = "${if (live) "LIVE" else "PREVIEW"}/${risk.name}${if (ocr) "/OCR" else ""} · $source ${bounds.toShortString()}"
}

internal class PointerLayout private constructor(
    private val anchors: List<TapAnchor>, private val blocked: List<TapGuard>, private val colors: IntArray,
    private val crops: Map<Rect, RewardRow>, private val navigation: List<Rect>, private val benefitWindow: Rect?
) {
    companion object {
        private const val columns = 18
        private const val rows = 32

        fun read(root: AccessibilityNodeInfo, view: Observation, bitmap: Bitmap, capture: RewardCapture): PointerLayout? {
            val anchors = mutableListOf<TapAnchor>()
            val blocked = mutableListOf<TapGuard>()
            val anonymous = mutableListOf<TapGuard>()
            val navigation = mutableListOf<Rect>()
            val captions = mutableListOf<Pair<Rect, String>>()
            val window = capture.window
            fun isRow(bounds: Rect) = bounds.width() >= 32 && bounds.height() in 24..(window.height() / 4) &&
                bounds.height() <= window.width() / 2 && window.contains(bounds)
            var visited = 0
            val composer = view.allowsPublishConfirmation()
            val confirm = view.confirmPrompts()
            fun visit(node: AccessibilityNodeInfo, path: String, parentButton: Rect?, parentReward: Boolean, depth: Int, parentRow: Rect?): Boolean {
                if (++visited > 2400 || depth > 52 || node.packageName?.toString() != view.pkg) return false
                if (!node.isVisibleToUser) return true
                val bounds = node.screenBounds()
                val interactive = node.isClickable || node.isCheckable || node.isInputField() || node.isPlaybackSurface()
                val startsButton = (node.isClickable || node.isCheckable) && !node.isScrollable
                val button = if (startsButton) bounds else parentButton
                val row = if (!node.isScrollable && isRow(bounds) && bounds.width() >= window.width() * 3 / 5 &&
                    node.childCount > 0 && !startsButton) bounds else parentRow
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
                    if (!node.isInputField() && !node.isPassword) {
                        for (s in listOfNotNull(node.text, node.contentDescription, node.hintText)) {
                            if (s.isNotBlank()) captions.add(bounds to s.toString())
                        }
                    }
                    val risk = node.controlRisk(composer, confirm, reward)
                    val bottom = bounds.centerY() >= window.top + window.height() * 4 / 5
                    val ordinary = startsButton && risk == null && node.isEnabled && !node.isCheckable && !node.isInputField() &&
                        bounds.width() <= window.width() * 2 / 5 && bounds.height() <= window.height() / 6 &&
                        ordinaryNavigation(label ?: view.clickControl(path)?.label, resource, bottom)
                    if (ordinary) navigation.add(bounds)
                    if (risk != null) {
                        val area = if (risk == ControlRisk.READOUT) bounds else button ?: bounds
                        blocked.add(TapGuard(area, role, risk, row))
                    } else if (startsButton && !ordinary && !reward && label == null && !node.isInputField() && !node.isCheckable &&
                        isRow(bounds) && bounds.width() >= window.width() / 5 && bounds.width() >= bounds.height() &&
                        view.clickControl(path) == null) {
                        anonymous.add(TapGuard(bounds, role, ControlRisk.AMOUNT, row))
                    }
                }
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i)
                    if (child != null && !visit(child, "$path.$i", button, reward, depth + 1, row)) return false
                    if (child == null && view.body.optBoolean("truncated")) blocked.add(TapGuard(bounds, role, ControlRisk.INCOMPLETE))
                }
                return true
            }
            if (root.windowId != view.window || !visit(root, "r", null, false, 0, null)) return null
            val benefits = view.panes.any(::isBenefitSurface) || captions.any { isBenefitSurface(it.second) }
            if (benefits) {
                for (target in anonymous) {
                    if (anchors.none { it.bounds != target.bounds && target.bounds.contains(it.bounds) && it.interactive } &&
                        blocked.none { Rect.intersects(target.bounds, it.bounds) }) blocked.add(target)
                }
            }
            val crops = mutableMapOf<Rect, RewardRow>()
            val transaction = view.panes.any(::isTransactionTitle) || anchors.any {
                !it.interactive && it.bounds.centerY() < window.top + window.height() / 5 &&
                    it.label?.let(::isTransactionTitle) == true
            }
            if (!transaction) for (guard in blocked) {
                val target = guard.bounds
                if (guard.risk != ControlRisk.AMOUNT || !isRow(target) || target in crops) continue
                val row = guard.row?.takeIf { it.contains(target) && it.height() <= target.height() * 3 }
                val band = Rect(window.left, row?.top ?: target.top, window.right, row?.bottom ?: target.bottom)
                val sibling = anchors.any { it.interactive && Rect.intersects(band, it.bounds) &&
                    !it.bounds.contains(target) && !target.contains(it.bounds) }
                val area = when {
                    sibling -> target
                    row != null -> row
                    target.width() < target.height() -> target
                    else -> band
                }
                if (blocked.any { it.risk != ControlRisk.AMOUNT && Rect.intersects(area, it.bounds) }) continue
                val hints = captions.filter { (box, _) -> area.contains(box.centerX(), box.centerY()) &&
                    box.height() <= area.height() }.map { it.second }.distinct()
                capture.crop(area, hints)?.let { crops[target] = it }
            }
            val thumbnail = Bitmap.createScaledBitmap(bitmap, columns, rows, true)
            val pixels = IntArray(columns * rows)
            try { thumbnail.getPixels(pixels, 0, columns, 0, 0, columns, rows) }
            finally { if (thumbnail !== bitmap) thumbnail.recycle() }
            return PointerLayout(anchors, blocked, pixels, crops, if (transaction) emptyList() else navigation,
                window.takeIf { benefits && !transaction })
        }
    }

    private fun guardAt(point: Point): TapGuard? {
        val hits = blocked.filter { it.bounds.contains(point.x, point.y) }
        val control = navigation.singleOrNull { it.contains(point.x, point.y) }
        return hits.filterNot { guard ->
            guard.risk == ControlRisk.AMOUNT && control != null && guard.bounds != control && guard.bounds.contains(control)
        }.maxByOrNull { it.risk }
    }

    suspend fun checkPreview(point: Point): RewardRow? {
        val guard = guardAt(point) ?: return null
        val row = crops[guard.bounds]?.takeIf { guard.risk == ControlRisk.AMOUNT }
        if (row != null && (benefitWindow != null && row.closeAt(point, guard.bounds, benefitWindow) || row.verified())) return row
        throw PointerBlocked(guard.risk, guard.role, guard.bounds, live = false, ocr = row != null)
    }

    fun checkLive(point: Point, verified: RewardRow?) {
        val guard = guardAt(point)
        if (guard == null && verified == null) return
        if (guard == null) throw ScreenChanged()
        if (guard.risk == ControlRisk.AMOUNT && verified != null) {
            val current = crops[guard.bounds]
            if (current != null && verified.unchanged(current)) return
        }
        throw PointerBlocked(guard.risk, guard.role, guard.bounds, live = true)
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
