package com.glovotracker.pro

import com.glovotracker.pro.core.MotionState
import com.glovotracker.pro.gps.LocationFilter
import com.glovotracker.pro.gps.RawFix
import com.glovotracker.pro.gps.StopDetector
import com.glovotracker.pro.gps.TrackMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GpsTest {
    @Test fun filterRejectsPoorAccuracy() {
        assertNull(LocationFilter().accept(RawFix(0, 40.0, -3.0, 80f)))
    }

    @Test fun filterRejectsImpossibleJump() {
        val f = LocationFilter()
        assertNotNull(f.accept(RawFix(0, 40.0, -3.0, 5f)))
        assertNull(f.accept(RawFix(2000, 41.0, -3.0, 5f)))
    }

    @Test fun filterIgnoresJitterButAccumulatesRealMovement() {
        val f = LocationFilter()
        f.accept(RawFix(0, 40.0, -3.0, 5f))
        val jitter = f.accept(RawFix(2000, 40.00001, -3.0, 5f, 0f))!!
        assertEquals(0.0, jitter.stepM, 0.0)
        val moved = f.accept(RawFix(4000, 40.0002, -3.0, 5f, 10f))!!
        assertEquals(22.2, moved.stepM, 1.0)
    }

    @Test fun stopDetectedAfterThresholdWithRealStart() {
        val d = StopDetector()
        var change: com.glovotracker.pro.gps.MotionChange? = null
        for (i in 0..14) {
            val c = d.update(1000L + i * 2000, 0.0)
            if (c != null) change = c
        }
        assertNotNull(change)
        assertEquals(MotionState.STOPPED, change!!.state)
        assertEquals(1000L, change.since)
    }

    @Test fun shortSlowdownIsNotAStop() {
        val d = StopDetector()
        for (i in 0..4) assertNull(d.update(i * 2000L, 0.0))
        assertNull(d.update(10_000, 8.0))
        assertEquals(MotionState.MOVING, d.state)
    }

    @Test fun movementResumesAfterHysteresis() {
        val d = StopDetector()
        for (i in 0..14) d.update(i * 2000L, 0.0)
        assertEquals(MotionState.STOPPED, d.state)
        var c: com.glovotracker.pro.gps.MotionChange? = null
        for (i in 0..4) d.update(40_000L + i * 2000, 8.0).let { if (it != null) c = it }
        assertEquals(MotionState.MOVING, c!!.state)
        assertEquals(40_000L, c!!.since)
    }

    @Test fun metricsDistinguishMovingAndStoppedTime() {
        val m = TrackMetrics()
        m.onFix(0, 0.0, 0.0, MotionState.MOVING)
        m.onFix(10_000, 100.0, 10.0, MotionState.MOVING)
        m.onFix(20_000, 0.0, 0.0, MotionState.STOPPED)
        m.onFix(30_000, 0.0, 0.0, MotionState.STOPPED)
        assertEquals(100.0, m.distanceM, 0.001)
        assertEquals(20_000L, m.movingMs)
        assertEquals(10_000L, m.stoppedMs)
        assertEquals(10.0, m.maxSpeedMps, 0.001)
        assertEquals(5.0, m.avgSpeedMps, 0.001)
    }
}
