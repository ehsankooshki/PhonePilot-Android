package ir.phonepilot.app

/** App-agnostic UI operations executed only during an explicitly authorized session. */
sealed interface PhoneAction {
    data class Tap(val x: Float, val y: Float) : PhoneAction
    data class Swipe(val fromX: Float, val fromY: Float, val toX: Float, val toY: Float, val durationMs: Long = 350) : PhoneAction
    data class TypeText(val text: String) : PhoneAction
    data class ClickText(val text: String) : PhoneAction
    data object Back : PhoneAction
    data object Home : PhoneAction
    data class LaunchApp(val packageName: String) : PhoneAction
}