package com.glovotracker.pro

import android.app.Application
import android.content.Context
import android.graphics.Rect
import androidx.room.Room
import com.glovotracker.pro.core.AppSettings
import com.glovotracker.pro.core.KeystoreFieldCipher
import com.glovotracker.pro.core.SystemClockImpl
import com.glovotracker.pro.database.AppDatabase
import com.glovotracker.pro.orders.OrderRepository
import com.glovotracker.pro.tracking.TrackingCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val settings = AppSettings(appContext)
    val db: AppDatabase = Room.databaseBuilder(appContext, AppDatabase::class.java, "glovo_tracker.db").build()
    val repo = OrderRepository(db, KeystoreFieldCipher())
    val coordinator = TrackingCoordinator(repo, SystemClockImpl).also { it.autoGps = settings.autoPhases }

    /** Lo escribe el servicio de accesibilidad: solo se hace OCR si Glovo está en primer plano. */
    @Volatile var glovoInForeground: Boolean = false

    /** Zona de pantalla ocupada por el minimapa: se tapa antes del OCR para no leer nuestros propios textos. */
    @Volatile var overlayBounds: Rect? = null

    /** Zona de la ventana flotante de cronómetros: también se tapa antes del OCR. */
    @Volatile var timersBounds: Rect? = null

    fun deleteFile(path: String) {
        try { File(path).delete() } catch (_: Exception) { }
    }
}

class GlovoApp : Application() {
    lateinit var container: AppContainer
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        instance = this
        container = AppContainer(this)
        scope.launch {
            container.coordinator.restore()
            container.repo.purge(container.settings.retentionDays, System.currentTimeMillis(), container::deleteFile)
        }
    }

    companion object {
        lateinit var instance: GlovoApp
            private set
    }
}
