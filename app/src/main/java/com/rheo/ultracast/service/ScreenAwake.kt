package com.rheo.ultracast.service

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.WindowManager

/**
 * Keeps the phone usable from the laptop when its screen would go dark.
 * - stay awake: a "screen bright" wake lock keeps the screen from timing out while the laptop is connected.
 * - dark: the screen stays on but at the lowest brightness, so it looks almost off. A 1-pixel invisible window asks Android for
 *   brightness 0. Nothing black is drawn on top, so the laptop still gets the real picture.
 * - wake: lights the screen for a few seconds if it went off anyway.
 * - watch: tells us when the phone is locked or unlocked, so the laptop can say so. No PIN is ever read, stored or typed by us.
 * It does not (and cannot) unlock a locked phone.
 */
object ScreenAwake {
    private val main = Handler(Looper.getMainLooper())
    private var lock: PowerManager.WakeLock? = null
    private var dimView: View? = null
    private var receiver: BroadcastReceiver? = null

    val dimActive: Boolean get() = dimView != null

    /** True when the screen is off or the lock screen is showing. */
    fun offOrLocked(ctx: Context): Boolean = try {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        !pm.isInteractive || km.isKeyguardLocked
    } catch (e: Exception) { false }

    /** One plain line for the diary: the phone, its Android, and what its screen is doing right now. */
    fun describe(ctx: Context): String = try {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        android.os.Build.MODEL + ", Android " + android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT + "), screen " +
            (if (pm.isInteractive) "on" else "OFF") + ", " + (if (km.isKeyguardLocked) "LOCKED" else "unlocked") +
            ", black-out " + (if (dimActive) "on" else "off") + ", turn lock " + (if (ScreenOrientation.active) "on" else "off")
    } catch (e: Exception) { "state unknown" }

    fun canDim(ctx: Context): Boolean = try { Settings.canDrawOverlays(ctx) } catch (e: Exception) { false }

    @Suppress("DEPRECATION")
    fun stayAwake(ctx: Context, on: Boolean) {
        main.post {
            try {
                if (on) {
                    if (lock == null) {
                        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
                        lock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "UltraCast:awake").apply { setReferenceCounted(false) }
                    }
                    lock?.acquire(12 * 60 * 60 * 1000L)
                } else {
                    lock?.let { if (it.isHeld) it.release() }
                }
            } catch (e: Exception) { }
        }
    }

    @Suppress("DEPRECATION")
    fun wake(ctx: Context) {
        main.post {
            try {
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
                val w = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "UltraCast:wake")
                w.acquire(5000L)
            } catch (e: Exception) { }
        }
    }

    /** done(null) = worked, otherwise the reason in plain words. */
    fun dim(ctx: Context, on: Boolean, done: (String?) -> Unit) {
        main.post {
            try {
                val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                removeDim(wm)
                if (!on) { done(null); return@post }
                if (!canDim(ctx)) { done("On the phone, allow \"Display over other apps\" for UltraCast (Settings > Rotate and float)."); return@post }
                val v = View(ctx)
                val lp = WindowManager.LayoutParams(
                    1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    PixelFormat.TRANSLUCENT
                )
                lp.screenBrightness = 0f
                wm.addView(v, lp)
                dimView = v
                done(null)
            } catch (e: Exception) { done("Android would not dim the screen.") }
        }
    }

    fun undim(ctx: Context) {
        main.post { try { removeDim(ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager) } catch (e: Exception) { } }
    }

    private fun removeDim(wm: WindowManager) {
        val v = dimView ?: return
        dimView = null
        try { wm.removeView(v) } catch (e: Exception) { }
    }

    /** Calls cb(true) when the phone locks, cb(false) when it is unlocked. */
    fun watch(ctx: Context, cb: (Boolean) -> Unit) {
        main.post {
            if (receiver != null) return@post
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    when (i.action) {
                        Intent.ACTION_SCREEN_OFF -> cb(true)
                        Intent.ACTION_USER_PRESENT -> cb(false)
                    }
                }
            }
            try {
                ctx.registerReceiver(r, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT) })
                receiver = r
            } catch (e: Exception) { }
        }
    }

    /** Back to normal: release everything (used when the link ends). */
    fun clear(ctx: Context) {
        stayAwake(ctx, false)
        undim(ctx)
        main.post {
            try { receiver?.let { ctx.unregisterReceiver(it) } } catch (e: Exception) { }
            receiver = null
        }
    }
}
