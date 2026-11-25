package com.rheo.ultracast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rheo.ultracast.core.Entry

enum class BtnKind { Normal, Primary, Danger }

/** Border (and a neon glow in dark mode) around something that is active. */
fun Modifier.glow(uc: UC, shape: Shape, on: Boolean): Modifier =
    if (on && uc.dark) this.shadow(12.dp, shape, ambientColor = uc.accent, spotColor = uc.accent).border(1.dp, uc.accent, shape)
    else if (on) this.border(1.dp, uc.accent, shape)
    else this.border(1.dp, uc.border, shape)

/** Text with an explicit colour, so it never depends on the surrounding defaults. */
@Composable
fun T(
    text: String,
    size: Int = 15,
    color: Color = LocalUC.current.text,
    weight: FontWeight = FontWeight.Normal,
    mono: Boolean = false,
    modifier: Modifier = Modifier,
    align: TextAlign? = null
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size.sp,
        fontWeight = weight,
        fontFamily = Jost,
        style = if (mono) androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum") else androidx.compose.ui.text.TextStyle.Default,
        textAlign = align,
        lineHeight = (size * 1.35f).sp
    )
}

@Composable
fun Title(text: String) = T(text, 26, weight = FontWeight.SemiBold)

@Composable
fun Muted(text: String, size: Int = 14, modifier: Modifier = Modifier) = T(text, size, LocalUC.current.muted, modifier = modifier)

@Composable
fun Label(text: String) =
    T(text.uppercase(), 12, LocalUC.current.muted, FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))

@Composable
fun UCCard(modifier: Modifier = Modifier, glowOn: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val uc = LocalUC.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .glow(uc, shape, glowOn)
            .background(uc.surface, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

@Composable
fun UCButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: BtnKind = BtnKind.Normal,
    enabled: Boolean = true
) {
    val uc = LocalUC.current
    val shape = RoundedCornerShape(12.dp)
    val fill = when (kind) {
        BtnKind.Primary -> uc.accent
        BtnKind.Danger -> Color.Transparent
        BtnKind.Normal -> uc.raised
    }
    val fg = when (kind) {
        BtnKind.Primary -> uc.onAccent
        BtnKind.Danger -> uc.bad
        BtnKind.Normal -> uc.text
    }
    val edge = when (kind) {
        BtnKind.Primary -> uc.accent
        BtnKind.Danger -> uc.bad
        BtnKind.Normal -> uc.border
    }
    // Guide: glow only on the active element, so primary buttons no longer glow.
    val glowMod = Modifier
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .then(glowMod)
            .clip(shape)
            .background(fill, shape)
            .border(1.dp, edge, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        T(text, 15, fg, FontWeight.SemiBold, align = TextAlign.Center)
    }
}

@Composable
fun Dot(on: Boolean, modifier: Modifier = Modifier) {
    val uc = LocalUC.current
    Box(modifier.size(10.dp).background(if (on) uc.accent else uc.border, CircleShape))
}

/** A list of choices shown as a card with radio dots. options = value to label. */
@Composable
fun ChoiceGroup(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    val uc = LocalUC.current
    UCCard {
        T(title, 15, weight = FontWeight.SemiBold)
        for ((value, label) in options) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.RadioButton) { onSelect(value) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val on = value == selected
                Box(
                    Modifier.size(22.dp).border(2.dp, if (on) uc.accent else uc.border, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (on) Box(Modifier.size(10.dp).background(uc.accent, CircleShape))
                }
                T(label, 15, if (on) uc.text else uc.muted)
            }
        }
    }
}

fun fmtSize(n: Long): String = when {
    n >= 1073741824L -> String.format("%.2f GB", n / 1073741824.0)
    n >= 1048576L -> String.format("%.1f MB", n / 1048576.0)
    else -> (maxOf(1L, n / 1024L)).toString() + " KB"
}

/** The transfer list: progress bars and Cancel. */
@Composable
fun Transfers(files: List<Entry>, onCancel: (String) -> Unit) {
    val uc = LocalUC.current
    if (files.isEmpty()) {
        Muted("Nothing sent or received yet.")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (e in files.take(6)) {
            val live = e.state == "sending" || e.state == "receiving" || e.state == "asking"
            val frac = if (e.size > 0) (e.done.toFloat() / e.size.toFloat()).coerceIn(0f, 1f) else if (e.state == "done") 1f else 0f
            val shape = RoundedCornerShape(12.dp)
            Column(
                Modifier.fillMaxWidth().border(1.dp, uc.border, shape).background(uc.bg, shape).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                T((if (e.dir == "in") "From laptop: " else "To laptop: ") + e.name + " (" + fmtSize(e.size) + ")", 13)
                val status = if (live) {
                    if (e.state == "asking") "Waiting..." else (frac * 100).toInt().toString() + "%"
                } else {
                    (if (e.note.isNotEmpty()) e.note else e.state) + (if (e.path.isNotEmpty()) " to " + e.path else "")
                }
                Muted(status, 12)
                Box(Modifier.fillMaxWidth().heightIn(min = 5.dp).background(uc.raised, CircleShape)) {
                    Box(Modifier.fillMaxWidth(frac).heightIn(min = 5.dp).background(if (e.state == "failed" || e.state == "rejected") uc.bad else uc.accent, CircleShape))
                }
                if (live) UCButton("Cancel", { onCancel(e.id) }, Modifier.fillMaxWidth())
            }
        }
    }
}
