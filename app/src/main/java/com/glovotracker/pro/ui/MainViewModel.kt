package com.glovotracker.pro.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.glovotracker.pro.GlovoApp
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.database.OrderEvent
import com.glovotracker.pro.database.OrderFile
import com.glovotracker.pro.database.ScreenshotRecord
import com.glovotracker.pro.database.Shift
import com.glovotracker.pro.export.Exporter
import com.glovotracker.pro.export.Sheet
import com.glovotracker.pro.floatingmap.FloatingMapService
import com.glovotracker.pro.floatingmap.FloatingTimersService
import com.glovotracker.pro.screenshots.ScreenCaptureService
import com.glovotracker.pro.statistics.DaySummary
import com.glovotracker.pro.statistics.Statistics
import com.glovotracker.pro.statistics.StatsSummary
import com.glovotracker.pro.tracking.TrackingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val c = GlovoApp.instance.container
    val coordinator = c.coordinator
    val settings = c.settings
    private val zone: ZoneId = ZoneId.systemDefault()

    val order = coordinator.order
    val lastCompleted = coordinator.lastCompleted
    val gps = coordinator.gps
    val shift = coordinator.shift
    val suggestion = coordinator.suggestion
    val trackingOn: StateFlow<Boolean> = TrackingService.isRunning
    val overlayOn: StateFlow<Boolean> = FloatingMapService.running
    val timersOn: StateFlow<Boolean> = FloatingTimersService.running
    val segments = coordinator.segments
    val stop = coordinator.stop

    fun setAutoPhases(on: Boolean) {
        settings.autoPhases = on
        coordinator.autoGps = on
    }
    val captureOn: StateFlow<Boolean> = ScreenCaptureService.running

    val now: StateFlow<Long> = flow { while (true) { emit(System.currentTimeMillis()); delay(1000) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), System.currentTimeMillis())

    val orders: StateFlow<List<OrderFile>> = c.repo.observeOrders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val shifts: StateFlow<List<Shift>> = c.repo.observeShifts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val stats: StateFlow<Pair<StatsSummary, List<DaySummary>>> = combine(orders, shifts) { o, s ->
        val t = System.currentTimeMillis()
        Statistics.summary(o, s, t) to Statistics.byDay(o, s, t, zone)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StatsSummary() to emptyList())

    fun orderFlow(id: String): Flow<OrderFile?> = c.repo.observeOrder(id)
    fun eventsFlow(id: String): Flow<List<OrderEvent>> = c.repo.observeEvents(id)
    fun shotsFlow(id: String): Flow<List<ScreenshotRecord>> = c.repo.observeScreenshots(id)

    private fun run(block: suspend () -> Unit) { viewModelScope.launch { block() } }

    fun manualStart() = run { coordinator.manualStartOrder() }
    fun manualNext() = run { coordinator.manualNext() }
    fun setState(s: OrderState) = run { coordinator.manualTransition(s) }
    fun acceptSuggestion() = run { coordinator.acceptSuggestion() }
    fun dismissSuggestion() = run { coordinator.dismissSuggestion() }
    fun discardActive() = run { coordinator.discardActiveOrder() }
    fun pause(k: TimerKind) = run { coordinator.pauseTimer(k) }
    fun resume(k: TimerKind) = run { coordinator.resumeTimer(k) }
    fun incident(t: String) = run { coordinator.addIncident(t) }
    fun extraShot() = run { coordinator.requestExtraScreenshot() }
    fun correct(id: String, k: TimerKind, s: Long?, e: Long?, reason: String) = run { coordinator.correctTimer(id, k, s, e, reason) }
    fun details(id: String, r: String, cl: String, pa: String, da: String) = run { coordinator.setDetails(id, r, cl, pa, da) }
    fun deleteOrder(id: String) = run { c.repo.deleteOrderWithFiles(id, c::deleteFile) }
    fun deleteAll() = run { c.repo.deleteAll(c::deleteFile) }

    /** Exporta a la ubicación elegida por el usuario (exportación siempre voluntaria). */
    fun export(uri: Uri, xlsx: Boolean, includePersonal: Boolean, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val o = c.repo.allOrders()
                    val s = c.repo.allShifts()
                    val t = System.currentTimeMillis()
                    val orderRows = Exporter.orderRows(o, includePersonal, zone)
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        if (xlsx) {
                            Exporter.writeXlsx(listOf(Sheet("Pedidos", orderRows), Sheet("Jornadas", Exporter.dayRows(o, s, t, zone))), out)
                        } else {
                            out.write(Exporter.csv(orderRows).toByteArray(Charsets.UTF_8))
                        }
                    } != null
                } catch (e: Exception) {
                    false
                }
            }
            onDone(ok)
        }
    }

    fun photoExists(path: String?) = path != null && File(path).exists()
}
