package com.glovotracker.pro

import com.glovotracker.pro.core.EventType
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.SignalSource
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.core.TimerStatus
import com.glovotracker.pro.gps.RawFix
import com.glovotracker.pro.recognition.Cue
import com.glovotracker.pro.recognition.Observation
import com.glovotracker.pro.screenshots.ScreenshotKind
import com.glovotracker.pro.screenshots.ScreenshotStatus
import com.glovotracker.pro.tracking.TrackingCoordinator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinatorTest {
    private val clock = TestClock()
    private val store = FakeStore()
    private val c = TrackingCoordinator(store, clock)
    private var lat = 40.0

    private suspend fun drive(seconds: Int, speed: Double = 10.0) = repeat(seconds / 2) {
        clock.now += 2000
        lat += speed * 2 / 111_000.0
        c.onLocation(RawFix(clock.now, lat, -3.0, 5f, speed.toFloat(), null))
    }

    private suspend fun stay(seconds: Int) = repeat(seconds / 2) {
        clock.now += 2000
        c.onLocation(RawFix(clock.now, lat, -3.0, 5f, 0f, null))
    }

    private suspend fun sig(src: SignalSource, cue: Cue) = c.onSignal(Observation(src, clock.now, cue))

    @Test fun fullDeliveryCycleWithGpsAndSignals() = runTest {
        c.startShift()
        assertTrue(c.manualStartOrder())
        drive(20)
        sig(SignalSource.ACCESSIBILITY, Cue.NAV_INFO)
        assertEquals(OrderState.DESPLAZAMIENTO_RESTAURANTE, c.order.value!!.state)
        drive(60)
        val s0 = clock.now + 2000
        stay(60)
        sig(SignalSource.ACCESSIBILITY, Cue.PICKUP_READY)
        assertEquals(OrderState.EN_RESTAURANTE, c.order.value!!.state)
        assertEquals(82_000L, c.order.value!!.timers[TimerKind.TO_RESTAURANT].elapsedMs(clock.now))
        assertEquals(TimerStatus.ACTIVE, c.order.value!!.timers[TimerKind.PICKUP].status())

        stay(120)
        val pickupTs = clock.now
        sig(SignalSource.ACCESSIBILITY, Cue.PICKUP_CONFIRMED)
        drive(30)
        assertEquals(OrderState.DESPLAZAMIENTO_CLIENTE, c.order.value!!.state)
        val t = c.order.value!!.timers
        assertEquals(TimerStatus.COMPLETED, t[TimerKind.PICKUP].status())
        assertEquals(pickupTs - s0, t[TimerKind.PICKUP].elapsedMs(clock.now))
        assertEquals(TimerStatus.ACTIVE, t[TimerKind.TO_CUSTOMER].status())

        drive(60)
        val s1 = clock.now + 2000
        stay(60)
        sig(SignalSource.OCR, Cue.DELIVERY_CONFIRM_PROMPT)
        assertEquals(OrderState.EN_PUNTO_ENTREGA, c.order.value!!.state)
        stay(40)
        val deliveryTs = clock.now
        sig(SignalSource.ACCESSIBILITY, Cue.DELIVERY_CONFIRMED)
        assertEquals(OrderState.EN_PUNTO_ENTREGA, c.order.value!!.state)
        assertNotNull(c.suggestion.value)
        sig(SignalSource.OCR, Cue.DELIVERY_CONFIRMED)

        assertNull(c.order.value)
        val done = c.lastCompleted.value!!
        assertEquals(OrderState.PEDIDO_COMPLETADO, done.state)
        TimerKind.values().forEach { assertEquals(TimerStatus.COMPLETED, done.timers[it].status()) }
        assertEquals(deliveryTs - s1, done.timers[TimerKind.AT_DELIVERY].elapsedMs(0))
        assertTrue(c.gps.value.distanceKm > 1.0)
        val types = store.events(done.id).map { it.type }
        assertTrue(EventType.ORDER_CREATED in types && EventType.ORDER_CLOSED in types && EventType.TRANSITION in types)
        // Las capturas no están activas: se registran sin imagen.
        val shots = store.screenshots(done.id)
        assertTrue(shots.any { it.kind == ScreenshotKind.PICKUP && it.status == ScreenshotStatus.UNAVAILABLE && it.path == null })
        assertTrue(shots.any { it.kind == ScreenshotKind.DELIVERY && it.status == ScreenshotStatus.UNAVAILABLE && it.path == null })
    }

    @Test fun stoppedTimeIsNotCountedAsTravel() = runTest {
        c.startShift()
        c.manualStartOrder()
        c.manualTransition(OrderState.DESPLAZAMIENTO_RESTAURANTE)
        drive(20)
        stay(40)
        drive(20)
        val t = c.order.value!!.timers[TimerKind.TO_RESTAURANT]
        assertEquals(40_000L, t.stoppedMs)
        assertEquals(40_000L, t.elapsedMs(clock.now))
        assertEquals(TimerStatus.ACTIVE, t.status())
        assertTrue(store.events(c.order.value!!.id).any { it.type == EventType.MOTION_STOP })
    }

    @Test fun singleSignalOnlySuggestsThenSecondConfirms() = runTest {
        c.startShift()
        c.manualStartOrder()
        c.manualTransition(OrderState.EN_PUNTO_ENTREGA)
        sig(SignalSource.ACCESSIBILITY, Cue.DELIVERY_CONFIRMED)
        assertEquals(OrderState.EN_PUNTO_ENTREGA, c.order.value!!.state)
        assertEquals(OrderState.ENTREGA_CONFIRMADA, c.suggestion.value!!.target)
        sig(SignalSource.OCR, Cue.DELIVERY_CONFIRMED)
        assertNull(c.order.value)
    }

    @Test fun suggestionCanBeAcceptedManually() = runTest {
        c.startShift()
        c.manualStartOrder()
        c.manualTransition(OrderState.EN_PUNTO_ENTREGA)
        sig(SignalSource.NOTIFICATION, Cue.DELIVERY_CONFIRMED)
        assertTrue(c.acceptSuggestion())
        assertNull(c.order.value)
        assertEquals(OrderState.PEDIDO_COMPLETADO, c.lastCompleted.value!!.state)
    }

    @Test fun recoveryAfterRestartKeepsTimersAndState() = runTest {
        c.startShift()
        c.manualStartOrder()
        c.manualTransition(OrderState.DESPLAZAMIENTO_RESTAURANTE)
        clock.now += 5000
        c.manualTransition(OrderState.EN_RESTAURANTE)
        val before = c.order.value

        val c2 = TrackingCoordinator(store, clock)
        c2.restore()
        assertEquals(before, c2.order.value)
        assertNotNull(c2.shift.value)
        assertEquals(OrderState.EN_RESTAURANTE, c2.order.value!!.state)
    }

    @Test fun duplicateOrdersAreNotCreatedDuringCooldown() = runTest {
        c.startShift()
        c.manualStartOrder()
        c.manualTransition(OrderState.ENTREGA_CONFIRMADA)
        assertNull(c.order.value)
        sig(SignalSource.ACCESSIBILITY, Cue.NEW_ORDER)
        sig(SignalSource.OCR, Cue.NEW_ORDER)
        assertNull(c.order.value)
        clock.now += 91_000
        sig(SignalSource.ACCESSIBILITY, Cue.NEW_ORDER)
        sig(SignalSource.OCR, Cue.NEW_ORDER)
        assertEquals(OrderState.PEDIDO_DISPONIBLE, c.order.value!!.state)
    }

    @Test fun cannotStartSecondOrderWhileActive() = runTest {
        c.startShift()
        assertTrue(c.manualStartOrder())
        assertEquals(false, c.manualStartOrder())
    }

    @Test fun manualCorrectionKeepsOriginalAndLogsEvent() = runTest {
        c.startShift()
        c.manualStartOrder()
        c.manualTransition(OrderState.EN_RESTAURANTE)
        val o = c.order.value!!
        val start = o.timers[TimerKind.PICKUP].startMs!!
        assertTrue(c.correctTimer(o.id, TimerKind.PICKUP, start - 30_000, null, "salió antes"))
        val fixed = c.order.value!!.timers[TimerKind.PICKUP]
        assertEquals(start - 30_000, fixed.startMs)
        assertEquals(start, fixed.origStartMs)
        assertTrue(store.events(o.id).any { it.type == EventType.CORRECTION })
    }

    @Test fun pauseAndResumeManual() = runTest {
        c.startShift()
        c.manualStartOrder()
        c.manualTransition(OrderState.DESPLAZAMIENTO_RESTAURANTE)
        assertTrue(c.pauseTimer(TimerKind.TO_RESTAURANT))
        clock.now += 10_000
        assertTrue(c.resumeTimer(TimerKind.TO_RESTAURANT))
        assertEquals(10_000L, c.order.value!!.timers[TimerKind.TO_RESTAURANT].pausedMs)
    }

    @Test fun discardRemovesActiveOrder() = runTest {
        c.startShift()
        c.manualStartOrder()
        val id = c.order.value!!.id
        c.discardActiveOrder()
        assertNull(c.order.value)
        assertNull(store.getOrder(id))
    }
}
