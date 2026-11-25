package com.rheo.ultracast.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.rheo.ultracast.MainActivity
import com.rheo.ultracast.R

/**
 * A pop-up notification for when the laptop asks to see this phone while UltraCast is not on screen.
 * Android does not let an app open its own screens (or Android's "Start recording or casting?" box) from the background,
 * but a tap on a notification always may, so one tap here brings the app up and carries on with the request.
 */
object ShareNotice {
    const val EXTRA = "uc_share_tap"
    private const val CHANNEL = "ultracast_requests"
    private const val ID = 4107

    fun show(ctx: Context, title: String, text: String) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "UltraCast requests", NotificationManager.IMPORTANCE_HIGH))
            val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT).putExtra(EXTRA, true)
            val tap = PendingIntent.getActivity(ctx, 7, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(ctx)
            b.setSmallIcon(R.drawable.ic_mono).setContentTitle(title).setContentText(text).setContentIntent(tap).setAutoCancel(true).setCategory(Notification.CATEGORY_CALL)
            if (Build.VERSION.SDK_INT < 26) {
                @Suppress("DEPRECATION")
                b.setPriority(Notification.PRIORITY_HIGH)
            }
            nm.notify(ID, b.build())
        } catch (e: Exception) { /* no notification permission: the request just waits in the app */ }
    }

    fun clear(ctx: Context) {
        try { (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(ID) } catch (e: Exception) { }
    }
}
