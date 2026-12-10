package com.rheo.ultracast

import com.rheo.ultracast.core.Entry
import com.rheo.ultracast.core.Pt
import com.rheo.ultracast.core.Viewport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** A laptop heard on the hotspot network right now. */
data class SeenLaptop(val host: String, val port: Int, val name: String, val hid: String, val open: Boolean, val lastSeen: Long)

/** A laptop this phone was added to. The secret is never shown to the screens. */
data class TrustedLaptop(val hid: String, val name: String, val lastSeen: Long, val nearby: Boolean)

enum class Phase { IDLE, CONNECTING, NUMBER, SECURING, CONNECTED, FAILED }

/** The connection to a laptop. */
data class ConnState(
    val phase: Phase = Phase.IDLE,
    val laptopName: String = "",
    val sas: String? = null,          // the 4 digits while phase == NUMBER
    val error: String? = null,        // plain-words reason while phase == FAILED
    val trusted: Boolean = false,
    val reconnecting: Boolean = false  // the link dropped and the phone is winning it back by itself
)

/** The laptop's screen as seen on this phone (phone controls laptop). */
data class VideoState(
    val hasVideo: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val mbps: Double = 0.0,
    val rttMs: Int = -1,
    val hasSound: Boolean = false,
    val muted: Boolean = false,
    val laneReady: Boolean = false      // the "input" lane is open, so Take control can work
)

/** Taking control of the laptop. state: off, asking, on. mode: touch or pad. */
data class ControlUi(val state: String = "off", val note: String = "", val mode: String = "touch")

/** Sharing THIS phone's screen with the laptop (laptop controls phone). phase: off, starting, live. */
data class ShareUi(
    val phase: String = "off",
    val accessibilityOn: Boolean = false,   // can the laptop's clicks be carried out on this phone?
    val laptopControlling: Boolean = false, // the laptop sent a control message in the last few seconds
    val note: String = "",
    val soundOn: Boolean = false,           // this phone's sound is going to the laptop
    val soundNote: String = ""             // why it is not, in plain words
)

/** A question about a file. sending = false: the laptop wants to send you one. sending = true: you are about to send a very large one. */
data class AskFile(val name: String, val size: Long, val sending: Boolean = false)

/** One finished transfer kept in the history. dir: in (from the laptop) or out (to the laptop). */
data class HistItem(val dir: String, val name: String, val size: Long, val state: String, val note: String, val path: String, val time: Long)

/** Parts of UltraCast that are not in this APK yet. */
object Features { const val PHONE_SHARE = true }

data class AppSettings(
    val theme: String = "dark",           // dark, light, system
    val touchMode: String = "touch",      // touch, pad
    val receiveMode: String = "every",    // every, session, auto
    val shareApproval: String = "ask",    // ask = ask me before the laptop can see my screen, auto = go straight to Android's own prompt
    val quality: String = "auto",         // auto, low, med, high: the picture quality asked from the laptop
    val sound: Boolean = true,            // play the laptop's sound on this phone
    val saveMode: String = "folder",      // folder = Downloads/UltraCast, ask = choose a place for every file
    val idle: String = "never",           // never = stay connected until Disconnect, ten = disconnect after 10 minutes of no activity
    val clip: Boolean = true,             // copy on one device, paste on the other
    val phoneSound: Boolean = true,       // send this phone's sound to the laptop while the phone screen is shared
    val autoConnect: Boolean = true,      // connect by itself when a trusted laptop is nearby
    val lastMode: String = "in",          // in = phone controls laptop, out = laptop controls phone: what was used last
    val tourSeen: Boolean = false         // the three-screen intro has been shown
)

/** Everything the screens may use. The screens never touch the network or the phone's services themselves. */
interface UltraSession {
    // ----- what the screens show -----
    val laptops: StateFlow<List<SeenLaptop>>          // heard right now (updates every few seconds)
    val trusted: StateFlow<List<TrustedLaptop>>       // added before
    val conn: StateFlow<ConnState>
    val video: StateFlow<VideoState>
    val control: StateFlow<ControlUi>
    val share: StateFlow<ShareUi>
    val files: StateFlow<List<Entry>>
    val askFile: StateFlow<AskFile?>                  // a question to show: accept this incoming file?
    val askShare: StateFlow<Boolean>                  // a question to show: let the laptop see (and control) this screen?
    val askSame: StateFlow<String?>                   // a question to show: a file with this name is already saved; replace, keep both or skip?
    val history: StateFlow<List<HistItem>>            // finished transfers, newest first
    val settings: StateFlow<AppSettings>
    val messages: Flow<String>                        // short one-off notes (toast)

