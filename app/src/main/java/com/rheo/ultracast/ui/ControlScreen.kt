package com.rheo.ultracast.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rheo.ultracast.Features
import com.rheo.ultracast.UltraSession
import kotlinx.coroutines.delay

/** The connected page: the ring, the direction, and what you can do. mode: "in" = phone controls laptop, "out" = laptop controls phone. */
@Composable
fun ControlScreen(
    session: UltraSession,
    mode: String,
    onMode: (String) -> Unit,
    onOpenViewer: () -> Unit,
    onPickFiles: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenHistory: () -> Unit
) {
    val uc = LocalUC.current
    val conn by session.conn.collectAsState()
    val video by session.video.collectAsState()
    val share by session.share.collectAsState()
    val files by session.files.collectAsState()
    val floating by session.floating.collectAsState()
    val ctx = LocalContext.current
    var powerOpen by remember { mutableStateOf(false) }

    // Android lets the user turn Accessibility on in its own Settings app: keep checking while this page is open.
    LaunchedEffect(Unit) {
        while (true) {
            session.refreshAccessibility()
            delay(1500)
        }
    }

    val live = if (mode == "in") video.hasVideo else share.phase == "live"
    val mbps = if (mode == "in") video.mbps else 0.0
    val canSend = video.laneReady || share.phase == "live"

    ScreenColumn {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Dot(true)
            T("Connected to " + conn.laptopName, 16, uc.accent, FontWeight.SemiBold)
        }

        UCCard {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
                    RingView(mbps, live, Modifier.size(240.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        T(if (live && mode == "in") String.format("%.1f", mbps) else "--", 40, mono = true)
                        Muted(if (mode == "in") "Mbps" else "")
                        val label = when {
                            !live -> if (mode == "in") "Not shared yet" else "Not sharing"
                            mbps >= 20.0 -> "Excellent"
                            mbps >= 5.0 -> "Good"
                            mode == "out" -> "Sharing"
                            else -> "Weak"
                        }
                        Pill(label)
                    }
                }
            }
            if (mode == "in" && video.rttMs >= 0) {
                Muted("Delay " + video.rttMs + " ms" + (if (video.width > 0) "   Picture " + video.width + " x " + video.height else ""), 13, Modifier.fillMaxWidth())
            }
        }

        Segment(
            listOf("in" to "Phone controls this laptop", "out" to "This laptop controls the phone"),
            mode, onMode
        )

        if (mode == "in") {
            UCCard {
                if (video.hasVideo) {
                    T("The laptop is sharing its screen.", 15)
                    UCButton("Open laptop screen", onOpenViewer, Modifier.fillMaxWidth(), BtnKind.Primary)
                } else {
                    T("Ask the laptop to press Share my screen.", 15)
                    Muted("It will show up here as soon as the laptop shares it.")
                    UCButton("Open laptop screen", onOpenViewer, Modifier.fillMaxWidth(), BtnKind.Primary, enabled = false)
                }
            }
        } else if (!Features.PHONE_SHARE) {
            UCCard {
                T("Coming in the next version", 15, weight = FontWeight.SemiBold)
                Muted("Showing this phone on the laptop and controlling it from there is not in this version of UltraCast yet.")
            }
        } else {
            UCCard(glowOn = share.laptopControlling) {
                when (share.phase) {
                    "live" -> {
                        T("The laptop can see this phone's screen.", 15)
                        UCButton("Stop sharing", { session.stopSharing() }, Modifier.fillMaxWidth(), BtnKind.Danger)
                    }
                    "starting" -> {
                        T("Starting...", 15)
                        UCButton("Starting...", {}, Modifier.fillMaxWidth(), BtnKind.Primary, enabled = false)
                    }
                    else -> {
                        T("Show this phone on the laptop.", 15)
                        Muted("Android will ask you to confirm before anything is shared.")
                        UCButton("Share my phone screen", { session.startSharing() }, Modifier.fillMaxWidth(), BtnKind.Primary)
                    }
                }
                if (share.note.isNotEmpty()) Muted(share.note, 13)
                if (share.phase == "live") {
                    if (share.soundOn) Muted("This phone's sound is going to the laptop too. Apps that block capturing stay silent.", 13)
                    else if (share.soundNote.isNotEmpty()) Muted("No sound: " + share.soundNote, 13)
                }
            }
            if (share.laptopControlling) {
                UCCard(glowOn = true) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Dot(true)
                        T("The laptop is controlling this phone", 15, weight = FontWeight.SemiBold)
                    }
                }
            }
            if (!share.accessibilityOn) {
                UCCard {
                    T("Let the laptop tap and type", 15, weight = FontWeight.SemiBold)
                    Muted("To let the laptop click on this phone, Android needs you to turn on UltraCast under Accessibility, once. Without it the laptop can only watch.")
                    Muted("If the switch is greyed out: open this app's info in Android Settings, tap the three dots, then Allow restricted settings.", 13)
                    UCButton("Open Accessibility settings", onOpenAccessibility, Modifier.fillMaxWidth())
                }
            } else {
                Muted("Laptop control is on. The laptop can tap and type on this phone while you share.", 13)
            }
        }

        UCButton("Send files", onPickFiles, Modifier.fillMaxWidth(), enabled = canSend)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            UCButton(if (floating) "Close floating window" else "Float window", { toggleFloat(ctx, session, floating) }, Modifier.weight(1f), enabled = floating || video.hasVideo)
            UCButton("Laptop power", { powerOpen = true }, Modifier.weight(1f), enabled = video.laneReady)
        }
        UCButton("Send my clipboard to the laptop", { session.sendClipboardNow() }, Modifier.fillMaxWidth(), enabled = video.laneReady)
        if (powerOpen) PowerDialog(session) { powerOpen = false }

        Label("Transfers")
        UCCard { Transfers(files) { id -> session.cancelFile(id) } }
        UCButton("Transfer history", onOpenHistory, Modifier.fillMaxWidth())

        UCButton("Disconnect", { session.disconnect() }, Modifier.fillMaxWidth(), BtnKind.Danger)
    }
}
