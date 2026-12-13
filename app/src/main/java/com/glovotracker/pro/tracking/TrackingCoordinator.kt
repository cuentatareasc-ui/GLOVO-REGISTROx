package com.glovotracker.pro.tracking

import com.glovotracker.pro.core.Clock
import com.glovotracker.pro.core.EventType
import com.glovotracker.pro.core.Formatters
import com.glovotracker.pro.core.GeoPt
import com.glovotracker.pro.core.GeoUtils
import com.glovotracker.pro.core.MotionState
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.SignalSource
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.core.TimerStatus
import com.glovotracker.pro.database.OrderEvent
import com.glovotracker.pro.database.OrderFile
import com.glovotracker.pro.database.ScreenshotRecord
import com.glovotracker.pro.database.Shift
import com.glovotracker.pro.database.TrackPoint
import com.glovotracker.pro.gps.LocationFilter
import com.glovotracker.pro.gps.MotionChange
import com.glovotracker.pro.gps.PhaseRules
import com.glovotracker.pro.gps.RawFix
import com.glovotracker.pro.gps.StopReason
import com.glovotracker.pro.gps.StopClassifier
import com.glovotracker.pro.gps.StopSnapshot
import com.glovotracker.pro.gps.StopDetector
import com.glovotracker.pro.gps.TrackMetrics
import com.glovotracker.pro.orders.OrderDeduplicator
import com.glovotracker.pro.orders.OrderStateMachine
import com.glovotracker.pro.orders.OrderStore
import com.glovotracker.pro.recognition.Cue
import com.glovotracker.pro.recognition.Decision
import com.glovotracker.pro.recognition.Observation
import com.glovotracker.pro.recognition.RecognitionEngine
import com.glovotracker.pro.screenshots.ScreenshotKind
import com.glovotracker.pro.screenshots.ScreenshotPolicy
import com.glovotracker.pro.screenshots.ScreenshotRequest
import com.glovotracker.pro.screenshots.ScreenshotStatus
import com.glovotracker.pro.timers.PhaseTimer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

data class GpsSnapshot(
    val hasFix: Boolean = false,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val accuracyM: Float = 0f,
    val speedKmh: Double = 0.0,
    val avgKmh: Double = 0.0,
    val maxKmh: Double = 0.0,
    val distanceKm: Double = 0.0,
    val motion: MotionState = MotionState.MOVING,
    val bearingDeg: Float = 0f,
    val lastFixTs: Long = 0L,
    val movingMs: Long = 0L,
    val stoppedMs: Long = 0L,
    /** Inicio real del tramo actual (conduciendo o parado): su cronómetro se reinicia en cada cambio. */
    val motionSinceMs: Long = 0L
)

enum class SegmentKind { DRIVING, STOPPED }

/** Tramo del recorrido: conducción o parada. endMs = null mientras está en curso. */
data class TrackSegment(
    val kind: SegmentKind,
    val startMs: Long,
    val endMs: Long?,
    val points: List<GeoPt>,
    val phase: OrderState,
    val reason: StopReason?
)

/**
 * Núcleo de la lógica de jornada: une GPS, reconocimiento, cronómetros y almacenamiento.
 * No depende de Android, de modo que se puede probar con pruebas unitarias.
 */
class TrackingCoordinator(private val store: OrderStore, private val clock: Clock) {
    private val mutex = Mutex()
    private val engine = RecognitionEngine()
    private val filter = LocationFilter()
    private val stopDetector = StopDetector()
    private var metrics = TrackMetrics()

    private var restored = false
    private var motion = MotionState.MOVING
    private var motionSince = 0L
    private var distInStateM = 0.0
    private var dismissedTarget: OrderState? = null
    private var fixCounter = 0
    private var lastPoint: GeoPt? = null
    private var bearingAnchor: GeoPt? = null
    private var bearing = 0f
    private var stopRecentCount = 0
    private var absentLoggedFor: String? = null

    /** Seguimiento automático por GPS: abre pedido al primer desplazamiento y cambia de fase por paradas/movimiento. */
    @Volatile var autoGps: Boolean = false

