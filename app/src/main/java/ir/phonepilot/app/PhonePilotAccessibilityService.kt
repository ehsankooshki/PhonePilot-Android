package ir.phonepilot.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.lang.ref.WeakReference

/**
 * Executes only explicit, foreground commands initiated from PhonePilot.
 * It does not monitor, persist, or transmit screen contents.
 */
class PhonePilotAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { instance = WeakReference(this) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* No background collection. */ }
    override fun onInterrupt() { }

    override fun onDestroy() {
        if (instance?.get() === this) instance = null
        super.onDestroy()
    }

    private fun visibleText(): String {
        val root = rootInActiveWindow ?: return "صفحه فعال در دسترس نیست؛ سرویس را فعال کن و برنامه مقصد را جلو بیاور."
        val lines = mutableListOf<String>()
        collectText(root, lines)
        return lines.distinct().filter { it.isNotBlank() }.take(40).joinToString("\n").ifBlank { "متنی در صفحه قابل دسترسی نیست." }
    }

    private fun collectText(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        if (node == null) return
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(out::add)
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(out::add)
        for (i in 0 until node.childCount) collectText(node.getChild(i), out)
    }

    private fun findTextNode(node: AccessibilityNodeInfo?, target: String): AccessibilityNodeInfo? {
        if (node == null) return null
        val t = target.trim()
        val own = sequenceOf(node.text?.toString(), node.contentDescription?.toString())
            .filterNotNull().any { it.contains(t, ignoreCase = true) }
        if (own && node.isVisibleToUser && node.isEnabled) return node
        for (i in 0 until node.childCount) findTextNode(node.getChild(i), t)?.let { return it }
        return null
    }

    private fun clickText(target: String): String {
        val root = rootInActiveWindow ?: return "صفحه فعال در دسترس نیست."
        val node = findTextNode(root, target) ?: return "مورد «$target» در صفحه پیدا نشد."
        var clickable: AccessibilityNodeInfo? = node
        while (clickable != null && !clickable.isClickable) clickable = clickable.parent
        val ok = clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        return if (ok) "روی «$target» کلیک شد." else "این مورد قابل کلیک نیست."
    }

    private fun typeText(value: String): String {
        val root = rootInActiveWindow ?: return "صفحه فعال در دسترس نیست."
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return "ابتدا کادر متن موردنظر را در برنامه مقصد انتخاب کن."
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) "متن در کادر انتخاب‌شده نوشته شد؛ ارسال انجام نشده است." else "نوشتن در این کادر ممکن نیست."
    }

    private fun runCommand(raw: String): String {
        val command = raw.trim()
        return when {
            command == "بخوان" || command == "متن صفحه را بخوان" -> visibleText()
            command.startsWith("روی ") && command.endsWith(" بزن") ->
                clickText(command.removePrefix("روی ").removeSuffix(" بزن").trim())
            command.startsWith("بنویس ") -> typeText(command.removePrefix("بنویس ").trim())
            command == "اسکرول پایین" -> {
                val ok = rootInActiveWindow?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true
                if (ok) "صفحه به پایین پیمایش شد." else "اسکرول مستقیم ممکن نبود."
            }
            command == "اسکرول بالا" -> {
                val ok = rootInActiveWindow?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) == true
                if (ok) "صفحه به بالا پیمایش شد." else "اسکرول مستقیم ممکن نبود."
            }
            command == "خانه" -> { performGlobalAction(GLOBAL_ACTION_HOME); "به صفحه خانه برگشت." }
            command == "برگشت" -> { performGlobalAction(GLOBAL_ACTION_BACK); "یک مرحله برگشت." }
            else -> "فرمان پشتیبانی نمی‌شود. نمونه‌ها: «بخوان»، «روی جستجو بزن»، «بنویس سلام»، «اسکرول پایین»."
        }
    }

    companion object {
        private var instance: WeakReference<PhonePilotAccessibilityService>? = null
        fun stop() { instance?.get()?.disableSelf() }
        fun performGlobalAction(action: Int) { instance?.get()?.performGlobalAction(action) }
        fun scroll(up: Boolean) {
            val service = instance?.get() ?: return
            val metrics = service.resources.displayMetrics
            val x = metrics.widthPixels / 2f
            val startY = if (up) metrics.heightPixels * 0.75f else metrics.heightPixels * 0.35f
            val endY = if (up) metrics.heightPixels * 0.35f else metrics.heightPixels * 0.75f
            val path = Path().apply { moveTo(x, startY); lineTo(x, endY) }
            val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 350)).build()
            service.dispatchGesture(gesture, null, null)
        }
        fun executeCommand(command: String): String =
            instance?.get()?.runCommand(command) ?: "سرویس کنترل فعال نیست؛ ابتدا دسترس‌پذیری PhonePilot را فعال کن."
    }
}
