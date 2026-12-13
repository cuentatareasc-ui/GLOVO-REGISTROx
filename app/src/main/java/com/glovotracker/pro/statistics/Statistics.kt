package com.glovotracker.pro.statistics

import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.database.OrderFile
import com.glovotracker.pro.database.Shift
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class StatsSummary(
    val orders: Int = 0,
    val workedMs: Long = 0,
    val avgOrderMs: Long = 0,
    val avgPickupMs: Long = 0,
    val avgToRestMs: Long = 0,
    val avgToCustMs: Long = 0,
    val avgDeliveryMs: Long = 0,
    val km: Double = 0.0,
    val stoppedMs: Long = 0,
    val phasePct: Map<TimerKind, Double> = emptyMap()
)

data class DaySummary(val day: LocalDate, val orders: Int, val workedMs: Long, val km: Double, val avgOrderMs: Long)

object Statistics {
    private fun done(orders: List<OrderFile>) = orders.filter { it.completedAt != null }

    private fun phaseMs(o: OrderFile, k: TimerKind) = o.timers[k].elapsedMs(o.completedAt ?: Long.MAX_VALUE)

    fun summary(orders: List<OrderFile>, shifts: List<Shift>, now: Long): StatsSummary {
        val d = done(orders)
        val n = d.size
        fun avg(k: TimerKind) = if (n == 0) 0L else d.sumOf { phaseMs(it, k) } / n
        val totals = TimerKind.values().associateWith { k -> d.sumOf { phaseMs(it, k) } }
        val sum = totals.values.sum().toDouble()
        val pct = if (sum > 0) totals.mapValues { it.value / sum * 100.0 } else emptyMap()
        val km = if (shifts.isNotEmpty()) shifts.sumOf { it.distanceM } / 1000.0 else d.sumOf { it.distanceM } / 1000.0
        return StatsSummary(
            orders = n,
            workedMs = shifts.sumOf { (it.endMs ?: now) - it.startMs }.coerceAtLeast(0),
            avgOrderMs = if (n == 0) 0 else d.sumOf { it.timers.totalMs(it.completedAt!!) } / n,
            avgPickupMs = avg(TimerKind.PICKUP),
            avgToRestMs = avg(TimerKind.TO_RESTAURANT),
            avgToCustMs = avg(TimerKind.TO_CUSTOMER),
            avgDeliveryMs = avg(TimerKind.AT_DELIVERY),
            km = km,
            stoppedMs = shifts.sumOf { it.stoppedMs },
            phasePct = pct
        )
    }

    /** Resumen por jornada (día) para comparar jornadas entre sí. */
    fun byDay(orders: List<OrderFile>, shifts: List<Shift>, now: Long, zone: ZoneId): List<DaySummary> {
        fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val d = done(orders).groupBy { day(it.completedAt!!) }
        val s = shifts.groupBy { day(it.startMs) }
        return (d.keys + s.keys).sortedDescending().map { date ->
            val os = d[date].orEmpty()
            val ss = s[date].orEmpty()
            DaySummary(
                day = date,
                orders = os.size,
                workedMs = ss.sumOf { (it.endMs ?: now) - it.startMs }.coerceAtLeast(0),
                km = ss.sumOf { it.distanceM } / 1000.0,
                avgOrderMs = if (os.isEmpty()) 0 else os.sumOf { it.timers.totalMs(it.completedAt!!) } / os.size
            )
        }
    }
}
