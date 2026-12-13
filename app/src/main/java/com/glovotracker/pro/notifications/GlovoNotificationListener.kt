package com.glovotracker.pro.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.glovotracker.pro.GlovoApp
import com.glovotracker.pro.core.SignalSource
import com.glovotracker.pro.recognition.Observation
import com.glovotracker.pro.recognition.RecognitionDictionary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Solo procesa notificaciones de la app de Glovo y no guarda su texto. */
class GlovoNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        if (!n.packageName.contains("glovo", ignoreCase = true)) return
        val x = n.notification.extras
        val text = listOfNotNull(
            x.getCharSequence(Notification.EXTRA_TITLE),
            x.getCharSequence(Notification.EXTRA_TEXT),
            x.getCharSequence(Notification.EXTRA_BIG_TEXT)
        ).joinToString(" ")
        val cues = RecognitionDictionary.classify(text)
        if (cues.isEmpty()) return
        val now = System.currentTimeMillis()
        scope.launch {
            for (c in cues) GlovoApp.instance.container.coordinator.onSignal(Observation(SignalSource.NOTIFICATION, now, c))
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
