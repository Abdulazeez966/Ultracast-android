package com.rheo.ultracast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** A small rounded label, like "Excellent". */
@Composable
fun Pill(text: String, color: Color = LocalUC.current.accent) {
    val shape = RoundedCornerShape(50)
    Box(Modifier.border(1.dp, color, shape).padding(horizontal = 12.dp, vertical = 3.dp)) {
        T(text, 12, color, FontWeight.SemiBold)
    }
}

/** A row of choices where exactly one is on (like the direction switch). options = value to label. */
@Composable
fun Segment(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val uc = LocalUC.current
    val outer = RoundedCornerShape(14.dp)
    val inner = RoundedCornerShape(10.dp)
    Row(
        modifier
            .fillMaxWidth()
            .border(1.dp, uc.border, outer)
            .background(uc.bg, outer)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for ((value, label) in options) {
            val on = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(inner)
                    .background(if (on) uc.raised else Color.Transparent, inner)
                    .border(1.dp, if (on) uc.accent else Color.Transparent, inner)
                    .clickable(role = Role.Tab) { onSelect(value) }
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                T(label, 13, if (on) uc.accent else uc.muted, FontWeight.SemiBold, align = TextAlign.Center)
            }
        }
    }
}

/** The usual page: scrolls if the phone is small. */
@Composable
fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

/** One line of a checklist. state: 0 = later, 1 = happening now, 2 = done. */
@Composable
fun StepRow(label: String, state: Int, tag: String = "") {
    val uc = LocalUC.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val edge = if (state == 0) uc.border else uc.accent
        val fill = if (state == 2) uc.accent else Color.Transparent
        Box(
            Modifier
                .size(22.dp)
                .background(fill, CircleShape)
                .border(2.dp, edge, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (state == 2) T("✓", 12, uc.onAccent, FontWeight.Bold)
        }
        T(label, 15, if (state == 0) uc.muted else uc.text, if (state == 1) FontWeight.Medium else FontWeight.Normal, modifier = Modifier.weight(1f))
        if (tag.isNotEmpty()) T(tag, 13, if (state == 1) uc.accent else uc.muted)
    }
}
