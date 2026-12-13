package com.glovotracker.pro

import com.glovotracker.pro.core.Clock
import com.glovotracker.pro.database.OrderEvent
import com.glovotracker.pro.database.OrderFile
import com.glovotracker.pro.database.ScreenshotRecord
import com.glovotracker.pro.database.Shift
import com.glovotracker.pro.database.TrackPoint
import com.glovotracker.pro.orders.OrderStore

class TestClock(var now: Long = 1_000_000L) : Clock {
    override fun nowMs() = now
}

class FakeStore : OrderStore {
    val orders = LinkedHashMap<String, OrderFile>()
    val eventList = mutableListOf<OrderEvent>()
    val shots = mutableListOf<ScreenshotRecord>()
    val points = mutableListOf<TrackPoint>()
    val shifts = mutableListOf<Shift>()

    override suspend fun saveOrder(o: OrderFile) { orders[o.id] = o }
    override suspend fun getOrder(id: String) = orders[id]
    override suspend fun activeOrder() = orders.values.lastOrNull { it.completedAt == null }
    override suspend fun lastCompleted() = orders.values.filter { it.completedAt != null }.maxByOrNull { it.completedAt!! }
    override suspend fun deleteOrder(id: String) { orders.remove(id) }
    override suspend fun addEvent(e: OrderEvent) { eventList += e }
    override suspend fun events(orderId: String) = eventList.filter { it.orderId == orderId }
    override suspend fun currentShift() = shifts.lastOrNull { it.endMs == null }
    override suspend fun saveShift(s: Shift): Shift {
        if (s.id == 0L) {
            val n = s.copy(id = shifts.size + 1L)
            shifts += n
            return n
        }
        val i = shifts.indexOfFirst { it.id == s.id }
        if (i >= 0) shifts[i] = s
        return s
    }
    override suspend fun addTrackPoint(p: TrackPoint) { points += p }
    override suspend fun addScreenshot(r: ScreenshotRecord) { shots += r }
    override suspend fun screenshots(orderId: String) = shots.filter { it.orderId == orderId }
}
