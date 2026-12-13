package com.glovotracker.pro

import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.core.TimerStatus
import com.glovotracker.pro.gps.RawFix
import com.glovotracker.pro.tracking.SegmentKind
import com.glovotracker.pro.tracking.TrackingCoordinator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ciclo completo solo con GPS: restaurante -> recogida -> cliente -> entrega, distinguiendo semáforos (< 5 min). */
class AutoPhaseTest {
    private val clock = TestClock()
    private val store = FakeStore()
    private val c = TrackingCoordinator(store, clock).also { it.autoGps = true }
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

    @Test fun firstMovementIsTripToRestaurant() = runTest {
        c.startShift()
        drive(60)
        assertEquals(OrderState.DESPLAZAMIENTO_RESTAURANTE, c.order.value!!.state)
        assertEquals(TimerStatus.ACTIVE, c.order.value!!.timers[TimerKind.TO_RESTAURANT].status())
    }

    @Test fun shortStopIsTrafficLightAndLongStopIsPickup() = runTest {
        c.startShift()
        drive(60)
        stay(120)
        assertEquals(OrderState.DESPLAZAMIENTO_RESTAURANTE, c.order.value!!.state)
        drive(30)
        stay(360)
        assertEquals(OrderState.EN_RESTAURANTE, c.order.value!!.state)
        assertEquals(TimerStatus.ACTIVE, c.order.value!!.timers[TimerKind.PICKUP].status())
        assertEquals(TimerStatus.COMPLETED, c.order.value!!.timers[TimerKind.TO_RESTAURANT].status())
    }

    @Test fun fullCycleWithGpsOnly() = runTest {
        c.startShift()
        drive(60)
        stay(360)
        assertEquals(OrderState.EN_RESTAURANTE, c.order.value!!.state)
        drive(60)
        assertEquals(OrderState.DESPLAZAMIENTO_CLIENTE, c.order.value!!.state)
        assertEquals(TimerStatus.COMPLETED, c.order.value!!.timers[TimerKind.PICKUP].status())
        stay(120)
        assertEquals(OrderState.DESPLAZAMIENTO_CLIENTE, c.order.value!!.state)
        drive(30)
        stay(360)
        assertEquals(OrderState.EN_PUNTO_ENTREGA, c.order.value!!.state)
        drive(30)
        assertNull(c.order.value)
        val done = c.lastCompleted.value
        assertNotNull(done)
        assertEquals(OrderState.PEDIDO_COMPLETADO, done!!.state)
        TimerKind.values().forEach { assertEquals(TimerStatus.COMPLETED, done.timers[it].status()) }
        assertTrue(done.timers[TimerKind.PICKUP].elapsedMs(0) >= 300_000L)
        assertTrue(done.timers[TimerKind.AT_DELIVERY].elapsedMs(0) >= 300_000L)
    }

    @Test fun segmentsAlternateDrivingAndStops() = runTest {
        c.startShift()
        drive(40)
        stay(60)
        drive(40)
        val segs = c.segments.value
        assertTrue(segs.size >= 3)
        assertEquals(SegmentKind.DRIVING, segs.first().kind)
        assertTrue(segs.any { it.kind == SegmentKind.STOPPED })
        assertNull(segs.last().endMs)
    }
}