    // ----- connecting -----
    /** Add this laptop as a new device (it must be showing "Add new device"). Shows the matching number. */
    fun addNew(laptop: SeenLaptop)
    /** Connect to a laptop that already trusts this phone. */
    fun connectTrusted(hid: String)
    fun disconnect()
    /** Try the laptop that failed again. */
    fun retry()
    /** Add a laptop by the address from its QR code (it must be showing "Add new device"). hosts: the addresses it listed. */
    fun addByAddress(hosts: List<String>, port: Int, name: String)
    fun removeTrusted(hid: String)

    // ----- phone controls laptop -----
    fun toggleControl()
    fun setTouchMode(mode: String)
    fun setViewport(v: Viewport)
    fun touchDown(pts: List<Pt>, now: Long)
    fun touchMove(pts: List<Pt>, now: Long)
    fun touchUp(remaining: Int, now: Long)
    fun touchCancel()
    fun touchTick(now: Long)
    /** Hidden keyboard box helpers (see core/Typing.kt). */
    fun typingFresh(): String
    fun typingChanged(text: String, composing: Boolean): Boolean
    fun typingEnter()
    fun setMuted(muted: Boolean)
    /** The screen has a video view to draw into; pass null when it goes away. */
    fun attachRenderer(view: org.webrtc.SurfaceViewRenderer?)

    // ----- files -----
    fun sendFiles(uris: List<android.net.Uri>)
    fun cancelFile(id: String)
    fun answerFile(accept: Boolean)
    /** choice: "replace", "both" or "skip". */
    fun answerSame(choice: String)
    fun clearHistory()
    /** Something happened on the phone (a tap, typing, a file). Resets the idle clock. */
    fun noteActivity()

    // ----- power, clipboard, floating window -----
    /** Ask the laptop to do one of: lock, sleep, restart, shutdown. The laptop's owner confirms on the laptop. */
    fun sendPower(action: String)
    /** Send the text now on this phone's clipboard to the laptop (works while UltraCast is in front). */
    fun sendClipboardNow()
    val laptopCover: StateFlow<Boolean>
    val laptopLocked: StateFlow<Boolean>
    /** True while the laptop has turned this screen sideways/upright or blacked it out. */
    val screenChanged: StateFlow<Boolean>
    /** Undo that from the phone itself. */
    fun resetScreen()
    fun setLaptopCover(on: Boolean)
    /** Called while UltraCast is in front: sends new copied text to the laptop by itself. */
    fun checkClipboard()
    /** True while the little floating picture of the laptop is showing over other apps. */
    val floating: StateFlow<Boolean>
    fun setFloating(on: Boolean)
    /** The floating window has its own picture view. */
    fun attachFloatRenderer(view: org.webrtc.SurfaceViewRenderer?)

    // ----- laptop controls phone -----
    /** The user pressed Share my screen on the phone. */
    fun startSharing()
    fun stopSharing()
    fun answerShare(allow: Boolean)
    fun refreshAccessibility()

    /** Emits when Android's own "Start recording or casting?" screen must be shown. The Activity launches it and answers with projectionResult. */
    val projectionRequest: Flow<Unit>
    fun projectionResult(resultCode: Int, data: android.content.Intent?)

    /** Emits the file name when the phone must ask where to save an incoming file (Save files to: Ask each time). The Activity shows Android's save screen and answers with saveLocationResult. */
    val saveRequest: Flow<String>
    fun saveLocationResult(uri: android.net.Uri?)

    /** The app went to the background (false) or came back (true). Control of the laptop stays on while away. */
    fun onForeground(fg: Boolean)

    // ----- settings -----
    fun updateSettings(s: AppSettings)
}
