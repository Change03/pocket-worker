package dev.pocketworker.agent.core.accessibility

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Point
import android.graphics.Rect
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import dev.pocketworker.agent.R

internal data class BodyFocusTarget(val point: Point, val field: AccessibilityNodeInfo? = null, val named: Boolean = false)

private data class VisibleNode(val path: String, val node: AccessibilityNodeInfo, val area: Rect)
private val otherField = Regex("""검색|댓글|태그|캡션|주소|링크|search|comment|caption|tags?|url|link""", RegexOption.IGNORE_CASE)

internal fun AccessibilityNodeInfo.ordinaryBodyField(): Boolean {
    val type = inputType
    val metadata = listOf(hintText, viewIdResourceName?.substringAfterLast('/'), contentDescription?.takeUnless { it == text })
    return isEnabled && isInputField() && !titleField() && (type == InputType.TYPE_NULL || ordinaryTextType(type)) &&
        metadata.all { it == null || bodyEditorInfo(it, null) && !otherField.containsMatchIn(it) }
}

internal fun ordinaryTextType(input: Int) = input and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
    input and InputType.TYPE_MASK_VARIATION in setOf(InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,
        InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE)

internal fun multilineTextType(input: Int) = input and (InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE) != 0

private fun localBodyTarget(view: Observation, root: AccessibilityNodeInfo): BodyFocusTarget? {
    val composer = view.cursorBody ?: return null
    if (view.nodes.values.none { it == composer.title }) return null
    val title = composer.title.screenBounds()
    val frame = root.screenBounds()
    val entries = ArrayList<VisibleNode>()
    var visited = 0
    fun collect(node: AccessibilityNodeInfo, path: String, depth: Int) {
        if (++visited > 900 || depth > 36 || !node.isVisibleToUser || node.packageName?.toString() != view.pkg) return
        val area = node.screenBounds()
        if (area.intersect(frame) && area.centerY() > title.bottom && node != composer.title && node.isEnabled) {
            entries.add(VisibleNode(path, node, area))
        }
        for (i in 0 until node.childCount) {
            if (visited > 900) break
            node.getChild(i)?.let { collect(it, "$path.$i", depth + 1) }
        }
    }
    collect(root, "r", 0)
    if (visited > 900) throw ManualAction(R.string.body_field_unconfirmed)
    val fields = entries.filter { !it.area.contains(title.centerX(), title.centerY()) && (it.node.isInputField() || it.node.isPassword) }
    val editors = fields.filter { it.node.ordinaryBodyField() }
    val labels = entries.filter { entry ->
        val n = entry.node
        n.hasBodyLabel() && !n.isPassword && !n.isCheckable && !n.className.toString().endsWith("Button") &&
            entry.area.top >= title.bottom && (!n.isInputField() || n.ordinaryBodyField())
    }
    val namedFields = editors.filter { it in labels }
    val prompts = labels.filter { !it.node.isInputField() && !it.node.isEditorSurface() }
    val choice = when {
        namedFields.size == 1 -> namedFields.single()
        namedFields.size > 1 || prompts.size > 1 -> throw ManualAction(R.string.body_field_unconfirmed)
        prompts.size == 1 -> prompts.single()
        fields.size == 1 && editors.size == 1 && multilineTextType(editors.single().node.inputType) -> editors.single()
        fields.isNotEmpty() -> throw ManualAction(R.string.body_field_unconfirmed)
        else -> return null
    }
    val inset = minOf(choice.area.height() / 2, maxOf(4, title.height() / 3))
    val point = Point(choice.area.centerX(), choice.area.top + inset)
    if (point.y <= title.bottom) return null
    val underPrompt = editors.filter { it.area.contains(point.x, point.y) }
    val field = if (choice in editors) choice else underPrompt.singleOrNull()
    if (underPrompt.size > 1) throw ManualAction(R.string.body_field_unconfirmed)
    val blocked = entries.any { (path, n, area) ->
        n != choice.node && n != field?.node && area.contains(point.x, point.y) &&
            (n.isClickable || n.isCheckable || n.isInputField() || n.isPassword) &&
            !(choice.path.startsWith("$path.") && (n.isScrollable || n.isEditorSurface() || !n.isClickable))
    }
    if (blocked) throw ManualAction(R.string.body_covered)
    return BodyFocusTarget(point, field?.node, choice in labels)
}

@RequiresApi(33)
private fun <T> AgentAccessibilityService.withEditorDetails(view: Observation, read: (AccessibilityNodeInfo) -> T): T = synchronized(this) {
    val info = serviceInfo ?: throw ManualAction(R.string.enable_service)
    val flag = AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
    val added = info.flags and flag == 0
    try {
        if (added) serviceInfo = info.apply { flags = flags or flag }
        clearCache()
        unlocked()
        val root = rootInActiveWindow ?: throw ScreenChanged()
        if (root.windowId != view.window || root.packageName?.toString() != view.pkg) throw ScreenChanged()
        read(root)
    } finally {
        if (added) serviceInfo?.let { current -> serviceInfo = current.apply { flags = flags and flag.inv() } }
        clearCache()
    }
}

@RequiresApi(33)
internal fun AgentAccessibilityService.detailedBodyTarget(view: Observation): BodyFocusTarget? =
    withEditorDetails(view) { localBodyTarget(view, it) }

@RequiresApi(33)
internal fun AgentAccessibilityService.focusNextBody(source: Observation, target: BodyFocusTarget?): Boolean {
    val expected = target?.field ?: return false
    return withEditorDetails(source) { root ->
        val title = source.cursorBody?.title ?: return@withEditorDetails false
        if (root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) != title) return@withEditorDetails false
        val next = localBodyTarget(source, root) ?: return@withEditorDetails false
        val field = next.field ?: return@withEditorDetails false
        val focus = AccessibilityNodeInfo.AccessibilityAction.ACTION_FOCUS
        field == expected && field.ordinaryBodyField() && field.isFocusable && focus in field.actionList &&
            bodyPointVisible(source.window, next.point) && field.performAction(focus.id)
    }
}

@RequiresApi(33)
internal suspend fun AgentAccessibilityService.fillFocusedEmptyBody(source: Observation, target: BodyFocusTarget?, text: String): Boolean {
    val field = target?.field ?: return false
    val fresh = observe()
    if (!fresh.sameCursorComposer(source, requireTitle = false)) throw ScreenChanged()
    val sent = withEditorDetails(source) { root ->
        val live = localBodyTarget(source, root)
        if (live?.field != field || !field.refresh() || !field.isFocused || root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) != field ||
            !field.ordinaryBodyField() || !ordinaryTextType(field.inputType) || !field.supportsSetText() ||
            !field.isShowingHintText && !field.text.isNullOrEmpty() || !bodyPointVisible(source.window, live.point)) return@withEditorDetails false
        val keyboard = inputMethod?.currentInputEditorInfo
        if (keyboard?.packageName == source.pkg && keyboard.inputType != InputType.TYPE_NULL && !ordinaryTextType(keyboard.inputType)) return@withEditorDetails false
        val args = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        true
    }
    if (!sent) return false
    val confirmed = kotlinx.coroutines.withTimeoutOrNull(1800) {
        while (true) {
            val matches = try { withEditorDetails(source) {
                field.refresh() && field.isVisibleToUser && field.ordinaryBodyField() && field.text?.toString() == text
            } } catch (_: ScreenChanged) { throw ManualAction(R.string.body_unverified) }
            if (matches) break
            kotlinx.coroutines.delay(90)
        }
        true
    }
    if (confirmed != true) throw ManualAction(R.string.body_unverified)
    return true
}
