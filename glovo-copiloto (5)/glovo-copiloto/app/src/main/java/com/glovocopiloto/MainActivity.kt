package com.glovocopiloto

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var prefs: Prefs
    private lateinit var t: Tema
    private val main = Handler(Looper.getMainLooper())

    private val permisos = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { pedirProyeccion() }
    private val soloUbicacion = registerForActivityResult(ActivityResultContracts.RequestPermission()) { construir() }
    private val proyeccion = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data
        if (r.resultCode == RESULT_OK && d != null) {
            ContextCompat.startForegroundService(this, Intent(this, MonitorService::class.java)
                .putExtra(MonitorService.EXTRA_CODE, r.resultCode).putExtra(MonitorService.EXTRA_DATA, d))
            abrirGlovo()
            main.postDelayed({ construir() }, 900)
        } else toast("Permiso de captura denegado")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
    }

    override fun onResume() { super.onResume(); construir() }

    // ---------- Pantalla ----------
    private fun construir() {
        t = Tema(prefs)
        window.statusBarColor = t.fondo
        window.navigationBarColor = t.fondo
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !t.oscuro
            isAppearanceLightNavigationBars = !t.oscuro
        }
        val activo = MonitorService.activo
        val overlayOk = Settings.canDrawOverlays(this)
        val locOk = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val accOk = GlovoAccessibilityService.instance != null

        val root = col().apply { setPadding(dp(16), dp(28), dp(16), dp(32)) }
        root.addView(txt("Glovo Copiloto", 32f, t.texto, true))
        root.addView(txt("Tu asistente de reparto", 15f, t.sub).apply { setPadding(dp(2), dp(2), 0, dp(18)) })

        // Tarjeta principal con el botón grande
        val boton = TextView(this).apply {
            text = if (activo) "Parar" else "Iniciar"
            textSize = 22f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            setTextColor(if (activo) Color.WHITE else t.sobreAcento)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (activo) 0xFFE5484D.toInt() else t.acento)
            }
            elevation = dp(6).toFloat()
            setOnClickListener { if (activo) detener() else iniciar() }
        }
        root.addView(col().apply {
            background = fondo(t.tarjeta, 28); gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(28), dp(18), dp(24))
            addView(boton, LinearLayout.LayoutParams(dp(150), dp(150)))
            addView(txt(if (activo) "Turno activo" else "Listo para empezar", 18f, t.texto, true)
                .apply { setPadding(0, dp(18), 0, 0) })
            addView(txt(if (activo) "GPS y pantalla vigilados" else "Pulsa para abrir Glovo y arrancar", 13f, t.sub))
        })

        root.addView(seccion("Requisitos"))
        root.addView(tarjeta(
            fila("Mostrar sobre otras apps", "Cronómetro y minimapa flotantes", estado(overlayOk)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            },
            fila("Ubicación", "GPS durante el reparto", estado(locOk)) {
                soloUbicacion.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            },
            fila("Abrir mapa automáticamente", "Servicio de Accesibilidad (opcional)", estado(accOk)) {
                toast("Busca 'Glovo Copiloto' y actívalo")
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        ))

        root.addView(seccion("Ajustes"))
        root.addView(tarjeta(
            filaSwitch("Mapa al ir al cliente", "Pulsa el botón del mapa por ti", prefs.autoMapa) { prefs.autoMapa = it },
            filaSwitch("Mapa al ir al restaurante", "Igual, pero en la recogida", prefs.autoMapaRest) { prefs.autoMapaRest = it },
            filaSwitch("Preguntar en paradas", "¿Estás en un semáforo?", prefs.preguntarParada) { prefs.preguntarParada = it },
            filaSwitch("Avisos por voz", "Alertas habladas", prefs.voz) { prefs.voz = it }
        ))

        root.addView(seccion("Apariencia"))
        val puntos = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        Tema.acentos.forEachIndexed { i, c ->
            val p = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(c)
                    if (i == t.indice) setStroke(dp(3), t.texto)
                }
                setOnClickListener { prefs.acento = i; construir() }
            }
            puntos.addView(p, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginStart = dp(8) })
        }
        root.addView(tarjeta(
            filaSwitch("Modo oscuro", null, prefs.oscuro) { prefs.oscuro = it; construir() },
            fila("Color del tema", Tema.nombres[t.indice], puntos)
        ))

        root.addView(seccion("Herramientas"))
        root.addView(tarjeta(
            fila("Exportar registro (CSV)", "Eventos, paradas y alertas", flecha()) {
                lifecycleScope.launch {
                    val f = Logger(applicationContext, lifecycleScope).exportCsv()
                    toast("Guardado: ${f.absolutePath}")
                }
            },
            fila("Volcar pantalla de Glovo", "Para ajustar el botón del mapa", flecha()) {
                val a = GlovoAccessibilityService.instance
                if (a == null) toast("Primero activa la accesibilidad") else { a.volcarConRetraso(); abrirGlovo() }
            },
            fila("Abrir Glovo", null, flecha()) { abrirGlovo() }
        ))

        root.addView(txt("v0.1 · Revisa los términos de uso de Glovo", 12f, t.sub).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(22), 0, 0)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        setContentView(ScrollView(this).apply {
            setBackgroundColor(t.fondo); isVerticalScrollBarEnabled = false; addView(root)
        })
    }

    // ---------- Componentes ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun fondo(c: Int, r: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(r).toFloat() }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun txt(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun seccion(s: String) = txt(s.uppercase(), 12f, t.sub, true).apply {
        setPadding(dp(8), dp(20), 0, dp(8)); letterSpacing = 0.08f
    }

    private fun divisor() = View(this).apply {
        setBackgroundColor((t.sub and 0x00FFFFFF) or 0x33000000)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1))
    }

    private fun tarjeta(vararg filas: View) = col().apply {
        background = fondo(t.tarjeta, 22); setPadding(dp(18), dp(2), dp(18), dp(2))
        filas.forEachIndexed { i, f -> if (i > 0) addView(divisor()); addView(f) }
    }

    private fun fila(titulo: String, sub: String?, derecha: View?, onClick: (() -> Unit)? = null): View {
        val textos = col().apply {
            addView(txt(titulo, 16f, t.texto))
            if (sub != null) addView(txt(sub, 13f, t.sub))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(14))
            addView(textos, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (derecha != null) addView(derecha)
            if (onClick != null) setOnClickListener { onClick() }
        }
    }

    private fun filaSwitch(titulo: String, sub: String?, valor: Boolean, f: (Boolean) -> Unit): View {
        val sw = Switch(this).apply {
            isChecked = valor
            val est = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            trackTintList = ColorStateList(est, intArrayOf(t.acento, 0xFFBDBDC2.toInt()))
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            setOnCheckedChangeListener { _, c -> f(c) }
        }
        return fila(titulo, sub, sw) { sw.toggle() }
    }

    private fun estado(ok: Boolean) = txt(if (ok) "✓" else "Activar ›", if (ok) 20f else 14f, t.acento, true)
    private fun flecha() = txt("›", 22f, t.sub)

    // ---------- Acciones ----------
    private fun iniciar() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Activa 'Mostrar sobre otras apps' y vuelve a pulsar Iniciar")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val p = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS)
        permisos.launch(p.toTypedArray())
    }

    private fun detener() {
        startService(Intent(this, MonitorService::class.java).setAction(MonitorService.ACTION_STOP))
        main.postDelayed({ construir() }, 600)
    }

    private fun pedirProyeccion() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            toast("Falta el permiso de ubicación"); construir(); return
        }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        proyeccion.launch(mpm.createScreenCaptureIntent())
    }

    private fun abrirGlovo() {
        for (pkg in Config.GLOVO_PACKAGES) {
            val i = packageManager.getLaunchIntentForPackage(pkg)
            if (i != null) { startActivity(i); return }
        }
        toast("No encuentro la app de Glovo. Revisa Config.GLOVO_PACKAGES")
    }
}
