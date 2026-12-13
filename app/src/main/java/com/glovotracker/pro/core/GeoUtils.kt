package com.glovotracker.pro.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object GeoUtils {
    private const val EARTH_RADIUS_M = 6371000.0

    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(a), sqrt(1 - a))
    }

    fun distanceM(a: GeoPt, b: GeoPt): Double = distanceM(a.lat, a.lon, b.lat, b.lon)

    /** Rumbo inicial en grados (0 = norte, sentido horario). */
    fun bearingDeg(from: GeoPt, to: GeoPt): Double {
        val p1 = Math.toRadians(from.lat)
        val p2 = Math.toRadians(to.lat)
        val dl = Math.toRadians(to.lon - from.lon)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /** Proyección local equirectangular: (este, norte) en metros respecto a origin. */
    fun toLocalXY(origin: GeoPt, p: GeoPt): Pair<Double, Double> {
        val north = Math.toRadians(p.lat - origin.lat) * EARTH_RADIUS_M
        val east = Math.toRadians(p.lon - origin.lon) * EARTH_RADIUS_M * cos(Math.toRadians(origin.lat))
        return east to north
    }
}