    private var segKind = SegmentKind.DRIVING
    private var segStart = 0L
    private var segPhase = OrderState.SIN_PEDIDO
    private val segPts = ArrayList<Pair<Long, GeoPt>>()
    private val closedSegs = ArrayList<TrackSegment>()
    private val stopHistory = ArrayDeque<Pair<Long, GeoPt>>()

    private val _order = MutableStateFlow<OrderFile?>(null)
    val order: StateFlow<OrderFile?> = _order.asStateFlow()
    private val _lastCompleted = MutableStateFlow<OrderFile?>(null)
    val lastCompleted: StateFlow<OrderFile?> = _lastCompleted.asStateFlow()
    private val _shift = MutableStateFlow<Shift?>(null)
    val shift: StateFlow<Shift?> = _shift.asStateFlow()
    private val _gps = MutableStateFlow(GpsSnapshot())
    val gps: StateFlow<GpsSnapshot> = _gps.asStateFlow()
    private val _suggestion = MutableStateFlow<Decision?>(null)
    val suggestion: StateFlow<Decision?> = _suggestion.asStateFlow()
    private val _track = MutableStateFlow<List<GeoPt>>(emptyList())
    val track: StateFlow<List<GeoPt>> = _track.asStateFlow()
    private val _stop = MutableStateFlow<StopSnapshot?>(null)
    /** Parada en curso (null si se está en movimiento). Se clasifica con StopClassifier. */
    val stop: StateFlow<StopSnapshot?> = _stop.asStateFlow()
    private val _segments = MutableStateFlow<List<TrackSegment>>(emptyList())
    /** Tramos de conducción y paradas de la jornada (para el mapa tipo Relive). */
    val segments: StateFlow<List<TrackSegment>> = _segments.asStateFlow()

    private val _screenshotRequests = MutableSharedFlow<ScreenshotRequest>(extraBufferCapacity = 8)
    val screenshotRequests: SharedFlow<ScreenshotRequest> = _screenshotRequests
    val captureAvailable = MutableStateFlow(false)

    // ------------------------------------------------------------------ ciclo de vida

    /** Recupera jornada y pedido activo tras un reinicio de la app/servicio. */
    suspend fun restore() = mutex.withLock {
        if (restored) return@withLock
        restored = true
        _shift.value = store.currentShift()
        _lastCompleted.value = store.lastCompleted()
        val active = store.activeOrder()
        _order.value = active
        _shift.value?.let {
            metrics.restore(it.distanceM, it.movingMs, it.stoppedMs, it.maxSpeedMps)
            motionSince = clock.nowMs()
            engine.setMotion(MotionState.MOVING, motionSince)
            beginSegments(motionSince)
        }
        active?.let { log(it.id, EventType.RESTORED, clock.nowMs(), note = "Recuperado tras reinicio") }
        publishGps(null)
    }

    suspend fun startShift() = mutex.withLock {
        if (_shift.value == null) {
            _shift.value = store.saveShift(Shift(startMs = clock.nowMs()))
            metrics = TrackMetrics()
            filter.reset()
            stopDetector.reset()
            motion = MotionState.MOVING
            motionSince = clock.nowMs()
            engine.setMotion(motion, motionSince)
            _track.value = emptyList()
            stopHistory.clear()
            stopRecentCount = 0
            beginSegments(motionSince)
            publishGps(null)
        }
    }

    suspend fun stopShift() = mutex.withLock {
        val s = _shift.value ?: return@withLock
        store.saveShift(snapshotShift(s).copy(endMs = clock.nowMs()))
        _shift.value = null
        _stop.value = null
    }

    private fun snapshotShift(s: Shift) = s.copy(
        distanceM = metrics.distanceM,
        movingMs = metrics.movingMs,
        stoppedMs = metrics.stoppedMs,
        maxSpeedMps = metrics.maxSpeedMps
    )

    // ------------------------------------------------------------------ entradas

