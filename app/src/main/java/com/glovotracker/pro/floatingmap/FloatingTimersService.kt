package com.glovotracker.pro.floatingmap

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.glovotracker.pro.GlovoApp
import com.glovotracker.pro.core.Formatters
import com.glovotracker.pro.core.MotionState
import com.glovotracker.pro.core.NotificationHelper
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.core.TimerStatus
import com.glovotracker.pro.gps.DelayAlert
import com.glovotracker.pro.gps.StopClassifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Ventana flotante pequeña con los cronómetros: tramo actual (conduciendo / parado, se reinicia en cada cambio),
 * motivo probable de la parada y los cuatro cronómetros de fase. Se pone roja al superar el límite de retraso.
 */
class FloatingTimersService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val container get() = GlovoApp.instance.container
    private lateinit var wm: WindowManager
    private var root: LinearLayout? = null
    private lateinit var params: WindowManager.LayoutParams
    private var minimized = false

    private lateinit var header: LinearLayout
    private lateinit var title: TextView
    private lateinit var segment: TextView
    private lateinit var detail: TextView
    private lateinit var timersText: TextView
    private lateinit var alertText: TextView
    private lateinit var bubble: TextView
    private lateinit var bg: GradientDrawable
    private var alertShown = false

    override fun onBind(intent: Intent?): IBinder? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            removeView()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val stop = PendingIntent.getService(
            this, 4, Intent(this, FloatingTimersService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        ServiceCompat.startForeground(
            this, NotificationHelper.ID_TIMERS,
            NotificationHelper.build(this, "Glovo Tracker Pro - cronómetros", "Ventana de cronómetros activa", stop, "Cerrar cronómetros"),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        if (root == null) {
            minimized = container.settings.timersMode == 1
            buildView()
            running.value = true
            scope.launch {
                while (isActive) {
                    render()
                    delay(1000)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun label(size: Float) = TextView(this).apply {
        setTextColor(Color.WHITE); textSize = size; setPadding(dp(2), 0, dp(2), 0)
    }

    private fun button(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t; setTextColor(Color.WHITE); textSize = 14f; gravity = Gravity.CENTER
        setPadding(dp(8), dp(1), dp(8), dp(1))
        setOnClickListener { onClick() }
    }

    private fun buildView() {
        wm = getSystemService(WindowManager::class.java)
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = container.settings.timersX
            y = container.settings.timersY
        }

        bg = GradientDrawable().apply { setColor(NORMAL_BG); cornerRadius = dp(10).toFloat() }
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        title = label(10f).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
        }
        header.addView(title)
        header.addView(button("–") { setMinimized(true) })
        header.addView(button("✕") { stopSelf() })
        segment = label(18f).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
        detail = label(10f)
        timersText = label(11f).apply { typeface = Typeface.MONOSPACE }
        alertText = label(11f).apply { typeface = Typeface.DEFAULT_BOLD; setTextColor(0xFFFFEB3B.toInt()); visibility = View.GONE }
        r.addView(header)
        r.addView(segment)
        r.addView(detail)
        r.addView(timersText)
        r.addView(alertText)

        bubble = TextView(this).apply {
            text = "G"; setTextColor(Color.WHITE); textSize = 12f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF00A082.toInt()) }
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
        }
        r.addView(bubble)

        val drag = View.OnTouchListener(dragListener())
        r.setOnTouchListener(drag)
        bubble.setOnTouchListener(drag)
        segment.setOnTouchListener(drag)
        timersText.setOnTouchListener(drag)
        root = r
        applyMode()
        wm.addView(r, params)
    }

    /** Arrastre; un toque sin movimiento sobre la burbuja la expande de nuevo. */
    private fun dragListener(): (View, MotionEvent) -> Boolean {
        var sx = 0f; var sy = 0f; var px = 0; var py = 0; var moved = false
        return { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; px = params.x; py = params.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if (Math.abs(dx) > 8 || Math.abs(dy) > 8) moved = true
                    params.x = px + dx; params.y = py + dy
                    root?.let { wm.updateViewLayout(it, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    container.settings.timersX = params.x
                    container.settings.timersY = params.y
                    if (!moved && v === bubble) setMinimized(false)
                    true
                }
                else -> false
            }
        }
    }

    private fun setMinimized(m: Boolean) {
        minimized = m
        container.settings.timersMode = if (m) 1 else 0
        applyMode()
        render()
    }

    private fun applyMode() {
        val vis = if (minimized) View.GONE else View.VISIBLE
        header.visibility = vis
        segment.visibility = vis
        detail.visibility = vis
        timersText.visibility = vis
        if (minimized) alertText.visibility = View.GONE
        bubble.visibility = if (minimized) View.VISIBLE else View.GONE
    }

    private fun icon(s: TimerStatus) = when (s) {
        TimerStatus.ACTIVE -> "●"; TimerStatus.COMPLETED -> "✓"; TimerStatus.PAUSED -> "⏸"; TimerStatus.PENDING -> "○"
    }

    private fun phaseTitle(s: OrderState) = when (s) {
        OrderState.SIN_PEDIDO -> "Sin pedido"
        OrderState.PEDIDO_DISPONIBLE -> "Pedido disponible"
        OrderState.DESPLAZAMIENTO_RESTAURANTE -> "Hacia el restaurante"
        OrderState.EN_RESTAURANTE -> "En el restaurante (recogida)"
        OrderState.RECOGIDA_CONFIRMADA -> "Recogida confirmada"
        OrderState.DESPLAZAMIENTO_CLIENTE -> "Hacia el cliente"
        OrderState.EN_PUNTO_ENTREGA -> "En el punto de entrega"
        OrderState.ENTREGA_CONFIRMADA, OrderState.PEDIDO_COMPLETADO -> "Entregado"
        OrderState.ESTADO_DESCONOCIDO -> "Estado desconocido"
    }

    private fun render() {
        val r = root ?: return
        val c = container.coordinator
        val o = c.order.value
        val g = c.gps.value
        val now = System.currentTimeMillis()
        val state = o?.state ?: OrderState.SIN_PEDIDO
        val segMs = if (g.motionSinceMs > 0L) (now - g.motionSinceMs).coerceAtLeast(0L) else 0L
        val stopped = g.motion == MotionState.STOPPED

        title.text = phaseTitle(state)
        if (stopped) {
            val snap = c.stop.value
            val reason = if (snap != null) StopClassifier.classify(snap, now).label else "Parada"
            segment.text = "⏸ ${Formatters.mmss(segMs)}"
            detail.text = "Parado · $reason"
        } else {
            segment.text = "▶ ${Formatters.mmss(segMs)}"
            detail.text = String.format("Conduciendo · %.0f km/h", g.speedKmh)
        }

        val short = arrayOf("Recogida", "A restaur.", "A cliente", "Entrega")
        timersText.text = TimerKind.values().joinToString("\n") { k ->
            val t = o?.timers?.get(k)
            val st = t?.status() ?: TimerStatus.PENDING
            "${icon(st)} ${short[k.number - 1].padEnd(10)} ${Formatters.mmss(t?.elapsedMs(now) ?: 0L)}"
        }

        val delay = DelayAlert.check(o?.state, g.motion, segMs)
        if (delay != null && !minimized) {
            alertText.text = "⚠ ${delay.label}: ${Formatters.mmss(segMs)}"
            alertText.visibility = View.VISIBLE
        } else {
            alertText.visibility = View.GONE
        }
        if ((delay != null) != alertShown) {
            alertShown = delay != null
            bg.setColor(if (alertShown) ALERT_BG else NORMAL_BG)
        }

        if (minimized) {
            bubble.text = Formatters.mmss(segMs)
            bubble.textSize = 11f
        }
        r.post {
            val loc = IntArray(2)
            r.getLocationOnScreen(loc)
            container.timersBounds = Rect(loc[0], loc[1], loc[0] + r.width, loc[1] + r.height)
        }
    }

    private fun removeView() {
        root?.let { try { wm.removeView(it) } catch (_: Exception) { } }
        root = null
        container.timersBounds = null
        running.value = false
    }

    override fun onDestroy() {
        removeView()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.glovotracker.pro.STOP_TIMERS"
        private const val NORMAL_BG = 0xE6102027.toInt()
        private const val ALERT_BG = 0xF2B71C1C.toInt()
        val running = MutableStateFlow(false)

        fun start(c: Context) = ContextCompat.startForegroundService(c, Intent(c, FloatingTimersService::class.java))
        fun stop(c: Context) { c.startService(Intent(c, FloatingTimersService::class.java).setAction(ACTION_STOP)) }
    }
}
