package dev.pocketworker.agent.core.accessibility

import android.graphics.Path
import android.graphics.Point
import android.os.Build
import android.text.InputType
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import androidx.annotation.RequiresApi
import dev.pocketworker.agent.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal val Observation.focusedEditor get() = nodes.values.singleOrNull { it.isFocused && it.isEnabled && !it.isPassword }

private fun safeNavigationType(type: Int) = ordinaryTextType(type) || type and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
    type and InputType.TYPE_MASK_VARIATION == InputType.TYPE_TEXT_VARIATION_URI

internal fun AgentAccessibilityService.enterOffered(view: Observation): Boolean {
    if (Build.VERSION.SDK_INT < 30 || view.operatorNeedsOwner(JSONObject().put("type","ENTER"),null)) return false
    val field = view.focusedEditor ?: return false
    if (!field.isInputField() || !field.isVisibleToUser || !safeNavigationType(field.inputType) && field.inputType != InputType.TYPE_NULL) return false
    if (Build.VERSION.SDK_INT >= 33) {
        val editor = inputMethod?.currentInputEditorInfo ?: return false
        return editor.packageName == view.pkg && safeNavigationType(editor.inputType) && editor.actionLabel.isNullOrBlank() &&
            (editor.imeOptions and EditorInfo.IME_MASK_ACTION in navigationActions ||
                multilineTextType(editor.inputType) && editor.imeOptions and EditorInfo.IME_MASK_ACTION in plainEnter)
    }
    val action = field.actionList.singleOrNull { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id } ?: return false
    return Regex("go|search|done|enter|이동|검색|완료",RegexOption.IGNORE_CASE).matches(action.label?.toString().orEmpty())
}

private val navigationActions = setOf(EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_DONE, EditorInfo.IME_ACTION_NEXT)
private val plainEnter = setOf(EditorInfo.IME_ACTION_NONE, EditorInfo.IME_ACTION_UNSPECIFIED)

internal fun AgentAccessibilityService.sendEditorEnter(source: Observation) {
    val fresh = observe()
    if (Build.VERSION.SDK_INT < 30 || !enterOffered(fresh) || fresh.pkg != source.pkg || fresh.window != source.window ||
        fresh.focusedEditor != source.focusedEditor) throw ManualAction(R.string.no_field)
    val field = fresh.focusedEditor ?: throw ManualAction(R.string.no_field)
    val active = rootInActiveWindow ?: throw ScreenChanged()
    if (active.windowId != fresh.window || active.packageName?.toString() != fresh.pkg || active.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) != field) throw ScreenChanged()
    if (Build.VERSION.SDK_INT < 33) {
        if (!field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) throw ManualAction(R.string.no_field)
        return
    }
    val method = inputMethod ?: throw ManualAction(R.string.no_field)
    val info = method.currentInputEditorInfo ?: throw ManualAction(R.string.no_field)
    val connection = method.currentInputConnection ?: throw ManualAction(R.string.no_field)
    val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
    if (info.packageName != fresh.pkg || !safeNavigationType(info.inputType) || !info.actionLabel.isNullOrBlank()) throw ScreenChanged()
    if (action in navigationActions) connection.performEditorAction(action)
    else if (action in plainEnter && multilineTextType(info.inputType)) {
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER))
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ENTER))
    } else throw ManualAction(R.string.no_field)
}

internal fun Observation.checkTextPoint(point: Point) {
    val hits = nodes.values.filter { it.screenBounds().contains(point.x,point.y) }
    if (hits.any { n -> n.isPassword || n.isCheckable || n.titleField() || n.className.toString().endsWith("Button") ||
            n.isInputField() && !n.ordinaryBodyField() || n.isClickable && !n.isInputField() && !n.isEditorSurface() &&
            !n.isScrollable && !n.hasBodyLabel() && !(n.isFocusable && n.text.isNullOrBlank() && n.contentDescription.isNullOrBlank()) })
        throw ManualAction(R.string.body_covered)
}