    suspend fun onLocation(raw: RawFix) = mutex.withLock {
        val shift = _shift.value ?: return@withLock
        val a = filter.accept(raw) ?: return@withLock
        val prevMotion = motion
        val pt = GeoPt(a.fix.lat, a.fix.lon)
        val change = stopDetector.update(a.fix.ts, a.speedMps)
        if (change != null) {
            val prevStop = _stop.value
            val prevSince = motionSince
            motion = change.state
            motionSince = change.since
            engine.setMotion(change.state, change.since)
            if (change.state == MotionState.STOPPED) registerStop(change.since, pt)
            switchSegment(change, prevStop)
            onMotionChange(change, prevStop, prevSince)
        }
        // Con parada confirmada no se acumula distancia por deriva del GPS.
        val step = if (prevMotion == MotionState.STOPPED && motion == MotionState.STOPPED && a.speedMps < 2.0) 0.0 else a.stepM
        metrics.onFix(a.fix.ts, step, a.speedMps, motion)
        distInStateM += step

        updateBearing(pt, a)
        lastPoint = pt
        _track.value = (_track.value + pt).takeLast(600)
        segPts.add(a.fix.ts to pt)
        if (segPts.size > 4000) segPts.removeAt(0)

        val ord = _order.value
        if (ord != null && step > 0) _order.value = ord.copy(distanceM = ord.distanceM + step)
        store.addTrackPoint(
            TrackPoint(
                shiftId = shift.id, orderId = ord?.id, ts = a.fix.ts, lat = pt.lat, lon = pt.lon,
                speedMps = a.speedMps, accuracyM = a.fix.accuracyM, moving = motion == MotionState.MOVING
            )
        )
        fixCounter++
        if (fixCounter % 10 == 0) persistProgress()
        publishGps(a.fix)
        publishSegments(a.fix.ts)
        evaluateLocked()
        autoPhaseLocked()
    }

    /** Llamada periódica (cada pocos segundos) para que las reglas por tiempo funcionen aunque no lleguen fixes. */
    suspend fun tick() = mutex.withLock {
        if (_shift.value == null) return@withLock
        autoPhaseLocked()
        publishStop()
    }

    suspend fun onSignal(obs: Observation) = mutex.withLock {
        engine.record(obs)
        val o = _order.value
        if (obs.cue == Cue.CUSTOMER_ABSENT && o != null && absentLoggedFor != o.id) {
            // Queda constancia, con hora, de que se abrió el protocolo "Cliente no disponible".
            absentLoggedFor = o.id
            log(o.id, EventType.INCIDENT, obs.ts, source = obs.source.name,
                note = "Cliente no disponible: protocolo de la app iniciado")
        }
        evaluateLocked()
    }

    // ------------------------------------------------------------------ acciones manuales

    suspend fun manualStartOrder(): Boolean = mutex.withLock {
        applyTransition(OrderState.PEDIDO_DISPONIBLE, clock.nowMs(), SignalSource.MANUAL.name, 1f, manual = true)
    }

    suspend fun manualTransition(target: OrderState): Boolean = mutex.withLock {
        if (_order.value == null) return@withLock false
        applyTransition(target, clock.nowMs(), SignalSource.MANUAL.name, 1f, manual = true)
    }

    suspend fun manualNext(): Boolean = mutex.withLock {
        val cur = _order.value?.state ?: return@withLock false
        val next = OrderStateMachine.next(cur) ?: return@withLock false
        applyTransition(next, clock.nowMs(), SignalSource.MANUAL.name, 1f, manual = true)
    }

    suspend fun acceptSuggestion(): Boolean = mutex.withLock {
        val d = _suggestion.value ?: return@withLock false
        applyTransition(d.target, d.effectiveTs, "CONFIRMADO_POR_USUARIO(" + d.sources.joinToString("+") + ")", d.confidence, manual = true)
    }

    suspend fun dismissSuggestion() = mutex.withLock {
        dismissedTarget = _suggestion.value?.target
        _suggestion.value = null
    }

    suspend fun discardActiveOrder() = mutex.withLock {
        val o = _order.value ?: return@withLock
        store.deleteOrder(o.id)
        _order.value = null
        engine.reset()
        distInStateM = 0.0
        _suggestion.value = null
    }

