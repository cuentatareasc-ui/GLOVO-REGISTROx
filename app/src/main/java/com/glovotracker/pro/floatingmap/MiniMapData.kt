package com.glovotracker.pro.floatingmap

import com.glovotracker.pro.core.GeoPt
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.core.TimerStatus
import com.glovotracker.pro.database.OrderFile
import com.glovotracker.pro.tracking.GpsSnapshot

data class TimerLine(val kind: TimerKind, val status: TimerStatus, val elapsedMs: Long)

data class MapMarker(val point: GeoPt, val letter: String, val color: Int)

data class MiniMapData(
    val points: List<GeoPt>,
    val markers: List<MapMarker>,
    val heading: Float,
    val speedKmh: Double,
    val distanceKm: Double,
    val stateLabel: String,
    val timers: List<TimerLine>,
    val hasFix: Boolean
)

object MiniMapDataBuilder {
    fun build(order: OrderFile?, gps: GpsSnapshot, track: List<GeoPt>, now: Long): MiniMapData {
        val markers = mutableListOf<MapMarker>()
        if (order != null) {
            if (order.restLat != null && order.restLon != null) markers += MapMarker(GeoPt(order.restLat, order.restLon), "R", 0xFFFFA000.toInt())
            if (order.customerLat != null && order.customerLon != null) markers += MapMarker(GeoPt(order.customerLat, order.customerLon), "C", 0xFF1976D2.toInt())
        }
        val timers = TimerKind.values().map { k ->
            val t = order?.timers?.get(k)
            TimerLine(k, t?.status() ?: TimerStatus.PENDING, t?.elapsedMs(now) ?: 0L)
        }
        return MiniMapData(
            points = track, markers = markers, heading = gps.bearingDeg, speedKmh = gps.speedKmh,
            distanceKm = gps.distanceKm, stateLabel = (order?.state ?: OrderState.SIN_PEDIDO).label,
            timers = timers, hasFix = gps.hasFix
        )
    }
}
