package com.rheo.ultracast.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rheo.ultracast.Features
import com.rheo.ultracast.UltraSession

/** Settings: small choices are menus on this page; bigger groups (Files, Trusted laptops) are their own pages. */
@Composable
fun SettingsScreen(session: UltraSession) {
    var page by remember { mutableStateOf("main") }
    BackHandler(page != "main") { page = "main" }
    when (page) {
        "files" -> FilesPage(session) { page = "main" }
        "trusted" -> TrustedPage(session) { page = "main" }
        "advanced" -> AdvancedPage(session, { page = "sharelog" }, { page = "privacy" }) { page = "main" }
        "sharelog" -> ShareLogPage { page = "advanced" }
        "privacy" -> PrivacyPage { page = "advanced" }
        else -> MainPage(session) { page = it }
    }
}

@Composable
private fun MainPage(session: UltraSession, go: (String) -> Unit) {
    val settings by session.settings.collectAsState()
    val trusted by session.trusted.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Android's own page changes this, so ask again each time the page is drawn after coming back.
    val overlayOk = remember(settings, trusted) { android.provider.Settings.canDrawOverlays(ctx) }
    ScreenColumn {
        Title("Settings")

        Label("Approvals")
        Group {
            // The master choice is read from the two real choices, so it can never disagree with them.
            val noAsk = settings.shareApproval == "auto" && settings.receiveMode == "auto"
            SwitchRow(
                "Don't ask me for my laptop",
                "A laptop you already trust can look at this phone and send files without UltraCast asking first. Android's own \"Start recording or casting?\" box still appears, and nothing can remove it. When UltraCast is not open you get a notification to tap.",
                noAsk
            ) { on -> session.updateSettings(settings.copy(shareApproval = if (on) "auto" else "ask", receiveMode = if (on) "auto" else "every")) }
        }

        Label("General")
        Group {
            MenuRow(
                "Theme", null,
                listOf("dark" to "Dark", "light" to "Light", "system" to "Match system"),
                settings.theme
            ) { session.updateSettings(settings.copy(theme = it)) }
            Divider()
            MenuRow(
                "Touch style", "How the phone moves the laptop's pointer",
                listOf("touch" to "Direct touch", "pad" to "Trackpad"),
                settings.touchMode
            ) { session.updateSettings(settings.copy(touchMode = it)); session.setTouchMode(it) }
            Divider()
            SwitchRow("Laptop sound", "Play the laptop's sound on this phone", settings.sound) { session.updateSettings(settings.copy(sound = it)) }
            Divider()
            SwitchRow("Copy and paste", "Text you copy here can be pasted on the laptop, and the other way round", settings.clip) { session.updateSettings(settings.copy(clip = it)) }
            Divider()
            SwitchRow("Connect automatically", "When a laptop you trust is nearby, connect without a tap. Tapping Disconnect pauses this until the laptop has been away", settings.autoConnect) { session.updateSettings(settings.copy(autoConnect = it)) }
        }

        Label("More")
        Group {
            LinkRow("Files", "Receiving and big files", "") { go("files") }
            Divider()
            LinkRow("Display over other apps", "Needed for the floating window and for turning this screen from the laptop", if (overlayOk) "Allowed" else "Not allowed") { openOverlaySettings(ctx) }
            Divider()
            LinkRow("Trusted laptops", "Laptops that reconnect without a number", trusted.size.toString()) { go("trusted") }
            Divider()
            LinkRow("Advanced", "Video quality, idle disconnect, phone sound and more", "") { go("advanced") }
        }
    }
}

@Composable
private fun AdvancedPage(session: UltraSession, openLog: () -> Unit, openPrivacy: () -> Unit, back: () -> Unit) {
    val settings by session.settings.collectAsState()
    ScreenColumn {
        PageTop("Advanced", back)
        Muted("Most people never need these. The defaults are good.")
        Group {
            MenuRow(
                "Video quality", "Auto follows your network, like the ring",
                listOf("auto" to "Auto", "low" to "Low", "med" to "Medium", "high" to "High"),
                settings.quality
            ) { session.updateSettings(settings.copy(quality = it)) }
            Divider()
            MenuRow(
                "Disconnect when idle", "Stay connected until you tap Disconnect, or end the link on its own",
                listOf("never" to "Never", "ten" to "After 10 minutes"),
                settings.idle
            ) { session.updateSettings(settings.copy(idle = it)); session.noteActivity() }
            Divider()
            SwitchRow("This phone's sound on the laptop", "Sent while the phone screen is shown on the laptop. Needs the Microphone permission (UltraCast never records the microphone). Some apps block being captured", settings.phoneSound) { session.updateSettings(settings.copy(phoneSound = it)) }
            if (Features.PHONE_SHARE) {
                Divider()
                MenuRow(
                    "Laptop asks to see this phone", "What happens first. The \"Don't ask me\" switch at the top sets this and file receiving together",
                    listOf("ask" to "Ask me first", "auto" to "Go to Android's prompt"),
                    settings.shareApproval
                ) { session.updateSettings(settings.copy(shareApproval = it)) }
            }
            Divider()
            LinkRow("Screen sharing log", "Every step when the laptop looks at this phone. Send it to Claude if sharing fails", "", openLog)
            Divider()
            LinkRow("Privacy and licenses", "What the app keeps, and why it asks for each permission", "", openPrivacy)
            Divider()
            LinkRow("Show the intro again", "The three short screens from the first start", "") { session.updateSettings(settings.copy(tourSeen = false)) }
        }
    }
}

