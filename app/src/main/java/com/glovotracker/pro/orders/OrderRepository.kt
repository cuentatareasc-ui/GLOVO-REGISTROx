package com.glovotracker.pro.orders

import com.glovotracker.pro.core.FieldCipher
import com.glovotracker.pro.database.AppDatabase
import com.glovotracker.pro.database.OrderEvent
import com.glovotracker.pro.database.OrderFile
import com.glovotracker.pro.database.ScreenshotRecord
import com.glovotracker.pro.database.Shift
import com.glovotracker.pro.database.TrackPoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class OrderRepository(private val db: AppDatabase, private val cipher: FieldCipher) : OrderStore {

    private fun enc(o: OrderFile) = o.copy(
        client = o.client?.let { cipher.encrypt(it) },
        pickupAddress = o.pickupAddress?.let { cipher.encrypt(it) },
        deliveryAddress = o.deliveryAddress?.let { cipher.encrypt(it) }
    )

    private fun dec(o: OrderFile) = o.copy(
        client = o.client?.let { cipher.decrypt(it) },
        pickupAddress = o.pickupAddress?.let { cipher.decrypt(it) },
        deliveryAddress = o.deliveryAddress?.let { cipher.decrypt(it) }
    )

    override suspend fun saveOrder(o: OrderFile) = db.orderDao().upsert(enc(o))
    override suspend fun getOrder(id: String) = db.orderDao().get(id)?.let(::dec)
    override suspend fun activeOrder() = db.orderDao().active()?.let(::dec)
    override suspend fun lastCompleted() = db.orderDao().lastCompleted()?.let(::dec)

    override suspend fun deleteOrder(id: String) {
        db.orderDao().delete(id)
        db.eventDao().deleteForOrder(id)
        db.trackDao().deleteForOrder(id)
        deleteScreenshotFilesOfOrphans { }
    }

    override suspend fun addEvent(e: OrderEvent) = db.eventDao().insert(e)
    override suspend fun events(orderId: String) = db.eventDao().forOrder(orderId)
    override suspend fun currentShift() = db.shiftDao().open()

    override suspend fun saveShift(s: Shift): Shift =
        if (s.id == 0L) s.copy(id = db.shiftDao().insert(s)) else { db.shiftDao().update(s); s }

    override suspend fun addTrackPoint(p: TrackPoint) = db.trackDao().insert(p)
    override suspend fun addScreenshot(r: ScreenshotRecord) = db.screenshotDao().insert(r)
    override suspend fun screenshots(orderId: String) = db.screenshotDao().forOrder(orderId)

    // ---- Consulta para la interfaz ----
    fun observeOrders(): Flow<List<OrderFile>> = db.orderDao().observeAll().map { l -> l.map(::dec) }
    fun observeOrder(id: String): Flow<OrderFile?> = db.orderDao().observe(id).map { it?.let(::dec) }
    fun observeEvents(id: String) = db.eventDao().observeForOrder(id)
    fun observeScreenshots(id: String) = db.screenshotDao().observeForOrder(id)
    fun observeShifts() = db.shiftDao().observeAll()
    suspend fun allOrders() = db.orderDao().all().map(::dec)
    suspend fun allShifts() = db.shiftDao().all()

    private suspend fun deleteScreenshotFilesOfOrphans(deleteFile: (String) -> Unit) {
        db.screenshotDao().orphans().forEach { r -> r.path?.let(deleteFile) }
        db.screenshotDao().deleteOrphans()
    }

    /** Elimina un pedido y sus capturas (los ficheros los borra el llamador). */
    suspend fun deleteOrderWithFiles(id: String, deleteFile: (String) -> Unit) {
        db.orderDao().delete(id)
        db.eventDao().deleteForOrder(id)
        db.trackDao().deleteForOrder(id)
        deleteScreenshotFilesOfOrphans(deleteFile)
    }

    /** Política de conservación: borra pedidos completados, recorridos y jornadas anteriores al límite. */
    suspend fun purge(retentionDays: Int, now: Long, deleteFile: (String) -> Unit) {
        val limit = now - retentionDays * 86_400_000L
        db.orderDao().deleteCompletedBefore(limit)
        db.eventDao().deleteOrphans()
        db.trackDao().deleteBefore(limit)
        db.shiftDao().deleteBefore(limit)
        deleteScreenshotFilesOfOrphans(deleteFile)
    }

    suspend fun deleteAll(deleteFile: (String) -> Unit) {
        db.screenshotDao().all().forEach { r -> r.path?.let(deleteFile) }
        db.screenshotDao().deleteAll()
        db.eventDao().deleteAll()
        db.trackDao().deleteAll()
        db.orderDao().deleteAll()
        db.shiftDao().deleteAll()
    }
}
