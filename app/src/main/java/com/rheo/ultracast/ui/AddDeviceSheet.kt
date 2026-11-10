package com.rheo.ultracast.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rheo.ultracast.Phase
import com.rheo.ultracast.UltraSession

/** The Add new device checklist: what is done, what is happening, what needs you. */
@Composable
fun AddDeviceSheet(session: UltraSession, onClose: () -> Unit) {
    val uc = LocalUC.current
    val laptops by session.laptops.collectAsState()
    val conn by session.conn.collectAsState()
    val open = laptops.filter { it.open }
    val stage = when (conn.phase) {
        Phase.IDLE -> 0
        Phase.CONNECTING -> 1
        Phase.NUMBER -> 2
        Phase.SECURING -> 3
        else -> -1
    }

    ScreenColumn {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Title("Add new device")
            UCButton("Close", onClose)
        }

        if (conn.phase == Phase.FAILED) {
            UCCard {
                T(conn.error ?: "Could not connect to the laptop.", 15, uc.warn)
                UCButton("Try again", { session.disconnect() }, Modifier.fillMaxWidth(), BtnKind.Primary)
                UCButton("Close", onClose, Modifier.fillMaxWidth())
            }
            return@ScreenColumn
        }

        UCCard {
            StepRow(
                "Phone hotspot found",
                if (stage >= 1 || laptops.isNotEmpty()) 2 else 1,
                if (stage < 1 && laptops.isEmpty()) "Join it from the laptop" else ""
            )
            StepRow(
                "UltraCast is open on the laptop",
                if (stage >= 1 || open.isNotEmpty()) 2 else 1,
                if (stage < 1 && open.isEmpty()) "Waiting" else ""
            )
            StepRow(
                if (stage >= 1 && conn.laptopName.isNotEmpty()) "Connecting to " + conn.laptopName else "Connecting to the laptop",
                if (stage == 1) 1 else if (stage > 1) 2 else 0
            )
            StepRow("Confirm the number", if (stage == 2) 1 else if (stage > 2) 2 else 0)
            StepRow("Securing the connection", if (stage == 3) 1 else 0)
        }

        if (stage == 0) {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            var scanNote by remember { mutableStateOf("") }
            UCButton("Scan the code on the laptop", {
                scanNote = ""
                scanPairingQr(ctx, { info -> session.addByAddress(info.hosts, info.port, info.name) }, { why -> scanNote = why })
            }, Modifier.fillMaxWidth(), BtnKind.Primary)
            if (scanNote.isNotEmpty()) Muted(scanNote, 13)
            if (open.isEmpty()) {
                UCCard {
                    T("No laptop is ready yet", 16, weight = FontWeight.SemiBold)
                    Muted("Open UltraCast on the laptop, go to Devices, press Add new device. Then this phone will list it here.")
                }
            } else {
                Label("Tap your laptop")
                for (l in open) {
                    val shape = RoundedCornerShape(16.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .glow(uc, shape, true)
                            .background(uc.surface, shape)
                            .clickable(role = Role.Button) { session.addNew(l) }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Dot(true)
                        Column(Modifier.weight(1f)) {
                            T(l.name, 16, weight = FontWeight.SemiBold)
                            Muted("Ready to add a new device", 13)
                        }
                        T("Add", 15, uc.accent, FontWeight.SemiBold)
                    }
                }
            }
        }

        if (stage == 2) {
            UCCard(glowOn = true) {
                T("Your laptop should show the same number. Only the laptop confirms.", 15, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                val digits = (conn.sas ?: "----").padEnd(4, '-').take(4)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    for (c in digits) {
                        val shape = RoundedCornerShape(12.dp)
                        Box(
                            Modifier
                                .padding(horizontal = 5.dp)
                                .width(56.dp)
                                .height(68.dp)
                                .background(uc.bg, shape)
                                .border(1.dp, uc.border, shape),
                            contentAlignment = Alignment.Center
                        ) {
                            T(c.toString(), 38, uc.accent, FontWeight.Medium, mono = true)
                        }
                    }
                }
                Muted("If the numbers are different, do not confirm: someone may be in between.", 13)
            }
        }

        Muted("A laptop stays trusted until you remove it in Devices.", 13)
    }
}
