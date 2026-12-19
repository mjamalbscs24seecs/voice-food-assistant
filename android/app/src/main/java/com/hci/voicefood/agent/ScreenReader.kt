package com.hci.voicefood.agent

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

/**
 * Turns the current screen into a short numbered list of elements for the planner,
 * and remembers which on-screen node each number refers to so the action can be performed.
 */
class ScreenSnapshot(
    val packageName: String,
    val nodes: List<AccessibilityNodeInfo>,
    val elements: JSONArray,
) {
    fun node(index: Int): AccessibilityNodeInfo? = nodes.getOrNull(index)

    fun label(index: Int): String {
        val e = elements.optJSONObject(index) ?: return ""
        return e.optString("text").ifBlank { e.optString("desc") }.ifBlank { e.optString("id") }
    }

    /** Text of the element and of everything drawn inside it (for safety checks). */
    fun labelWithChildren(index: Int): String {
        val own = label(index)
        val inner = (0 until elements.length())
            .filter { elements.optJSONObject(it)?.optInt("parent", -1) == index }
            .joinToString(" ") { label(it) }
        return "$own $inner".trim()
    }

    fun firstScrollable(): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestArea = 0
        val r = Rect()
        for (n in nodes) {
            if (!n.isScrollable) continue
            n.getBoundsInScreen(r)
            val area = r.width() * r.height()
            if (area > bestArea) { best = n; bestArea = area }
        }
        return best
    }
}

object ScreenReader {
    private const val MAX_ELEMENTS = 220

    fun read(root: AccessibilityNodeInfo?): ScreenSnapshot {
        val nodes = ArrayList<AccessibilityNodeInfo>()
        val elements = JSONArray()
        if (root == null) return ScreenSnapshot("", nodes, elements)
        walk(root, -1, nodes, elements, 0)
        return ScreenSnapshot(root.packageName?.toString().orEmpty(), nodes, elements)
    }

    private fun walk(
        node: AccessibilityNodeInfo,
        clickableParent: Int,
        nodes: MutableList<AccessibilityNodeInfo>,
        out: JSONArray,
        depth: Int,
    ) {
        if (depth > 40 || nodes.size >= MAX_ELEMENTS) return
        if (!node.isVisibleToUser) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val editable = node.isEditable
        val clickable = node.isClickable
        val scrollable = node.isScrollable
        val viewId = node.viewIdResourceName?.substringAfter(":id/")?.takeIf { it.isNotBlank() }.orEmpty()
        val useful = text.isNotEmpty() || desc.isNotEmpty() || editable || clickable || scrollable
        var myIndex = clickableParent
        if (useful) {
            val i = nodes.size
            nodes.add(node)
            val o = JSONObject().put("i", i)
            if (text.isNotEmpty()) o.put("text", text.take(120))
            if (desc.isNotEmpty() && desc != text) o.put("desc", desc.take(120))
            if (viewId.isNotEmpty() && text.isEmpty() && desc.isEmpty()) o.put("id", viewId.take(60))
            if (clickable) o.put("click", true)
            if (editable) o.put("edit", true)
            if (scrollable) o.put("scroll", true)
            if (node.isPassword) o.put("password", true)
            if (clickableParent >= 0) o.put("parent", clickableParent)
            out.put(o)
            if (clickable || editable) myIndex = i
        }
        for (c in 0 until node.childCount) {
            val child = node.getChild(c) ?: continue
            walk(child, myIndex, nodes, out, depth + 1)
        }
    }
}
