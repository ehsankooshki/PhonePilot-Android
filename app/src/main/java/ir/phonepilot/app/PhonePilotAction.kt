package ir.phonepilot.app

/** Typed, app-agnostic actions accepted by the PhonePilot device-control layer. */
sealed interface PhoneAction {
    data class Tap(val x: Float, val y: Float) : PhoneAction
    data class Swipe(val startX: Float, val startY: Float, val endX: Float, val endY: Float, val durationMs: Long = 350L) : PhoneAction
    data class TapText(val text: String) : PhoneAction
    data class TypeText(val text: String) : PhoneAction
    data class LaunchApp(val packageName: String) : PhoneAction
    data object Back : PhoneAction
    data object Home : PhoneAction
    data object ScrollForward : PhoneAction
    data object ScrollBackward : PhoneAction
}

data class PhoneActionResult(val success: Boolean, val message: String)