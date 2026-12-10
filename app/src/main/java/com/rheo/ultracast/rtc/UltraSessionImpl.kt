package com.rheo.ultracast.rtc

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.rheo.ultracast.service.FloatingScreen
import com.rheo.ultracast.service.ScreenAwake
import com.rheo.ultracast.service.ScreenOrientation
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import com.rheo.ultracast.AppSettings
import com.rheo.ultracast.AskFile
import com.rheo.ultracast.HistItem
import com.rheo.ultracast.ConnState
import com.rheo.ultracast.ControlUi
import com.rheo.ultracast.Phase
import com.rheo.ultracast.SeenLaptop
import com.rheo.ultracast.ShareUi
import com.rheo.ultracast.TrustedLaptop
import com.rheo.ultracast.UltraSession
import com.rheo.ultracast.VideoState
import com.rheo.ultracast.core.ControlState
import com.rheo.ultracast.core.Entry
import com.rheo.ultracast.core.Gestures
import com.rheo.ultracast.core.Handshake
import com.rheo.ultracast.core.HandshakeMode
import com.rheo.ultracast.core.Json
import com.rheo.ultracast.core.Lane
import com.rheo.ultracast.core.Pt
import com.rheo.ultracast.core.Sas
import com.rheo.ultracast.core.TransferEngine
import com.rheo.ultracast.core.Typing
import com.rheo.ultracast.core.Viewport
import com.rheo.ultracast.core.num
import com.rheo.ultracast.core.str
import com.rheo.ultracast.files.PhoneSink
import com.rheo.ultracast.files.UriSource
import com.rheo.ultracast.net.Discovery
import com.rheo.ultracast.net.Signal
import com.rheo.ultracast.service.UltraAccessibilityService
import com.rheo.ultracast.service.UltraService
import com.rheo.ultracast.store.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStatsReport
import org.webrtc.RendererCommon
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The phone's side of UltraCast for APK 1: find a laptop, add it or reconnect to it, watch its screen, control it,
 * and send files. All the thinking happens on ONE worker thread ("exec"), so nothing can trip over itself;
 * the screens only read the flows and call the small functions of UltraSession.
 */
class UltraSessionImpl(private val app: Application) : UltraSession {

    // ---------- what the screens see ----------
    private val discovery = Discovery(app)
    private val store = Store(app)
    private val trustedFlow = MutableStateFlow<List<TrustedLaptop>>(emptyList())
    private val connFlow = MutableStateFlow(ConnState())
    private val videoFlow = MutableStateFlow(VideoState())
    private val controlFlow = MutableStateFlow(ControlUi())
    private val shareFlow = MutableStateFlow(ShareUi())
    private val filesFlow = MutableStateFlow<List<Entry>>(emptyList())
    private val askFileFlow = MutableStateFlow<AskFile?>(null)
    private val askShareFlow = MutableStateFlow(false)
    private val askSameFlow = MutableStateFlow<String?>(null)
    private val historyFlow = MutableStateFlow<List<HistItem>>(emptyList())
    private var sameFuture: CompletableFuture<String>? = null
    private val settingsFlow = MutableStateFlow(store.settings())
    private val noteFlow = MutableSharedFlow<String>(extraBufferCapacity = 8)

    override val laptops: StateFlow<List<SeenLaptop>> = discovery.laptops
    override val trusted: StateFlow<List<TrustedLaptop>> = trustedFlow
    override val conn: StateFlow<ConnState> = connFlow
    override val video: StateFlow<VideoState> = videoFlow
    override val control: StateFlow<ControlUi> = controlFlow
    override val share: StateFlow<ShareUi> = shareFlow
    override val files: StateFlow<List<Entry>> = filesFlow
    override val askFile: StateFlow<AskFile?> = askFileFlow
    override val askShare: StateFlow<Boolean> = askShareFlow
    override val askSame: StateFlow<String?> = askSameFlow
    override val history: StateFlow<List<HistItem>> = historyFlow
    override val settings: StateFlow<AppSettings> = settingsFlow
    override val messages: Flow<String> = noteFlow.asSharedFlow()
    private val saveFlow = MutableSharedFlow<String>(extraBufferCapacity = 1)
    override val saveRequest: Flow<String> = saveFlow.asSharedFlow()
    private var saveFuture: CompletableFuture<Uri?>? = null
    private val projFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val projectionRequest: Flow<Unit> = projFlow.asSharedFlow()

