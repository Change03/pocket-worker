package dev.pocketworker.agent.core.accessibility

import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.InputMethod
import android.os.Build
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import androidx.annotation.RequiresApi
import dev.pocketworker.agent.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

private typealias BodyConnection = Pair<EditorInfo, InputMethod.AccessibilityInputConnection>

@RequiresApi(33)
internal suspend fun AgentAccessibilityService.useFocusedBody(
    source: Observation, id: String, text: String, verifyOnly: Boolean, activate: suspend () -> Unit
) {
    val original = source.nodes.getValue(id)
    val anchor = source.bodyAnchor?.takeIf { it.id == id } ?: throw ScreenChanged()
    useBodyConnection(source, text, verifyOnly, anchor.marked, activate) { root, _, _ ->
        var focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused == null || focused.isPassword || focused.titleField()) return@useBodyConnection false
        while (focused != null && focused != original) focused = focused.parent
        focused != null
    }
}

@RequiresApi(33)
internal suspend fun AgentAccessibilityService.typeCursorBody(source: Observation, text: String, activate: suspend () -> Unit) {
    val composer = source.cursorBody ?: throw ScreenChanged()
    val resources = packageManager.getResourcesForApplication(source.pkg)
    val titleId = composer.title.viewIdResourceName
    var titleBinding: EditorInfo? = null
    var focusRequested = false
    useBodyConnection(source, text, verifyOnly = false, marked = false, activate = {
        focusRequested = true
        activate()
    }, preferFocused = true) { root, editor, beforeWrite ->
        val focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val fieldName = if (editor.fieldId > 0) runCatching { resources.getResourceName(editor.fieldId) }.getOrNull() else null
        val title = composer.title
        if (focus == title || focus?.titleField() == true || !bodyEditorInfo(null, fieldName) || (fieldName != null && fieldName == titleId)) {
            if (!focusRequested) titleBinding = editor
            return@useBodyConnection false
        }
        if (focus?.isPassword == true || editor === titleBinding) return@useBodyConnection false
        if (beforeWrite) {
            val fresh = observe()
            if (!fresh.sameCursorComposer(source, requireTitle = false)) throw ScreenChanged()
            if (fresh.nodes.values.any { it.titleField() && it.isFocused }) return@useBodyConnection false
            if (focus != null && fresh.nodes.values.any { it == focus && it.isInputField() }) {
                val point = composer.point
                if (point == null || !focus.screenBounds().contains(point.x, point.y)) return@useBodyConnection false
            }
        }
        true
    }
}

@RequiresApi(33)
private suspend fun AgentAccessibilityService.useBodyConnection(
    source: Observation, text: String, verifyOnly: Boolean, marked: Boolean, activate: suspend () -> Unit,
    preferFocused: Boolean = false, matchesFocus: (AccessibilityNodeInfo, EditorInfo, Boolean) -> Boolean
) {
    val flag = AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR
    val info = serviceInfo ?: throw ManualAction(R.string.enable_service)
    val added = info.flags and flag == 0
    if (added) serviceInfo = info.apply { flags = flags or flag }
    fun connection(beforeWrite: Boolean = false): BodyConnection? {
        unlocked()
        if (beforeWrite) clearCache()
        val root = rootInActiveWindow ?: return null
        if (root.windowId != source.window || root.packageName?.toString() != source.pkg) throw ScreenChanged()
        val method = inputMethod ?: return null
        val editor = method.currentInputEditorInfo ?: return null
        if (editor.packageName != source.pkg || !matchesFocus(root, editor, beforeWrite)) return null
        val input = editor.inputType
        val multiline = InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE
        if (input and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT ||
            input and InputType.TYPE_MASK_VARIATION !in setOf(InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,
                InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE) ||
            !bodyEditorInfo(editor.hintText, editor.fieldName) || (!marked && input and multiline == 0 && !namedBodyEditor(editor.hintText, editor.fieldName))) return null
        return method.currentInputConnection?.let { editor to it }
    }
    suspend fun awaitBinding(timeout: Long) = withTimeoutOrNull(timeout) {
        var ready = connection(beforeWrite = true)
        while (ready == null) { delay(80); ready = connection(beforeWrite = true) }
        ready
    }
    try {
        var ready = if (preferFocused) awaitBinding(350) else null
        if (ready == null) {
            activate()
            ready = awaitBinding(2400)
        }
        val (binding, editor) = ready ?: throw ManualAction(R.string.body_not_ready)
        val fresh = observe()
        if (fresh.pkg != source.pkg || fresh.window != source.window || !fresh.safeEditorChrome() || connection(true)?.first !== binding) throw ScreenChanged()
        if (!verifyOnly) editor.commitText(text, 1, null)
        val tail = text.takeLast(160)
        val confirmed = withTimeoutOrNull(1800L) {
            while (true) {
                delay(90)
                val stillFocused = try { connection()?.first === binding } catch (_: ScreenChanged) { false }
                if (!stillFocused) throw ManualAction(R.string.body_unverified)
                if (verifyOnly) {
                    val surrounding = editor.getSurroundingText(text.length + 1, text.length + 1, 0) ?: continue
                    if (surrounding.text.toString().replace("\r\n","\n") == text.replace("\r\n","\n")) break
                } else {
                    val surrounding = editor.getSurroundingText(tail.length, 0, 0) ?: continue
                    val end = surrounding.selectionStart
                    if (end >= tail.length && end <= surrounding.text.length && surrounding.text.subSequence(end - tail.length, end).toString() == tail) break
                }
            }
            true
        }
        if (confirmed != true) throw ManualAction(R.string.body_unverified)
    } finally {
        if (added) serviceInfo?.let { current -> serviceInfo = current.apply { flags = flags and flag.inv() } }
    }
}
