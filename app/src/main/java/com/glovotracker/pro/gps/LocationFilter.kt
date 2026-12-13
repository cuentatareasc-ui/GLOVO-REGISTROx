package com.glovotracker.pro.gps

import com.glovotracker.pro.core.GeoUtils
import kotlin.math.max
import kotlin.math.min

data class RawFix(
    val ts: Long,
    val lat: Double,
    val lon: Double,
    val accuracyM: Float,
    val speedMps: Float? = null,
    val bearingDeg: Float? = null
)

data class AcceptedFix(val fix: RawFix, val stepM: Double, val speedMps: Double)

/**
 * Filtra lecturas GPS: descarta precisión mala, saltos imposibles y ruido (jitter).
 * Mantiene un punto ancla; la distancia solo se acumula cuando el desplazamiento supera el ruido.
 */
class LocationFilter(
    private val maxAccuracyM: Float = 35f,
    private val maxSpeedMps: Double = 45.0,
    private val minIntervalMs: Long = 500L
) {
    private var anchor: RawFix? = null
    private var lastSeenTs: Long? = null

    fun accept(f: RawFix): AcceptedFix? {
        if (f.accuracyM > maxAccuracyM) return null
        val last = lastSeenTs
        if (last != null && f.ts - last < minIntervalMs) return null
        val a = anchor
        if (a == null) {
            anchor = f
            lastSeenTs = f.ts
            return AcceptedFix(f, 0.0, f.speedMps?.toDouble() ?: 0.0)
        }
        val dtS = (f.ts - a.ts) / 1000.0
        if (dtS <= 0.0) return null
        val d = GeoUtils.distanceM(a.lat, a.lon, f.lat, f.lon)
        val implied = d / dtS
        if (implied > maxSpeedMps) return null
        lastSeenTs = f.ts
        val jitter = max(3.0, min(f.accuracyM, a.accuracyM) * 0.6)
        val speed = f.speedMps?.toDouble() ?: implied
        return if (d >= jitter) {
            anchor = f
            AcceptedFix(f, d, speed)
        } else {
            AcceptedFix(f, 0.0, speed)
        }
    }

    fun reset() {
        anchor = null
        lastSeenTs = null
    }
}
