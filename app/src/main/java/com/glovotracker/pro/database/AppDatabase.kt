package com.glovotracker.pro.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [OrderFile::class, OrderEvent::class, TrackPoint::class, Shift::class, ScreenshotRecord::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun orderDao(): OrderDao
    abstract fun eventDao(): EventDao
    abstract fun trackDao(): TrackDao
    abstract fun shiftDao(): ShiftDao
    abstract fun screenshotDao(): ScreenshotDao
}
