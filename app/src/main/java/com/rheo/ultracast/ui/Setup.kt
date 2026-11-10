package com.rheo.ultracast.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rheo.ultracast.service.UltraAccessibilityService
import kotlinx.coroutines.delay

/** One thing Android must allow, in plain words, and whether it is allowed now. */
private class SetupItem(val title: String, val hint: String, val ok: Boolean, val open: () -> Unit)

private fun launch(ctx: Context, i: Intent) {
    try { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i) } catch (e: Exception) { }
}

private fun items(ctx: Context, openAccessibility: () -> Unit): List<SetupItem> {
    val pkg = ctx.packageName
    val notifOk = if (Build.VERSION.SDK_INT >= 33) ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED else true
    val overlayOk = try { Settings.canDrawOverlays(ctx) } catch (e: Exception) { false }
    val battOk = try { (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(pkg) } catch (e: Exception) { true }
    return listOf(
        SetupItem("Notifications", "Lets the \"connected\" note stay, which keeps the link alive when you use other apps", notifOk) {
            launch(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg))
        },
        SetupItem("No battery limit", "Stops Android from putting UltraCast to sleep while you are in another app", battOk) {
            launch(ctx, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg")))
        },
        SetupItem("Accessibility", "Lets the laptop tap and type on this phone", UltraAccessibilityService.instance != null) { openAccessibility() },
        SetupItem("Display over other apps", "For the floating window, turning the screen and dim mode", overlayOk) { openOverlaySettings(ctx) }
    )
}

/** A short checklist of what Android still has to allow. Disappears when everything is allowed (or when you tap Not now). */
@Composable
fun SetupCard(onOpenAccessibility: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var hidden by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick += 1 } }   // Android's own pages change these, so look again now and then
    val list = remember(tick) { items(ctx, onOpenAccessibility) }
    val done = list.count { it.ok }
    if (hidden || done == list.size) return
    UCCard {
        T("Set up UltraCast: " + done + " of " + list.size + " allowed", 16, weight = FontWeight.SemiBold)
        Muted("Each one is a single tap and takes you to the right Android page.", 13)
        for (item in list) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Dot(item.ok)
                Column(Modifier.weight(1f)) {
                    T(item.title, 15, weight = FontWeight.Medium)
                    Muted(item.hint, 13)
                }
                if (!item.ok) UCButton("Allow", item.open)
            }
        }
        UCButton("Not now", { hidden = true }, Modifier.fillMaxWidth())
    }
}
