package com.rheo.ultracast.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.rheo.ultracast.Phase
import com.rheo.ultracast.UltraSession

/** Devices: laptops this phone was added to, plus the Add new device sheet. */
@Composable
fun DevicesScreen(session: UltraSession, onOpenHistory: () -> Unit) {
    val trusted by session.trusted.collectAsState()
    val conn by session.conn.collectAsState()
    var sheet by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf<String?>(null) }

    if (sheet) {
        AddDeviceSheet(session) {
            sheet = false
            if (conn.phase != Phase.IDLE) session.disconnect()
        }
        return
    }

    ScreenColumn {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Title("Devices")
        }
        Muted("Laptops you trust. They connect without a new number.")
        UCButton("+ Add new device", { sheet = true }, Modifier.fillMaxWidth(), BtnKind.Primary)
        UCButton("Transfer history", onOpenHistory, Modifier.fillMaxWidth())

        // Connecting to a trusted laptop (not the Add flow): show what is happening.
        if (conn.phase == Phase.CONNECTING || conn.phase == Phase.SECURING || conn.phase == Phase.NUMBER) {
            UCCard(glowOn = true) {
                T("Connecting to " + conn.laptopName + "...", 15, weight = FontWeight.Medium)
                UCButton("Cancel", { session.disconnect() }, Modifier.fillMaxWidth())
            }
        } else if (conn.phase == Phase.FAILED) {
            UCCard {
                T(conn.error ?: "Could not connect to the laptop.", 15, LocalUC.current.warn)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    UCButton("Try again", { session.retry() }, Modifier.weight(1f), BtnKind.Primary)
                    UCButton("OK", { session.disconnect() }, Modifier.weight(1f))
                }
            }
        }

        Label("Your laptops")
        if (trusted.isEmpty()) {
            UCCard {
                T("No laptops yet", 16, weight = FontWeight.SemiBold)
                Muted("Add your laptop to see its screen here, or to use this phone from it.")
            }
        }
        for (d in trusted) {
            UCCard(glowOn = d.nearby) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Dot(d.nearby)
                    Column(Modifier.weight(1f)) {
                        T(d.name, 16, weight = FontWeight.SemiBold)
                        Muted(if (d.nearby) "Nearby" else "Not found on this network", 13)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    UCButton(
                        "Connect", { session.connectTrusted(d.hid) }, Modifier.weight(1f), BtnKind.Primary,
                        enabled = d.nearby && conn.phase == Phase.IDLE
                    )
                    val armed = sure == d.hid
                    UCButton(
                        if (armed) "Tap again to remove" else "Remove",
                        { if (armed) { session.removeTrusted(d.hid); sure = null } else sure = d.hid },
                        Modifier.weight(1f), BtnKind.Danger
                    )
                }
                if (!d.nearby) Muted("Join your phone's hotspot on the laptop and open UltraCast on it.", 13)
            }
        }
    }
}
