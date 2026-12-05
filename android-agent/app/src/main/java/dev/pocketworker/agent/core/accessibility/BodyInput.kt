package dev.pocketworker.agent.core.accessibility

import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.InputMethod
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
    useBodyConnection(source, text, verifyOnly, { anchor.marked }, activate) { root, _, _ ->
        var focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused == null || focused.isPassword || focused.titleField()) return@useBodyConnection false
        while (focused != null && focused != original) focused = focused.parent
        focused != null
    }
}

@RequiresApi(33)
internal suspend fun AgentAccessibilityService.typeCursorBody(
    source: Observation, text: String, selected: Boolean = false, locate: () -> BodyFocusTarget?, tap: suspend (BodyFocusTarget) -> Unit
) {
    val composer = source.cursorBody ?: throw ScreenChanged()
    val resources = packageManager.getResourcesForApplication(source.pkg)
    val titleId = composer.title.viewIdResourceName
    var titleBinding: EditorInfo? = null
    var target: BodyFocusTarget? = null
    var focusRequested = false
    var namedFocus = false
    var tapped = false
    var editorBeforeTap: EditorInfo? = null
    var focusBeforeTap: AccessibilityNodeInfo? = null
    suspend fun nextFromTitle(): Boolean {
        if (rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) != composer.title) return false
        target = locate() ?: return false
        return withTimeoutOrNull(850) {
            while (true) {
                unlocked()
                val root = rootInActiveWindow ?: throw ScreenChanged()
                if (root.windowId != source.window || root.packageName?.toString() != source.pkg) throw ScreenChanged()
                val title = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (title == null || title != composer.title || !title.isFocused) return@withTimeoutOrNull false
                val method = inputMethod
                val editor = method?.currentInputEditorInfo
                val input = method?.currentInputConnection
                if (editor?.packageName == source.pkg && ordinaryTextType(editor.inputType) &&
                    editor.imeOptions and EditorInfo.IME_MASK_ACTION == EditorInfo.IME_ACTION_NEXT && editor.actionLabel.isNullOrBlank()) {
                    titleBinding = editor
                    focusRequested = true
                    if (tapped && focusNextBody(source, target)) return@withTimeoutOrNull true
                    if (input != null) {
                        input.performEditorAction(EditorInfo.IME_ACTION_NEXT)
                        return@withTimeoutOrNull true
                    }
                }
                delay(80)
            }
            false
        } ?: false
    }
    useBodyConnection(source, text, verifyOnly = false, marked = { namedFocus }, activate = {
        focusRequested = true
        val found = locate() ?: throw ManualAction(R.string.body_not_ready)
        target = found
        if (selected) {
            focusBeforeTap = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            editorBeforeTap = inputMethod?.currentInputEditorInfo?.takeIf { it.packageName == source.pkg }
        }
        tapped = true
        tap(found)
    }, selectedPoint = selected, preferFocused = !selected, advance = if (selected) null else ::nextFromTitle, nativeFallback = {
        fillFocusedEmptyBody(source, target, text, selected)
    }, verifyLocal = if (selected) ({ target?.let { confirmSelectedBody(source, it, text) } == true }) else null) { root, editor, beforeWrite ->
        val focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val fieldName = if (editor.fieldId > 0) runCatching { resources.getResourceName(editor.fieldId) }.getOrNull() else null
        if (focus == composer.title || focus?.titleField() == true || !bodyEditorInfo(null, fieldName) || (fieldName != null && fieldName == titleId)) {
            if (!focusRequested) titleBinding = editor
            return@useBodyConnection false
        }
        if (focus?.isPassword == true || editor === titleBinding) return@useBodyConnection false
        val picked = selected && target?.let { selectedFieldFocused(source,it,fieldName) } == true
        if (selected && !picked) {
            val prior = editorBeforeTap
            val newBinding = tapped && editor !== prior && (prior == null || focusBeforeTap == composer.title ||
                prior.fieldId != editor.fieldId || prior.inputType != editor.inputType || prior.fieldName != editor.fieldName)
            val point = target?.point ?: return@useBodyConnection false
            val hostAtPoint = focus == null || focus != root && !focus.isInputField() && focus.screenBounds().contains(point.x,point.y)
            if (target?.field != null || !newBinding || !hostAtPoint ||
                !multilineTextType(editor.inputType) && !namedBodyEditor(editor.hintText,fieldName)) return@useBodyConnection false
        }
        if (picked && editor === editorBeforeTap && focusBeforeTap?.titleField() == true) return@useBodyConnection false
        namedFocus = picked || namedBodyEditor(null, fieldName) || focus != null &&
            (focus.ordinaryBodyField() && focus.hasBodyLabel() || focus == target?.field && target?.named == true)
        if (beforeWrite) {
            val fresh = observe()
            if (!fresh.sameCursorComposer(source, requireTitle = false)) throw ScreenChanged()
            if (fresh.nodes.values.any { it.titleField() && it.isFocused }) return@useBodyConnection false
            if (focus != null && fresh.nodes.values.any { it == focus && it.isInputField() }) {
                if (!focus.ordinaryBodyField()) return@useBodyConnection false
                val point = target?.point ?: composer.point
                if (!namedFocus && focus != target?.field && (point == null || !focus.screenBounds().contains(point.x, point.y))) return@useBodyConnection false
            }
        }
        true
    }
}

