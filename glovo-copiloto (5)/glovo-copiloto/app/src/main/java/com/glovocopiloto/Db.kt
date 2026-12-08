package com.glovocopiloto

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class EventoLog(
    val id: Long = 0,
    val timestamp: Long,
    val fase: String,
    val evento: String,
    val lat: Double,
    val lng: Double,
    val extra: String? = null
)

class EventoDao(private val helper: SQLiteOpenHelper) {
    suspend fun insertar(e: EventoLog) {
        val cv = ContentValues()
        cv.put("timestamp", e.timestamp)
        cv.put("fase", e.fase)
        cv.put("evento", e.evento)
        cv.put("lat", e.lat)
        cv.put("lng", e.lng)
        cv.put("extra", e.extra)
        helper.writableDatabase.insert("eventos", null, cv)
    }

    suspend fun todos(): List<EventoLog> {
        val out = mutableListOf<EventoLog>()
        helper.readableDatabase.rawQuery(
            "SELECT id, timestamp, fase, evento, lat, lng, extra FROM eventos ORDER BY timestamp", null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(EventoLog(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3),
                    c.getDouble(4), c.getDouble(5), c.getString(6)))
            }
        }
        return out
    }
}

class AppDb private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "copiloto.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE eventos (id INTEGER PRIMARY KEY AUTOINCREMENT, timestamp INTEGER NOT NULL, " +
            "fase TEXT NOT NULL, evento TEXT NOT NULL, lat REAL NOT NULL, lng REAL NOT NULL, extra TEXT)"
        )
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun dao() = EventoDao(this)

    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(ctx: Context): AppDb = inst ?: synchronized(this) {
            inst ?: AppDb(ctx.applicationContext).also { inst = it }
        }
    }
}
