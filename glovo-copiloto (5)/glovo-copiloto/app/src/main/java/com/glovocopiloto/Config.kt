package com.glovocopiloto

/** Ajusta aquí todos los parámetros. */
object Config {
    const val CUENTA_ATRAS_SEG = 7 * 60          // cuenta atrás en recogida y entrega
    const val ALERTA_RESTAURANTE_SEG = 10 * 60   // aviso "restaurante tarda demasiado"
    const val OCR_INTERVALO_MS = 2000L
    const val PARADA_MS = 15_000L                // tiempo parado antes de preguntar
    const val PARADA_VELOCIDAD_MS = 1.0f         // m/s (< 3,6 km/h)
    const val RADIO_SIN_PREGUNTAR_M = 50f        // cerca del destino no se pregunta
    const val GPS_LOG_CADA_MS = 10_000L

    // ---- Auto-pulsar el botón del mapa (requiere activar Accesibilidad) ----
    const val AUTO_MAPA = true                    // al pasar de recogida a entrega
    const val AUTO_MAPA_A_RESTAURANTE = false     // también al ir al restaurante
    const val AUTO_MAPA_VELOCIDAD_MS = 3f         // m/s (~11 km/h) para detectar "me pongo en marcha"
    // Textos / ids / descripciones del botón. Ajusta con el botón "Volcar pantalla de Glovo".
    val MAPA_TEXTOS = listOf("ver mapa", "abrir mapa", "mapa", "navegar", "navigate", "open map", "view map")
    // Plan B: toque por coordenadas (fracción de pantalla 0..1). -1 = desactivado.
    const val MAPA_TAP_X = -1f
    const val MAPA_TAP_Y = -1f

    // Comprueba el real con: adb shell pm list packages | grep -i glovo
    val GLOVO_PACKAGES = listOf("com.glovo.courier", "com.glovoapp.courier", "com.glovo.driver", "com.glovo")
}
