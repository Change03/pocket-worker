package dev.pocketworker.agent.core.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONObject

internal class ScreenChanged(reason: String = "Target could not be matched on the current screen") : Exception(reason)

internal fun AccessibilityNodeInfo.screenBounds() = Rect().also(::getBoundsInScreen)

private fun String.containsNode(other: String) = other == this || other.startsWith("$this.")

internal fun intendedNodeId(action: JSONObject, view: Observation): String? {
    action.optString("nodeId").takeIf { it.isNotEmpty() }?.let { return it }
    if (action.optString("type") != "CLICK" || !action.has("x") || !action.has("y")) return null
    val hits = view.nodes.filterValues { it.isClickable && it.screenBounds().contains(action.getInt("x"), action.getInt("y")) }
    val innermost = hits.keys.filter { id -> hits.keys.none { other -> id != other && id.containsNode(other) } }
    return innermost.singleOrNull()
}

internal data class ControlIdentity(
    val resource: String?, val role: String?, val text: String?, val description: String?, val hint: String?,
    val clickable: Boolean, val editable: Boolean, val scrollable: Boolean,
    val checkable: Boolean, val checked: Boolean, val selected: Boolean
)

internal fun AccessibilityNodeInfo.identity() = ControlIdentity(
    viewIdResourceName, className?.toString(), text?.toString(), contentDescription?.toString(), hintText?.toString(),
    isClickable, isEditable, isScrollable, isCheckable, isChecked, isSelected
)

private fun Observation.rowLabels(id: String): List<String>? {
    val root = rows[id] ?: return null
    return nodes.filterKeys { root.containsNode(it) }.values.flatMap { node ->
        listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
    }
}

private fun Observation.equivalentIds(id: String, source: Observation): List<String> {
    val original = source.nodes[id] ?: throw ScreenChanged()
    val identity = original.identity()
    val row = source.rowLabels(id)
    return nodes.filter { (key, node) -> node.identity() == identity && rowLabels(key) == row }.keys.toList()
}

internal fun Observation.clearCenter(id: String): Boolean {
    val rect = nodes[id]?.screenBounds() ?: return false
    if (rect.isEmpty) return false
    return clearPoint(id, rect.centerX(), rect.centerY())
}

private fun Observation.drawsAbove(id: String, other: String): Boolean {
    var index=0
    while (index<id.length && index<other.length && id[index]==other[index]) index++
    val parentEnd=id.lastIndexOf('.',index-1)
    val start=parentEnd+1
    fun sibling(path: String): Int {
        val next=path.indexOf('.',start)
        return drawingOrder[if (next<0) path else path.substring(0,next)] ?: 0
    }
    val front=sibling(id)
    val back=sibling(other)
    return front>0 && back>0 && front>back
}

internal fun Observation.clearPoint(id: String, x: Int, y: Int) = nodes.none { (other, node) ->
    !other.containsNode(id) && !id.containsNode(other) && node.screenBounds().contains(x, y) && !drawsAbove(id,other)
}

internal fun Observation.primaryScrollId(): String? {
    val bounds = body.optJSONArray("screenBounds") ?: return null
    val x = (bounds.getInt(0) + bounds.getInt(2)) / 2
    val y = (bounds.getInt(1) + bounds.getInt(3)) / 2
    val candidates = nodes.filterValues { it.isScrollable && it.isEnabled && it.screenBounds().contains(x, y) }.keys
    return candidates.singleOrNull()
}

private fun Observation.navigationControls() = nodes.values.filter {
    it.isClickable || it.isEditable || it.isScrollable
}.map { it.identity() to it.screenBounds() }

internal fun revalidateAction(action: JSONObject, before: Observation, now: Observation): JSONObject {
    val type = action.getString("type")
    if (type == "LAUNCH_APP") return action
    if (before.pkg.isEmpty() || before.pkg != now.pkg || before.window != now.window) throw ScreenChanged()
    if (before.fingerprint == now.fingerprint) return action
    if (before.panes != now.panes || before.body.optJSONArray("screenBounds")?.toString() != now.body.optJSONArray("screenBounds")?.toString()) throw ScreenChanged()
    if (type == "SCROLL" || type == "BACK") {
        if (type == "SCROLL") {
            val oldId = before.primaryScrollId()
            val newId = now.primaryScrollId()
            if (oldId != null && newId != null) {
                val old = before.nodes.getValue(oldId)
                val current = now.nodes.getValue(newId)
                if (old == current && old.identity() == current.identity() && old.screenBounds() == current.screenBounds() &&
                    before.clearCenter(oldId) && now.clearCenter(newId)) return action
            }
        }
        val controls = before.navigationControls()
        if (before.body.optBoolean("truncated") || now.body.optBoolean("truncated") || controls.isEmpty() || controls != now.navigationControls()) throw ScreenChanged()
        return action
    }
    if (type != "CLICK" && type != "TYPE") throw ScreenChanged()
    val oldId = intendedNodeId(action, before) ?: throw ScreenChanged()
    val original = before.nodes[oldId] ?: throw ScreenChanged()
    if (!original.isEnabled || before.equivalentIds(oldId, before).size != 1) throw ScreenChanged()
    val newId = now.equivalentIds(oldId, before).singleOrNull() ?: throw ScreenChanged()
    val current = now.nodes.getValue(newId)
    if (!current.isEnabled || !current.isVisibleToUser || !now.clearCenter(newId)) throw ScreenChanged()
    if (original != current && (original.viewIdResourceName.isNullOrBlank() ||
            before.body.optBoolean("truncated") || now.body.optBoolean("truncated"))) throw ScreenChanged()
    if (type == "TYPE" && (!current.isEditable || current.isPassword)) throw ScreenChanged()
    return JSONObject(action.toString()).apply {
        remove("x")
        remove("y")
        put("nodeId", newId)
    }
}
