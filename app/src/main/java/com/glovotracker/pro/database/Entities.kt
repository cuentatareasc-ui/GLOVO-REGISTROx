package com.glovotracker.pro.database

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.screenshots.ScreenshotKind
import com.glovotracker.pro.screenshots.ScreenshotStatus
import com.glovotracker.pro.timers.OrderTimers

/** Expediente de un pedido. Los textos personales se guardan cifrados (ver OrderRepository). */
@Entity(tableName = "orders", indices = [Index("createdAt")])
data class OrderFile(
    @PrimaryKey val id: String,
    val shiftId: Long,
    val state: OrderState,
    val createdAt: Long,
    val completedAt: Long? = null,
    val restaurant: String? = null,
    val client: String? = null,
    val pickupAddress: String? = null,
    val deliveryAddress: String? = null,
    @Embedded val timers: OrderTimers = OrderTimers(),
    val distanceM: Double = 0.0,
    val restLat: Double? = null,
    val restLon: Double? = null,
    val pickupLat: Double? = null,
    val pickupLon: Double? = null,
    val customerLat: Double? = null,
    val customerLon: Double? = null,
    val deliveryLat: Double? = null,
    val deliveryLon: Double? = null
)

@Entity(tableName = "order_events", indices = [Index("orderId")])
data class OrderEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderId: String,
    val type: String,
    val ts: Long,
    val lat: Double? = null,
    val lon: Double? = null,
    val source: String = "",
    val confidence: Float = 0f,
    val note: String? = null
)

@Entity(tableName = "track_points", indices = [Index("shiftId"), Index("orderId"), Index("ts")])
data class TrackPoint(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val shiftId: Long,
    val orderId: String?,
    val ts: Long,
    val lat: Double,
    val lon: Double,
    val speedMps: Double,
    val accuracyM: Float,
    val moving: Boolean
)

@Entity(tableName = "shifts", indices = [Index("startMs")])
data class Shift(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startMs: Long,
    val endMs: Long? = null,
    val distanceM: Double = 0.0,
    val movingMs: Long = 0L,
    val stoppedMs: Long = 0L,
    val maxSpeedMps: Double = 0.0
)

@Entity(tableName = "screenshots", indices = [Index("orderId")])
data class ScreenshotRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderId: String,
    val kind: ScreenshotKind,
    val ts: Long,
    val lat: Double? = null,
    val lon: Double? = null,
    val path: String? = null,
    val status: ScreenshotStatus,
    val note: String? = null
)