    suspend fun pauseTimer(kind: TimerKind): Boolean = mutex.withLock {
        val o = _order.value ?: return@withLock false
        val t = o.timers[kind]
        if (t.status() != TimerStatus.ACTIVE) return@withLock false
        updateOrder(o.copy(timers = o.timers.with(kind, t.pause(clock.nowMs(), PhaseTimer.REASON_MANUAL))))
        log(o.id, EventType.PAUSE, clock.nowMs(), note = "Pausa manual T${kind.number}")
        true
    }

    suspend fun resumeTimer(kind: TimerKind): Boolean = mutex.withLock {
        val o = _order.value ?: return@withLock false
        val t = o.timers[kind]
        if (t.status() != TimerStatus.PAUSED) return@withLock false
        updateOrder(o.copy(timers = o.timers.with(kind, t.resume(clock.nowMs()))))
        log(o.id, EventType.RESUME, clock.nowMs(), note = "Reanudado T${kind.number}")
        true
    }

    suspend fun addIncident(text: String): Boolean = mutex.withLock {
        val o = _order.value ?: return@withLock false
        log(o.id, EventType.INCIDENT, clock.nowMs(), note = text.take(500))
        true
    }

    /** Corrección manual de un cronómetro (pedido activo o ya cerrado). Conserva los valores originales. */
    suspend fun correctTimer(orderId: String, kind: TimerKind, newStart: Long?, newEnd: Long?, reason: String): Boolean =
        mutex.withLock {
            val active = _order.value?.takeIf { it.id == orderId }
            val o = active ?: store.getOrder(orderId) ?: return@withLock false
            val old = o.timers[kind]
            val fixed = old.corrected(newStart, newEnd) ?: return@withLock false
            val n = o.copy(timers = o.timers.with(kind, fixed))
            if (active != null) updateOrder(n) else store.saveOrder(n)
            log(
                orderId, EventType.CORRECTION, clock.nowMs(),
                note = "T${kind.number}: inicio ${old.startMs}->${fixed.startMs}, fin ${old.endMs}->${fixed.endMs}. Motivo: ${reason.take(200)}"
            )
            if (_lastCompleted.value?.id == orderId) _lastCompleted.value = n
            true
        }

    suspend fun setDetails(orderId: String, restaurant: String?, client: String?, pickup: String?, delivery: String?): Boolean =
        mutex.withLock {
            val active = _order.value?.takeIf { it.id == orderId }
            val o = active ?: store.getOrder(orderId) ?: return@withLock false
            val n = o.copy(
                restaurant = restaurant?.ifBlank { null },
                client = client?.ifBlank { null },
                pickupAddress = pickup?.ifBlank { null },
                deliveryAddress = delivery?.ifBlank { null }
            )
            if (active != null) updateOrder(n) else store.saveOrder(n)
            log(orderId, EventType.DETAILS, clock.nowMs(), note = "Datos del pedido actualizados")
            true
        }

    suspend fun requestExtraScreenshot() = mutex.withLock {
        val o = _order.value ?: return@withLock
        requestScreenshot(o, ScreenshotKind.EXTRA)
    }

    suspend fun onScreenshotResult(r: ScreenshotRecord) {
        saveScreenshot(r)
    }

    // ------------------------------------------------------------------ interno

    private suspend fun saveScreenshot(r: ScreenshotRecord) {
        store.addScreenshot(r)
        val note = when (r.status) {
            ScreenshotStatus.SAVED -> "Captura ${r.kind} guardada"
            else -> "Captura ${r.kind} no disponible (${r.status}): ${r.note ?: "sin detalle"}"
        }
        log(r.orderId, EventType.SCREENSHOT, r.ts, r.lat, r.lon, note = note)
    }

    private suspend fun requestScreenshot(o: OrderFile, kind: ScreenshotKind) {
        val existing = store.screenshots(o.id)
        val now = clock.nowMs()
        if (!ScreenshotPolicy.shouldCapture(kind, existing, now)) return
        val p = lastPoint
        if (captureAvailable.value) {
            _screenshotRequests.tryEmit(ScreenshotRequest(o.id, kind, now, p?.lat, p?.lon))
        } else {
            saveScreenshot(
                ScreenshotRecord(
                    orderId = o.id, kind = kind, ts = now, lat = p?.lat, lon = p?.lon,
                    path = null, status = ScreenshotStatus.UNAVAILABLE, note = "Servicio de capturas no activo"
                )
            )
        }
    }

