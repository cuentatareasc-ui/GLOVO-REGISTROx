package com.glovocopiloto

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File

/**
 * Panel flotante (fase, cuenta atrás, alertas, pregunta de semáforo) y minimapa.
 * Los textos mostrados evitan a propósito las palabras clave del FaseDetector,
 * porque el OCR también "ve" este overlay.
 */
class OverlayManager(private val ctx: Context) {
    private val themed = ContextThemeWrapper(ctx, android.R.style.Theme_Material_Light)
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())

    private lateinit var panel: LinearLayout
    private lateinit var faseTv: TextView
    private lateinit var timerTv: TextView
    private lateinit var alertTv: TextView
    private lateinit var preguntaBox: LinearLayout
    private var map: MapView? = null
    private var yo: Marker? = null
    private var dest: Marker? = null
    private var ocultarPregunta: Runnable? = null

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun params(w: Int, h: Int, gravity: Int, x: Int, y: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT
    ).apply { this.gravity = gravity; this.x = x; this.y = y }

    fun mostrar() {
        faseTv = TextView(themed).apply { setTextColor(Tema(Prefs(ctx)).acento); textSize = 13f }
        timerTv = TextView(themed).apply { setTextColor(Color.WHITE); textSize = 30f; text = "--:--" }
        alertTv = TextView(themed).apply {
            setTextColor(Color.YELLOW); textSize = 14f; visibility = View.GONE
            setOnClickListener { visibility = View.GONE }
        }
        preguntaBox = LinearLayout(themed).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        panel = LinearLayout(themed).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(Color.argb(220, 18, 18, 20)); cornerRadius = dp(18).toFloat() }
            setPadding(dp(10), dp(8), dp(10), dp(8))
            addView(faseTv); addView(timerTv); addView(alertTv); addView(preguntaBox)
        }
        wm.addView(panel, params(dp(190), WindowManager.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END, dp(8), dp(90)))

        Configuration.getInstance().apply {
            userAgentValue = ctx.packageName
            osmdroidBasePath = File(ctx.filesDir, "osm")
            osmdroidTileCache = File(ctx.filesDir, "osm/tiles")
        }
        val mv = MapView(themed).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(false)
            controller.setZoom(16.0)
            setBackgroundColor(Color.LTGRAY)
        }
        map = mv
        yo = Marker(mv).apply { title = "Yo"; mv.overlays.add(this) }
        wm.addView(mv, params(dp(150), dp(150), Gravity.TOP or Gravity.START, dp(8), dp(150)))
    }

    fun setFase(f: Fase) = main.post { faseTv.text = f.etiqueta }

    fun setTimer(seg: Int?) = main.post {
        if (seg == null) { timerTv.text = "--:--"; timerTv.setTextColor(Color.WHITE); return@post }
        val a = Math.abs(seg)
        timerTv.text = "${if (seg < 0) "-" else ""}%02d:%02d".format(a / 60, a % 60)
        timerTv.setTextColor(if (seg < 0) Color.RED else Color.WHITE)
    }

    fun alerta(msg: String) = main.post { alertTv.text = msg; alertTv.visibility = View.VISIBLE }

    fun preguntarParada(onSemaforo: () -> Unit, onOtro: () -> Unit, onSinRespuesta: () -> Unit) = main.post {
        preguntaBox.removeAllViews()
        preguntaBox.addView(TextView(themed).apply { text = "¿Semáforo?"; setTextColor(Color.WHITE) })
        fun cerrar() { preguntaBox.visibility = View.GONE; ocultarPregunta?.let { main.removeCallbacks(it) } }
        preguntaBox.addView(Button(themed).apply { text = "Sí"; setOnClickListener { cerrar(); onSemaforo() } })
        preguntaBox.addView(Button(themed).apply { text = "Otro motivo"; setOnClickListener { cerrar(); onOtro() } })
        preguntaBox.visibility = View.VISIBLE
        ocultarPregunta = Runnable { if (preguntaBox.visibility == View.VISIBLE) { cerrar(); onSinRespuesta() } }
        main.postDelayed(ocultarPregunta!!, 12_000)
    }

    fun setMiUbicacion(lat: Double, lng: Double) = main.post {
        val m = map ?: return@post
        yo?.position = GeoPoint(lat, lng)
        if (dest == null) m.controller.setCenter(GeoPoint(lat, lng)) else encuadrar()
        m.invalidate()
    }

    fun setDestino(lat: Double, lng: Double) = main.post {
        val m = map ?: return@post
        dest?.let { m.overlays.remove(it) }
        dest = Marker(m).apply { title = "Destino"; position = GeoPoint(lat, lng); m.overlays.add(this) }
        encuadrar(); m.invalidate()
    }

    fun limpiarDestino() = main.post {
        dest?.let { map?.overlays?.remove(it) }; dest = null; map?.invalidate()
    }

    private fun encuadrar() {
        val a = yo?.position ?: return
        val b = dest?.position ?: return
        try { map?.zoomToBoundingBox(BoundingBox.fromGeoPoints(listOf(a, b)), false, dp(24)) } catch (_: Exception) {}
    }

    fun ocultar() = main.post {
        try { wm.removeView(panel) } catch (_: Exception) {}
        map?.let { try { wm.removeView(it); it.onDetach() } catch (_: Exception) {} }
        map = null
    }
}
