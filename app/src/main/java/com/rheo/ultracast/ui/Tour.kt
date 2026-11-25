package com.rheo.ultracast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val PAGES = listOf(
    "Connect once" to "Put the laptop on this phone's hotspot, open UltraCast on both, and add the laptop in Devices. After that it connects by itself.",
    "See it and use it" to "The laptop's screen shows up here. The small black square at the top right holds everything else: keyboard, files, power and more.",
    "You stay in charge" to "The laptop asks before you control it, and pressing Ctrl+Alt+J on the laptop stops control at once. Nothing leaves your hotspot."
)

/** The three-screen first-run intro. Skippable. */
@Composable
fun Tour(onDone: () -> Unit) {
    var page by remember { mutableStateOf(0) }
    Box(
        Modifier.fillMaxSize().background(Color(0xE60C0D0E)).pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.padding(24.dp)) {
            UCCard(glowOn = true) {
                Muted((page + 1).toString() + " of " + PAGES.size, 13)
                T(PAGES[page].first, 20, weight = FontWeight.SemiBold)
                T(PAGES[page].second, 15)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    UCButton("Skip", onDone, Modifier.weight(1f))
                    UCButton(if (page == PAGES.size - 1) "Done" else "Next", { if (page == PAGES.size - 1) onDone() else page += 1 }, Modifier.weight(1f), BtnKind.Primary)
                }
            }
        }
    }
}
