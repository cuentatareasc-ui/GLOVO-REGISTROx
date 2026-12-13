package com.glovotracker.pro.core

import android.content.Context

class AppSettings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var retentionDays: Int
        get() = p.getInt("retention_days", 90)
        set(v) = p.edit().putInt("retention_days", v.coerceIn(7, 3650)).apply()

    /** OCR desactivado por defecto: el usuario debe activarlo explícitamente. */
    var ocrEnabled: Boolean
        get() = p.getBoolean("ocr", false)
        set(v) = p.edit().putBoolean("ocr", v).apply()

    var overlayMode: Int
        get() = p.getInt("overlay_mode", 0)
        set(v) = p.edit().putInt("overlay_mode", v).apply()

    var overlayX: Int
        get() = p.getInt("overlay_x", 24)
        set(v) = p.edit().putInt("overlay_x", v).apply()

    var overlayY: Int
        get() = p.getInt("overlay_y", 160)
        set(v) = p.edit().putInt("overlay_y", v).apply()

    /** Seguimiento automático de fases por GPS (primer desplazamiento = restaurante, paradas >= 5 min = recogida/entrega). */
    var autoPhases: Boolean
        get() = p.getBoolean("auto_phases", true)
        set(v) = p.edit().putBoolean("auto_phases", v).apply()

    /** Ventana flotante de cronómetros: 0 = expandida, 1 = minimizada (burbuja). */
    var timersMode: Int
        get() = p.getInt("timers_mode", 0)
        set(v) = p.edit().putInt("timers_mode", v).apply()

    var timersX: Int
        get() = p.getInt("timers_x", 24)
        set(v) = p.edit().putInt("timers_x", v).apply()

    var timersY: Int
        get() = p.getInt("timers_y", 420)
        set(v) = p.edit().putInt("timers_y", v).apply()
}
