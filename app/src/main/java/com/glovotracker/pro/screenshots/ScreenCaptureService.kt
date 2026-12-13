package com.glovotracker.pro.screenshots

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.glovotracker.pro.GlovoApp
import com.glovotracker.pro.core.NotificationHelper
import com.glovotracker.pro.core.SignalSource
import com.glovotracker.pro.database.ScreenshotRecord
import com.glovotracker.pro.ocr.ScreenOcr
import com.glovotracker.pro.recognition.Observation
import com.glovotracker.pro.recognition.RecognitionDictionary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream

/**
 * MediaProjection con autorización del usuario: capturas de recogida/entrega/extra y OCR opcional.
 * Si Android o Glovo bloquean la imagen (contenido protegido), se registra el hecho sin simular imagen.
 */
class ScreenCaptureService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val container get() = GlovoApp.instance.container
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var ocr: ScreenOcr? = null

    @Volatile private var latest: Bitmap? = null
    @Volatile private var lastConversion = 0L
    @Volatile private var wantFresh = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        if (data == null || projection != null) {
            if (projection == null) stopSelf()
            return START_NOT_STICKY
        }
        val stop = PendingIntent.getService(
            this, 2, Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        ServiceCompat.startForeground(
            this, NotificationHelper.ID_CAPTURE,
            NotificationHelper.build(this, "Glovo Tracker Pro - capturas activas", "Capturas de recogida y entrega", stop, "Detener capturas"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        )
        try {
            setupProjection(code, data)
        } catch (e: Exception) {
            shutdown()
            return START_NOT_STICKY
        }
        running.value = true
        container.coordinator.captureAvailable.value = true
        ocr = ScreenOcr()
        scope.launch {
            container.coordinator.screenshotRequests.collect { req -> handleRequest(req) }
        }
        scope.launch { ocrLoop() }
        return START_NOT_STICKY
    }

    private fun screenSize(): Pair<Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun setupProjection(code: Int, data: Intent) {
        val t = HandlerThread("capture").also { it.start() }
        thread = t
        val h = Handler(t.looper)
        handler = h
        val mp = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
        // Android 14+: el callback debe registrarse antes de crear el VirtualDisplay.
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                shutdown()
            }
        }, h)
        projection = mp
        val (w, hgt) = screenSize()
        val dpi = resources.displayMetrics.densityDpi
        val r = ImageReader.newInstance(w, hgt, PixelFormat.RGBA_8888, 2)
        r.setOnImageAvailableListener({ onImage(it) }, h)
        reader = r
        display = mp.createVirtualDisplay(
            "glovo-tracker-capture", w, hgt, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, h
        )
    }

    private fun onImage(r: ImageReader) {
        val img = try { r.acquireLatestImage() } catch (e: Exception) { null } ?: return
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastConversion < 400 && !wantFresh) return
            lastConversion = now
            wantFresh = false
            val plane = img.planes[0]
            val pixelStride = plane.pixelStride
            val rowPadding = plane.rowStride - pixelStride * img.width
            val padded = Bitmap.createBitmap(img.width + rowPadding / pixelStride, img.height, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(plane.buffer)
            latest = if (padded.width != img.width) {
                Bitmap.createBitmap(padded, 0, 0, img.width, img.height).also { padded.recycle() }
            } else padded
        } catch (e: Exception) {
            // fotograma descartado
        } finally {
            img.close()
        }
    }

    private suspend fun grabFrame(force: Boolean): Bitmap? {
        if (force) {
            wantFresh = true
            withTimeoutOrNull(800) { while (wantFresh) delay(30) }
            wantFresh = false
        }
        return latest
    }

    private suspend fun handleRequest(req: ScreenshotRequest) {
        val coordinator = container.coordinator
        val bmp = grabFrame(true)
        val record = when {
            bmp == null -> record(req, null, ScreenshotStatus.FAILED, "Sin fotograma disponible")
            isMostlyBlack(bmp) -> record(req, null, ScreenshotStatus.BLOCKED, "Contenido protegido o pantalla en negro")
            else -> try {
                val dir = File(filesDir, "captures").apply { mkdirs() }
                val f = File(dir, "${req.orderId}_${req.kind}_${req.ts}.jpg")
                FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                record(req, f.absolutePath, ScreenshotStatus.SAVED, null)
            } catch (e: Exception) {
                record(req, null, ScreenshotStatus.FAILED, "Error al guardar: ${e.javaClass.simpleName}")
            }
        }
        coordinator.onScreenshotResult(record)
    }

    private fun record(req: ScreenshotRequest, path: String?, status: ScreenshotStatus, note: String?) = ScreenshotRecord(
        orderId = req.orderId, kind = req.kind, ts = System.currentTimeMillis(), lat = req.lat, lon = req.lon,
        path = path, status = status, note = note
    )

    private fun isMostlyBlack(b: Bitmap): Boolean {
        var nonBlack = 0
        val stepX = maxOf(1, b.width / 20)
        val stepY = maxOf(1, b.height / 20)
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                if ((b.getPixel(x, y) and 0x00FFFFFF) != 0) nonBlack++
                x += stepX
            }
            y += stepY
        }
        return nonBlack < 3
    }

    /** OCR solo si el usuario lo activó y la accesibilidad indica que Glovo está en primer plano. */
    private suspend fun ocrLoop() {
        while (scope.isActive) {
            delay(3000)
            if (!container.settings.ocrEnabled || !container.glovoInForeground) continue
            val frame = latest ?: continue
            try {
                val copy = frame.copy(Bitmap.Config.ARGB_8888, true) ?: continue
                val mask = Paint().apply { color = Color.BLACK }
                container.overlayBounds?.let { r -> Canvas(copy).drawRect(r, mask) }
                container.timersBounds?.let { r -> Canvas(copy).drawRect(r, mask) }
                val scaled = Bitmap.createScaledBitmap(copy, 720, (copy.height * 720f / copy.width).toInt(), true)
                val text = ocr?.recognize(scaled).orEmpty()
                val now = System.currentTimeMillis()
                for (c in RecognitionDictionary.classify(text)) {
                    container.coordinator.onSignal(Observation(SignalSource.OCR, now, c))
                }
            } catch (e: Exception) {
                // se reintenta en el siguiente ciclo
            }
        }
    }

    private fun shutdown() {
        container.coordinator.captureAvailable.value = false
        running.value = false
        try { display?.release() } catch (_: Exception) { }
        try { reader?.close() } catch (_: Exception) { }
        try { projection?.stop() } catch (_: Exception) { }
        display = null; reader = null; projection = null
        ocr?.close(); ocr = null
        thread?.quitSafely(); thread = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        container.coordinator.captureAvailable.value = false
        running.value = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.glovotracker.pro.STOP_CAPTURE"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        val running = MutableStateFlow(false)

        fun start(c: Context, resultCode: Int, data: Intent) {
            ContextCompat.startForegroundService(
                c, Intent(c, ScreenCaptureService::class.java).putExtra(EXTRA_CODE, resultCode).putExtra(EXTRA_DATA, data)
            )
        }

        fun stop(c: Context) {
            c.startService(Intent(c, ScreenCaptureService::class.java).setAction(ACTION_STOP))
        }
    }
}