    /** Cuenta paradas recientes cercanas (tráfico "arranca-y-para") y registra esta parada en el historial. */
    private fun registerStop(since: Long, pt: GeoPt) {
        stopRecentCount = stopHistory.count { (ts, p) -> since - ts in 0..180_000L && GeoUtils.distanceM(p, pt) < 200.0 }
        stopHistory.addLast(since to pt)
        while (stopHistory.size > 10) stopHistory.removeFirst()
    }

    private suspend fun onMotionChange(c: MotionChange, prevStop: StopSnapshot?, prevSince: Long) {
        val o = _order.value ?: return
        val stopped = c.state == MotionState.STOPPED
        val t = if (stopped) o.timers.autoStop(c.since) else o.timers.autoResume(c.since)
        if (t != o.timers) updateOrder(o.copy(timers = t))
        val note = if (stopped) {
            "Parada iniciada tras ${Formatters.mmss(c.since - prevSince)} de conducción"
        } else if (prevStop != null) {
            val reason = StopClassifier.classify(prevStop, c.since)
            "Movimiento reanudado tras ${Formatters.mmss(c.since - prevStop.since)} parado: ${reason.label}"
        } else {
            "Movimiento reanudado"
        }
        log(o.id, if (stopped) EventType.MOTION_STOP else EventType.MOTION_MOVE, c.since, note = note)
    }

    // ------------------------------------------------------------------ tramos (mapa tipo Relive)

    private fun beginSegments(now: Long) {
        closedSegs.clear()
        segPts.clear()
        segKind = SegmentKind.DRIVING
        segStart = now
        segPhase = _order.value?.state ?: OrderState.SIN_PEDIDO
        _segments.value = emptyList()
    }

    /** Cierra el tramo actual y abre el siguiente. Los puntos posteriores al cambio real pasan al tramo nuevo. */
    private fun switchSegment(c: MotionChange, prevStop: StopSnapshot?) {
        val keep = segPts.filter { it.first >= c.since }
        val before = segPts.filter { it.first < c.since }
        val reason = if (segKind == SegmentKind.STOPPED && prevStop != null) StopClassifier.classify(prevStop, c.since) else null
        val closedPts = before.map { it.second } + listOfNotNull(keep.firstOrNull()?.second)
        closedSegs.add(TrackSegment(segKind, segStart, c.since, closedPts, segPhase, reason))
        while (closedSegs.size > 300) closedSegs.removeAt(0)
        segPts.clear()
        before.lastOrNull()?.let { segPts.add(it) }
        segPts.addAll(keep)
        segKind = if (c.state == MotionState.STOPPED) SegmentKind.STOPPED else SegmentKind.DRIVING
        segStart = c.since
        segPhase = _order.value?.state ?: OrderState.SIN_PEDIDO
    }

    private fun publishSegments(now: Long) {
        val cur = TrackSegment(segKind, if (segStart > 0L) segStart else now, null, segPts.map { it.second }, segPhase, null)
        _segments.value = closedSegs.toList() + cur
    }

    // ------------------------------------------------------------------ fases automáticas por GPS

