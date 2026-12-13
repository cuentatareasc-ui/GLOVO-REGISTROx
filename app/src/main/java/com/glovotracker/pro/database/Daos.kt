package com.glovotracker.pro.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface OrderDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(o: OrderFile)

    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun get(id: String): OrderFile?

    @Query("SELECT * FROM orders WHERE completedAt IS NULL ORDER BY createdAt DESC LIMIT 1")
    suspend fun active(): OrderFile?

    @Query("SELECT * FROM orders WHERE completedAt IS NOT NULL ORDER BY completedAt DESC LIMIT 1")
    suspend fun lastCompleted(): OrderFile?

    @Query("SELECT * FROM orders ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<OrderFile>>

    @Query("SELECT * FROM orders ORDER BY createdAt DESC")
    suspend fun all(): List<OrderFile>

    @Query("SELECT * FROM orders WHERE id = :id")
    fun observe(id: String): Flow<OrderFile?>

    @Query("DELETE FROM orders WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM orders WHERE completedAt IS NOT NULL AND completedAt < :ts")
    suspend fun deleteCompletedBefore(ts: Long)

    @Query("DELETE FROM orders")
    suspend fun deleteAll()
}

@Dao
interface EventDao {
    @Insert
    suspend fun insert(e: OrderEvent)

    @Query("SELECT * FROM order_events WHERE orderId = :orderId ORDER BY ts ASC, id ASC")
    suspend fun forOrder(orderId: String): List<OrderEvent>

    @Query("SELECT * FROM order_events WHERE orderId = :orderId ORDER BY ts ASC, id ASC")
    fun observeForOrder(orderId: String): Flow<List<OrderEvent>>

    @Query("DELETE FROM order_events WHERE orderId = :orderId")
    suspend fun deleteForOrder(orderId: String)

    @Query("DELETE FROM order_events WHERE orderId NOT IN (SELECT id FROM orders)")
    suspend fun deleteOrphans()

    @Query("DELETE FROM order_events")
    suspend fun deleteAll()
}

@Dao
interface TrackDao {
    @Insert
    suspend fun insert(p: TrackPoint)

    @Query("SELECT * FROM track_points WHERE orderId = :orderId ORDER BY ts ASC")
    suspend fun forOrder(orderId: String): List<TrackPoint>

    @Query("DELETE FROM track_points WHERE orderId = :orderId")
    suspend fun deleteForOrder(orderId: String)

    @Query("DELETE FROM track_points WHERE ts < :ts")
    suspend fun deleteBefore(ts: Long)

    @Query("DELETE FROM track_points")
    suspend fun deleteAll()
}

@Dao
interface ShiftDao {
    @Insert
    suspend fun insert(s: Shift): Long

    @Update
    suspend fun update(s: Shift)

    @Query("SELECT * FROM shifts WHERE endMs IS NULL ORDER BY startMs DESC LIMIT 1")
    suspend fun open(): Shift?

    @Query("SELECT * FROM shifts ORDER BY startMs DESC")
    fun observeAll(): Flow<List<Shift>>

    @Query("SELECT * FROM shifts ORDER BY startMs DESC")
    suspend fun all(): List<Shift>

    @Query("DELETE FROM shifts WHERE endMs IS NOT NULL AND endMs < :ts")
    suspend fun deleteBefore(ts: Long)

    @Query("DELETE FROM shifts")
    suspend fun deleteAll()
}

@Dao
interface ScreenshotDao {
    @Insert
    suspend fun insert(r: ScreenshotRecord)

    @Query("SELECT * FROM screenshots WHERE orderId = :orderId ORDER BY ts ASC")
    suspend fun forOrder(orderId: String): List<ScreenshotRecord>

    @Query("SELECT * FROM screenshots WHERE orderId = :orderId ORDER BY ts ASC")
    fun observeForOrder(orderId: String): Flow<List<ScreenshotRecord>>

    @Query("SELECT * FROM screenshots WHERE orderId NOT IN (SELECT id FROM orders)")
    suspend fun orphans(): List<ScreenshotRecord>

    @Query("DELETE FROM screenshots WHERE orderId NOT IN (SELECT id FROM orders)")
    suspend fun deleteOrphans()

    @Query("SELECT * FROM screenshots")
    suspend fun all(): List<ScreenshotRecord>

    @Query("DELETE FROM screenshots")
    suspend fun deleteAll()
}
