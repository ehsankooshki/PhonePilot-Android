package ir.phonepilot.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.lang.ref.WeakReference

class PhonePilotAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { instance = WeakReference(this) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* No screen text is collected or transmitted. */ }
    override fun onInterrupt() { }

    override fun onDestroy() {
        if (instance?.get() === this) instance = null
        super.onDestroy()
    }

    fun typeInFocusedField(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val node = findFocusedEditable(root) ?: return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findFocusedEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isFocused && node.isEditable) return node
        for (i in 0 until node.childCount) {
            val found = node.getChild(i)?.let { findFocusedEditable(it) }
            if (found != null) return found
        }
        return null
    }

    companion object {
        private var instance: WeakReference<PhonePilotAccessibilityService>? = null
        fun stop() { instance?.get()?.disableSelf() }
        fun performGlobalAction(action: Int) { instance?.get()?.performGlobalAction(action) }
        fun scroll(up: Boolean) {
            val service = instance?.get() ?: return
            val path = Path().apply {
                val x = 540f
                if (up) { moveTo(x, 850f); lineTo(x, 300f) }
                else { moveTo(x, 300f); lineTo(x, 850f) }
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 350))
                .build()
            service.dispatchGesture(gesture, null, null)
        }
    }
}
