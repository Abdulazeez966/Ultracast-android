package com.rheo.ultracast.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.rheo.ultracast.UltraApplication
import com.rheo.ultracast.rtc.ShareTrace

/**
 * Exists only while this phone's screen is being shared. Android 14 and newer want a service of the "screen capture" kind that was
 * started fresh AFTER the person tapped Allow. Using a service of its own (instead of changing the link service's kind in mid-air)
 * is the documented way, and it ends when the share ends.
 */
class ShareService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val session = (application as UltraApplication).session
        try {
            val n = UltraService.buildNotification(this, "Sharing this phone's screen")
            if (Build.VERSION.SDK_INT >= 29) {
                var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                // Capturing the phone's sound while another app is in front needs the "microphone" kind (the microphone itself is never used).
                if (Build.VERSION.SDK_INT >= 30 && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                ShareTrace.add("Android: starting the screen-sharing service (types=" + type + ")")
                startForeground(NOTIF_ID, n, type)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (e: Exception) {
            ShareTrace.err("screen-sharing service", e)
            session.projectionFailed("Android would not let UltraCast share the screen. Try again.")
            return START_NOT_STICKY
        }
        session.projectionServiceReady()
        return START_NOT_STICKY
    }

    companion object {
        private const val NOTIF_ID = 8

        fun start(ctx: Context) {
            try {
                val i = Intent(ctx, ShareService::class.java)
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (e: Exception) { ShareTrace.err("starting the screen-sharing service", e) }
        }

        fun stop(ctx: Context) {
            try { ctx.stopService(Intent(ctx, ShareService::class.java)) } catch (e: Exception) { }
        }
    }
}
