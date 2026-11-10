package com.rheo.ultracast.service

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager

/**
 * Turns the whole phone screen sideways (or upright) when the laptop asks.
 * How: a 1-pixel invisible window that cannot be touched is laid over everything and asks Android for a fixed
 * orientation; Android rotates the whole screen to match while that window exists. It needs "Display over other apps".
 */
object ScreenOrientation {
    private val main = Handler(Looper.getMainLooper())
    private var holder: View? = null

    fun canDo(ctx: Context): Boolean = try { Settings.canDrawOverlays(ctx) } catch (e: Exception) { false }

    /** mode: "landscape", "portrait" or "auto" (let the phone decide again). done(null) = worked, otherwise the reason in plain words. */
    fun apply(ctx: Context, mode: String, done: (String?) -> Unit) {
        main.post {
            try {
                val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                removeNow(wm)
                if (mode == "auto") { done(null); return@post }
                if (mode != "landscape" && mode != "portrait") { done("Unknown turn"); return@post }
                if (!canDo(ctx)) { done("On the phone, allow \"Display over other apps\" for UltraCast (Settings > Rotate and float)."); return@post }
                val v = View(ctx)
                val lp = WindowManager.LayoutParams(
                    1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT
                )
                lp.screenOrientation = if (mode == "landscape") ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                wm.addView(v, lp)
                holder = v
                done(null)
            } catch (e: Exception) { done("Android would not turn the screen.") }
        }
    }

    /** Give the turning back to the phone (used when the link ends). */
    fun clear(ctx: Context) {
        main.post { try { removeNow(ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager) } catch (e: Exception) { } }
    }

    private fun removeNow(wm: WindowManager) {
        val v = holder ?: return
        holder = null
        try { wm.removeView(v) } catch (e: Exception) { }
    }
}
