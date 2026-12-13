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
import com.glovotracker.pro.core.NotificationHelper
import com.glovotracker.pro.core.TimerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Minimapa flotante (TYPE_APPLICATION_OVERLAY) con tres modos: normal, compacto y minimizado. */
class FloatingMapService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val container get() = GlovoApp.instance.container
    private lateinit var wm: WindowManager
    private var root: LinearLayout? = null
    private lateinit var params: WindowManager.LayoutParams
    private var mode = MODE_NORMAL

    private lateinit var map: MiniMapView
    private lateinit var header: LinearLayout
    private lateinit var title: TextView
    private lateinit var info: TextView
    private lateinit var timersText: TextView
    private lateinit var bubble: TextView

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
            this, 3, Intent(this, FloatingMapService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        ServiceCompat.startForeground(
            this, NotificationHelper.ID_OVERLAY,
            NotificationHelper.build(this, "Glovo Tracker Pro - minimapa", "Minimapa flotante activo", stop, "Cerrar minimapa"),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        if (root == null) {
            mode = container.settings.overlayMode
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

    private fun buildView() {
        wm = getSystemService(WindowManager::class.java)
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = container.settings.overlayX
            y = container.settings.overlayY
        }

        val r = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(0xE6102027.toInt()); cornerRadius = dp(10).toFloat() }
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        title = label(10f).apply { layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f); maxLines = 1 }
        header.addView(title)
        header.addView(button("⤢") { setMode(if (mode == MODE_NORMAL) MODE_COMPACT else MODE_NORMAL) })
        header.addView(button("–") { setMode(MODE_MINIMIZED) })
        header.addView(button("✕") { stopSelf() })
        map = MiniMapView(this)
        info = label(11f)
        timersText = label(11f).apply { typeface = Typeface.MONOSPACE }
        r.addView(header)
        r.addView(map)
        r.addView(info)
        r.addView(timersText)

        bubble = TextView(this).apply {
            text = "G"; setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF00A082.toInt()) }
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        }
        r.addView(bubble)

        val drag = View.OnTouchListener(dragListener())
        r.setOnTouchListener(drag)
        map.setOnTouchListener(drag)
        bubble.setOnTouchListener(drag)
        root = r
        applyMode()
        wm.addView(r, params)
    }

    private fun label(size: Float) = TextView(this).apply { setTextColor(Color.WHITE); textSize = size; setPadding(dp(2), 0, dp(2), 0) }

    private fun button(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t; setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
        setPadding(dp(8), dp(2), dp(8), dp(2))
        setOnClickListener { onClick() }
    }

    /** Arrastre; un toque sin movimiento sobre la burbuja minimizada restaura el modo anterior. */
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
                    container.settings.overlayX = params.x
                    container.settings.overlayY = params.y
                    if (!moved && v === bubble) setMode(MODE_NORMAL)
                    true
                }
                else -> false
            }
        }
    }

    private fun setMode(m: Int) {
        mode = m
        container.settings.overlayMode = m
        applyMode()
        render()
    }

    private fun applyMode() {
        val minimized = mode == MODE_MINIMIZED
        header.visibility = if (minimized) View.GONE else View.VISIBLE
        map.visibility = if (minimized) View.GONE else View.VISIBLE
        info.visibility = if (minimized) View.GONE else View.VISIBLE
        timersText.visibility = if (minimized) View.GONE else View.VISIBLE
        bubble.visibility = if (minimized) View.VISIBLE else View.GONE
        if (!minimized) {
            val side = if (mode == MODE_NORMAL) dp(180) else dp(110)
            val hgt = if (mode == MODE_NORMAL) dp(220) else dp(110)
            map.layoutParams = LinearLayout.LayoutParams(side, hgt)
        }
    }

    private fun icon(s: TimerStatus) = when (s) {
        TimerStatus.ACTIVE -> "●"; TimerStatus.COMPLETED -> "✓"; TimerStatus.PAUSED -> "⏸"; TimerStatus.PENDING -> "○"
    }

    private fun render() {
        val r = root ?: return
        val c = container.coordinator
        val d = MiniMapDataBuilder.build(c.order.value, c.gps.value, c.track.value, System.currentTimeMillis())
        title.text = d.stateLabel
        map.setData(d)
        info.text = String.format("%.0f km/h · %.2f km", d.speedKmh, d.distanceKm)
        val short = arrayOf("Recog", "A rest", "A cli", "Entreg")
        timersText.text = if (mode == MODE_NORMAL) {
            d.timers.joinToString("\n") { "${icon(it.status)} ${it.kind.number} ${Formatters.mmss(it.elapsedMs)}  ${short[it.kind.number - 1]}" }
        } else {
            d.timers.joinToString(" ") { "${it.kind.number}${icon(it.status)}${Formatters.mmss(it.elapsedMs)}" }
        }
        timersText.textSize = if (mode == MODE_NORMAL) 11f else 8f
        if (mode == MODE_MINIMIZED) {
            val active = d.timers.firstOrNull { it.status == TimerStatus.ACTIVE }
            bubble.text = if (active != null) Formatters.mmss(active.elapsedMs) else "G"
            bubble.textSize = if (active != null) 11f else 16f
        }
        r.post {
            val loc = IntArray(2)
            r.getLocationOnScreen(loc)
            container.overlayBounds = Rect(loc[0], loc[1], loc[0] + r.width, loc[1] + r.height)
        }
    }

    private fun removeView() {
        root?.let { try { wm.removeView(it) } catch (_: Exception) { } }
        root = null
        container.overlayBounds = null
        running.value = false
    }

    override fun onDestroy() {
        removeView()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.glovotracker.pro.STOP_OVERLAY"
        const val MODE_NORMAL = 0
        const val MODE_COMPACT = 1
        const val MODE_MINIMIZED = 2
        val running = MutableStateFlow(false)

        fun start(c: Context) = ContextCompat.startForegroundService(c, Intent(c, FloatingMapService::class.java))
        fun stop(c: Context) { c.startService(Intent(c, FloatingMapService::class.java).setAction(ACTION_STOP)) }
    }
}
