package ir.phonepilot.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import java.lang.ref.WeakReference

class PhonePilotAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { instance = WeakReference(this) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* Events are not read, stored, or transmitted. */ }
    override fun onInterrupt() { }

    override fun onDestroy() {
        if (instance?.get() === this) instance = null
        super.onDestroy()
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
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 350))
                .build()
            service.dispatchGesture(gesture, null, null)
        }
    }
}
