package com.glovocopiloto

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.location.Geocoder
import android.location.Location
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.speech.tts.TextToSpeech
import com.google.android.gms.location.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import java.io.File
import java.util.Locale

class MonitorService : Service() {
    companion object {
        @Volatile var activo = false
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "com.glovocopiloto.STOP"
        private const val CHANNEL = "copiloto"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var overlay: OverlayManager
    private lateinit var logger: Logger
    private lateinit var temporizador: Temporizador
    private lateinit var detectorParada: DetectorParada
    private lateinit var fused: FusedLocationProviderClient
    private var tts: TextToSpeech? = null
    private var ttsListo = false

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private var fase = Fase.IDLE
    private var ultima: Location? = null
    private var destLat: Double? = null
    private var destLng: Double? = null
    private var ultimoLogGps = 0L
    private var mapaAbierto = false
    private var locCb: LocationCallback? = null
    private lateinit var prefs: Prefs

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>(EXTRA_DATA)
        val code = intent.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED)
        if (data == null) { stopSelf(); return START_NOT_STICKY }

        crearCanal()
        prefs = Prefs(applicationContext)
        activo = true
        val notif = Notification.Builder(this, CHANNEL)
            .setContentTitle("Glovo Copiloto activo")
            .setContentText("GPS y lectura de pantalla en marcha")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true).build()
        startForeground(1, notif,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)

        logger = Logger(applicationContext, scope)
        overlay = OverlayManager(this).also { it.mostrar() }
        overlay.setFase(fase)
        tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) { tts?.language = Locale("es", "ES"); ttsListo = true } }

        temporizador = Temporizador(scope,
            onTick = { overlay.setTimer(it) },
            onAlerta = { alertaRestaurante() })
        detectorParada = DetectorParada { preguntarParada() }

        iniciarGps()
        iniciarCaptura(code, data)
        logEvento("SERVICIO_INICIADO")
        return START_NOT_STICKY
    }

    // ---------- GPS ----------
    @SuppressLint("MissingPermission")
    private fun iniciarGps() {
        fused = LocationServices.getFusedLocationProviderClient(this)
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000).build()
        val cb = object : LocationCallback() {
            override fun onLocationResult(r: LocationResult) { r.locations.forEach { onLocation(it) } }
        }
        locCb = cb
        fused.requestLocationUpdates(req, cb, Looper.getMainLooper())
    }

    private fun onLocation(loc: Location) {
        ultima = loc
        overlay.setMiUbicacion(loc.latitude, loc.longitude)
        val ahora = SystemClock.elapsedRealtime()
        if (ahora - ultimoLogGps > Config.GPS_LOG_CADA_MS) {
            ultimoLogGps = ahora
            logger.log(fase, "GPS", loc.latitude, loc.longitude, "vel=${"%.1f".format(loc.speed * 3.6)}km/h")
        }
        if (prefs.autoMapa && fase == Fase.EN_RECOGIDA && !mapaAbierto &&
            loc.hasSpeed() && loc.speed > Config.AUTO_MAPA_VELOCIDAD_MS) autoAbrirMapa("movimiento")
        val enRuta = fase == Fase.HACIA_RESTAURANTE || fase == Fase.HACIA_CLIENTE
        if (prefs.preguntarParada && enRuta && !cercaDelDestino(loc)) detectorParada.onLocation(loc) else detectorParada.reset()
    }

    private fun cercaDelDestino(loc: Location): Boolean {
        val la = destLat ?: return false
        val lo = destLng ?: return false
        val d = FloatArray(1)
        Location.distanceBetween(loc.latitude, loc.longitude, la, lo, d)
        return d[0] < Config.RADIO_SIN_PREGUNTAR_M
    }

    private fun preguntarParada() {
        hablar("¿Estás en un semáforo?")
        overlay.preguntarParada(
            onSemaforo = { logEvento("PARADA", "semaforo") },
            onOtro = { logEvento("PARADA", "otro_motivo") },
            onSinRespuesta = { logEvento("PARADA", "sin_respuesta") })
    }

    // ---------- Captura de pantalla + OCR ----------
    private fun iniciarCaptura(code: Int, data: Intent) {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = mpm.getMediaProjection(code, data)
        projection = mp
        // Obligatorio en Android 14+: registrar callback antes de crear el VirtualDisplay
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, Handler(Looper.getMainLooper()))

        val m = resources.displayMetrics
        val ir = ImageReader.newInstance(m.widthPixels, m.heightPixels, PixelFormat.RGBA_8888, 2)
        reader = ir
        display = mp.createVirtualDisplay("copiloto", m.widthPixels, m.heightPixels, m.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.surface, null, null)

        scope.launch {
            while (isActive) {
                delay(Config.OCR_INTERVALO_MS)
                try { analizarFrame() } catch (e: Exception) { logEvento("ERROR_OCR", e.message) }
            }
        }
    }

    private suspend fun analizarFrame() {
        val img = reader?.acquireLatestImage() ?: return
        val bmp: Bitmap = try {
            val p = img.planes[0]
            val pad = p.rowStride - p.pixelStride * img.width
            val full = Bitmap.createBitmap(img.width + pad / p.pixelStride, img.height, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(p.buffer)
            Bitmap.createBitmap(full, 0, 0, img.width, img.height)
        } finally { img.close() }

        val texto = recognizer.process(InputImage.fromBitmap(bmp, 0)).await().text
        val nueva = FaseDetector.detectar(texto) ?: return
        if (nueva != fase) cambiarFase(nueva, texto, bmp)
    }

    private fun cambiarFase(nueva: Fase, texto: String, bmp: Bitmap) {
        fase = nueva
        overlay.setFase(nueva)
        temporizador.parar()
        overlay.setTimer(null)
        logEvento("CAMBIO_FASE")
        if (nueva == Fase.EN_RECOGIDA || nueva == Fase.EN_ENTREGA) mapaAbierto = false
        if (prefs.autoMapa && nueva == Fase.HACIA_CLIENTE) autoAbrirMapa("fase")
        if (prefs.autoMapaRest && nueva == Fase.HACIA_RESTAURANTE) autoAbrirMapa("fase")
        when (nueva) {
            Fase.EN_RECOGIDA -> {
                temporizador.iniciar(Config.ALERTA_RESTAURANTE_SEG)
                guardarCaptura(bmp, "recogida")
            }
            Fase.EN_ENTREGA -> {
                temporizador.iniciar(null)
                guardarCaptura(bmp, "entrega")
            }
            Fase.HACIA_RESTAURANTE, Fase.HACIA_CLIENTE -> {
                destLat = null; destLng = null; overlay.limpiarDestino()
                FaseDetector.extraerDireccion(texto, nueva)?.let { geocodificar(it) }
            }
            else -> {}
        }
    }

    /** Pide al servicio de accesibilidad que pulse el botón del mapa (reintenta unos segundos). */
    private fun autoAbrirMapa(motivo: String) {
        if (mapaAbierto) return
        mapaAbierto = true
        scope.launch {
            for (intento in 1..5) {
                delay(if (intento == 1) 1500L else 2000L)
                val acc = GlovoAccessibilityService.instance
                if (acc == null) {
                    overlay.alerta("Activa Accesibilidad para abrir el mapa solo")
                    logEvento("MAPA_SIN_ACCESIBILIDAD")
                    return@launch
                }
                if (acc.pulsarMapa() == GlovoAccessibilityService.Resultado.PULSADO) {
                    logEvento("MAPA_PULSADO", "$motivo, intento $intento")
                    return@launch
                }
            }
            overlay.alerta("No encontré el botón del mapa")
            logEvento("MAPA_NO_ENCONTRADO", motivo)
        }
    }

    private fun guardarCaptura(bmp: Bitmap, tipo: String) {
        scope.launch(Dispatchers.IO) {
            val dir = getExternalFilesDir("capturas")!!.apply { mkdirs() }
            val f = File(dir, "${tipo}_${System.currentTimeMillis()}.png")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            logEvento("CAPTURA", f.name)
        }
    }

    @Suppress("DEPRECATION")
    private fun geocodificar(dir: String) {
        scope.launch(Dispatchers.IO) {
            try {
                val l = ultima
                val g = Geocoder(this@MonitorService, Locale("es", "ES"))
                val r = if (l != null)
                    g.getFromLocationName(dir, 1, l.latitude - 0.3, l.longitude - 0.3, l.latitude + 0.3, l.longitude + 0.3)
                else g.getFromLocationName(dir, 1)
                val a = r?.firstOrNull()
                if (a != null) {
                    destLat = a.latitude; destLng = a.longitude
                    overlay.setDestino(a.latitude, a.longitude)
                    logEvento("DESTINO", dir)
                } else logEvento("DESTINO_NO_ENCONTRADO", dir)
            } catch (e: Exception) { logEvento("ERROR_GEOCODER", e.message) }
        }
    }

    // ---------- Alertas ----------
    private fun alertaRestaurante() {
        val msg = "Restaurante tarda más de lo normal. Avisa a soporte."
        overlay.alerta(msg)
        hablar(msg)
        vibrar()
        logEvento("ALERTA_10_MIN")
    }

    private fun hablar(t: String) { if (ttsListo && prefs.voz) tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "c") }

    @Suppress("DEPRECATION")
    private fun vibrar() {
        val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400), -1))
    }

    private fun logEvento(evento: String, extra: String? = null) {
        val l = ultima
        logger.log(fase, evento, l?.latitude ?: 0.0, l?.longitude ?: 0.0, extra)
    }

    private fun crearCanal() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Copiloto", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onDestroy() {
        activo = false
        try { logEvento("SERVICIO_DETENIDO") } catch (_: Exception) {}
        scope.cancel()
        try { locCb?.let { fused.removeLocationUpdates(it) } } catch (_: Exception) {}
        display?.release(); reader?.close(); projection?.stop()
        tts?.shutdown()
        if (::overlay.isInitialized) overlay.ocultar()
        super.onDestroy()
    }
}
