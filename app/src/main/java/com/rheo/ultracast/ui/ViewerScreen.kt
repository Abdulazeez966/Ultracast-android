package com.rheo.ultracast.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.rheo.ultracast.UltraSession
import com.rheo.ultracast.core.Pt
import com.rheo.ultracast.core.Viewport
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/** The laptop's screen, full screen, with a slim bar on top. Touches are sent to the laptop only while control is on. */
@Composable
fun ViewerScreen(session: UltraSession, onBack: () -> Unit, onPickFiles: () -> Unit) {
    val uc = LocalUC.current
    val video by session.video.collectAsState()
    val control by session.control.collectAsState()
    val settings by session.settings.collectAsState()
    val controlOn = control.state == "on"
    val controlOnNow by rememberUpdatedState(controlOn)

    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var kbOn by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue(session.typingFresh(), TextRange(1))) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    // Zoom and pan of the picture on this phone (the laptop is not told). Only while looking, or after tapping "Zoom view".
    var zoom by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var zoomMode by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var powerOpen by remember { mutableStateOf(false) }
    val floating by session.floating.collectAsState()
    val cover by session.laptopCover.collectAsState()
    val laptopLocked by session.laptopLocked.collectAsState()
    val viewing = !controlOn || zoomMode
    val viewingNow by rememberUpdatedState(viewing)

    BackHandler { onBack() }

    // The laptop's screen is wide, so the phone turns sideways by itself. The button goes back to upright.
    val ctx = LocalContext.current
    val activity = remember(ctx) { findActivity(ctx) }
    var sideways by remember { mutableStateOf(true) }
    DisposableEffect(sideways) {
        activity?.requestedOrientation = if (sideways) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose { }
    }
    DisposableEffect(Unit) {
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    // Full screen: the status and navigation bars slide away (swipe from the edge to bring them back for a moment).
    DisposableEffect(activity) {
        val w = activity?.window
        val c = if (w != null) WindowInsetsControllerCompat(w, w.decorView) else null
        if (w != null && c != null) {
            WindowCompat.setDecorFitsSystemWindows(w, false)
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (w != null && c != null) {
                c.show(WindowInsetsCompat.Type.systemBars())
                WindowCompat.setDecorFitsSystemWindows(w, true)
            }
        }
    }
    /** The picture's size when it is fitted inside the box (before zooming). */
    fun fit(): Pair<Float, Float> {
        val bw = boxSize.width.toFloat(); val bh = boxSize.height.toFloat()
        if (video.width <= 0 || video.height <= 0 || bw <= 0f || bh <= 0f) return Pair(bw, bh)
        val sc = Math.min(bw / video.width, bh / video.height)
        return Pair(video.width * sc, video.height * sc)
    }

    // Controlling needs the plain, unzoomed picture (the touch mapping assumes it), so zoom resets when control starts or stops.
    LaunchedEffect(controlOn) { zoomMode = false; zoom = 1f; pan = Offset.Zero }

    // Tell the touch helper where the picture is (the picture view and the touch layer have the same size).
    LaunchedEffect(boxSize, video.width, video.height) {
        session.setViewport(Viewport(0.0, 0.0, boxSize.width.toDouble(), boxSize.height.toDouble(), video.width.toDouble(), video.height.toDouble()))
    }

    // Long-press detection needs a clock tick while control is on.
    LaunchedEffect(controlOn) {
        if (controlOn) {
            while (true) {
                session.touchTick(System.currentTimeMillis())
                delay(50)
            }
        } else {
            session.touchCancel()
        }
    }

    // The keyboard only makes sense while controlling.
    LaunchedEffect(controlOn) {
        if (!controlOn) {
            kbOn = false
            focusManager.clearFocus()
        }
    }

    DisposableEffect(Unit) {
        onDispose { session.attachRenderer(null) }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // ----- the picture and the touch layer -----
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onSizeChanged { boxSize = it }
        ) {
            // The picture view must be exactly the picture's shape (times the zoom), or WebRTC crops it to fill the view.
            // A plain Android frame holds it, so the part that is zoomed out of sight is clipped away.
            AndroidView(
                factory = { ctx ->
                    val frame = FrameLayout(ctx)
                    val v = SurfaceViewRenderer(ctx)
                    v.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                    frame.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
                    session.attachRenderer(v)
                    frame
                },
                update = { frame ->
                    val v = frame.getChildAt(0)
                    val (fw, fh) = fit()
                    val w = (fw * zoom).toInt().coerceAtLeast(1)
                    val h = (fh * zoom).toInt().coerceAtLeast(1)
                    val lp = v.layoutParams as FrameLayout.LayoutParams
                    if (lp.width != w || lp.height != h) {
                        lp.width = w; lp.height = h; lp.gravity = Gravity.CENTER
                        v.layoutParams = lp
                    }
                    v.translationX = pan.x
                    v.translationY = pan.y
                },
                modifier = Modifier.fillMaxSize()
            )

            // Transparent layer on top that turns fingers into messages (only while control is on).
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(viewing) {
                        if (viewingNow) {
                            // Looking: pinch to zoom, drag to move around, double tap to go back to the whole picture.
                            detectTransformGestures { _, panChange, zoomChange, _ ->
                                val nz = (zoom * zoomChange).coerceIn(1f, 6f)
                                val (fw, fh) = fit()
                                val mx = Math.max(0f, (fw * nz - boxSize.width) / 2f)
                                val my = Math.max(0f, (fh * nz - boxSize.height) / 2f)
                                zoom = nz
                                pan = Offset((pan.x + panChange.x).coerceIn(-mx, mx), (pan.y + panChange.y).coerceIn(-my, my))
                            }
                        } else {
                            awaitPointerEventScope {
                                var before = 0
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pts = event.changes.filter { it.pressed }.map { Pt(it.position.x.toDouble(), it.position.y.toDouble()) }
                                    val now = System.currentTimeMillis()
                                    if (controlOnNow) {
                                        if (pts.size > before) session.touchDown(pts, now)
                                        else if (pts.size < before) session.touchUp(pts.size, now)
                                        else if (pts.isNotEmpty()) session.touchMove(pts, now)
                                        event.changes.forEach { it.consume() }
                                    }
                                    before = pts.size
                                }
                            }
                        }
                    }
                    .pointerInput(viewing) {
                        if (viewingNow) detectTapGestures(onDoubleTap = { zoom = 1f; pan = Offset.Zero })
                    }
            )

            if (!video.hasVideo) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    T("Waiting for the laptop to share its screen.", 16, uc.muted, align = TextAlign.Center, modifier = Modifier.padding(24.dp))
                }
            }

            // The hidden box the phone keyboard types into (see core/Typing.kt).
            BasicTextField(
                value = field,
                onValueChange = { nv ->
                    val composing = nv.composition != null
                    val reset = session.typingChanged(nv.text, composing)
                    field = if (reset) {
                        val t = session.typingFresh()
                        TextFieldValue(t, TextRange(t.length))
                    } else nv
                },
                modifier = Modifier
                    .size(1.dp)
                    .alpha(0f)
                    .onFocusChanged { kbOn = it.isFocused }
                    .focusRequester(focus),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { session.typingEnter() })
            )
        }

        // ----- the menu: a small black square with three cyan lines, top right -----
        if (control.note.isNotEmpty()) {
            Muted(control.note, 13, Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 14.dp, end = 64.dp))
        }
        if (laptopLocked) {
            Muted("The laptop is locked. Unlock it on the laptop itself.", 13, Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 20.dp))
        }
        if (menuOpen) {
            val entries = ArrayList<MenuEntry>()
            // Grouped, and only what can work right now is shown.
            entries.add(MenuEntry("Control", header = true))
            entries.add(MenuEntry(
                when (control.state) { "on" -> "Release control"; "asking" -> "Asking the laptop..."; else -> "Take control" },
                enabled = control.state != "asking" && (controlOn || video.laneReady)
            ) { session.toggleControl() })
            if (controlOn) {
                entries.add(MenuEntry(if (kbOn) "Hide keyboard" else "Keyboard") { if (kbOn) focusManager.clearFocus() else focus.requestFocus() })
                entries.add(MenuEntry(if (zoomMode) "Back to control" else "Zoom view") { zoomMode = !zoomMode; zoom = 1f; pan = Offset.Zero; session.touchCancel() })
                entries.add(MenuEntry(if (settings.touchMode == "pad") "Switch to direct touch" else "Switch to trackpad") {
                    val next = if (settings.touchMode == "pad") "touch" else "pad"
                    session.setTouchMode(next)
                    session.updateSettings(settings.copy(touchMode = next))
                })
            }
            entries.add(MenuEntry("View", header = true))
            entries.add(MenuEntry(if (sideways) "Turn upright" else "Turn sideways") { sideways = !sideways })
            if (video.hasSound) entries.add(MenuEntry(if (video.muted) "Sound on" else "Sound off") { session.setMuted(!video.muted) })
            entries.add(MenuEntry(if (floating) "Close floating window" else "Float over other apps") { toggleFloat(ctx, session, floating) })
            if (video.laneReady) {
                entries.add(MenuEntry("Send", header = true))
                entries.add(MenuEntry("Send files") { onPickFiles() })
                entries.add(MenuEntry("Send my clipboard to the laptop") { session.sendClipboardNow() })
                entries.add(MenuEntry("Laptop", header = true))
                if (controlOn || cover) entries.add(MenuEntry(if (cover) "Show laptop screen" else "Hide laptop screen (black cover)") { session.setLaptopCover(!cover) })
                entries.add(MenuEntry("Laptop power...") { powerOpen = true })
            }
            entries.add(MenuEntry("Close laptop screen") { onBack() })
            DropMenu(entries, { menuOpen = false }, Modifier.align(Alignment.TopEnd).padding(top = 58.dp, end = 10.dp))
        }
        Burger({ menuOpen = !menuOpen }, Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp))
        if (powerOpen) PowerDialog(session) { powerOpen = false }
    }
}
