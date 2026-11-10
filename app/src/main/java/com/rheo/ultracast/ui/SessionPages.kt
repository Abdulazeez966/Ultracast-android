package com.rheo.ultracast.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.rheo.ultracast.UltraSession

/** The Control tab while nothing is connected. */
@Composable
fun EmptyControlPage(onGoToDevices: () -> Unit) {
    ScreenColumn {
        Title("Control")
        UCCard {
            T("Not connected yet", 16, weight = FontWeight.SemiBold)
            Muted("Connect to a laptop first. Then this page shows the speed ring, the laptop's screen and everything you can do.")
            UCButton("Choose a laptop", onGoToDevices, Modifier.fillMaxWidth(), BtnKind.Primary)
        }
    }
}

/** The Control tab while the link dropped and the phone is winning it back by itself. */
@Composable
fun ReconnectingPage(session: UltraSession, laptopName: String) {
    ScreenColumn {
        Title("Control")
        UCCard(glowOn = true) {
            T("Lost the link to " + (if (laptopName.isEmpty()) "the laptop" else laptopName), 16, weight = FontWeight.SemiBold)
            Muted("UltraCast is winning it back by itself. This takes a few seconds. Keep the laptop on this phone's hotspot with UltraCast open.")
            UCButton("Disconnect", { session.disconnect() }, Modifier.fillMaxWidth(), BtnKind.Danger)
        }
    }
}
