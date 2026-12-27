package com.hello.assistant

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** User-enabled accessibility bridge. Visible text is stored locally only. */
class HelloAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { super.onServiceConnected(); active = this }
    override fun onDestroy() { if (active === this) active = null; super.onDestroy() }

    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun showRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    fun clickVisibleText(target: String): Boolean {
        val root = rootInActiveWindow ?: return false
        return clickNode(root, target.trim().lowercase())
    }

    private fun clickNode(node: AccessibilityNodeInfo?, target: String): Boolean {
        if (node == null || target.isBlank()) return false
        val text = (node.text?.toString() + " " + node.contentDescription?.toString()).lowercase()
        if (text.contains(target) && node.isVisibleToUser && node.isClickable) {
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        for (i in 0 until node.childCount) if (clickNode(node.getChild(i), target)) return true
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val root = rootInActiveWindow ?: return
        val visibleText = StringBuilder()
        collectText(root, visibleText, 0)
        getSharedPreferences("hello_accessibility", MODE_PRIVATE).edit()
            .putString("last_visible_text", visibleText.toString().take(12000)).apply()
    }
    private fun collectText(node: AccessibilityNodeInfo?, output: StringBuilder, depth: Int) {
        if (node == null || depth > 18 || output.length >= 12000) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { output.append(it).append('\n') }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { output.append(it).append('\n') }
        for (i in 0 until node.childCount) collectText(node.getChild(i), output, depth + 1)
    }
    override fun onInterrupt() = Unit

    companion object {
        @Volatile var active: HelloAccessibilityService? = null
            private set
    }
}
