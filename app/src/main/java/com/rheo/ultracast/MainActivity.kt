package com.rheo.ultracast

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import com.rheo.ultracast.ui.UltraApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val session get() = (application as UltraApplication).session

    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) session.sendFiles(uris)
    }

    // Android's own "Start recording or casting?" screen, for sharing this phone's screen.
    private val projectionScreen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        session.projectionResult(r.resultCode, r.data)
    }

    // Save screen for "Save files to: Ask each time". The phone asks per file; no answer means the file is declined.
    private val saveScreen = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        session.saveLocationResult(uri)
    }

    // Sending this phone's sound needs the Microphone permission (Android's name for it). Asked only when sharing the screen starts;
    // whatever the answer, the screen-sharing prompt follows.
    private val audioPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { launchProjection() }

    private fun startProjectionFlow() {
        if (Build.VERSION.SDK_INT >= 29 && session.settings.value.phoneSound &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            audioPermission.launch(Manifest.permission.RECORD_AUDIO)
        } else launchProjection()
    }

    // Set when the person tapped the "laptop wants to see this phone" notification; acted on once the screen is really showing.
    private var noticeTapped = false
    private fun noticeIntent(i: Intent?) {
        if (i?.getBooleanExtra(com.rheo.ultracast.service.ShareNotice.EXTRA, false) == true) { i.removeExtra(com.rheo.ultracast.service.ShareNotice.EXTRA); noticeTapped = true }
    }
    override fun onResume() {
        super.onResume()
        if (noticeTapped) { noticeTapped = false; if (session.share.value.phase == "starting") startProjectionFlow() }
    }

    private fun launchProjection() {
        try {
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projectionScreen.launch(mpm.createScreenCaptureIntent())
        } catch (e: Exception) {
            session.projectionResult(RESULT_CANCELED, null)
        }
    }

    // Android 13+ asks before a notification may be shown (the "UltraCast is connected" one).
    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private var askedNotify = false

    // Files shared to UltraCast from another app wait here until a laptop is connected and the file lane is open.
    private var pendingShare: List<Uri> = emptyList()

    @Suppress("DEPRECATION")
    private fun takeShare(i: Intent?) {
        if (i == null) return
        val uris = ArrayList<Uri>()
        try {
            if (i.action == Intent.ACTION_SEND) {
                val u: Uri? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM)
                if (u != null) uris.add(u)
            } else if (i.action == Intent.ACTION_SEND_MULTIPLE) {
                val list: ArrayList<Uri>? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                if (list != null) uris.addAll(list)
            }
        } catch (e: Exception) { }
        if (uris.isEmpty()) return
        i.action = null   // handled: do not send again if the screen is rebuilt
        pendingShare = uris
        if (!flushShare()) android.widget.Toast.makeText(this, "Connect to a laptop and the file will be sent.", android.widget.Toast.LENGTH_LONG).show()
    }

    /** Sends the waiting shared files if the link is ready. Returns true when they went. */
    private fun flushShare(): Boolean {
        if (pendingShare.isEmpty()) return true
        val ready = session.conn.value.phase == Phase.CONNECTED && (session.video.value.laneReady || session.share.value.phase == "live")
        if (!ready) return false
        session.sendFiles(pendingShare)
        pendingShare = emptyList()
        return true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        noticeIntent(intent)
        takeShare(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        noticeIntent(intent)
        takeShare(intent)
        setContent {
            UltraApp(
                session = session,
                onPickFiles = { picker.launch(arrayOf("*/*")) },
                onOpenAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            )
        }
        scope.launch {
            session.projectionRequest.collect {
                // Only while this screen is showing; from the background the session sends a notification instead.
                if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) startProjectionFlow()
            }
        }
        scope.launch {
            session.saveRequest.collect { name ->
                try { saveScreen.launch(name) } catch (e: Exception) { session.saveLocationResult(null) }
            }
        }
        // Text copied on this phone while UltraCast is in front goes to the laptop (Android only allows reading the clipboard from a screen in front).
        scope.launch {
            while (true) {
                if (hasWindowFocus()) session.checkClipboard()
                kotlinx.coroutines.delay(1000)
            }
        }
        // A shared file that arrived before the laptop was ready goes out as soon as it is.
        scope.launch {
            while (true) {
                if (pendingShare.isNotEmpty()) flushShare()
                kotlinx.coroutines.delay(1000)
            }
        }
        // Keep the screen awake while connected to a laptop.
        scope.launch {
            session.conn.collect { c ->
                if (c.phase == Phase.CONNECTED && !askedNotify && Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    askedNotify = true
                    notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (c.phase == Phase.CONNECTED) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    override fun onUserInteraction() { session.noteActivity(); super.onUserInteraction() }

    override fun onStart() { super.onStart(); session.onForeground(true) }
    override fun onStop() { session.onForeground(false); super.onStop() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
