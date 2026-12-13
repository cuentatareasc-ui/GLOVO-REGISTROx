package com.glovotracker.pro.orders

import com.glovotracker.pro.database.OrderFile
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object OrderHistory {
    /** Pedidos agrupados por día (más reciente primero). */
    fun groupByDay(orders: List<OrderFile>, zone: ZoneId): List<Pair<LocalDate, List<OrderFile>>> =
        orders.groupBy { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate() }
            .toList()
            .sortedByDescending { it.first }
            .map { (d, list) -> d to list.sortedByDescending { it.createdAt } }
}
