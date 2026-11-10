package com.rheo.ultracast.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * The hands. Android only lets an app tap, swipe and type on the phone for someone else if the owner turns this on
 * in Settings > Accessibility. It does nothing by itself: the sharing code calls it when the trusted laptop sends a command.
 */
class UltraAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    /** A tap (ms short) or a long press (ms long) at a place, in screen pixels. */
    fun press(x: Float, y: Float, ms: Long) = stroke(x, y, x, y, ms)

    /** A finger drawn from one place to another over ms milliseconds. Used for swipes, drags and scrolling. */
    fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) {
        try {
            val path = Path()
            path.moveTo(x1, y1)
            if (x1 != x2 || y1 != y2) path.lineTo(x2, y2)
            val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms.coerceIn(20, 3000))).build()
            dispatchGesture(g, null, null)
        } catch (e: Exception) { }
    }

    fun nav(k: String) {
        val a = when (k) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return
        }
        try { performGlobalAction(a) } catch (e: Exception) { }
    }

    /** Lock the screen (Android 9 and up). */
    fun lockScreen(): Boolean = try { Build.VERSION.SDK_INT >= 28 && performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) } catch (e: Exception) { false }

    /** Open Android's own power menu (Android 12 and up). The person still picks Power off or Restart there. */
    fun powerMenu(): Boolean = try { Build.VERSION.SDK_INT >= 31 && performGlobalAction(GLOBAL_ACTION_POWER_DIALOG) } catch (e: Exception) { false }

    private fun field(): AccessibilityNodeInfo? {
        val n = try { rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } catch (e: Exception) { null }
        if (n == null || n.isPassword) return null   // never type into password boxes
        return n
    }

    private fun setText(n: AccessibilityNodeInfo, text: String) {
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    private fun current(n: AccessibilityNodeInfo): String = if (n.isShowingHintText) "" else (n.text?.toString() ?: "")

    fun type(s: String) {
        val n = field() ?: return
        try { setText(n, current(n) + s) } catch (e: Exception) { }
    }

    fun backspace() {
        val n = field() ?: return
        try { setText(n, current(n).dropLast(1)) } catch (e: Exception) { }
    }

    fun enter() {
        val n = field() ?: return
        try {
            if (Build.VERSION.SDK_INT >= 30) n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        } catch (e: Exception) { }
    }

    companion object {
        @Volatile var instance: UltraAccessibilityService? = null
    }
}
