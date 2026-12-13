package com.glovotracker.pro.gps

import com.glovotracker.pro.core.MotionState

class TrackMetrics {
    var distanceM = 0.0; private set
    var maxSpeedMps = 0.0; private set
    var currentSpeedMps = 0.0; private set
    var movingMs = 0L; private set
    var stoppedMs = 0L; private set
    private var lastTs: Long? = null
    private var lastMotion = MotionState.MOVING

    fun onFix(ts: Long, stepM: Double, speedMps: Double, motion: MotionState) {
        lastTs?.let {
            val dt = (ts - it).coerceIn(0L, 60_000L)
            if (lastMotion == MotionState.MOVING) movingMs += dt else stoppedMs += dt
        }
        distanceM += stepM
        currentSpeedMps = speedMps
        if (speedMps in 0.0..45.0 && speedMps > maxSpeedMps) maxSpeedMps = speedMps
        lastTs = ts
        lastMotion = motion
    }

    val avgSpeedMps: Double get() = if (movingMs > 0) distanceM / (movingMs / 1000.0) else 0.0

    fun restore(distanceM: Double, movingMs: Long, stoppedMs: Long, maxSpeedMps: Double) {
        this.distanceM = distanceM
        this.movingMs = movingMs
        this.stoppedMs = stoppedMs
        this.maxSpeedMps = maxSpeedMps
        lastTs = null
    }
}
