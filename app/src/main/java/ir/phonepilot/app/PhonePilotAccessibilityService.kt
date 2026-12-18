package ir.phonepilot.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.lang.ref.WeakReference
import java.util.Locale

class PhonePilotAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { instance = WeakReference(this) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* Event data is not retained. */ }
    override fun onInterrupt() { }
    override fun onDestroy() { if (instance?.get() === this) instance = null; super.onDestroy() }

    private fun snapshot(): String {
        val root = rootInActiveWindow ?: return "پنجره فعال در دسترس نیست."
        val lines = ArrayList<String>()
        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || lines.size >= 120 || depth > 10) return
            val text = node.text?.toString().orEmpty().trim()
            val desc = node.contentDescription?.toString().orEmpty().trim()
            val id = node.viewIdResourceName.orEmpty()
            if (text.isNotEmpty() || desc.isNotEmpty() || id.isNotEmpty()) {
                val rect = android.graphics.Rect().also { node.getBoundsInScreen(it) }
                lines.add("${"  ".repeat(depth)}text=\"$text\" desc=\"$desc\" id=\"$id\" bounds=$rect clickable=${node.isClickable} editable=${node.isEditable}")
            }
            for (i in 0 until node.childCount) visit(node.getChild(i), depth + 1)
        }
        visit(root, 0)
        return if (lines.isEmpty()) "متن قابل‌دسترسی در این صفحه پیدا نشد." else lines.joinToString("\n")
    }

    private fun normalize(s: String) = s.lowercase(Locale.ROOT).replace('ي','ی').replace('ك','ک').replace("‌","").trim()

    private fun findText(node: AccessibilityNodeInfo?, target: String): AccessibilityNodeInfo? {
        if (node == null) return null
        val key = normalize(target)
        if (listOf(node.text?.toString(), node.contentDescription?.toString())
                .any { !it.isNullOrBlank() && normalize(it).contains(key) }) return node
        for (i in 0 until node.childCount) {
            val found = findText(node.getChild(i), target)
            if (found != null) return found
        }
        return null
    }

    private fun gesture(points: List<Pair<Float,Float>>, duration: Long): Boolean {
        if (points.size < 2) return false
        val path = Path().apply { moveTo(points.first().first, points.first().second); points.drop(1).forEach { lineTo(it.first,it.second) } }
        return dispatchGesture(GestureDescription.Builder().addStroke(
            GestureDescription.StrokeDescription(path, 0, duration.coerceIn(80, 2000))).build(), null, null)
    }

    private fun execute(action: PhoneAction): Boolean {
        when (action) {
            is PhoneAction.Tap -> return gesture(listOf(action.x to action.y, (action.x+1f) to (action.y+1f)), 80)
            is PhoneAction.Swipe -> return gesture(listOf(action.fromX to action.fromY, action.toX to action.toY), action.durationMs)
            is PhoneAction.TypeText -> {
                val node = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
                if (!node.isEditable) return false
                val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, action.text) }
                return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
            is PhoneAction.ClickText -> {
                var node = findText(rootInActiveWindow, action.text) ?: return false
                while (true) {
                    if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                    node = node.parent ?: return false
                }
            }
            PhoneAction.Back -> return performGlobalAction(GLOBAL_ACTION_BACK)
            PhoneAction.Home -> return performGlobalAction(GLOBAL_ACTION_HOME)
            is PhoneAction.LaunchApp -> {
                val launch = packageManager.getLaunchIntentForPackage(action.packageName) ?: return false
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(launch); return true
            }
        }
    }

    companion object {
        private var instance: WeakReference<PhonePilotAccessibilityService>? = null
        fun stop() { instance?.get()?.disableSelf() }
        fun performGlobalAction(action: Int): Boolean = instance?.get()?.performGlobalAction(action) ?: false
        fun getScreenText(): String = instance?.get()?.snapshot() ?: "سرویس دسترس‌پذیری فعال نیست."
        fun perform(action: PhoneAction): Boolean = instance?.get()?.execute(action) ?: false
        fun scroll(up: Boolean): Boolean {
            val service = instance?.get() ?: return false
            val m = service.resources.displayMetrics
            val x = m.widthPixels / 2f
            val y1 = if (up) m.heightPixels*.75f else m.heightPixels*.35f
            val y2 = if (up) m.heightPixels*.35f else m.heightPixels*.75f
            return service.gesture(listOf(x to y1, x to y2), 350)
        }
    }
}