@Composable
private fun PrivacyPage(back: () -> Unit) {
    ScreenColumn {
        PageTop("Privacy and licenses", back)
        Muted("No accounts, no cloud, no analytics. Your screen, sound, taps, copied text and files go only between your own paired devices on your own network, and nothing is recorded by the app.")
        Muted("Kept on this phone: your settings, the list of trusted laptops (encrypted), and a short troubleshooting log that lives in memory only. Remove a laptop in Devices to forget it.")
        Muted("Permissions: screen capture (to show this screen; Android asks every time), Accessibility (so the laptop can tap and type, off until you turn it on), Microphone (Android requires it to capture this phone's own sound; the app does not record the microphone), Display over other apps (rotate and dim), Notifications and battery (keep the link running).")
        Muted("Font: Jost is bundled in the app and published under the SIL Open Font License 1.1. The license text is in the app's licenses folder. The full notice is PRIVACY.md in the project.")
    }
}

@Composable
private fun ShareLogPage(back: () -> Unit) {
    var text by remember { mutableStateOf(com.rheo.ultracast.rtc.ShareTrace.text()) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    ScreenColumn {
        PageTop("Screen sharing log", back)
        Group {
            LinkRow("Refresh", "Show the newest steps", "") { text = com.rheo.ultracast.rtc.ShareTrace.text() }
            Divider()
            LinkRow("Copy", "Copy the whole log to paste into the chat", "") {
                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("UltraCast log", text))
            }
            Divider()
            LinkRow("Clear", "Start a fresh log", "") { com.rheo.ultracast.rtc.ShareTrace.clear(); text = com.rheo.ultracast.rtc.ShareTrace.text() }
        }
        Muted(text)
    }
}

@Composable
private fun FilesPage(session: UltraSession, back: () -> Unit) {
    val settings by session.settings.collectAsState()
    ScreenColumn {
        PageTop("Files", back)
        Label("Receiving")
        Group {
            MenuRow(
                "When a file arrives", "You always see the name and size first",
                listOf("every" to "Ask every time", "session" to "Ask once per connection", "auto" to "Accept automatically"),
                settings.receiveMode
            ) { session.updateSettings(settings.copy(receiveMode = it)) }
            Divider()
            MenuRow(
                "Save files to",
                if (settings.saveMode == "folder") "Downloads / UltraCast" else "You choose a place for every file",
                listOf("folder" to "UltraCast folder", "ask" to "Ask each time"),
                settings.saveMode
            ) { session.updateSettings(settings.copy(saveMode = it)) }
        }
        Label("Sending")
        Group {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Warn before big files", 15, weight = FontWeight.Medium)
                    Muted("Asks you to confirm first", 13)
                }
                Muted("above 1 GB", 13)
            }
        }
    }
}

@Composable
private fun TrustedPage(session: UltraSession, back: () -> Unit) {
    val trusted by session.trusted.collectAsState()
    var sure by remember { mutableStateOf<String?>(null) }
    ScreenColumn {
        PageTop("Trusted laptops", back)
        Muted("These laptops reconnect without a number. Remove one to make it pair again.")
        if (trusted.isEmpty()) {
            UCCard { Muted("No trusted laptops yet. Add one from Devices.") }
        } else {
            Group {
                for ((i, d) in trusted.withIndex()) {
                    if (i > 0) Divider()
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            T(d.name, 15, weight = FontWeight.Medium)
                            Muted(if (d.nearby) "Nearby" else "Not found on this network", 13)
                        }
                        val armed = sure == d.hid
                        UCButton(
                            if (armed) "Tap again" else "Remove",
                            { if (armed) { session.removeTrusted(d.hid); sure = null } else sure = d.hid },
                            kind = BtnKind.Danger
                        )
                    }
                }
            }
        }
    }
}

// ---------- small building blocks ----------

@Composable
private fun PageTop(title: String, back: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        UCButton("Back", back)
        Title(title)
    }
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    val uc = LocalUC.current
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().border(1.dp, uc.border, shape).background(uc.surface, shape)) { content() }
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(LocalUC.current.border))
}

@Composable
private fun SwitchRow(title: String, hint: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            T(title, 15, weight = FontWeight.Medium)
            Muted(hint, 13)
        }
        Switch(checked = on, onCheckedChange = onChange)
    }
}

@Composable
private fun LinkRow(title: String, hint: String, value: String, onClick: () -> Unit) {
    val uc = LocalUC.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable { onClick() }.padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            T(title, 15, weight = FontWeight.Medium)
            Muted(hint, 13)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (value.isNotEmpty()) Muted(value, 14)
            T(">", 15, uc.accent, mono = true)
        }
    }
}

/** A row that shows the current choice; tapping it opens a small menu. */
@Composable
private fun MenuRow(title: String, hint: String?, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    val uc = LocalUC.current
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { open = true }.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                T(title, 15, weight = FontWeight.Medium)
                if (hint != null) Muted(hint, 13)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Muted(options.firstOrNull { it.first == selected }?.second ?: "", 14)
                T("v", 14, uc.accent, mono = true)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.background(uc.raised)) {
            for ((value, label) in options) {
                DropdownMenuItem(
                    text = { T(label, 15, if (value == selected) uc.accent else uc.text) },
                    onClick = { open = false; onSelect(value) }
                )
            }
        }
    }
}
