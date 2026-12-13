package com.glovotracker.pro.tracking

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.glovotracker.pro.GlovoApp
import com.glovotracker.pro.core.Formatters
import com.glovotracker.pro.core.NotificationHelper
import com.glovotracker.pro.core.Permissions
import com.glovotracker.pro.gps.DelayAlert
import com.glovotracker.pro.gps.RawFix
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Servicio en primer plano con notificación persistente y botón para detener el GPS. */
class TrackingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fixes = Channel<RawFix>(Channel.UNLIMITED)
    private var started = false
    private val client by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val coordinator get() = GlovoApp.instance.container.coordinator

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            for (l in result.locations) {
                fixes.trySend(
                    RawFix(
                        ts = l.time, lat = l.latitude, lon = l.longitude,
                        accuracyM = if (l.hasAccuracy()) l.accuracy else 99f,
                        speedMps = if (l.hasSpeed()) l.speed else null,
                        bearingDeg = if (l.hasBearing()) l.bearing else null
                    )
                )
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTracking()
            return START_NOT_STICKY
        }
        if (!Permissions.hasLocation(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this, NotificationHelper.ID_TRACKING, notification("GPS activo", "Registrando la jornada"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        )
        if (!started) {
            started = true
            running.value = true
            scope.launch {
                coordinator.restore()
                coordinator.startShift()
                for (f in fixes) coordinator.onLocation(f)
            }
            scope.launch {
                while (isActive) {
                    delay(15_000)
                    val g = coordinator.gps.value
                    val st = coordinator.order.value?.state?.label ?: "SIN PEDIDO"
                    val nm = getSystemService(android.app.NotificationManager::class.java)
                    nm.notify(NotificationHelper.ID_TRACKING, notification("GPS activo - $st", String.format("%.2f km", g.distanceKm)))
                }
            }
            scope.launch {
                // Reglas por tiempo (parada >= 5 min, etc.) y avisos de retraso, aunque no lleguen fixes nuevos.
                val alerted = HashSet<String>()
                while (isActive) {
                    delay(3_000)
                    coordinator.tick()
                    val g = coordinator.gps.value
                    val o = coordinator.order.value
                    val stoppedMs = System.currentTimeMillis() - g.motionSinceMs
                    val kind = DelayAlert.check(o?.state, g.motion, stoppedMs)
                    if (o != null && kind != null && alerted.add("${o.id}:${kind.name}")) {
                        NotificationHelper.notifyDelay(
                            this@TrackingService, NotificationHelper.ID_ALERT_BASE + kind.ordinal, kind.label,
                            "Llevas ${Formatters.mmss(stoppedMs)} parado (aviso a los ${kind.thresholdMs / 60_000} min)"
                        )
                    }
                }
            }
            requestUpdates()
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates() {
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L)
            .setMinUpdateIntervalMillis(1000L)
            .setWaitForAccurateLocation(false)
            .build()
        try {
            client.requestLocationUpdates(req, callback, Looper.getMainLooper())
        } catch (e: SecurityException) {
            stopTracking()
        }
    }

    private fun stopTracking() {
        client.removeLocationUpdates(callback)
        running.value = false
        scope.launch {
            coordinator.stopShift()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun notification(title: String, text: String) = NotificationHelper.build(
        this, "Glovo Tracker Pro - $title", text,
        PendingIntent.getService(
            this, 1, Intent(this, TrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        ),
        "Detener GPS"
    )

    override fun onDestroy() {
        running.value = false
        try { client.removeLocationUpdates(callback) } catch (_: Exception) { }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.glovotracker.pro.STOP_TRACKING"
        private val _running = MutableStateFlow(false)
        val running: MutableStateFlow<Boolean> get() = _running
        val isRunning: StateFlow<Boolean> get() = _running

        fun start(c: Context) = ContextCompat.startForegroundService(c, Intent(c, TrackingService::class.java))
        fun stop(c: Context) = c.startService(Intent(c, TrackingService::class.java).setAction(ACTION_STOP))
    }
}
