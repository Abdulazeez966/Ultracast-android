package com.rheo.ultracast.rtc

import android.app.Application
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import com.rheo.ultracast.core.Json
import com.rheo.ultracast.core.num
import com.rheo.ultracast.core.str
import com.rheo.ultracast.service.PhoneAudio
import com.rheo.ultracast.service.UltraAccessibilityService
import org.webrtc.DataChannel
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.nio.ByteBuffer

/**
 * Call B: this phone's own screen on the laptop (contract: PHONE-SCREEN-PROTOCOL.md in the laptop project).
 * The phone offers, the laptop answers. Everything is called on the session's one worker thread ("post").
 * Android's own "Start recording or casting?" screen has already been accepted before start() is called.
 */
class PhoneShare(
    private val app: Application,
    private val factory: () -> PeerConnectionFactory,
    private val egl: () -> EglBase,
    private val signal: (Map<String, Any?>) -> Unit,        // sends one message to the laptop through the front desk
    private val post: (() -> Unit) -> Unit,
    private val onPhase: (phase: String, note: String) -> Unit,   // "starting" | "live" | "off"
    private val onLaptopActed: () -> Unit,
    private val signSdp: (type: String, sdp: String) -> String?,
    private val verifyHost: (type: String, sdp: String, mac: String?) -> Boolean,
    private val audioEnabled: () -> Boolean,
    private val onSound: (on: Boolean, note: String) -> Unit,
    // Menu commands that are not taps (turn the screen, dark screen, power): the session answers them, and the answer goes back over this same lane.
    private val onSideCommand: (Map<String, Any?>, (Map<String, Any?>) -> Unit) -> Boolean
) {
    private var adc: DataChannel? = null
    private var audio: PhoneAudio? = null
    private var pc: PeerConnection? = null
    private var capturer: ScreenCapturerAndroid? = null
    private var helper: SurfaceTextureHelper? = null
    private var source: VideoSource? = null
    private var track: VideoTrack? = null
    private var dc: DataChannel? = null
    private var remoteSet = false
    private val pendingIce = ArrayList<IceCandidate>()
    private var capW = 0
    private var capH = 0
    private var live = false
    private val main = Handler(Looper.getMainLooper())
    private val dm get() = app.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val listener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) { post { resize() } }
    }

    val active: Boolean get() = pc != null

    /** The real screen in pixels, for the way it is held right now. */
    @Suppress("DEPRECATION")
    private fun realSize(): Pair<Int, Int> {
        val m = DisplayMetrics()
        dm.getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m)
        return Pair(m.widthPixels.coerceAtLeast(1), m.heightPixels.coerceAtLeast(1))
    }

    /** The size of the picture we send: the real screen, shrunk so its long side is at most 1280 (keeps WiFi and the CPU calm). */
    private fun captureSize(): Pair<Int, Int> {
        val (w, h) = realSize()
        val s = Math.min(1.0, 1280.0 / Math.max(w, h))
        val cw = (Math.round(w * s).toInt() and 1.inv()).coerceAtLeast(2)
        val ch = (Math.round(h * s).toInt() and 1.inv()).coerceAtLeast(2)
        return Pair(cw, ch)
    }

    fun start(projectionData: Intent, attempt: Int = 0) {
        stop(false)
        onPhase("starting", "")
        ShareTrace.add("Starting the screen capture and the call to the laptop")
        try {
            val f = factory()
            val e = egl()
            var mine: ScreenCapturerAndroid? = null
            val cap = ScreenCapturerAndroid(projectionData, object : MediaProjection.Callback() {
                // Only the capture that THIS callback belongs to may end the share. A late "stopped" from an older capture used to kill the new one.
                override fun onStop() {
                    post {
                        if (capturer != null && capturer === mine) { ShareTrace.add("Android stopped the screen capture (projection onStop)"); ShareTrace.add("Phone at that moment: " + com.rheo.ultracast.service.ScreenAwake.describe(app)); stop(true) }
                        else ShareTrace.add("Ignored a late stop from an older capture")
                    }
                }
            })
            mine = cap
            val h = SurfaceTextureHelper.create("uc-capture", e.eglBaseContext)
            val src = f.createVideoSource(true)
            cap.initialize(h, app, src.capturerObserver)
            val (w, ht) = captureSize()
            capW = w; capH = ht
            cap.startCapture(w, ht, 24)
            ShareTrace.add("Screen capture started at " + w + " x " + ht); ShareTrace.add("Phone now: " + com.rheo.ultracast.service.ScreenAwake.describe(app))
            capturer = cap; helper = h; source = src
            val t = f.createVideoTrack("phone-screen", src)
            track = t

            val cfg = PeerConnection.RTCConfiguration(emptyList()).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            }
            val p = f.createPeerConnection(cfg, object : PeerConnection.Observer {
                override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
                override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) {
                    ShareTrace.add("Link to the laptop: " + s)
                    if (s == PeerConnection.IceConnectionState.FAILED || s == PeerConnection.IceConnectionState.CLOSED) {
                        post { if (active) { signal(mapOf("ctl" to "share-stopped")); stop(false) } }
                    }
                }
                override fun onIceConnectionReceivingChange(b: Boolean) {}
                override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {}
                override fun onIceCandidate(c: IceCandidate?) {
                    if (c == null) return
                    post { signal(mapOf("call" to "b", "candidate" to mapOf("candidate" to c.sdp, "sdpMid" to c.sdpMid, "sdpMLineIndex" to c.sdpMLineIndex))) }
                }
                override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
                override fun onAddStream(s: MediaStream?) {}
                override fun onRemoveStream(s: MediaStream?) {}
                override fun onDataChannel(d: DataChannel?) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(r: RtpReceiver?, s: Array<out MediaStream>?) {}
                override fun onTrack(t: RtpTransceiver?) {}
            })
            if (p == null) { fail("This phone could not start sharing."); return }
            pc = p
            remoteSet = false
            p.addTrack(t, listOf("phone"))
            val init = DataChannel.Init()
            init.ordered = true
            val ch = p.createDataChannel("pctl", init)
            dc = ch
            if (audioEnabled()) {
                // The phone's sound: its own lane that never waits for lost pieces (late sound is useless sound).
                val ai = DataChannel.Init()
                ai.ordered = false
                ai.maxRetransmits = 0
                adc = p.createDataChannel("paudio", ai)
            }
            ch.registerObserver(object : DataChannel.Observer {
                override fun onBufferedAmountChange(prev: Long) {}
                override fun onStateChange() {
                    val st = ch.state()
                    post {
                        if (dc !== ch) return@post
                        ShareTrace.add("Control lane: " + st)
                        if (st == DataChannel.State.OPEN) { live = true; startAudio(); sendHello(); onPhase("live", "") }
                        else if (st == DataChannel.State.CLOSED && live) { signal(mapOf("ctl" to "share-stopped")); stop(false) }
                    }
                }
                override fun onMessage(b: DataChannel.Buffer?) {
                    if (b == null || b.binary) return
                    val bytes = ByteArray(b.data.remaining())
                    if (bytes.size > 1024) return
                    b.data.get(bytes)
                    post { onPctl(String(bytes, Charsets.UTF_8)) }
                }
            })
            dm.registerDisplayListener(listener, main)

            p.createOffer(object : SimpleSdp() {
                override fun onCreateSuccess(d: SessionDescription?) {
                    if (d == null) return
                    p.setLocalDescription(object : SimpleSdp() {
                        override fun onSetSuccess() {
                            post {
                                if (pc !== p) return@post
                                val sig = signSdp("offer", d.description)
                                ShareTrace.add("Offer ready (" + d.description.length + " characters), " + (if (sig != null) "signed" else "NOT signed: no secret for this laptop") + ", sent to the laptop")
                                val msg = mutableMapOf<String, Any?>("call" to "b", "sdp" to mapOf("type" to "offer", "sdp" to d.description))
                                if (sig != null) msg["mac"] = sig
                                signal(msg)
                            }
                        }
                        override fun onSetFailure(e: String?) { post { fail("The screen link could not be set up.") } }
                    }, d)
                }
                override fun onCreateFailure(e: String?) { post { fail("The screen link could not be set up.") } }
            }, MediaConstraints())
        } catch (e: SecurityException) {
            ShareTrace.err("start sharing (try " + (attempt + 1) + ")", e)
            if (attempt < 2) {
                // Android sometimes needs a moment before it accepts the new service type. The permission is still good, so try again.
                stop(false)
                onPhase("starting", "")
                main.postDelayed({ post { start(projectionData, attempt + 1) } }, 500)
            } else fail("Android would not let UltraCast share the screen. Try again.")
        } catch (e: Exception) {
            ShareTrace.err("start sharing", e)
            fail("This phone could not start sharing its screen (" + e.javaClass.simpleName + ").")
        }
    }

    private fun fail(why: String) {
        ShareTrace.add("FAILED  " + why)
        signal(mapOf("ctl" to "share-denied"))
        stop(false)
        onPhase("off", why)
    }

    /** From the laptop's front desk: the answer and its candidates for call B. */
    fun onSignal(d: Map<String, Any?>) {
        val p = pc ?: return
        @Suppress("UNCHECKED_CAST")
        val sdp = d["sdp"] as? Map<String, Any?>
        if (sdp != null) {
            val text = sdp.str("sdp") ?: return
            ShareTrace.add("Laptop's answer arrived (" + text.length + " characters)")
            if (sdp.str("type") != "answer" || text.length > 60000 || remoteSet) { ShareTrace.add("Answer ignored (wrong type, too big or already set)"); return }
            if (!verifyHost("answer", text, d.str("mac"))) { post { fail("The laptop's screen answer was not signed, so UltraCast stopped.") }; return }
            p.setRemoteDescription(object : SimpleSdp() {
                override fun onSetSuccess() {
                    post {
                        if (pc !== p) return@post
                        remoteSet = true
                        ShareTrace.add("Answer accepted, waiting for the link to open")
                        for (ic in pendingIce) try { p.addIceCandidate(ic) } catch (e: Exception) { }
                        pendingIce.clear()
                    }
                }
                override fun onSetFailure(e: String?) { post { fail("The screen link could not be set up.") } }
            }, SessionDescription(SessionDescription.Type.ANSWER, text))
            return
        }
        @Suppress("UNCHECKED_CAST")
        val c = d["candidate"] as? Map<String, Any?> ?: return
        val line = c.str("candidate") ?: return
        if (line.length > 2000) return
        val ic = IceCandidate(c.str("sdpMid") ?: "0", (c.num("sdpMLineIndex") ?: 0.0).toInt(), line)
        if (!remoteSet) pendingIce.add(ic) else try { p.addIceCandidate(ic) } catch (e: Exception) { }
    }

    /** Starts sending this phone's sound, if it is switched on and Android allows it. Works with the screen capture's own permission. */
    private fun startAudio() {
        if (adc == null || audio?.running == true) return
        val cap = capturer ?: return
        val mp: MediaProjection? = try {
            // The screen-capture helper keeps the screen-recording permission in a private field; the sound capture needs the same one.
            val f = ScreenCapturerAndroid::class.java.getDeclaredField("mediaProjection")
            f.isAccessible = true
            f.get(cap) as? MediaProjection
        } catch (e: Exception) { null }
        if (mp == null) { onSound(false, "Could not reach Android's sound capture."); return }
        val a = PhoneAudio(app) { bytes -> sendAudio(bytes) }
        val why = a.start(mp)
        if (why == null) { audio = a; onSound(true, "") } else { adc?.let { try { it.close() } catch (e: Exception) { } }; adc = null; onSound(false, why) }
    }

    private fun sendAudio(bytes: ByteArray): Boolean {
        val c = adc ?: return false
        return try {
            if (c.state() != DataChannel.State.OPEN || c.bufferedAmount() > 262144) false
            else { c.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), true)); true }
        } catch (e: Exception) { false }
    }

    fun refreshHello() { if (live) sendHello() }

    private fun sendHello() {
        val (w, h) = realSize()
        val ctl = UltraAccessibilityService.instance != null
        val rot = com.rheo.ultracast.service.ScreenOrientation.canDo(app)
        send(mapOf("t" to "hello", "w" to w, "h" to h, "ctl" to ctl, "rot" to rot, "snd" to (audio?.running == true)))
    }

    private fun send(m: Map<String, Any?>) {
        val ch = dc ?: return
        try {
            if (ch.state() == DataChannel.State.OPEN) ch.send(DataChannel.Buffer(ByteBuffer.wrap(Json.stringify(m).toByteArray(Charsets.UTF_8)), false))
        } catch (e: Exception) { }
    }

    /** The phone was turned: send the new shape of the picture. */
    private fun resize() {
        val cap = capturer ?: return
        val (w, h) = captureSize()
        if (w == capW && h == capH) return
        capW = w; capH = h
        try { cap.changeCaptureFormat(w, h, 24) } catch (e: Exception) { }
        sendHello()
    }

    // ---------- commands from the laptop (only while we are live and Accessibility is on) ----------
    private fun frac(m: Map<String, Any?>, k: String): Float? {
        val v = m.num(k) ?: return null
        if (v.isNaN() || v.isInfinite()) return null
        return Math.min(1.0, Math.max(0.0, v)).toFloat()
    }

    private fun onPctl(text: String) {
        if (!live) return
        val m = Json.obj(text) ?: return
        val side = m.str("t")
        // Turning the screen and the dark screen do not need Accessibility; they work even when only this screen link is open.
        if (side == "rotate" || side == "awake" || side == "power-ask") { onSideCommand(m) { r -> send(r) }; return }
        val svc = UltraAccessibilityService.instance ?: return
        val (w, h) = realSize()
        when (m.str("t")) {
            "tap" -> { val x = frac(m, "x") ?: return; val y = frac(m, "y") ?: return; onLaptopActed(); svc.press(x * w, y * h, 50) }
            "long" -> { val x = frac(m, "x") ?: return; val y = frac(m, "y") ?: return; onLaptopActed(); svc.press(x * w, y * h, 700) }
            "swipe" -> {
                val x1 = frac(m, "x1") ?: return; val y1 = frac(m, "y1") ?: return
                val x2 = frac(m, "x2") ?: return; val y2 = frac(m, "y2") ?: return
                val ms = (m.num("ms") ?: 300.0).toLong().coerceIn(50, 3000)
                onLaptopActed(); svc.stroke(x1 * w, y1 * h, x2 * w, y2 * h, ms)
            }
            "nav" -> { val k = m.str("k") ?: return; onLaptopActed(); svc.nav(k) }
            "text" -> { val s = m.str("s") ?: return; if (s.length > 200) return; onLaptopActed(); svc.type(s) }
            "key" -> when (m.str("k")) {
                "Backspace" -> { onLaptopActed(); svc.backspace() }
                "Enter" -> { onLaptopActed(); svc.enter() }
                else -> {}
            }
            else -> {}
        }
    }

    /** Stop sharing. tell = also say so to the laptop. */
    fun stop(tell: Boolean) {
        if (tell && (pc != null || capturer != null)) signal(mapOf("ctl" to "share-stopped"))
        live = false
        try { audio?.stop() } catch (e: Exception) { }
        audio = null
        try { adc?.unregisterObserver(); adc?.close(); adc?.dispose() } catch (e: Exception) { }
        adc = null
        onSound(false, "")
        try { dm.unregisterDisplayListener(listener) } catch (e: Exception) { }
        try { dc?.unregisterObserver(); dc?.close(); dc?.dispose() } catch (e: Exception) { }
        dc = null
        try { pc?.close(); pc?.dispose() } catch (e: Exception) { }
        pc = null
        try { capturer?.stopCapture() } catch (e: Exception) { }
        try { capturer?.dispose() } catch (e: Exception) { }
        capturer = null
        try { track?.dispose() } catch (e: Exception) { }
        track = null
        try { source?.dispose() } catch (e: Exception) { }
        source = null
        try { helper?.dispose() } catch (e: Exception) { }
        helper = null
        remoteSet = false
        pendingIce.clear()
        onPhase("off", "")
    }
}
