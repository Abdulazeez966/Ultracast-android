package com.rheo.ultracast.service

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.rheo.ultracast.MainActivity
import com.rheo.ultracast.UltraSession
import com.rheo.ultracast.core.Pt
import com.rheo.ultracast.core.Viewport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/**
 * A small window that floats over every app and shows the laptop's screen. Drag it by the top strip, resize with - and +,
 * tap Control to use the laptop through it, tap the arrow to open UltraCast, tap x to close.
 * It needs "Display over other apps". Everything here runs on the main thread.
 */
class FloatingScreen(private val ctx: Context, private val session: UltraSession, private val onClosed: () -> Unit) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val dm = ctx.resources.displayMetrics
    private fun dp(v: Int) = (v * dm.density).toInt()

    private var root: LinearLayout? = null
    private var holder: FrameLayout? = null
    private var video: SurfaceViewRenderer? = null
    private var ctlBtn: TextView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var widthPx = dp(300)
    private val barH = dp(34)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var before = 0

    fun show() {
        if (root != null) return
        val cyan = Color.parseColor("#22D3EE")
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.background = GradientDrawable().apply { setColor(Color.BLACK); setStroke(dp(1), cyan); cornerRadius = dp(10).toFloat() }
        box.clipToOutline = true

        val bar = LinearLayout(ctx)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(Color.parseColor("#0C0D0E"))
        val title = label("UltraCast  (drag here)", cyan, 12)
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        val ctl = label("Control", cyan, 13)
        ctlBtn = ctl
        ctl.setOnClickListener { session.toggleControl() }
        bar.addView(ctl, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        bar.addView(button("-", cyan) { resize(0.8f) }, LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.MATCH_PARENT))
        bar.addView(button("+", cyan) { resize(1.25f) }, LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.MATCH_PARENT))
        bar.addView(button("↗", cyan) {
            try { ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) } catch (e: Exception) { }
        }, LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.MATCH_PARENT))
        bar.addView(button("×", Color.parseColor("#F87171")) { close() }, LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.MATCH_PARENT))
        box.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, barH))

        val frame = FrameLayout(ctx)
        frame.setBackgroundColor(Color.BLACK)
        val v = SurfaceViewRenderer(ctx)
        v.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        frame.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        v.setOnTouchListener { _, e -> forward(e) }
        video = v; holder = frame
        box.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Dragging the strip moves the window.
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
        title.setOnTouchListener { _, e ->
            val p = lp ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = p.x; oy = p.y }
                MotionEvent.ACTION_MOVE -> {
                    p.x = (ox + (e.rawX - sx)).toInt().coerceIn(0, Math.max(0, dm.widthPixels - dp(60)))
                    p.y = (oy + (e.rawY - sy)).toInt().coerceIn(0, Math.max(0, dm.heightPixels - dp(60)))
                    try { wm.updateViewLayout(box, p) } catch (x: Exception) { }
                }
            }
            true
        }

        val p = WindowManager.LayoutParams(
            widthPx, barH + dp(170), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        p.x = dp(16); p.y = dp(120)
        lp = p
        root = box
        try { wm.addView(box, p) } catch (e: Exception) { root = null; onClosed(); return }
        session.attachFloatRenderer(v)
        relayout()
        scope.launch { session.video.collect { relayout() } }
        scope.launch { session.control.collect { ctlBtn?.text = if (it.state == "on") "Release" else "Control" } }
        scope.launch { session.conn.collect { if (it.phase != com.rheo.ultracast.Phase.CONNECTED) close() } }
    }

    private fun label(t: String, color: Int, sp: Int) = TextView(ctx).apply {
        text = t; setTextColor(color); textSize = sp.toFloat(); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(8), 0)
    }

    private fun button(t: String, color: Int, onClick: () -> Unit) = TextView(ctx).apply {
        text = t; setTextColor(color); textSize = 18f; gravity = Gravity.CENTER; setOnClickListener { onClick() }
    }

    private fun resize(f: Float) {
        widthPx = (widthPx * f).toInt().coerceIn(dp(160), Math.min(dm.widthPixels, dp(900)))
        relayout()
    }

    private fun relayout() {
        val box = root ?: return
        val p = lp ?: return
        val v = session.video.value
        val aspect = if (v.width > 0 && v.height > 0) v.height.toFloat() / v.width else 0.5625f
        val vw = widthPx
        val vh = Math.min((vw * aspect).toInt(), dm.heightPixels - dp(120)).coerceAtLeast(dp(60))
        val fitW = if (v.width > 0 && v.height > 0) Math.min(vw, (vh / aspect).toInt()) else vw
        p.width = fitW
        p.height = barH + vh
        try { wm.updateViewLayout(box, p) } catch (e: Exception) { }
        session.setViewport(Viewport(0.0, 0.0, fitW.toDouble(), vh.toDouble(), v.width.toDouble(), v.height.toDouble()))
    }

    /** Fingers on the little picture become touches on the laptop, only while Control is on. */
    private fun forward(e: MotionEvent): Boolean {
        if (session.control.value.state != "on") return true
        val up = e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL
        val lifted = if (e.actionMasked == MotionEvent.ACTION_POINTER_UP) e.actionIndex else -1
        val pts = ArrayList<Pt>()
        if (!up) for (i in 0 until e.pointerCount) if (i != lifted) pts.add(Pt(e.getX(i).toDouble(), e.getY(i).toDouble()))
        val now = System.currentTimeMillis()
        if (pts.size > before) session.touchDown(pts, now)
        else if (pts.size < before) session.touchUp(pts.size, now)
        else if (pts.isNotEmpty()) session.touchMove(pts, now)
        before = pts.size
        session.noteActivity()
        return true
    }

    fun close() {
        val box = root ?: return
        root = null
        scope.cancel()
        try { session.attachFloatRenderer(null) } catch (e: Exception) { }
        try { wm.removeView(box) } catch (e: Exception) { }
        video = null; holder = null; lp = null
        onClosed()
    }
}