    /**
     * Flujo de una jornada: primer desplazamiento = al restaurante; parada >= 5 min = recogida (en restaurante);
     * siguiente movimiento = al cliente; parada >= 5 min = entrega; siguiente movimiento = pedido entregado y vuelta a empezar.
     * Una parada más corta (semáforo/tráfico) no cambia de fase. Las señales de Glovo (accesibilidad/OCR) siguen
     * pudiendo confirmar antes la llegada, junto con el GPS, en el motor de reconocimiento.
     */
    private suspend fun autoPhaseLocked() {
        if (!autoGps || _shift.value == null) return
        val now = clock.nowMs()
        val moving = motion == MotionState.MOVING && now - motionSince >= PhaseRules.MOVE_CONFIRM_MS
        val stoppedMs = if (motion == MotionState.STOPPED) now - motionSince else 0L
        val src = "GPS_AUTO"
        when (_order.value?.state) {
            null -> if (moving && distInStateM >= PhaseRules.MIN_START_M) {
                // manual = true: el enfriamiento de duplicados es para señales de pantalla, no para el GPS.
                if (applyTransition(OrderState.PEDIDO_DISPONIBLE, motionSince, src, 0.6f, manual = true)) {
                    applyTransition(OrderState.DESPLAZAMIENTO_RESTAURANTE, motionSince, src, 0.6f, manual = false)
                }
            }
            OrderState.PEDIDO_DISPONIBLE ->
                if (moving) applyTransition(OrderState.DESPLAZAMIENTO_RESTAURANTE, motionSince, src, 0.6f, manual = false)
            OrderState.DESPLAZAMIENTO_RESTAURANTE ->
                if (stoppedMs >= PhaseRules.ARRIVAL_STOP_MS && distInStateM >= PhaseRules.MIN_ARRIVAL_TRAVEL_M) {
                    applyTransition(OrderState.EN_RESTAURANTE, motionSince, src, 0.6f, manual = false)
                }
            OrderState.EN_RESTAURANTE ->
                if (moving && applyTransition(OrderState.RECOGIDA_CONFIRMADA, motionSince, src, 0.6f, manual = false)) {
                    applyTransition(OrderState.DESPLAZAMIENTO_CLIENTE, motionSince, src, 0.6f, manual = false)
                }
            OrderState.RECOGIDA_CONFIRMADA ->
                if (moving) applyTransition(OrderState.DESPLAZAMIENTO_CLIENTE, motionSince, src, 0.6f, manual = false)
            OrderState.DESPLAZAMIENTO_CLIENTE ->
                if (stoppedMs >= PhaseRules.ARRIVAL_STOP_MS && distInStateM >= PhaseRules.MIN_ARRIVAL_TRAVEL_M) {
                    applyTransition(OrderState.EN_PUNTO_ENTREGA, motionSince, src, 0.6f, manual = false)
                }
            OrderState.EN_PUNTO_ENTREGA ->
                if (moving) applyTransition(OrderState.ENTREGA_CONFIRMADA, motionSince, src, 0.6f, manual = false)
            else -> Unit
        }
    }

    private fun publishStop() {
        _stop.value = if (motion == MotionState.STOPPED) {
            StopSnapshot(motionSince, _order.value?.state ?: OrderState.SIN_PEDIDO, distInStateM, stopRecentCount)
        } else null
    }

    private suspend fun evaluateLocked() {
        val now = clock.nowMs()
        val state = _order.value?.state ?: OrderState.SIN_PEDIDO
        if (state == OrderState.ESTADO_DESCONOCIDO) {
            _suggestion.value = null
            return
        }
        val ev = engine.evaluate(state, now, distInStateM)
        ev.decision?.let { d ->
            val ok = applyTransition(d.target, d.effectiveTs, d.sources.joinToString("+"), d.confidence, manual = false)
            if (ok) return
        }
        val s = ev.suggestion
        _suggestion.value = if (s != null && s.target != dismissedTarget) s else null
    }

