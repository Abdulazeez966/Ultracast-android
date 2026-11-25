package com.rheo.ultracast.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.rheo.ultracast.UltraSession

private val Cyan = Color(0xFF22D3EE)

/** The menu button: a small black square with three stacked cyan lines. */
@Composable
fun Burger(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .size(40.dp)
            .background(Color.Black, shape)
            .border(1.dp, Cyan.copy(alpha = 0.35f), shape)
            .clickable(role = Role.Button, onClickLabel = "Menu", onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(22.dp)) {
            val w = size.width
            val sw = 2.6.dp.toPx()
            for (i in 0..2) {
                val y = size.height * (0.16f + 0.34f * i)
                drawLine(Cyan, Offset(0f, y), Offset(w, y), strokeWidth = sw, cap = StrokeCap.Round)
            }
        }
    }
}

class MenuEntry(val label: String, val enabled: Boolean = true, val danger: Boolean = false, val header: Boolean = false, val onClick: () -> Unit = {})

/** The drop-down under the menu button. Put it in a Box that fills the screen; it sits in the top right corner. */
@Composable
fun DropMenu(entries: List<MenuEntry>, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    // A see-through sheet behind the menu closes it when you tap anywhere else.
    Box(Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { onDismiss() })
    Column(
        modifier
            .width(240.dp)
            .heightIn(max = 420.dp)
            .background(Color.Black, shape)
            .border(1.dp, Cyan.copy(alpha = 0.45f), shape)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 6.dp)
    ) {
        for (e in entries) {
            if (e.header) {
                T(e.label.uppercase(), 11, Cyan.copy(alpha = 0.8f), FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp))
                continue
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .alpha(if (e.enabled) 1f else 0.4f)
                    .clickable(enabled = e.enabled, role = Role.Button) { onDismiss(); e.onClick() }
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                T(e.label, 15, if (e.danger) Color(0xFFF87171) else Color(0xFFE9EAEC), FontWeight.Medium)
            }
        }
    }
}

/** Power actions for the laptop. The laptop's owner confirms Sleep, Restart and Shut down on the laptop itself. */
@Composable
fun PowerDialog(session: UltraSession, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        UCCard(glowOn = true) {
            T("Laptop power", 18, weight = FontWeight.SemiBold)
            Muted("Sleep, Restart and Shut down show a question on the laptop first, so nothing happens by accident.", 13)
            UCButton("Lock the laptop", { session.sendPower("lock"); onClose() }, Modifier.fillMaxWidth(), BtnKind.Primary)
            UCButton("Sleep", { session.sendPower("sleep"); onClose() }, Modifier.fillMaxWidth())
            UCButton("Restart", { session.sendPower("restart"); onClose() }, Modifier.fillMaxWidth(), BtnKind.Danger)
            UCButton("Shut down", { session.sendPower("shutdown"); onClose() }, Modifier.fillMaxWidth(), BtnKind.Danger)
            UCButton("Cancel", onClose, Modifier.fillMaxWidth())
        }
    }
}

fun findActivity(c: Context): Activity? {
    var x: Context? = c
    while (x is ContextWrapper) {
        if (x is Activity) return x
        x = x.baseContext
    }
    return null
}

/** Open the floating window, or close it. If Android has not allowed "Display over other apps" yet, its page opens first. */
fun toggleFloat(ctx: Context, session: UltraSession, floating: Boolean) {
    if (floating) { session.setFloating(false); return }
    if (!Settings.canDrawOverlays(ctx)) { openOverlaySettings(ctx); return }
    session.setFloating(true)
    findActivity(ctx)?.moveTaskToBack(true)    // so the little window is seen over your other apps
}

fun openOverlaySettings(ctx: Context) {
    try {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) { }
}
