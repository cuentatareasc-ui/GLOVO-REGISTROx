package com.glovotracker.pro

import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.core.TimerStatus
import com.glovotracker.pro.timers.OrderTimers
import com.glovotracker.pro.timers.PhaseTimer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimersTest {
    @Test fun phaseTimerLifecycle() {
        var t = PhaseTimer()
        assertEquals(TimerStatus.PENDING, t.status())
        t = t.start(1000)
        assertEquals(TimerStatus.ACTIVE, t.status())
        assertEquals(5000, t.elapsedMs(6000))
        t = t.complete(9000)
        assertEquals(TimerStatus.COMPLETED, t.status())
        assertEquals(8000, t.elapsedMs(99999))
    }

    @Test fun startIsIdempotent() {
        val t = PhaseTimer().start(1000).start(5000)
        assertEquals(1000L, t.startMs)
    }

    @Test fun manualPauseExcludedFromElapsed() {
        val t = PhaseTimer().start(0).pause(10_000, PhaseTimer.REASON_MANUAL).resume(25_000)
        assertEquals(15_000, t.pausedMs)
        assertEquals(30_000 - 15_000, t.elapsedMs(30_000))
    }

    @Test fun stopPauseCountedAsStoppedTime() {
        val t = PhaseTimer().start(0).pause(10_000, PhaseTimer.REASON_STOP).resume(40_000)
        assertEquals(30_000, t.stoppedMs)
        assertEquals(0, t.pausedMs)
        assertEquals(20_000, t.elapsedMs(50_000))
    }

    @Test fun completeClosesOpenPause() {
        val t = PhaseTimer().start(0).pause(10_000, PhaseTimer.REASON_STOP).complete(10_000)
        assertEquals(10_000, t.elapsedMs(1_000_000))
    }

    @Test fun fourTimersFollowStateTransitions() {
        var t = OrderTimers()
        t = t.enter(OrderState.DESPLAZAMIENTO_RESTAURANTE, 1_000)
        assertEquals(TimerStatus.ACTIVE, t[TimerKind.TO_RESTAURANT].status())
        t = t.enter(OrderState.EN_RESTAURANTE, 61_000)
        assertEquals(TimerStatus.COMPLETED, t[TimerKind.TO_RESTAURANT].status())
        assertEquals(TimerStatus.ACTIVE, t[TimerKind.PICKUP].status())
        t = t.enter(OrderState.RECOGIDA_CONFIRMADA, 181_000)
        assertEquals(TimerStatus.COMPLETED, t[TimerKind.PICKUP].status())
        assertEquals(TimerStatus.ACTIVE, t[TimerKind.TO_CUSTOMER].status())
        t = t.enter(OrderState.EN_PUNTO_ENTREGA, 481_000)
        assertEquals(TimerStatus.ACTIVE, t[TimerKind.AT_DELIVERY].status())
        t = t.enter(OrderState.ENTREGA_CONFIRMADA, 541_000)
        TimerKind.values().forEach { assertEquals(TimerStatus.COMPLETED, t[it].status()) }
        assertEquals(60_000, t[TimerKind.TO_RESTAURANT].elapsedMs(0))
        assertEquals(120_000, t[TimerKind.PICKUP].elapsedMs(0))
        assertEquals(300_000, t[TimerKind.TO_CUSTOMER].elapsedMs(0))
        assertEquals(60_000, t[TimerKind.AT_DELIVERY].elapsedMs(0))
    }

    @Test fun totalDurationIncludesStops() {
        var t = OrderTimers().enter(OrderState.DESPLAZAMIENTO_RESTAURANTE, 0)
        t = t.autoStop(10_000).autoResume(40_000)
        t = t.enter(OrderState.ENTREGA_CONFIRMADA, 100_000)
        assertEquals(100_000, t.totalMs(0))
        assertEquals(30_000, t[TimerKind.TO_RESTAURANT].stoppedMs)
        assertEquals(100_000 - 30_000, t[TimerKind.TO_RESTAURANT].elapsedMs(0) + t[TimerKind.PICKUP].elapsedMs(0) +
            t[TimerKind.TO_CUSTOMER].elapsedMs(0) + t[TimerKind.AT_DELIVERY].elapsedMs(0))
    }

    @Test fun skippedPhasesDoNotDuplicate() {
        val t = OrderTimers().enter(OrderState.EN_PUNTO_ENTREGA, 5_000).enter(OrderState.EN_PUNTO_ENTREGA, 9_000)
        assertEquals(5_000L, t[TimerKind.AT_DELIVERY].startMs)
    }

    @Test fun correctionKeepsOriginals() {
        val t = PhaseTimer().start(1_000).complete(5_000)
        val c = t.corrected(2_000, 6_000)!!
        assertEquals(2_000L, c.startMs); assertEquals(1_000L, c.origStartMs)
        assertEquals(6_000L, c.endMs); assertEquals(5_000L, c.origEndMs)
        assertNull(t.corrected(7_000, 6_000))
    }

    @Test fun autoResumeDoesNotTouchManualPause() {
        var t = OrderTimers().enter(OrderState.DESPLAZAMIENTO_RESTAURANTE, 0)
        t = t.copy(toRestaurant = t.toRestaurant.pause(5_000, PhaseTimer.REASON_MANUAL))
        t = t.autoResume(9_000)
        assertEquals(TimerStatus.PAUSED, t.toRestaurant.status())
    }
}
