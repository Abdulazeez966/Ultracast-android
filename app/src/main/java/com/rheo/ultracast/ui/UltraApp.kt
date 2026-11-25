package com.rheo.ultracast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rheo.ultracast.Phase
import com.rheo.ultracast.UltraSession
import kotlinx.coroutines.delay

/** The whole app. The Activity only has to call this. */
@Composable
fun UltraApp(session: UltraSession, onPickFiles: () -> Unit, onOpenAccessibility: () -> Unit) {
    val settings by session.settings.collectAsState()
    UltraTheme(settings.theme) {
        AppBody(session, onPickFiles, onOpenAccessibility)
    }
}

@Composable
private fun AppBody(session: UltraSession, onPickFiles: () -> Unit, onOpenAccessibility: () -> Unit) {
    val uc = LocalUC.current
    val conn by session.conn.collectAsState()
    val askFile by session.askFile.collectAsState()
    val askShare by session.askShare.collectAsState()
    val settings by session.settings.collectAsState()
    val video by session.video.collectAsState()
    var tab by remember { mutableStateOf(0) }          // 0 Home, 1 Control, 2 Devices, 3 Settings
    var mode by remember { mutableStateOf(settings.lastMode) }
    var viewer by remember { mutableStateOf(false) }
    var autoOpened by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    val askSame by session.askSame.collectAsState()
    var banner by remember { mutableStateOf<String?>(null) }
    var bannerId by remember { mutableStateOf(0) }

    val connected = conn.phase == Phase.CONNECTED

    // Connecting takes you to the Control tab; losing the link closes the full-screen picture.
    LaunchedEffect(connected) {
        if (connected) tab = 1 else { viewer = false; autoOpened = false }
    }
    // When the laptop starts showing its screen, open it once by itself (if that is what you used last).
    LaunchedEffect(connected, video.hasVideo, mode) {
        if (connected && video.hasVideo && mode == "in" && !autoOpened) { viewer = true; autoOpened = true }
    }
    LaunchedEffect(session) {
        session.messages.collect { text ->
            banner = text
            bannerId += 1
        }
    }
    LaunchedEffect(bannerId) {
        if (bannerId > 0) {
            delay(3500)
            banner = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            if (historyOpen) {
                HistoryScreen(session) { historyOpen = false }
            } else if (viewer && connected) {
                ViewerScreen(session, { viewer = false }, onPickFiles)
            } else {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        0 -> HomeScreen(session, onOpenAccessibility) { m ->
                            mode = m
                            session.updateSettings(settings.copy(lastMode = m))
                            tab = if (connected) 1 else 2
                        }
                        1 -> when {
                            connected -> ControlScreen(
                                session = session,
                                mode = mode,
                                onMode = { mode = it; session.updateSettings(settings.copy(lastMode = it)) },
                                onOpenViewer = { viewer = true },
                                onPickFiles = onPickFiles,
                                onOpenAccessibility = onOpenAccessibility,
                                onOpenHistory = { historyOpen = true }
                            )
                            conn.reconnecting -> ReconnectingPage(session, conn.laptopName)
                            else -> EmptyControlPage { tab = 2 }
                        }
                        2 -> DevicesScreen(session) { historyOpen = true }
                        else -> SettingsScreen(session)
                    }
                }
                BottomBar(tab, connected || conn.reconnecting) { tab = it }
            }
        }

        // ----- questions that sit on top of everything -----
        val f = askFile
        if (f != null) {
            Overlay {
                T(if (f.sending) "Send this very large file?" else "The laptop wants to send you a file", 18, weight = FontWeight.SemiBold)
                T(f.name + " (" + fmtSize(f.size) + ")", 15)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    UCButton(if (f.sending) "Cancel" else "Decline", { session.answerFile(false) }, Modifier.weight(1f))
                    UCButton(if (f.sending) "Send anyway" else "Accept", { session.answerFile(true) }, Modifier.weight(1f), BtnKind.Primary)
                }
            }
        }
        val sameName = askSame
        if (sameName != null && f == null) {
            Overlay {
                T("A file with this name is already saved", 18, weight = FontWeight.SemiBold)
                T(sameName, 15)
                UCButton("Replace it", { session.answerSame("replace") }, Modifier.fillMaxWidth(), BtnKind.Primary)
                UCButton("Keep both", { session.answerSame("both") }, Modifier.fillMaxWidth())
                UCButton("Skip this file", { session.answerSame("skip") }, Modifier.fillMaxWidth())
            }
        }
        if (askShare && f == null && sameName == null) {
            Overlay {
                T("Let the laptop see this phone?", 18, weight = FontWeight.SemiBold)
                Muted("The laptop will show your phone screen. If Accessibility is on, it can also tap and type on this phone. You can stop at any time.")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    UCButton("Don't allow", { session.answerShare(false) }, Modifier.weight(1f))
                    UCButton("Allow", { session.answerShare(true) }, Modifier.weight(1f), BtnKind.Primary)
                }
            }
        }

        if (!settings.tourSeen && askFile == null) Tour { session.updateSettings(settings.copy(tourSeen = true)) }

        // ----- short notes (toast) -----
        val b = banner
        if (b != null) {
            val shape = RoundedCornerShape(12.dp)
            Box(Modifier.fillMaxWidth().statusBarsPadding().padding(16.dp), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.glow(uc, shape, true).background(uc.raised, shape).padding(horizontal = 16.dp, vertical = 10.dp)) {
                    T(b, 14, align = TextAlign.Center)
                }
            }
        }
    }
}

/** A dimmed screen with a card in the middle. Touches do not reach what is underneath. */
@Composable
private fun Overlay(content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC0C0D0E))
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.padding(24.dp)) {
            UCCard(glowOn = true, content = content)
        }
    }
}

@Composable
private fun BottomBar(selected: Int, linked: Boolean, onSelect: (Int) -> Unit) {
    val uc = LocalUC.current
    val names = listOf("Home", "Control", "Devices", "Settings")
    // Reduced motion: when the phone's animations are off, the highlight jumps instead of sliding.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val still = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().background(uc.surface)) {
        val tabW = maxWidth / names.size
        val x by androidx.compose.animation.core.animateDpAsState(
            targetValue = tabW * selected,
            animationSpec = if (still) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            label = "tabPill"
        )
        // The one signature motion on this bar: the highlight slides to the tab you picked.
        Box(
            Modifier
                .offset(x = x + 6.dp, y = 6.dp)
                .width(tabW - 12.dp)
                .height(52.dp)
                .border(1.dp, uc.accent, RoundedCornerShape(14.dp))
        )
        Row(Modifier.fillMaxWidth()) {
            for (i in names.indices) {
                val on = i == selected
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 64.dp)
                        .clickable(role = Role.Tab) { onSelect(i) }
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Dot(on || (i == 1 && linked))
                    T(names[i], 13, if (on) uc.accent else uc.muted, if (on) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}