internal fun ManualAction.bodyFocusFailed() = resource in setOf(R.string.body_not_ready, R.string.body_title_active,
    R.string.body_keyboard_unavailable, R.string.body_field_unconfirmed, R.string.selected_cursor_missing, R.string.selected_keyboard_unsuitable, R.string.body_covered, R.string.pointer_hint, R.string.pointer_changed)

@RequiresApi(33)
private suspend fun AgentAccessibilityService.useBodyConnection(
    source: Observation, text: String, verifyOnly: Boolean, marked: () -> Boolean, activate: suspend () -> Unit,
    selectedPoint: Boolean = false, preferFocused: Boolean = false, advance: (suspend () -> Boolean)? = null, nativeFallback: (suspend () -> Boolean)? = null,
    verifyLocal: (() -> Boolean)? = null,
    matchesFocus: (AccessibilityNodeInfo, EditorInfo, Boolean) -> Boolean
) {
    val flag = AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR
    val info = serviceInfo ?: throw ManualAction(R.string.enable_service)
    val added = info.flags and flag == 0
    if (added) serviceInfo = info.apply { flags = flags or flag }
    val previousWindow = activeBodyWindow
    activeBodyWindow = source.pkg to source.window
    var failure = R.string.body_keyboard_unavailable
    fun connection(beforeWrite: Boolean = false): BodyConnection? {
        failure = R.string.body_keyboard_unavailable
        unlocked()
        if (beforeWrite) clearCache()
        val root = rootInActiveWindow ?: return null
        if (root.windowId != source.window || root.packageName?.toString() != source.pkg) throw ScreenChanged()
        val method = inputMethod ?: return null
        val editor = method.currentInputEditorInfo ?: return null
        if (editor.packageName != source.pkg) return null
        if (!matchesFocus(root, editor, beforeWrite)) {
            failure = when {
                root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.titleField() == true -> R.string.body_title_active
                selectedPoint -> R.string.selected_cursor_missing
                else -> R.string.body_field_unconfirmed
            }
            return null
        }
        if (!ordinaryTextType(editor.inputType) || !bodyEditorInfo(editor.hintText, editor.fieldName) ||
            (!marked() && !multilineTextType(editor.inputType) && !namedBodyEditor(editor.hintText, editor.fieldName))) {
            failure = if (selectedPoint) R.string.selected_keyboard_unsuitable else R.string.body_field_unconfirmed
            return null
        }
        return method.currentInputConnection?.let { editor to it }
    }
    suspend fun awaitBinding(timeout: Long) = withTimeoutOrNull(timeout) {
        var ready = connection(beforeWrite = true)
        while (ready == null) { delay(80); ready = connection(beforeWrite = true) }
        ready
    }
    try {
        var ready = if (preferFocused) awaitBinding(350) else null
        if (ready == null && advance?.invoke() == true) ready = awaitBinding(1100)
        if (ready == null) {
            activate()
            ready = awaitBinding(2400)
            if (ready == null && advance?.invoke() == true) ready = awaitBinding(1400)
        }
        if (ready == null && !verifyOnly && nativeFallback?.invoke() == true) return
        val first = ready ?: throw ManualAction(failure)
        val fresh = observe()
        if (fresh.pkg != source.pkg || fresh.window != source.window || !fresh.safeEditorChrome()) throw ScreenChanged()
        val confirmedEditor = connection(true)
        val (_, editor) = if (confirmedEditor?.first === first.first) confirmedEditor else awaitBinding(650) ?: throw ManualAction(failure)
        if (!verifyOnly) editor.commitText(text, 1, null)
        val tail = text.takeLast(160)
        val confirmed = try {
            withTimeoutOrNull(1800L) {
                while (true) {
                    delay(90)
                    val active = connection(beforeWrite = true)?.second
                    if (verifyOnly) {
                        val value = active?.getSurroundingText(text.length + 1,text.length + 1,0)?.text
                        if (value?.toString()?.replace("\r\n","\n") == text.replace("\r\n","\n")) break
                    } else {
                        val around = active?.getSurroundingText(tail.length,0,0)
                        val end = around?.selectionStart ?: -1
                        if (around != null && end in tail.length..around.text.length &&
                            around.text.subSequence(end-tail.length,end).toString() == tail) break
                        if (verifyLocal?.invoke() == true) break
                    }
                }
                true
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
          catch (_: Exception) { false }
        if (confirmed != true) throw ManualAction(R.string.body_unverified)
    } finally {
        activeBodyWindow = previousWindow
        if (added) serviceInfo?.let { current -> serviceInfo = current.apply { flags = flags and flag.inv() } }
    }
}
