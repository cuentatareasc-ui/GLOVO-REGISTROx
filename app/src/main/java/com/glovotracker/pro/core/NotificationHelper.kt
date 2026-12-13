package com.glovotracker.pro.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.glovotracker.pro.R
import com.glovotracker.pro.ui.MainActivity

object NotificationHelper {
    const val CHANNEL = "tracking"
    const val ID_TRACKING = 101
    const val ID_OVERLAY = 102
    const val ID_CAPTURE = 103
    const val ID_TIMERS = 104
    const val ID_ALERT_BASE = 110
    const val ALERT_CHANNEL = "alerts"

    fun ensureChannel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Seguimiento de jornada", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    /** Aviso de retraso (restaurante / punto de entrega): canal de importancia alta, con sonido y vibración. */
    fun notifyDelay(c: Context, id: Int, title: String, text: String) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(ALERT_CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(ALERT_CHANNEL, "Avisos de retraso", NotificationManager.IMPORTANCE_HIGH))
        }
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(c, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        nm.notify(id, n)
    }

    fun build(c: Context, title: String, text: String, stopAction: PendingIntent?, stopLabel: String = "Detener"): Notification {
        ensureChannel(c)
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
        if (stopAction != null) b.addAction(0, stopLabel, stopAction)
        return b.build()
    }
}
