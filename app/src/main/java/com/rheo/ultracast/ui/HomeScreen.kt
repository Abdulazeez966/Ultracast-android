package com.rheo.ultracast.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rheo.ultracast.Features
import com.rheo.ultracast.Phase
import com.rheo.ultracast.UltraSession

/** Home: choose what you want to do. Both choices lead to Devices (to connect a laptop first). */
@Composable
fun HomeScreen(session: UltraSession, onOpenAccessibility: () -> Unit, onChoose: (mode: String) -> Unit) {
    val conn by session.conn.collectAsState()
    val trusted by session.trusted.collectAsState()
    val screenChanged by session.screenChanged.collectAsState()
    ScreenColumn {
        Title("Home")
        val nearbyLaptop = trusted.firstOrNull { it.nearby }
        if (nearbyLaptop != null && conn.phase == Phase.IDLE) {
            UCCard(glowOn = true) {
                T(nearbyLaptop.name + " is nearby", 16, weight = FontWeight.SemiBold)
                UCButton("Connect", { session.connectTrusted(nearbyLaptop.hid) }, Modifier.fillMaxWidth(), BtnKind.Primary)
            }
        }
        if (screenChanged) {
            UCCard(glowOn = true) {
                T("The laptop changed this screen", 16, weight = FontWeight.SemiBold)
                Muted("It turned it sideways or blacked it out. Tap to put it back.")
                UCButton("Reset screen", { session.resetScreen() }, Modifier.fillMaxWidth(), BtnKind.Primary)
            }
        }
        SetupCard(onOpenAccessibility)
        Muted("What do you want to do?")
        UCCard {
            T("Phone controls this laptop", 18, weight = FontWeight.SemiBold)
            Muted("See your laptop here and use it by touch.")
            UCButton(if (conn.phase == Phase.CONNECTED) "Open Control" else "Choose a laptop", { onChoose("in") }, Modifier.fillMaxWidth(), BtnKind.Primary)
        }
        UCCard {
            T("This laptop controls the phone", 18, weight = FontWeight.SemiBold)
            if (Features.PHONE_SHARE) {
                Muted("Show this phone on the laptop and use it there.")
                UCButton(if (conn.phase == Phase.CONNECTED) "Open Control" else "Choose a laptop", { onChoose("out") }, Modifier.fillMaxWidth(), BtnKind.Primary)
            } else {
                Muted("Comes in the next version of UltraCast.")
                UCButton("Not available yet", {}, Modifier.fillMaxWidth(), enabled = false)
            }
        }
        UCCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val nearby = trusted.firstOrNull { it.nearby }
                Dot(conn.phase == Phase.CONNECTED || nearby != null)
                val line = when {
                    conn.phase == Phase.CONNECTED -> "Connected to " + conn.laptopName
                    conn.reconnecting -> "Lost the link. Reconnecting..."
                    conn.phase == Phase.CONNECTING || conn.phase == Phase.SECURING || conn.phase == Phase.NUMBER -> "Connecting to the laptop..."
                    nearby != null -> nearby.name + " is nearby"
                    else -> "No laptop connected"
                }
                T(line, 14)
            }
        }
    }
}
