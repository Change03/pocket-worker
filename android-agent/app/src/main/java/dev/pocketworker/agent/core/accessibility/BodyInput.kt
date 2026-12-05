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

@RequiresApi(33)
internal suspend fun AgentAccessibilityService.useFocusedBody(
    source: Observation, id: String, text: String, verifyOnly: Boolean, activate: suspend () -> Unit
) {
    val original=source.nodes.getValue(id)
    val anchor=source.bodyAnchor?.takeIf { it.id==id } ?: throw ScreenChanged()
    val flag=AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR
    val info=serviceInfo ?: throw ManualAction(R.string.enable_service)
    val added=info.flags and flag == 0
    if (added) serviceInfo=info.apply { flags=flags or flag }
    fun connection(): Pair<EditorInfo,InputMethod.AccessibilityInputConnection>? {
        unlocked()
        val active=rootInActiveWindow ?: return null
        if (active.windowId!=source.window || active.packageName?.toString()!=source.pkg) throw ScreenChanged()
        val focused=active.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return null
        if (focused.isPassword || focused.titleField()) return null
        var ancestor: AccessibilityNodeInfo?=focused
        while (ancestor!=null && ancestor!=original) ancestor=ancestor.parent
        if (ancestor==null) return null
        val method=inputMethod ?: return null
        val editor=method.currentInputEditorInfo ?: return null
        val input=editor.inputType
        if (editor.packageName!=source.pkg || input and InputType.TYPE_MASK_CLASS!=InputType.TYPE_CLASS_TEXT ||
            input and InputType.TYPE_MASK_VARIATION !in setOf(InputType.TYPE_TEXT_VARIATION_NORMAL,InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,
                InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE,InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE) ||
            !bodyEditorInfo(editor.hintText,editor.fieldName) ||
            !anchor.marked && input and InputType.TYPE_TEXT_FLAG_MULTI_LINE==0) return null
        return method.currentInputConnection?.let { editor to it }
    }
    try {
        activate()
        val (binding,editor)=withTimeoutOrNull(2400L) {
            var bound=connection()
            while(bound==null){delay(80);bound=connection()}
            bound
        } ?: throw ManualAction(R.string.body_not_ready)
        val fresh=observe()
        if(fresh.pkg!=source.pkg || fresh.window!=source.window || !fresh.safeEditorChrome() || connection()?.first!==binding) throw ScreenChanged()
        if (!verifyOnly) editor.commitText(text,1,null)
        val tail=text.takeLast(160)
        val confirmed=withTimeoutOrNull(1800L) {
            while(true){
                delay(90)
                val stillFocused=try { connection()?.first === binding } catch (_: ScreenChanged) { false }
                if(!stillFocused) throw ManualAction(R.string.body_unverified)
                if (verifyOnly) {
                    val surrounding=editor.getSurroundingText(text.length+1,text.length+1,0) ?: continue
                    if (surrounding.text.toString().replace("\r\n","\n")==text.replace("\r\n","\n")) break
                } else {
                    val surrounding=editor.getSurroundingText(tail.length,0,0) ?: continue
                    val end=surrounding.selectionStart
                    if(end>=tail.length && end<=surrounding.text.length && surrounding.text.subSequence(end-tail.length,end).toString()==tail) break
                }
            }
            true
        }
        if(confirmed!=true) throw ManualAction(R.string.body_unverified)
    } finally {
        if (added) serviceInfo?.let { current -> serviceInfo=current.apply { flags=flags and flag.inv() } }
    }
}