    // ---------- inner workings ----------
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "uc-core").also { it.isDaemon = true } }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private fun post(block: () -> Unit) { exec.execute { try { block() } catch (e: Exception) { /* one bad moment must not kill the app */ } } }
    private fun note(text: String) { noteFlow.tryEmit(text) }

    private var foreground = false
    private var signal: Signal? = null
    private var hs: Handshake? = null
    private var target: SeenLaptop? = null
    private var adding = false

    // ----- keeping the link (win it back by itself when it drops) -----
    private var keepHid: String? = null        // a trusted laptop we were connected to and the user has not disconnected from
    private var lastHid: String? = null        // the last trusted laptop we tried (for Try again)
    private var dropAt = 0L                     // when the link was lost
    private var retryTimer: java.util.Timer? = null
    private var autoBlocked = false             // the user tapped Disconnect: do not auto-connect until that laptop has been away

    private var factory: PeerConnectionFactory? = null
    private var egl: EglBase? = null
    private var pc: PeerConnection? = null
    private var remoteSet = false
    private val pendingIce = ArrayList<IceCandidate>()
    private var inputDc: DataChannel? = null
    private var filesDc: DataChannel? = null
    private var pairDc: DataChannel? = null
    private var localSdp = ""
    private var remoteSdp = ""
    private var statsTimer: java.util.Timer? = null
    private var lastBytes = -1.0
    private var lastNanos = 0L

    private var remoteVideo: VideoTrack? = null
    private var remoteAudio: AudioTrack? = null
    @Volatile private var renderer: SurfaceViewRenderer? = null

    // ----- copy and paste, floating window -----
    private var lastClip = ""
    private var clipPrimed = false
    private val floatFlow = MutableStateFlow(false)
    override val floating: StateFlow<Boolean> = floatFlow
    private var floatScreen: FloatingScreen? = null
    @Volatile private var floatRenderer: SurfaceViewRenderer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    // The key this phone shares with the laptop it is connected to (null while adding a new laptop, before the number is confirmed).
    @Volatile private var bindSecret: String? = null
    private fun signSdp(type: String, sdp: String): String? = bindSecret?.let { Sas.sdpMac(it, "phone", type, sdp) }
    /** True when no key is in use yet, or the laptop's signature on this description is right. */
    private fun verifyHost(type: String, sdp: String, mac: String?): Boolean {
        val k = bindSecret ?: return true
        return mac != null && mac.length <= 128 && Sas.safeEqual(mac, Sas.sdpMac(k, "host", type, sdp))
    }

    private var answerFuture: CompletableFuture<Boolean>? = null
    private var sessionAccepted = false
    private var tx: TransferEngine? = null

    // ----- this phone's screen on the laptop (call B) -----
    private var pendingProjection: Intent? = null
    @Volatile private var lastActivity = System.currentTimeMillis()
    private var idleTimer: java.util.Timer? = null
    @Volatile private var lastActed = 0L
    private val phoneShare = PhoneShare(
        app = app,
        factory = { ensureFactory() },
        egl = { ensureFactory(); egl!! },
        signal = { m -> sendSignal(m) },
        post = { b -> post(b) },
        onPhase = { phase, note -> onSharePhase(phase, note) },
        onLaptopActed = { laptopActed() },
        signSdp = { type, sdp -> signSdp(type, sdp) },
        verifyHost = { type, sdp, mac -> verifyHost(type, sdp, mac) },
        audioEnabled = { settingsFlow.value.phoneSound },
        onSound = { on, why -> shareFlow.value = shareFlow.value.copy(soundOn = on, soundNote = why) },
        onSideCommand = { m, reply -> onLaptopMessage(m, reply) }
    )

    private val vibrator: Vibrator? = try { app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator } catch (e: Exception) { null }
    private val gestures = Gestures({ m -> out(m) }, { buzz() }).also { it.mode = settingsFlow.value.touchMode }
    private val typing = Typing { m -> out(m) }
    private val controlState = ControlState(
        send = { m -> out(m) },
        laneOpen = { inputDc?.state() == DataChannel.State.OPEN },
        onChange = { s, n -> controlFlow.value = ControlUi(s, n, gestures.mode) }
    )

    init {
        videoFlow.value = VideoState(muted = !settingsFlow.value.sound)
        historyFlow.value = store.history()
        startIdleWatch()
        scope.launch {
            discovery.laptops.collect { post { refreshTrusted() } }
        }
        post { refreshTrusted() }
    }

    private fun buzz() {
        try {
            val v = vibrator ?: return
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) { }
    }

    private fun refreshTrusted() {
        val near = laptops.value
        trustedFlow.value = store.recs().map { r -> TrustedLaptop(r.hid, r.name, r.lastSeen, near.any { it.hid == r.hid }) }.sortedBy { it.name }
        maybeAutoConnect(near)
    }

    /** Settings > Connect automatically: a trusted laptop is nearby and nothing is going on, so connect without a tap. */
    private fun maybeAutoConnect(near: List<SeenLaptop>) {
        val anyNearby = near.any { n -> store.recs().any { it.hid == n.hid } }
        if (!anyNearby) autoBlocked = false          // the laptop left: the next time it appears we may connect again
        if (!settingsFlow.value.autoConnect || autoBlocked || !foreground) return
        if (connFlow.value.phase != Phase.IDLE) return
        if (near.any { it.open }) return             // a laptop is waiting to add a phone: the user is probably pairing
        val rec = store.recs().filter { r -> near.any { it.hid == r.hid } }.maxByOrNull { it.lastSeen } ?: return
        val spot = near.firstOrNull { it.hid == rec.hid } ?: return
        beginTrusted(spot, rec, false)
    }

    private fun updateDiscovery() {
        if (foreground && connFlow.value.phase == Phase.IDLE || foreground && connFlow.value.phase == Phase.FAILED) discovery.start() else discovery.stop()
    }

    private fun setConn(c: ConnState) {
        connFlow.value = c
        updateDiscovery()
        // While connected, a service keeps the link alive when you are in another app.
        if (c.phase == Phase.CONNECTED) {
            UltraService.start(app, "Connected to " + c.laptopName)
            // Stay awake while connected, and tell the laptop when the phone locks or unlocks.
            ScreenAwake.stayAwake(app, true)
            ScreenAwake.watch(app) { locked -> if (!locked && awakeWanted) ScreenAwake.stayAwake(app, true); post { out(mapOf("t" to "phone-state", "locked" to locked)) } }
        } else if (c.phase == Phase.IDLE || c.phase == Phase.FAILED) {
            UltraService.stop(app)
            ScreenAwake.clear(app)
        }
    }

    // ---------- the picture and sound lanes ----------
    private fun ensureFactory(): PeerConnectionFactory {
        factory?.let { return it }
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
        val e = EglBase.create()
        egl = e
        val f = PeerConnectionFactory.builder()
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(e.eglBaseContext))
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(e.eglBaseContext, true, true))
            .createPeerConnectionFactory()
        factory = f
        return f
    }

    // ---------- connecting ----------
    override fun addNew(laptop: SeenLaptop) {
        post { begin(laptop, HandshakeMode.NewPhone(store.phoneName()), true) }
    }

    override fun connectTrusted(hid: String) {
        post {
            val rec = store.recs().firstOrNull { it.hid == hid }
            val l = laptops.value.firstOrNull { it.hid == hid }
            if (rec == null) { note("That laptop is not in your list any more."); return@post }
            if (l == null) { note("That laptop is not nearby. Put the laptop on this phone's hotspot and open UltraCast on it."); return@post }
            autoBlocked = false
            beginTrusted(l, rec, false)
        }
    }

    private fun beginTrusted(l: SeenLaptop, rec: com.rheo.ultracast.store.Store.Rec, retrying: Boolean) {
        lastHid = rec.hid
        begin(l, HandshakeMode.Trusted(rec.deviceId, rec.secret), false, retrying)
    }

    private fun begin(l: SeenLaptop, mode: HandshakeMode, newDevice: Boolean, retrying: Boolean = false) {
        teardown()
        bindSecret = (mode as? HandshakeMode.Trusted)?.secret
        target = l
        adding = newDevice
        sessionAccepted = false
        setConn(ConnState(Phase.CONNECTING, l.name, reconnecting = retrying))
        val h = Handshake(mode, { m -> signal?.send(m) }, { trusted -> post { onReady(trusted) } }, { reason -> post { fail(Handshake.explain(reason)) } })
        hs = h
        val s = Signal(
            onMessage = { m -> post { onMessage(m) } },
            onOpen = { post { h.start() } },
            onClosed = { _ -> post { onSignalClosed() } }
        )
        signal = s
        s.connect(l.host, l.port)
        tx = makeEngine()
    }

    private fun onReady(trusted: Boolean) {
        val l = target ?: return
        if (trusted) {
            store.touch(l.hid, System.currentTimeMillis())
            refreshTrusted()
            val wasBack = connFlow.value.reconnecting
            keepHid = l.hid; lastHid = l.hid; dropAt = 0L
            cancelRetry()
            setConn(ConnState(Phase.CONNECTED, l.name, trusted = true))
            if (wasBack) note("Reconnected to " + l.name + ". Start sharing again if you were.")
        }
        // A new phone waits for the laptop's small pairing call, which brings the matching number.
    }

    private fun onSignalClosed() {
        val c = connFlow.value
        val phase = c.phase
        if (phase == Phase.IDLE || phase == Phase.FAILED) return
        val hid = keepHid
        // A trusted laptop whose link dropped: win it back quietly for up to two minutes instead of giving up.
        if (hid != null && (phase == Phase.CONNECTED || c.reconnecting)) {
            if (dropAt == 0L) dropAt = System.currentTimeMillis()
            if (System.currentTimeMillis() - dropAt < RECONNECT_WINDOW_MS) { scheduleRetry(hid); return }
        }
        fail(if (phase == Phase.CONNECTED || c.reconnecting) "The link to the laptop was lost and did not come back. Check the laptop is still on this phone's hotspot with UltraCast open, then try again." else "Could not reach the laptop. Check it is on this phone's hotspot and UltraCast is open.")
    }

    /** Wait a moment, then knock again on the same laptop. */
    private fun scheduleRetry(hid: String) {
        val l = target
        val name = l?.name ?: ""
        teardown()
        setConn(ConnState(Phase.CONNECTING, name, reconnecting = true))
        cancelRetry()
        val t = java.util.Timer("uc-retry", true)
        retryTimer = t
        t.schedule(object : java.util.TimerTask() {
            override fun run() {
                post {
                    if (keepHid != hid || !connFlow.value.reconnecting) return@post
                    val rec = store.recs().firstOrNull { it.hid == hid } ?: return@post
                    val spot = laptops.value.firstOrNull { it.hid == hid } ?: target
                    if (spot == null) { scheduleRetryAgain(hid); return@post }
                    beginTrusted(spot, rec, true)
                }
            }
        }, 3000L)
    }

    private fun scheduleRetryAgain(hid: String) {
        if (System.currentTimeMillis() - dropAt >= RECONNECT_WINDOW_MS) { fail("The link to the laptop was lost and did not come back. Check the laptop is still on this phone's hotspot with UltraCast open, then try again."); return }
        scheduleRetry(hid)
    }

    private fun cancelRetry() { try { retryTimer?.cancel() } catch (e: Exception) { }; retryTimer = null }

    private fun fail(why: String) {
        val name = target?.name ?: ""
        keepHid = null; dropAt = 0L
        cancelRetry()
        teardown()
        setConn(ConnState(Phase.FAILED, name, error = why))
    }

    override fun disconnect() {
        post {
            keepHid = null; dropAt = 0L
            autoBlocked = true       // do not jump straight back in; wait until the laptop has been away or the user taps Connect
            cancelRetry()
            teardown()
            setConn(ConnState())
        }
    }

    override fun retry() {
        post {
            val hid = lastHid
            val rec = store.recs().firstOrNull { it.hid == hid }
            val spot = laptops.value.firstOrNull { it.hid == hid } ?: target
            if (rec == null || spot == null) { setConn(ConnState()); note("Join the phone's hotspot on the laptop and open UltraCast on it."); return@post }
            beginTrusted(spot, rec, false)
        }
    }

    override fun addByAddress(hosts: List<String>, port: Int, name: String) {
        post {
            var found: SeenLaptop? = null
            for (h in hosts.take(6)) { found = discovery.probe(h, port); if (found != null) break }
            val l = found
            if (l == null) { note("Could not reach that laptop. Join this phone's hotspot on the laptop first."); return@post }
            if (!l.open) { note("On the laptop, open Devices and press Add new device first."); return@post }
            begin(l, HandshakeMode.NewPhone(store.phoneName()), true)
        }
    }

    override fun removeTrusted(hid: String) {
        post {
            store.remove(hid)
            refreshTrusted()
        }
    }

    private fun teardown() {
        bindSecret = null
        ScreenOrientation.clear(app)
        ScreenAwake.clear(app)
        screenChangedFlow.value = false
        laptopCoverFlow.value = false
        laptopLockedFlow.value = false
        mainHandler.post { floatScreen?.close() }
        phoneShare.stop(false)
        pendingProjection = null
        lastActivity = System.currentTimeMillis()
        askShareFlow.value = false
        controlState.linkDown()
        tx?.linkDown()
        tx = null
        resetCall()
        hs = null
        try { signal?.close() } catch (e: Exception) { }
        signal = null
        videoFlow.value = VideoState(muted = !settingsFlow.value.sound)
        askFileFlow.value = null
        answerFuture?.complete(false)
        answerFuture = null
        sameFuture?.complete("skip")
        sameFuture = null
        askSameFlow.value = null
    }

    // ---------- messages from the laptop's front desk ----------
    private fun onMessage(m: Map<String, Any?>) {
        if (hs?.onMessage(m) == true) return
        if (m.str("type") != "signal") return
        @Suppress("UNCHECKED_CAST")
        val d = m["data"] as? Map<String, Any?> ?: return
        if (d["call"] != null) {                    // the second call: this phone's screen on the laptop
            if (d.str("call") == "b") phoneShare.onSignal(d)
            return
        }
        val ctl = d.str("ctl")
        if (ctl != null) {
            if (ctl == "share-request") onShareRequest()
            else if (ctl == "share-stop") phoneShare.stop(false)
            return
        }
        if (d["bye"] != null) {
            resetCall()
            videoFlow.value = VideoState()
            return
        }
        @Suppress("UNCHECKED_CAST")
        val sdp = d["sdp"] as? Map<String, Any?>
        if (sdp != null) { onOffer(sdp, d.str("mac")); return }
        @Suppress("UNCHECKED_CAST")
        val cand = d["candidate"] as? Map<String, Any?>
        if (cand != null) onCandidate(cand)
    }

    private fun sendSignal(data: Map<String, Any?>) { signal?.send(mapOf("type" to "signal", "data" to data)) }

    private fun onCandidate(c: Map<String, Any?>) {
        val line = c.str("candidate") ?: return
        if (line.length > 2000) return
        val ic = IceCandidate(c.str("sdpMid") ?: "0", (c.num("sdpMLineIndex") ?: 0.0).toInt(), line)
        val p = pc
        if (p == null) return
        if (!remoteSet) { pendingIce.add(ic); return }
        try { p.addIceCandidate(ic) } catch (e: Exception) { }
    }

    private fun onOffer(sdp: Map<String, Any?>, mac: String?) {
        val text = sdp.str("sdp") ?: return
        if (sdp.str("type") != "offer" || text.length > 60000) return
        if (!verifyHost("offer", text, mac)) { note("The laptop sent a call that was not signed, so UltraCast ignored it."); return }
        resetCall()
        val f = ensureFactory()
        val cfg = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        val p = f.createPeerConnection(cfg, object : PeerConnection.Observer {
            override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(c: IceCandidate?) {
                if (c == null) return
                post {
                    sendSignal(mapOf("candidate" to mapOf("candidate" to c.sdp, "sdpMid" to c.sdpMid, "sdpMLineIndex" to c.sdpMLineIndex)))
                }
            }
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
            override fun onAddStream(s: MediaStream?) {}
            override fun onRemoveStream(s: MediaStream?) {}
            override fun onDataChannel(dc: DataChannel?) { if (dc != null) post { onChannel(dc) } }
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(r: RtpReceiver?, s: Array<out MediaStream>?) {}
            override fun onTrack(t: RtpTransceiver?) {
                val track = t?.receiver?.track() ?: return
                post { onRemoteTrack(track) }
            }
        })
        if (p == null) { fail("This phone could not start the video link."); return }
        pc = p
        remoteSet = false
        remoteSdp = text
        p.setRemoteDescription(object : SimpleSdp() {
            override fun onSetSuccess() {
                post {
                    if (pc !== p) return@post
                    remoteSet = true
                    for (ic in pendingIce) try { p.addIceCandidate(ic) } catch (e: Exception) { }
                    pendingIce.clear()
                    p.createAnswer(object : SimpleSdp() {
                        override fun onCreateSuccess(answer: SessionDescription?) {
                            if (answer == null) return
                            p.setLocalDescription(object : SimpleSdp() {
                                override fun onSetSuccess() {
                                    post {
                                        if (pc !== p) return@post
                                        localSdp = answer.description
                                        val sig = signSdp("answer", answer.description)
                                        sendSignal(if (sig != null) mapOf("sdp" to mapOf("type" to "answer", "sdp" to answer.description), "mac" to sig) else mapOf("sdp" to mapOf("type" to "answer", "sdp" to answer.description)))
                                        startStats()
                                    }
                                }
                                override fun onSetFailure(e: String?) { post { fail("The video link could not be set up.") } }
                            }, answer)
                        }
                        override fun onCreateFailure(e: String?) { post { fail("The video link could not be set up.") } }
                    }, MediaConstraints())
                }
            }
            override fun onSetFailure(e: String?) { post { fail("The video link could not be set up.") } }
        }, SessionDescription(SessionDescription.Type.OFFER, text))
    }

    private fun onRemoteTrack(t: org.webrtc.MediaStreamTrack) {
        if (t is VideoTrack) {
            remoteVideo = t
            renderer?.let { t.addSink(it) }
            floatRenderer?.let { t.addSink(it) }
            videoFlow.value = videoFlow.value.copy(hasVideo = true)
        } else if (t is AudioTrack) {
            remoteAudio = t
            t.setEnabled(!videoFlow.value.muted)
            videoFlow.value = videoFlow.value.copy(hasSound = true)
        }
    }

    // ---------- the lanes of the call ----------
    private fun onChannel(dc: DataChannel) {
        when (dc.label()) {
            "pair" -> {
                pairDc = dc
                dc.registerObserver(chObserver(dc, { onPairOpen() }, { onPairClosed() }, { buf -> onPairMessage(buf) }))
                if (dc.state() == DataChannel.State.OPEN) onPairOpen()
            }
            "input" -> {
                inputDc = dc
                dc.registerObserver(chObserver(dc, { checkLanes() }, { controlState.linkDown(); checkLanes() }, { buf ->
                    val m = Json.obj(String(buf, Charsets.UTF_8))
                    if (m != null && !onLaptopMessage(m)) controlState.onHost(m)
                }, 16384))
                if (dc.state() == DataChannel.State.OPEN) checkLanes()
            }
            "files" -> {
                filesDc = dc
                dc.registerObserver(object : DataChannel.Observer {
                    override fun onBufferedAmountChange(p: Long) {}
                    override fun onStateChange() {
                        post {
                            if (dc.state() == DataChannel.State.CLOSED) tx?.linkDown()
                            checkLanes()
                        }
                    }
                    override fun onMessage(b: DataChannel.Buffer?) {
                        if (b == null) return
                        val bytes = ByteArray(b.data.remaining())
                        b.data.get(bytes)
                        if (b.binary) { if (bytes.size <= 65536) tx?.onBinary(bytes) }
                        else if (bytes.size <= 2048) tx?.onText(String(bytes, Charsets.UTF_8))
                    }
                })
                if (dc.state() == DataChannel.State.OPEN) checkLanes()
            }
            else -> {}   // lanes we do not know are ignored
        }
    }

    /** Observer for the small text lanes. Messages longer than 1024 bytes are dropped. */
    private fun chObserver(dc: DataChannel, onOpen: () -> Unit, onClose: () -> Unit, onText: (ByteArray) -> Unit, max: Int = 1024) = object : DataChannel.Observer {
        override fun onBufferedAmountChange(p: Long) {}
        override fun onStateChange() {
            val s = dc.state()
            post { if (s == DataChannel.State.OPEN) onOpen() else if (s == DataChannel.State.CLOSED) onClose() }
        }
        override fun onMessage(b: DataChannel.Buffer?) {
            if (b == null || b.binary) return
            val bytes = ByteArray(b.data.remaining())
            if (bytes.size > max) return
            b.data.get(bytes)
            post { onText(bytes) }
        }
    }

    private fun checkLanes() {
        val open = inputDc?.state() == DataChannel.State.OPEN && filesDc?.state() == DataChannel.State.OPEN
        if (videoFlow.value.laneReady != open) {
            videoFlow.value = videoFlow.value.copy(laneReady = open)
            if (open) { clipPrimed = false; sendQuality() }      // tell the laptop which picture quality this phone wants
        }
    }

    // ---------- adding a new laptop: the matching number ----------
    private fun onPairOpen() {
        val code = Sas.sas(localSdp, remoteSdp)
        if (code == null) { fail("Could not work out the matching number."); return }
        val l = target ?: return
        setConn(ConnState(Phase.NUMBER, l.name, sas = code))
    }

    private fun onPairClosed() {
        if (connFlow.value.phase == Phase.NUMBER || connFlow.value.phase == Phase.SECURING) fail("The laptop closed the connection before it was finished.")
    }

    private fun onPairMessage(bytes: ByteArray) {
        val m = Json.obj(String(bytes, Charsets.UTF_8)) ?: return
        val l = target ?: return
        when (m.str("t")) {
            "trusted" -> {
                if (!adding || connFlow.value.phase != Phase.NUMBER) return
                val id = m.str("id") ?: return
                val secret = m.str("secret") ?: return
                if (id.length > 64 || secret.length > 128) return
                setConn(ConnState(Phase.SECURING, l.name, sas = connFlow.value.sas))
                val saved = store.save(Store.Rec(l.hid, l.name, id, secret, System.currentTimeMillis()))
                if (!saved) { fail("This phone could not store the key safely, so nothing was added."); return }
                refreshTrusted()
                bindSecret = secret      // from now on the call descriptions are signed with the new key
                pairSend(mapOf("t" to "stored"))
                adding = false
                setConn(ConnState(Phase.CONNECTED, l.name, trusted = true))
            }
            "rejected" -> fail("The laptop said the numbers did not match.")
        }
    }

    private fun pairSend(m: Map<String, Any?>) {
        val dc = pairDc ?: return
        if (dc.state() == DataChannel.State.OPEN) dc.send(DataChannel.Buffer(ByteBuffer.wrap(Json.stringify(m).toByteArray(Charsets.UTF_8)), false))
    }

    // ---------- sending on the control lane ----------
    private fun out(m: Map<String, Any?>) {
        val dc = inputDc ?: return
        try {
            if (dc.state() == DataChannel.State.OPEN) dc.send(DataChannel.Buffer(ByteBuffer.wrap(Json.stringify(m).toByteArray(Charsets.UTF_8)), false))
        } catch (e: Exception) { }
    }

    // ---------- closing a call ----------
    private fun resetCall() {
        statsTimer?.cancel(); statsTimer = null
        lastBytes = -1.0; lastNanos = 0L
        controlState.linkDown()
        tx?.linkDown()
        for (dc in listOf(inputDc, filesDc, pairDc)) try { dc?.unregisterObserver(); dc?.close(); dc?.dispose() } catch (e: Exception) { }
        inputDc = null; filesDc = null; pairDc = null
        val r = renderer
        if (r != null) try { remoteVideo?.removeSink(r) } catch (e: Exception) { }
        val fr = floatRenderer
        if (fr != null) try { remoteVideo?.removeSink(fr) } catch (e: Exception) { }
        remoteVideo = null; remoteAudio = null
        try { pc?.close(); pc?.dispose() } catch (e: Exception) { }
        pc = null
        remoteSet = false
        pendingIce.clear()
        val v = videoFlow.value
        videoFlow.value = VideoState(muted = v.muted)
    }

    // ---------- speed and delay ----------
    private fun startStats() {
        statsTimer?.cancel()
        val t = java.util.Timer("uc-stats", true)
        statsTimer = t
        t.schedule(object : java.util.TimerTask() { override fun run() { post { pollStats() } } }, 1000, 1000)
    }

    private fun pollStats() {
        val p = pc ?: return
        p.getStats { report: RTCStatsReport ->
            var bytes = -1.0
            var w = 0; var h = 0
            var rtt = -1
            for (s in report.statsMap.values) {
                val mem = s.members
                if (s.type == "inbound-rtp" && (mem["kind"] == "video" || mem["mediaType"] == "video")) {
                    bytes = (mem["bytesReceived"] as? Number)?.toDouble() ?: bytes
                    w = (mem["frameWidth"] as? Number)?.toInt() ?: w
                    h = (mem["frameHeight"] as? Number)?.toInt() ?: h
                } else if (s.type == "candidate-pair" && mem["state"] == "succeeded" && mem["nominated"] == true) {
                    val r = (mem["currentRoundTripTime"] as? Number)?.toDouble()
                    if (r != null) rtt = Math.round(r * 1000).toInt()
                }
            }
            post {
                val now = System.nanoTime()
                var mbps = videoFlow.value.mbps
                if (bytes >= 0) {
                    if (lastBytes >= 0 && now > lastNanos) mbps = (bytes - lastBytes) * 8.0 / ((now - lastNanos) / 1e9) / 1e6
                    lastBytes = bytes; lastNanos = now
                }
                val v = videoFlow.value
                videoFlow.value = v.copy(mbps = if (mbps < 0) 0.0 else mbps, rttMs = rtt, width = if (w > 0) w else v.width, height = if (h > 0) h else v.height)
            }
        }
    }

    // ---------- watching and controlling the laptop ----------
    override fun toggleControl() { lastActivity = System.currentTimeMillis(); post { controlState.toggle(System.currentTimeMillis()) } }

    override fun setTouchMode(mode: String) {
        post {
            gestures.mode = if (mode == "pad") "pad" else "touch"
            controlFlow.value = controlFlow.value.copy(mode = gestures.mode)
        }
    }

    override fun setViewport(v: Viewport) { post { gestures.viewport = v } }
    override fun touchDown(pts: List<Pt>, now: Long) { lastActivity = System.currentTimeMillis(); post { if (controlState.state == "on") gestures.down(pts, now) } }
    override fun touchMove(pts: List<Pt>, now: Long) { post { if (controlState.state == "on") gestures.move(pts, now) } }
    override fun touchUp(remaining: Int, now: Long) { post { gestures.up(remaining, now) } }
    override fun touchCancel() { post { gestures.cancel() } }
    override fun touchTick(now: Long) { post { controlState.tick(now); if (controlState.state == "on") gestures.tick(now) } }

    // The hidden keyboard box is used from the screen's own thread (it needs an answer straight away).
    override fun typingFresh(): String = typing.fresh()
    override fun typingChanged(text: String, composing: Boolean): Boolean = if (controlState.state == "on") typing.onChanged(text, composing) else true
    override fun typingEnter() { if (controlState.state == "on") typing.enter() }

    override fun setMuted(muted: Boolean) {
        post {
            remoteAudio?.setEnabled(!muted)
            videoFlow.value = videoFlow.value.copy(muted = muted)
            val s = settingsFlow.value.copy(sound = !muted)      // the Sound switch in Settings and this button are the same thing
            settingsFlow.value = s
            store.saveSettings(s)
        }
    }

    private fun sendQuality() { out(mapOf("t" to "quality", "q" to settingsFlow.value.quality)) }

    private val rendererEvents = object : RendererCommon.RendererEvents {
        override fun onFirstFrameRendered() {}
        override fun onFrameResolutionChanged(videoWidth: Int, videoHeight: Int, rotation: Int) {
            val swap = rotation == 90 || rotation == 270
            val w = if (swap) videoHeight else videoWidth
            val h = if (swap) videoWidth else videoHeight
            videoFlow.value = videoFlow.value.copy(width = w, height = h)
        }
    }

    override fun attachRenderer(view: SurfaceViewRenderer?) {
        val old = renderer
        if (old != null) {
            try { remoteVideo?.removeSink(old) } catch (e: Exception) { }
            try { old.release() } catch (e: Exception) { }
        }
        renderer = null
        if (view == null) return
        try {
            ensureFactory()
            view.init(egl!!.eglBaseContext, rendererEvents)
            view.setEnableHardwareScaler(true)
            renderer = view
            remoteVideo?.addSink(view)
        } catch (e: Exception) { /* the picture stays black; the rest still works */ }
    }

    override fun attachFloatRenderer(view: SurfaceViewRenderer?) {
        val old = floatRenderer
        if (old != null) {
            try { remoteVideo?.removeSink(old) } catch (e: Exception) { }
            try { old.release() } catch (e: Exception) { }
        }
        floatRenderer = null
        if (view == null) return
        try {
            ensureFactory()
            view.init(egl!!.eglBaseContext, rendererEvents)
            view.setEnableHardwareScaler(true)
            floatRenderer = view
            remoteVideo?.addSink(view)
        } catch (e: Exception) { }
    }

    override fun setFloating(on: Boolean) {
        mainHandler.post {
            if (on) {
                if (floatScreen == null && connFlow.value.phase == Phase.CONNECTED) {
                    val f = FloatingScreen(app, this) { floatScreen = null; floatFlow.value = false }
                    floatScreen = f
                    floatFlow.value = true
                    f.show()
                }
            } else floatScreen?.close()
        }
    }

    // ---------- messages from the laptop that are not about control: copy and paste, power, turning the screen ----------
    /** Returns true when the message was handled here. */
    private fun onLaptopMessage(m: Map<String, Any?>, reply0: (Map<String, Any?>) -> Unit = { out(it) }): Boolean {
        val kind = m.str("t")
        if (kind == "clip" || kind == "power-ask" || kind == "rotate" || kind == "awake") ShareTrace.add("Command from the laptop: " + kind + " " + (m.str("a") ?: m.str("m") ?: ""))
        val reply: (Map<String, Any?>) -> Unit = { x ->
            ShareTrace.add("Answer to the laptop: " + x["t"] + " ok=" + x["ok"] + (if ((x["note"] as? String).isNullOrEmpty()) "" else " (" + x["note"] + ")"))
            reply0(x)
        }
        when (kind) {
            "clip" -> {
                val text = m.str("s") ?: return true
                if (!settingsFlow.value.clip || text.length > 6000) return true
                lastClip = text; clipPrimed = true
                mainHandler.post {
                    try {
                        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("UltraCast", text))
                    } catch (e: Exception) { }
                }
                note("Copied from the laptop. Paste it anywhere.")
                return true
            }
            "power-ask" -> {
                val a = m.str("a") ?: return true
                val svc = UltraAccessibilityService.instance
                if (a != "lock" && a != "menu") return true
                if (svc == null) {
                    reply(mapOf("t" to "power-answer", "a" to a, "ok" to false, "note" to "Turn on UltraCast under Accessibility on the phone first."))
                } else {
                    if (a == "lock") {
                        // Our own "keep the screen on" holds can fight a lock request, so let go of them first, then LOOK whether the phone really locked.
                        ScreenAwake.stayAwake(app, false); ScreenAwake.dim(app, false) { }
                        val asked = svc.lockScreen()
                        ShareTrace.add("Lock: Android accepted the request = " + asked)
                        mainHandler.postDelayed({
                            val locked = ScreenAwake.offOrLocked(app)
                            ShareTrace.add("Lock: one second later " + ScreenAwake.describe(app))
                            if (!locked && awakeWanted) ScreenAwake.stayAwake(app, true)
                            post { reply(mapOf("t" to "power-answer", "a" to a, "ok" to (asked && locked), "note" to if (!asked) "This Android version cannot do that." else if (locked) "" else "Android took the lock request but the phone did not lock.")) }
                        }, 1200)
                    } else {
                        val ok = svc.powerMenu()
                        reply(mapOf("t" to "power-answer", "a" to a, "ok" to ok, "note" to if (ok) "" else "This Android version cannot do that."))
                    }
                }
                return true
            }
            "rotate" -> {
                val mode: String = m.str("m") ?: return true
                if (mode != "landscape" && mode != "portrait" && mode != "auto") return true
                ScreenOrientation.apply(app, mode) { reason ->
                    post {
                        screenChangedFlow.value = ScreenOrientation.active || ScreenAwake.dimActive
                        reply(mapOf("t" to "rotate-result", "ok" to (reason == null), "note" to (reason ?: "")))
                    }
                }
                return true
            }
            "awake" -> {
                val mode: String = m.str("m") ?: return true
            fun answer(reason: String?) = post {
                    screenChangedFlow.value = ScreenOrientation.active || ScreenAwake.dimActive
                    ShareTrace.add("Black-out window attached = " + ScreenAwake.dimActive)
                    reply(mapOf("t" to "awake-result", "m" to mode, "ok" to (reason == null),
                        "note" to (reason ?: if (mode == "dark") "Asked Android for the dimmest screen. If it stays bright, this phone ignores that from another app." else "")))
                }
                when (mode) {
                    "on" -> { awakeWanted = true; ScreenAwake.stayAwake(app, true); ScreenAwake.dim(app, false) { answer(it) } }
                    "dark" -> { awakeWanted = true; ScreenAwake.stayAwake(app, true); ScreenAwake.dim(app, true) { answer(it) } }
                    "wake" -> { ScreenAwake.wake(app); answer(null) }
                    "off" -> { awakeWanted = false; ScreenAwake.stayAwake(app, false); ScreenAwake.dim(app, false) { answer(it) } }
                }
                return true
            }
            "cover-result" -> {
                laptopCoverFlow.value = m["on"] as? Boolean == true && m["ok"] as? Boolean == true
                if (m["ok"] as? Boolean != true) note(m.str("reason")?.takeIf { it.isNotEmpty() } ?: "The laptop did not hide its screen.")
                return true
            }
            "laptop-state" -> {
                val locked = m["locked"] as? Boolean == true
                laptopLockedFlow.value = locked
                if (locked) note("The laptop is locked. It must be unlocked on the laptop itself.")
                return true
            }
            "power-result" -> {
                val ok = m["ok"] as? Boolean == true
                note(if (ok) "The laptop is doing it." else (m.str("reason")?.takeIf { it.isNotEmpty() } ?: "The laptop did not do it."))
                return true
            }
        }
        return false
    }

    private var awakeWanted = true
    private val screenChangedFlow = MutableStateFlow(false)
    override val screenChanged: StateFlow<Boolean> = screenChangedFlow

    /** Undo what the laptop did to this screen (turn lock and black-out). The phone's own way out, always available here. */
    override fun resetScreen() {
        post {
            ShareTrace.add("Reset screen pressed on the phone")
            ScreenOrientation.clear(app)
            ScreenAwake.undim(app)
            screenChangedFlow.value = false
            note("Screen back to normal.")
        }
    }

    private val laptopCoverFlow = MutableStateFlow(false)
    override val laptopCover: StateFlow<Boolean> = laptopCoverFlow
    private val laptopLockedFlow = MutableStateFlow(false)
    override val laptopLocked: StateFlow<Boolean> = laptopLockedFlow

    override fun setLaptopCover(on: Boolean) {
        post {
            if (inputDc?.state() != DataChannel.State.OPEN) { note("Not connected."); return@post }
            lastActivity = System.currentTimeMillis()
            out(mapOf("t" to "cover", "on" to on))
        }
    }

    override fun sendPower(action: String) {
        post {
            if (action != "lock" && action != "sleep" && action != "restart" && action != "shutdown") return@post
            if (inputDc?.state() != DataChannel.State.OPEN) { note("Not connected."); return@post }
            lastActivity = System.currentTimeMillis()
            out(mapOf("t" to "power", "a" to action))
            note(if (action == "lock") "Asking the laptop to lock." else "Asked the laptop. It will ask its owner to confirm.")
        }
    }

    /** Text on the clipboard, or null (nothing there, not text, a password manager marked it secret, or Android said no). Main thread, UltraCast in front. */
    private fun readClipboard(): String? {
        return try {
            val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return null
            if (clip.itemCount < 1) return null
            if (Build.VERSION.SDK_INT >= 33 && clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return null
            val t = clip.getItemAt(0).coerceToText(app)?.toString() ?: return null
            if (t.isEmpty() || t.length > 6000) null else t
        } catch (e: Exception) { null }
    }

    override fun checkClipboard() {
        if (!settingsFlow.value.clip) return
        val text = readClipboard() ?: return
        post {
            if (connFlow.value.phase != Phase.CONNECTED || !videoFlow.value.laneReady) return@post
            if (!clipPrimed) { clipPrimed = true; lastClip = text; return@post }   // what was copied before connecting stays private
            if (text != lastClip) { lastClip = text; out(mapOf("t" to "clip", "s" to text)) }
        }
    }

    override fun sendClipboardNow() {
        val text = readClipboard()
        post {
            if (!settingsFlow.value.clip) { note("Copy and paste is switched off in Settings."); return@post }
            if (text == null) { note("Nothing to send. Copy some text first."); return@post }
            if (connFlow.value.phase != Phase.CONNECTED || !videoFlow.value.laneReady) { note("Not connected to a laptop."); return@post }
            lastClip = text; clipPrimed = true
            out(mapOf("t" to "clip", "s" to text))
            note("Clipboard sent to the laptop.")
        }
    }

    // ---------- files ----------
    private fun makeEngine(): TransferEngine {
        val lane = object : Lane {
            override fun sendText(s: String) {
                val dc = filesDc ?: throw IOException("The link is down")
                if (!dc.send(DataChannel.Buffer(ByteBuffer.wrap(s.toByteArray(Charsets.UTF_8)), false))) throw IOException("send failed")
            }
            override fun sendBytes(b: ByteArray, off: Int, len: Int) {
                val dc = filesDc ?: throw IOException("The link is down")
                var waited = 0
                while (dc.bufferedAmount() > 1024 * 1024) {
                    if (dc.state() != DataChannel.State.OPEN) throw IOException("The link is down")
                    Thread.sleep(3)
                    waited += 3
                    if (waited > 30000) throw IOException("The link is too slow")
                }
                val copy = ByteArray(len)
                System.arraycopy(b, off, copy, 0, len)
                if (!dc.send(DataChannel.Buffer(ByteBuffer.wrap(copy), true))) throw IOException("send failed")
            }
        }
        val sink = PhoneSink(app, { name, size -> askIncoming(name, size) }, { settingsFlow.value.saveMode }, { name -> chooseSaveLocation(name) }, { name -> askSameName(name) })
        val recorded = HashSet<String>()    // transfers already copied into the history
        return TransferEngine(
            prefix = "P",
            lane = lane,
            sink = sink,
            confirmLarge = { name, size -> askQuestion(AskFile(name, size, sending = true)) },
            onChange = { list ->
                filesFlow.value = list
                val now = System.currentTimeMillis()
                val fresh = list.filter { it.state in FINISHED && recorded.add(it.id) }
                    .map { HistItem(it.dir, it.name, it.size, it.state, it.note, it.path, now) }
                if (fresh.isNotEmpty()) historyFlow.value = store.addHistory(fresh.reversed())
            }
        )
    }

    /** Blocks the file worker (never the screen) until the user answers. */
    private fun askQuestion(q: AskFile): Boolean {
        val f = CompletableFuture<Boolean>()
        answerFuture = f
        askFileFlow.value = q
        return try { f.get(60, TimeUnit.SECONDS) } catch (e: Exception) { false } finally {
            if (answerFuture === f) answerFuture = null
            askFileFlow.value = null
        }
    }

    private fun askIncoming(name: String, size: Long): Boolean {
        val mode = settingsFlow.value.receiveMode
        if (mode == "auto") return true
        if (mode == "session" && sessionAccepted) return true
        val ok = askQuestion(AskFile(name, size))
        if (ok && mode == "session") sessionAccepted = true
        return ok
    }

    override fun answerFile(accept: Boolean) { answerFuture?.complete(accept) }

    /** Blocks the file worker until the user picks a place in Android's own save screen (or gives up). */
    private fun chooseSaveLocation(name: String): Uri? {
        val f = CompletableFuture<Uri?>()
        saveFuture = f
        saveFlow.tryEmit(name)
        return try { f.get(60, TimeUnit.SECONDS) } catch (e: Exception) { null } finally { if (saveFuture === f) saveFuture = null }
    }

    override fun saveLocationResult(uri: Uri?) { saveFuture?.complete(uri) }

    /** Blocks the file worker until the user says what to do about a file name that is already saved. */
    private fun askSameName(name: String): String {
        val f = CompletableFuture<String>()
        sameFuture = f
        askSameFlow.value = name
        return try { f.get(60, TimeUnit.SECONDS) } catch (e: Exception) { "skip" } finally {
            if (sameFuture === f) sameFuture = null
            askSameFlow.value = null
        }
    }

    override fun answerSame(choice: String) { sameFuture?.complete(choice) }

    override fun noteActivity() { lastActivity = System.currentTimeMillis() }

    /** Settings > Disconnect when idle: after 10 minutes with no tap, typing, control or file, the link is closed. */
    private fun startIdleWatch() {
        idleTimer?.cancel()
        val t = java.util.Timer("uc-idle", true)
        idleTimer = t
        t.schedule(object : java.util.TimerTask() {
            override fun run() {
                post {
                    if (settingsFlow.value.idle != "ten" || connFlow.value.phase != Phase.CONNECTED) return@post
                    val busy = filesFlow.value.any { it.state == "sending" || it.state == "receiving" || it.state == "asking" }
                    if (busy) { lastActivity = System.currentTimeMillis(); return@post }
                    if (System.currentTimeMillis() - lastActivity >= 10 * 60 * 1000L) {
                        teardown()
                        setConn(ConnState())
                        note("Disconnected after 10 minutes with no activity.")
                    }
                }
            }
        }, 30000, 30000)
    }

    override fun clearHistory() { post { store.clearHistory(); historyFlow.value = emptyList() } }

    override fun sendFiles(uris: List<Uri>) {
        val engine = tx ?: return
        val list = ArrayList<UriSource>()
        for (u in uris) {
            val s = UriSource.open(app, u)
            if (s == null) note("That file could not be read.") else list.add(s)
        }
        if (list.isNotEmpty()) engine.sendFiles(list)
    }

    override fun cancelFile(id: String) { tx?.cancel(id) }

    // ---------- the laptop-controls-phone direction ----------
    private fun denyShare(note: String) {
        com.rheo.ultracast.service.ShareNotice.clear(app)
        ShareTrace.add("Telling the laptop: not sharing. " + note)
        sendSignal(mapOf("ctl" to "share-denied"))
        shareFlow.value = shareFlow.value.copy(phase = "off", note = note)
        com.rheo.ultracast.service.ShareService.stop(app)
    }

    /** The laptop asked to see this phone. */
    private fun onShareRequest() {
        ShareTrace.add("The laptop asked to see this phone (connection " + connFlow.value.phase + ", share " + shareFlow.value.phase + ")")
        if (connFlow.value.phase != Phase.CONNECTED) { sendSignal(mapOf("ctl" to "share-denied")); return }
        if (shareFlow.value.phase != "off") return
        if (settingsFlow.value.shareApproval == "ask") {
            askShareFlow.value = true
            if (!foreground) com.rheo.ultracast.service.ShareNotice.show(app, "The laptop wants to see this phone", "Tap to look at the request and answer it.")
        } else beginProjection()
    }

    /** Ask Android for its own "Start recording or casting?" screen (the Activity shows it). */
    private fun beginProjection() {
        ShareTrace.add("Asking Android for the screen-sharing permission")
        shareFlow.value = shareFlow.value.copy(phase = "starting", note = "")
        if (foreground) projFlow.tryEmit(Unit)
        else {
            // UltraCast is not on screen: Android will not open its box from here, so a tap on a notification does it.
            ShareTrace.add("UltraCast is not on screen: asking with a notification")
            shareFlow.value = shareFlow.value.copy(note = "Waiting for you to tap the notification on the phone.")
            com.rheo.ultracast.service.ShareNotice.show(app, "The laptop wants to see this phone", "Tap here, then Allow on Android's box. No need to open UltraCast first.")
            waitForTap()
        }
    }

    /** If nobody taps the notification, give up politely so the laptop is not left waiting. */
    private fun waitForTap() {
        val t = java.util.Timer(true)
        t.schedule(object : java.util.TimerTask() {
            override fun run() {
                post {
                    if (shareFlow.value.phase == "starting" && pendingProjection == null) {
                        com.rheo.ultracast.service.ShareNotice.clear(app)
                        denyShare("You did not tap the notification in time.")
                    }
                }
            }
        }, 90_000)
    }

    override fun startSharing() {
        post {
            if (connFlow.value.phase != Phase.CONNECTED) { note("Connect to a laptop first."); return@post }
            if (shareFlow.value.phase != "off") return@post
            beginProjection()
        }
    }

    override fun stopSharing() { post { phoneShare.stop(true) } }

    override fun answerShare(allow: Boolean) {
        post {
            com.rheo.ultracast.service.ShareNotice.clear(app)
            askShareFlow.value = false
            if (allow) beginProjection() else denyShare("")
        }
    }

    override fun projectionResult(resultCode: Int, data: Intent?) {
        post {
            com.rheo.ultracast.service.ShareNotice.clear(app)
            ShareTrace.add("Android's permission screen answered: " + (if (resultCode == Activity.RESULT_OK) "Allowed" else "Not allowed (code " + resultCode + ")") + (if (data == null) ", no permission data" else ""))
            if (resultCode != Activity.RESULT_OK || data == null) { denyShare("Sharing was not allowed on this phone."); return@post }
            pendingProjection = data
            // Android 14 and newer want a screen-capture service started fresh AFTER the permission, before the screen is taken.
            com.rheo.ultracast.service.ShareService.start(app)
        }
    }

    /** Called by the service once it is in the foreground: now the screen may be captured. */
    fun projectionServiceReady() {
        ShareTrace.add("Background service is in the foreground")
        post {
            val d = pendingProjection ?: return@post
            pendingProjection = null
            phoneShare.start(d)
        }
    }

    fun projectionFailed(why: String) { ShareTrace.add("Service could not start: " + why); post { pendingProjection = null; com.rheo.ultracast.service.ShareService.stop(app); denyShare(why) } }

    private fun onSharePhase(phase: String, note: String) {
        if (phase == "off") com.rheo.ultracast.service.ShareService.stop(app)
        shareFlow.value = shareFlow.value.copy(phase = phase, note = note, laptopControlling = if (phase == "live") shareFlow.value.laptopControlling else false)
        val name = connFlow.value.laptopName
        if (connFlow.value.phase == Phase.CONNECTED) UltraService.update(app, if (phase == "live") "Sharing this phone's screen with $name" else "Connected to $name")
    }

    private fun laptopActed() {
        val now = System.currentTimeMillis()
        lastActed = now
        lastActivity = now
        if (!shareFlow.value.laptopControlling) shareFlow.value = shareFlow.value.copy(laptopControlling = true)
        scope.launch {
            delay(3000)
            if (System.currentTimeMillis() - lastActed >= 2900) shareFlow.value = shareFlow.value.copy(laptopControlling = false)
        }
    }

    override fun refreshAccessibility() {
        val on = UltraAccessibilityService.instance != null
        if (shareFlow.value.accessibilityOn != on) {
            shareFlow.value = shareFlow.value.copy(accessibilityOn = on)
            post { phoneShare.refreshHello() }
        }
    }

    // ---------- the app coming and going ----------
    override fun onForeground(fg: Boolean) {
        post {
            foreground = fg
            updateDiscovery()
        }
    }

    override fun updateSettings(s: AppSettings) {
        post {
            val old = settingsFlow.value
            settingsFlow.value = s
            store.saveSettings(s)
            gestures.mode = s.touchMode
            if (s.quality != old.quality) sendQuality()
            if (s.sound != old.sound) {
                remoteAudio?.setEnabled(s.sound)
                videoFlow.value = videoFlow.value.copy(muted = !s.sound)
            }
        }
    }
}

private const val RECONNECT_WINDOW_MS = 120_000L

private val FINISHED = setOf("done", "failed", "rejected", "cancelled")

/** An SdpObserver that only has to override what it cares about. */
internal open class SimpleSdp : SdpObserver {
    override fun onCreateSuccess(d: SessionDescription?) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(e: String?) {}
    override fun onSetFailure(e: String?) {}
}
