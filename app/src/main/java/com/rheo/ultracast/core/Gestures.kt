package com.rheo.ultracast.core

data class Pt(val x: Double, val y: Double)

/** Where the laptop picture sits on the phone screen (in screen pixels) and how big the picture really is. */
data class Viewport(val left: Double, val top: Double, val width: Double, val height: Double, val videoW: Double, val videoH: Double)

/**
 * Turns fingers into laptop mouse messages, the same way the phone web page does:
 * one tap = click, long press = right-click, one finger drag = drag, two fingers = scroll or pinch-zoom.
 * mode "touch": the pointer jumps to where the finger is. mode "pad": the finger moves the pointer like a trackpad.
 * The screen calls down/move/up with the fingers' positions, and tick() about every 50 ms (for the long press).
 */
class Gestures(private val out: (Map<String, Any?>) -> Unit, private val vibrate: () -> Unit = {}) {
    var mode: String = "touch"
    var viewport: Viewport = Viewport(0.0, 0.0, 1.0, 1.0, 1.0, 1.0)

    private class G(val kind: String) {
        var sx = 0.0; var sy = 0.0; var lx = 0.0; var ly = 0.0
        var moved = false; var dragging = false; var long = false
        var d0 = 0.0; var ld = 0.0; var mx = 0.0; var my = 0.0
        var how: String? = null
        var acc = 0.0
    }

    private class N(val x: Double, val y: Double, val w: Double, val h: Double)

    private var g: G? = null
    private var cx = 0.5
    private var cy = 0.5
    private var longAt = -1L

    private fun norm(x: Double, y: Double): N {
        val v = viewport
        val vw = if (v.videoW > 0) v.videoW else 1.0
        val vh = if (v.videoH > 0) v.videoH else 1.0
        val sc = Math.min(v.width / vw, v.height / vh)
        val w = vw * sc
        val h = vh * sc
        val ox = v.left + (v.width - w) / 2
        val oy = v.top + (v.height - h) / 2
        val nx = if (w > 0) (x - ox) / w else 0.0
        val ny = if (h > 0) (y - oy) / h else 0.0
        return N(Math.min(1.0, Math.max(0.0, nx)), Math.min(1.0, Math.max(0.0, ny)), w, h)
    }

    private fun dist(a: Pt, b: Pt) = Math.hypot(a.x - b.x, a.y - b.y)
    private fun mid(a: Pt, b: Pt) = Pt((a.x + b.x) / 2, (a.y + b.y) / 2)
    private fun move(x: Double, y: Double) = out(mapOf("t" to "m", "x" to x, "y" to y))

    /** A finger went down. pts = every finger now touching. */
    fun down(pts: List<Pt>, now: Long) {
        when (pts.size) {
            1 -> {
                val p = norm(pts[0].x, pts[0].y)
                val gg = G("one")
                gg.sx = pts[0].x; gg.sy = pts[0].y; gg.lx = pts[0].x; gg.ly = pts[0].y
                g = gg
                if (mode == "touch") { cx = p.x; cy = p.y; move(p.x, p.y) }
                longAt = now + 500
            }
            2 -> {
                longAt = -1
                if (g?.dragging == true) out(mapOf("t" to "u", "b" to "l"))
                val m = mid(pts[0], pts[1])
                val gg = G("two")
                gg.d0 = dist(pts[0], pts[1]); gg.ld = gg.d0
                gg.mx = m.x; gg.my = m.y; gg.lx = m.x; gg.ly = m.y
                g = gg
            }
            else -> { cancel(); g = G("none") }
        }
    }

    fun move(pts: List<Pt>, now: Long) {
        val gg = g ?: return
        if (gg.kind == "one" && pts.size == 1) {
            val x = pts[0].x
            val y = pts[0].y
            if (!gg.moved && Math.hypot(x - gg.sx, y - gg.sy) > 10) {
                gg.moved = true
                longAt = -1
                if (mode == "touch") { gg.dragging = true; out(mapOf("t" to "d", "b" to "l")) }
            }
            if (gg.moved && !gg.long) {
                if (mode == "touch") {
                    val p = norm(x, y); cx = p.x; cy = p.y; move(p.x, p.y)
                } else {
                    val n = norm(x, y)
                    cx = Math.min(1.0, Math.max(0.0, cx + (x - gg.lx) / n.w * 1.6))
                    cy = Math.min(1.0, Math.max(0.0, cy + (y - gg.ly) / n.h * 1.6))
                    move(cx, cy)
                }
            }
            gg.lx = x; gg.ly = y
        } else if (gg.kind == "two" && pts.size == 2) {
            val d = dist(pts[0], pts[1])
            val m = mid(pts[0], pts[1])
            if (gg.how == null) {
                if (Math.abs(d - gg.d0) > 28) gg.how = "pinch"
                else if (Math.hypot(m.x - gg.mx, m.y - gg.my) > 12) gg.how = "scroll"
            }
            if (gg.how == "scroll") {
                val dx = m.x - gg.lx
                val dy = m.y - gg.ly
                if (dx != 0.0 || dy != 0.0) out(mapOf("t" to "w", "dx" to dx, "dy" to dy))
            } else if (gg.how == "pinch") {
                gg.acc += (d - gg.ld) / 70
                if (Math.abs(gg.acc) >= 1) {
                    val k = gg.acc.toInt()
                    gg.acc -= k
                    out(mapOf("t" to "z", "dz" to k))
                }
            }
            gg.ld = d; gg.lx = m.x; gg.ly = m.y
        }
    }

    /** A finger lifted. remaining = how many fingers are still touching. */
    fun up(remaining: Int, now: Long) {
        val gg = g ?: return
        longAt = -1
        if (gg.kind == "one" && remaining == 0) {
            if (gg.dragging) out(mapOf("t" to "u", "b" to "l"))
            else if (!gg.moved && !gg.long) out(mapOf("t" to "c", "b" to "l"))
            g = null
        } else if (remaining == 0) {
            g = null
        } else if (gg.kind == "two" && remaining < 2) {
            g = G("none")
        }
    }

    /** The system took the touch away (a call came in, etc.). */
    fun cancel() {
        longAt = -1
        if (g?.dragging == true) out(mapOf("t" to "u", "b" to "l"))
        g = null
    }

    fun tick(now: Long) {
        if (longAt >= 0 && now >= longAt) {
            longAt = -1
            val gg = g
            if (gg != null && gg.kind == "one" && !gg.moved) {
                gg.long = true
                out(mapOf("t" to "c", "b" to "r"))
                vibrate()
            }
        }
    }
}
