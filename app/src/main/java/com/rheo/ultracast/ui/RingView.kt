package com.rheo.ultracast.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The wavy connection ring: three wavy circles. The faster the link, the taller the waves. */
@Composable
fun RingView(mbps: Double, active: Boolean, modifier: Modifier = Modifier) {
    val uc = LocalUC.current
    val transition = rememberInfiniteTransition(label = "ring")
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Guide motion.md: respect "Remove animations" (Android's animation scale set to 0): draw the ring still.
    val still = androidx.compose.runtime.remember { try { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f } catch (e: Exception) { false } }
    val animated by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 6000, easing = LinearEasing), repeatMode = RepeatMode.Restart),
        label = "phase"
    )
    val phase = if (still) 0f else animated
    val color = uc.accent
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f - 16f * density
        val amp = if (active) (3f + min(9f, (mbps / 12.0).toFloat())) * density else 0f
        val steps = 180
        for (k in 0..2) {
            val path = Path()
            for (i in 0..steps) {
                val a = i.toFloat() / steps.toFloat() * (2.0 * PI).toFloat()
                val wave = sin(a * (5 + k * 2) + phase * (k + 1)) * amp * (1f - k * 0.25f)
                val rr = r - k * 7f * density + wave
                val x = cx + cos(a) * rr
                val y = cy + sin(a) * rr
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(
                path = path,
                color = color,
                alpha = if (active) 0.9f - k * 0.3f else 0.25f,
                style = Stroke(width = (2f - k * 0.4f) * density)
            )
        }
    }
}
