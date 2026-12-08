package com.glovocopiloto

import android.location.Location
import android.os.SystemClock

class DetectorParada(private val onParada: () -> Unit) {
    private var paradoDesde: Long? = null
    private var preguntado = false

    fun onLocation(loc: Location) {
        if (loc.hasSpeed() && loc.speed < Config.PARADA_VELOCIDAD_MS) {
            val ahora = SystemClock.elapsedRealtime()
            val desde = paradoDesde ?: ahora.also { paradoDesde = it }
            if (!preguntado && ahora - desde > Config.PARADA_MS) {
                preguntado = true
                onParada()
            }
        } else {
            paradoDesde = null
            preguntado = false
        }
    }

    fun reset() { paradoDesde = null; preguntado = false }
}
