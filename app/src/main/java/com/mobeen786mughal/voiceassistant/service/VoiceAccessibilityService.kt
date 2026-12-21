package com.mobeen786mughal.voiceassistant.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class VoiceAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { super.onServiceConnected(); instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    fun getScreenText(limit: Int = 45): String {
        val root = rootInActiveWindow ?: return "Screen inaccessible"
        val out = mutableListOf<String>()
        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null || out.size >= limit) return
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val hint = node.hintText?.toString()?.trim().orEmpty()
            val label = when {
                text.isNotBlank() -> text
                desc.isNotBlank() -> desc
                hint.isNotBlank() -> "[hint:$hint]"
                else -> ""
            }
            if (label.isNotBlank() && label.length < 80) {
                val flags = buildList {
                    if (node.isClickable) add("clickable")
                    if (node.isEditable) add("input")
                    if (node.isScrollable) add("scroll")
                }.joinToString(",")
                out.add("${out.size}: $label" + if (flags.isNotBlank()) "($flags)" else "")
            }
            for (i in 0 until node.childCount) walk(node.getChild(i))
        }
        walk(root)
        return if (out.isEmpty()) "No visible text" else out.joinToString(" | ")
    }

    fun clickByText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val nodes = root.findAccessibilityNodeInfosByText(text) ?: return false
        for (node in nodes) {
            var cur: AccessibilityNodeInfo? = node
            while (cur != null) {
                if (cur.isClickable && cur.isEnabled && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                cur = cur.parent
            }
            if (node.isEnabled && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        return false
    }

    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = if (focused != null && focused.isEditable) focused else findFirstEditable(root) ?: return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isEnabled) return node
        for (i in 0 until node.childCount) findFirstEditable(node.getChild(i))?.let { return it }
        return null
    }

    fun scroll(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val node = findFirstScrollable(root)
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return (node != null && node.performAction(action)) || swipe(if (forward) "UP" else "DOWN")
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable && node.isEnabled) return node
        for (i in 0 until node.childCount) findFirstScrollable(node.getChild(i))?.let { return it }
        return null
    }

    fun swipe(direction: String): Boolean {
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        val (sx, sy, ex, ey) = when (direction.uppercase()) {
            "UP" -> listOf(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.22f)
            "DOWN" -> listOf(w * 0.5f, h * 0.22f, w * 0.5f, h * 0.78f)
            "LEFT" -> listOf(w * 0.85f, h * 0.5f, w * 0.15f, h * 0.5f)
            "RIGHT" -> listOf(w * 0.15f, h * 0.5f, w * 0.85f, h * 0.5f)
            else -> listOf(w * 0.5f, h * 0.75f, w * 0.5f, h * 0.25f)
        }
        return dispatch(sx, sy, ex, ey, 260L)
    }

    fun tapAt(xRatio: Float, yRatio: Float): Boolean {
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        val x = w * xRatio.coerceIn(0f, 1f)
        val y = h * yRatio.coerceIn(0f, 1f)
        return dispatch(x, y, x, y, 80L)
    }

    private fun dispatch(sx: Float, sy: Float, ex: Float, ey: Float, dur: Long): Boolean {
        val path = Path().apply { moveTo(sx, sy); lineTo(ex, ey) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, dur)
        val desc = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(desc, null, null)
    }

    fun performGlobal(action: String): Boolean = when (action.uppercase()) {
        "BACK" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "HOME" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "RECENTS" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "NOTIFICATIONS" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "QUICK_SETTINGS" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        else -> false
    }

    companion object {
        @Volatile var instance: VoiceAccessibilityService? = null
    }
}
