package com.glovotracker.pro.orders

import com.glovotracker.pro.database.OrderEvent
import com.glovotracker.pro.database.OrderFile
import com.glovotracker.pro.database.ScreenshotRecord
import com.glovotracker.pro.database.Shift
import com.glovotracker.pro.database.TrackPoint

/** Almacenamiento que necesita el coordinador (Room en producción, memoria en las pruebas). */
interface OrderStore {
    suspend fun saveOrder(o: OrderFile)
    suspend fun getOrder(id: String): OrderFile?
    suspend fun activeOrder(): OrderFile?
    suspend fun lastCompleted(): OrderFile?
    suspend fun deleteOrder(id: String)
    suspend fun addEvent(e: OrderEvent)
    suspend fun events(orderId: String): List<OrderEvent>
    suspend fun currentShift(): Shift?
    suspend fun saveShift(s: Shift): Shift
    suspend fun addTrackPoint(p: TrackPoint)
    suspend fun addScreenshot(r: ScreenshotRecord)
    suspend fun screenshots(orderId: String): List<ScreenshotRecord>
}