@RequiresApi(33)
internal suspend fun AgentAccessibilityService.typeAtPoint(source: Observation, action: JSONObject) {
    val previous = activeBodyWindow
    activeBodyWindow = source.pkg to source.window
    try {
        enableComposerIme(true)
        val point = checkedPreviewPoint(source,action)
        val fresh = observe()
        if (fresh.pkg != source.pkg || fresh.window != source.window || fresh.operatorNeedsOwner(action,null)) throw ScreenChanged()
        fresh.checkTextPoint(point)
        if (!bodyPointVisible(source.window,point)) throw ManualAction(R.string.body_covered)
        val previousEditor = inputMethod?.currentInputEditorInfo
        gesture(Path().apply { moveTo(point.x.toFloat(),point.y.toFloat()) },75)
        val binding = withTimeoutOrNull(2600) {
            var selected: EditorInfo? = null
            while (selected == null) {
                delay(80)
                val current = observe()
                if (current.pkg != source.pkg || current.window != source.window || current.operatorNeedsOwner(action,null)) throw ScreenChanged()
                val root = rootInActiveWindow ?: throw ScreenChanged()
                val editor = inputMethod?.currentInputEditorInfo ?: continue
                val focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (focus?.isPassword == true || focus?.titleField() == true || editor.packageName != source.pkg ||
                    !ordinaryTextType(editor.inputType) || !ordinaryBodyMetadata(editor.hintText) || !ordinaryBodyMetadata(editor.fieldName)) continue
                val resource=if (editor.fieldId>0) runCatching { packageManager.getResourcesForApplication(source.pkg).getResourceName(editor.fieldId) }.getOrNull() else null
                if (resource!=null && (!ordinaryBodyMetadata(resource.substringAfterLast('/')) ||
                    current.nodes.values.any { it.viewIdResourceName==resource && !it.screenBounds().contains(point.x,point.y) })) continue
                val newParagraph=editor !== previousEditor && multilineTextType(editor.inputType)
                val matches=if (focus!=null) {
                    focus.windowId==source.window && focus.packageName?.toString()==source.pkg && focus.isEnabled &&
                        focus.screenBounds().contains(point.x,point.y) &&
                        (focus.ordinaryBodyField() || !focus.isInputField() && (newParagraph || focus.isEditorSurface() && multilineTextType(editor.inputType)))
                } else newParagraph && current.nodes.values.none { it.isFocused && it.isInputField() }
                if (matches) selected=editor
            }
            selected
        } ?: throw ManualAction(R.string.selected_cursor_missing)
        val method = inputMethod ?: throw ManualAction(R.string.selected_cursor_missing)
        val connection = method.currentInputConnection ?: throw ManualAction(R.string.selected_cursor_missing)
        val root = rootInActiveWindow ?: throw ScreenChanged()
        if (root.windowId != source.window || root.packageName?.toString()!=source.pkg || method.currentInputEditorInfo !== binding) throw ScreenChanged()
        val text = action.getString("text")
        val tail = text.takeLast(96)
        val prior = connection.getSurroundingText(tail.length,0,0)
        val expected = prior?.takeIf { it.offset>=0 && it.selectionStart>=0 && it.selectionEnd>=0 }?.let { it.offset+minOf(it.selectionStart,it.selectionEnd)+text.length }
        if (method.currentInputEditorInfo !== binding) throw ScreenChanged()
        connection.commitText(text,1,null)
        val verified = withTimeoutOrNull(1800) {
            while (true) {
                delay(90)
                if (method.currentInputEditorInfo !== binding) return@withTimeoutOrNull false
                val sample = connection.getSurroundingText(tail.length,0,0) ?: continue
                val caret = sample.selectionEnd
                if (caret in tail.length..sample.text.length && sample.selectionStart == caret &&
                    sample.text.subSequence(caret-tail.length,caret).toString()==tail && (expected==null || sample.offset<0 || sample.offset+caret==expected)) break
            }
            true
        }
        if (verified!=true) throw ManualAction(R.string.body_unverified)
    } finally { activeBodyWindow=previous }
}