    private suspend fun applyTransition(target: OrderState, ts: Long, source: String, confidence: Float, manual: Boolean): Boolean {
        val now = clock.nowMs()
        val existing = _order.value
        val o: OrderFile = if (existing != null) {
            existing
        } else {
            if (target != OrderState.PEDIDO_DISPONIBLE) return false
            if (!OrderDeduplicator.shouldCreate(now, false, _lastCompleted.value?.completedAt, manual)) return false
            val created = OrderFile(
                id = UUID.randomUUID().toString(), shiftId = _shift.value?.id ?: 0L,
                state = OrderState.SIN_PEDIDO, createdAt = ts
            )
            log(created.id, EventType.ORDER_CREATED, ts, note = "Pedido creado ($source)")
            created
        }
        if (!OrderStateMachine.canTransition(o.state, target)) return false

        val p = lastPoint
        var timers = o.timers.enter(target, ts)
        if (target == OrderState.RECOGIDA_CONFIRMADA || target == OrderState.DESPLAZAMIENTO_CLIENTE) {
            if (motion == MotionState.STOPPED) {
                timers = timers.autoStop(ts)
            } else if (motionSince > ts) {
                // Entre la confirmación y el inicio del movimiento seguía parado.
                timers = timers.autoStop(ts).autoResume(motionSince)
            }
        } else if (target == OrderState.DESPLAZAMIENTO_RESTAURANTE && motion == MotionState.STOPPED) {
            timers = timers.autoStop(ts)
        }
        var n = o.copy(state = target, timers = timers)
        n = when (target) {
            OrderState.EN_RESTAURANTE -> n.copy(restLat = p?.lat, restLon = p?.lon)
            OrderState.RECOGIDA_CONFIRMADA -> n.copy(pickupLat = p?.lat, pickupLon = p?.lon)
            OrderState.EN_PUNTO_ENTREGA -> n.copy(customerLat = p?.lat, customerLon = p?.lon)
            OrderState.ENTREGA_CONFIRMADA -> n.copy(deliveryLat = p?.lat, deliveryLon = p?.lon)
            else -> n
        }
        updateOrder(n)
        log(n.id, EventType.TRANSITION, ts, p?.lat, p?.lon, source, confidence, "-> ${target.label}")
        engine.reset()
        distInStateM = 0.0
        dismissedTarget = null
        _suggestion.value = null
        publishStop()

        if (target == OrderState.RECOGIDA_CONFIRMADA) requestScreenshot(n, ScreenshotKind.PICKUP)
        if (target == OrderState.ENTREGA_CONFIRMADA) {
            requestScreenshot(n, ScreenshotKind.DELIVERY)
            completeOrder(n, ts)
        }
        return true
    }

    private suspend fun completeOrder(n: OrderFile, ts: Long) {
        val done = n.copy(
            state = OrderState.PEDIDO_COMPLETADO,
            completedAt = maxOf(ts, n.createdAt),
            timers = n.timers.enter(OrderState.PEDIDO_COMPLETADO, ts)
        )
        store.saveOrder(done)
        log(done.id, EventType.ORDER_CLOSED, ts, note = "Expediente cerrado")
        _order.value = null
        _lastCompleted.value = done
        persistProgress()
    }

    private suspend fun updateOrder(o: OrderFile) {
        _order.value = o
        store.saveOrder(o)
    }

    private suspend fun persistProgress() {
        _order.value?.let { store.saveOrder(it) }
        _shift.value?.let { _shift.value = store.saveShift(snapshotShift(it)) }
    }

    private suspend fun log(
        orderId: String, type: String, ts: Long, lat: Double? = null, lon: Double? = null,
        source: String = "", confidence: Float = 0f, note: String? = null
    ) {
        val p = lastPoint
        store.addEvent(OrderEvent(orderId = orderId, type = type, ts = ts, lat = lat ?: p?.lat, lon = lon ?: p?.lon,
            source = source, confidence = confidence, note = note))
    }

    private fun updateBearing(pt: GeoPt, a: com.glovotracker.pro.gps.AcceptedFix) {
        val raw = a.fix.bearingDeg
        if (raw != null && a.speedMps > 1.0) {
            bearing = raw
            bearingAnchor = pt
            return
        }
        val anchor = bearingAnchor
        if (anchor == null) {
            bearingAnchor = pt
        } else if (GeoUtils.distanceM(anchor, pt) >= 8.0) {
            bearing = GeoUtils.bearingDeg(anchor, pt).toFloat()
            bearingAnchor = pt
        }
    }

    private fun publishGps(f: RawFix?) {
        val p = lastPoint
        _gps.value = GpsSnapshot(
            hasFix = p != null,
            lat = p?.lat ?: 0.0,
            lon = p?.lon ?: 0.0,
            accuracyM = f?.accuracyM ?: _gps.value.accuracyM,
            speedKmh = metrics.currentSpeedMps * 3.6,
            avgKmh = metrics.avgSpeedMps * 3.6,
            maxKmh = metrics.maxSpeedMps * 3.6,
            distanceKm = metrics.distanceM / 1000.0,
            motion = motion,
            bearingDeg = bearing,
            lastFixTs = f?.ts ?: _gps.value.lastFixTs,
            movingMs = metrics.movingMs,
            stoppedMs = metrics.stoppedMs,
            motionSinceMs = motionSince
        )
        publishStop()
    }
}
