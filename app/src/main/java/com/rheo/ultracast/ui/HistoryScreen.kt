package com.rheo.ultracast.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rheo.ultracast.UltraSession
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Every file sent or received, newest first. Opened from the connected page or from Devices. */
@Composable
fun HistoryScreen(session: UltraSession, onBack: () -> Unit) {
    val items by session.history.collectAsState()
    var sure by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()) }
    BackHandler { onBack() }
    ScreenColumn {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            UCButton("Back", onBack)
            Title("Transfer history")
        }
        if (items.isEmpty()) {
            UCCard { Muted("Nothing sent or received yet. Finished transfers will be listed here.") }
        } else {
            for (h in items) {
                UCCard {
                    T((if (h.dir == "in") "From laptop: " else "To laptop: ") + h.name, 15, weight = FontWeight.Medium)
                    val result = if (h.note.isNotEmpty()) h.note else h.state
                    Muted(fmtSize(h.size) + "  -  " + result + "  -  " + fmt.format(Date(h.time)), 13)
                    if (h.path.isNotEmpty() && h.state == "done") Muted(h.path, 12)
                }
            }
            UCButton(
                if (sure) "Tap again to clear" else "Clear history",
                { if (sure) { session.clearHistory(); sure = false } else sure = true },
                Modifier.fillMaxWidth(), BtnKind.Danger
            )
        }
    }
}
