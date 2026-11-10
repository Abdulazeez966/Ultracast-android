package com.rheo.ultracast.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.rheo.ultracast.MainActivity
import com.rheo.ultracast.R
import com.rheo.ultracast.UltraApplication

/**
 * Keeps UltraCast alive while this phone is connected to a laptop, even when you are in another app.
 * (Android switches off apps that are not on screen; a running service with a notification is how an app says "I am in use".)
 * It also holds the WiFi awake. Sharing this phone's screen needs the same service, started in "projection" mode.
 */
class UltraService : Service() {
    private var wifi: WifiManager.WifiLock? = null
    private var cpu: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val session = (application as UltraApplication).session
        if (intent?.action == ACT_DISCONNECT) {
            session.disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        val projection = intent?.getBooleanExtra(EXTRA_PROJECTION, false) == true
        val text = intent?.getStringExtra(EXTRA_TEXT) ?: "Connected"
        try {
            val n = buildNotification(this, text)
            if (Build.VERSION.SDK_INT >= 29) {
                var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                if (projection) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                // Capturing sound while another app is in front needs the service to say it may use the "microphone" (never used for the microphone itself).
                if (projection && Build.VERSION.SDK_INT >= 30 && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                // A fresh start of the "screen sharing" kind, after the permission, is what Android 14+ checks for.
                if (projection) try { stopForeground(Service.STOP_FOREGROUND_DETACH) } catch (e: Exception) { }
                com.rheo.ultracast.rtc.ShareTrace.add("Android: starting the background service (projection=" + projection + ", types=" + type + ")")
                startForeground(NOTIF_ID, n, type)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (e: Exception) {
            com.rheo.ultracast.rtc.ShareTrace.err("background service for screen sharing", e)
            if (projection) session.projectionFailed("Android would not let UltraCast share the screen. Try again.")
            return START_NOT_STICKY
        }
        holdLocks()
        if (projection) session.projectionServiceReady()
        return START_NOT_STICKY
    }

    private fun holdLocks() {
        try {
            if (wifi == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
                wifi = wm.createWifiLock(mode, "UltraCast:wifi").also { it.setReferenceCounted(false); it.acquire() }
            }
            if (cpu == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                cpu = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "UltraCast:link").also { it.setReferenceCounted(false); it.acquire() }
            }
        } catch (e: Exception) { /* the link still works, it just may sleep sooner */ }
    }

    override fun onDestroy() {
        try { wifi?.release() } catch (e: Exception) { }
        try { cpu?.release() } catch (e: Exception) { }
        wifi = null; cpu = null
        super.onDestroy()
    }

    companion object {
        const val ACT_DISCONNECT = "com.rheo.ultracast.DISCONNECT"
        const val EXTRA_PROJECTION = "projection"
        const val EXTRA_TEXT = "text"
        private const val CHANNEL = "uc-link"
        private const val NOTIF_ID = 7

        /** Start (or restart in projection mode). Safe to call from anywhere; a refusal by Android is swallowed. */
        fun start(ctx: Context, text: String, projection: Boolean = false) {
            try {
                val i = Intent(ctx, UltraService::class.java).putExtra(EXTRA_TEXT, text).putExtra(EXTRA_PROJECTION, projection)
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (e: Exception) { }
        }

        fun stop(ctx: Context) {
            try { ctx.stopService(Intent(ctx, UltraService::class.java)) } catch (e: Exception) { }
        }

        /** Change the words in the notification without restarting anything (works while in the background). */
        fun update(ctx: Context, text: String) {
            try {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIF_ID, buildNotification(ctx, text))
            } catch (e: Exception) { }
        }

        private fun buildNotification(ctx: Context, text: String): Notification {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "UltraCast connection", NotificationManager.IMPORTANCE_LOW))
            }
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT), flags)
            val stop = PendingIntent.getService(ctx, 1, Intent(ctx, UltraService::class.java).setAction(ACT_DISCONNECT), flags)
            val clipIntent = PendingIntent.getActivity(ctx, 2, Intent(ctx, com.rheo.ultracast.ClipSendActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_NO_ANIMATION), flags)
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(ctx)
            return b.setSmallIcon(R.drawable.ic_fg)
                .setContentTitle("UltraCast")
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(@Suppress("DEPRECATION") Notification.Action.Builder(0, "Send clipboard", clipIntent).build())
                .addAction(@Suppress("DEPRECATION") Notification.Action.Builder(0, "Disconnect", stop).build())
                .build()
        }
    }
}
