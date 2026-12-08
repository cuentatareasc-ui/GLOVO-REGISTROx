package com.glovocopiloto

import android.content.Context
import android.graphics.Color

/** Ajustes del usuario (se leen en vivo desde el servicio). */
class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("copiloto", Context.MODE_PRIVATE)

    private fun leer(k: String, d: Boolean): Boolean = sp.getBoolean(k, d)
    private fun guardar(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply() }

    var acento: Int
        get() = sp.getInt("acento", 0)
        set(v) { sp.edit().putInt("acento", v).apply() }
    var oscuro: Boolean
        get() = leer("oscuro", false)
        set(v) { guardar("oscuro", v) }
    var autoMapa: Boolean
        get() = leer("autoMapa", true)
        set(v) { guardar("autoMapa", v) }
    var autoMapaRest: Boolean
        get() = leer("autoMapaRest", false)
        set(v) { guardar("autoMapaRest", v) }
    var preguntarParada: Boolean
        get() = leer("preguntarParada", true)
        set(v) { guardar("preguntarParada", v) }
    var voz: Boolean
        get() = leer("voz", true)
        set(v) { guardar("voz", v) }
}

/** Paleta: color de acento + modo claro/oscuro. */
class Tema(p: Prefs) {
    companion object {
        val nombres = listOf("Naranja", "Azul", "Verde", "Amarillo", "Morado", "Rosa")
        val acentos = intArrayOf(
            0xFFFF6700.toInt(), 0xFF2F80ED.toInt(), 0xFF12B76A.toInt(),
            0xFFFFC244.toInt(), 0xFF7C5CFF.toInt(), 0xFFFF4D8D.toInt()
        )
    }
    val oscuro = p.oscuro
    val indice = p.acento.coerceIn(0, acentos.lastIndex)
    val acento = acentos[indice]
    val fondo = if (oscuro) 0xFF0B0B0D.toInt() else 0xFFF2F3F5.toInt()
    val tarjeta = if (oscuro) 0xFF1C1C1F.toInt() else Color.WHITE
    val texto = if (oscuro) Color.WHITE else 0xFF1A1A1A.toInt()
    val sub = if (oscuro) 0xFF9A9AA0.toInt() else 0xFF8A8A8E.toInt()
    val sobreAcento = if (indice == 3) 0xFF222222.toInt() else Color.WHITE
}
