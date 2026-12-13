package com.glovotracker.pro.gps

import com.glovotracker.pro.core.MotionState

data class MotionChange(val state: MotionState, val since: Long)

/**
 * Detecta paradas y reanudaciones con histéresis temporal.
 * since = instante en que empezó realmente la parada/el movimiento (no el de la confirmación).
 */
class StopDetector(
    private val stopSpeedMps: Double = 1.0,
    private val stopMinMs: Long = 25_000L,
    private val moveSpeedMps: Double = 2.0,
    private val moveMinMs: Long = 6_000L
) {
    var state: MotionState = MotionState.MOVING
        private set
    private var slowSince: Long? = null
    private var fastSince: Long? = null

    fun update(ts: Long, speedMps: Double): MotionChange? {
        if (state == MotionState.MOVING) {
            if (speedMps <= stopSpeedMps) {
                val s = slowSince ?: ts.also { slowSince = it }
                if (ts - s >= stopMinMs) {
                    state = MotionState.STOPPED
                    slowSince = null
                    fastSince = null
                    return MotionChange(MotionState.STOPPED, s)
                }
            } else {
                slowSince = null
            }
        } else {
            if (speedMps >= moveSpeedMps) {
                val f = fastSince ?: ts.also { fastSince = it }
                if (ts - f >= moveMinMs) {
                    state = MotionState.MOVING
                    fastSince = null
                    slowSince = null
                    return MotionChange(MotionState.MOVING, f)
                }
            } else {
                fastSince = null
            }
        }
        return null
    }

    fun reset() {
        state = MotionState.MOVING
        slowSince = null
        fastSince = null
    }
}
