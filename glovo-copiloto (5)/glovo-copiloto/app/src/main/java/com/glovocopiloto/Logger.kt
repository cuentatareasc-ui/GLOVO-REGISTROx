package com.glovocopiloto

import android.content.Context
import kotlinx.coroutines.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class Logger(private val ctx: Context, private val scope: CoroutineScope) {
    private val dao = AppDb.get(ctx).dao()

    fun log(fase: Fase, evento: String, lat: Double, lng: Double, extra: String? = null) {
        scope.launch(Dispatchers.IO) {
            dao.insertar(EventoLog(timestamp = System.currentTimeMillis(), fase = fase.name,
                evento = evento, lat = lat, lng = lng, extra = extra))
        }
    }

    suspend fun exportCsv(): File = withContext(Dispatchers.IO) {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val dir = ctx.getExternalFilesDir("logs")!!.apply { mkdirs() }
        val f = File(dir, "log_${System.currentTimeMillis()}.csv")
        f.bufferedWriter().use { w ->
            w.write("fecha,fase,evento,lat,lng,extra\n")
            dao.todos().forEach { e ->
                val extra = (e.extra ?: "").replace("\"", "\"\"").replace("\n", " ")
                w.write("${fmt.format(Date(e.timestamp))},${e.fase},${e.evento},${e.lat},${e.lng},\"$extra\"\n")
            }
        }
        f
    }
}
