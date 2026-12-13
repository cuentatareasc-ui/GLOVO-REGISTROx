package com.glovotracker.pro.timers

import com.glovotracker.pro.core.TimerStatus

/**
 * Cronómetro de una fase. Todo son marcas de tiempo absolutas (epoch ms), por lo que
 * sobrevive a reinicios: el tiempo transcurrido se recalcula siempre a partir de ellas.
 *
 * pausedMs: pausas manuales. stoppedMs: tiempo detenido detectado por GPS (no cuenta como desplazamiento).
 */
data class PhaseTimer(
    val startMs: Long? = null,
    val endMs: Long? = null,
    val pausedMs: Long = 0L,
    val stoppedMs: Long = 0L,
    val pausedSinceMs: Long? = null,
    val pauseReason: Int = REASON_NONE,
    val origStartMs: Long? = null,
    val origEndMs: Long? = null
) {
    fun status(): TimerStatus = when {
        startMs == null -> TimerStatus.PENDING
        endMs != null -> TimerStatus.COMPLETED
        pausedSinceMs != null -> TimerStatus.PAUSED
        else -> TimerStatus.ACTIVE
    }

    fun elapsedMs(now: Long): Long {
        val s = startMs ?: return 0L
        val e = endMs ?: now
        var total = e - s - pausedMs - stoppedMs
        if (pausedSinceMs != null) total -= maxOf(0L, e - pausedSinceMs)
        return maxOf(0L, total)
    }

    /** Idempotente: si ya había empezado no hace nada (evita duplicaciones). */
    fun start(ts: Long): PhaseTimer = if (startMs != null) this else copy(startMs = ts, origStartMs = ts)

    fun pause(ts: Long, reason: Int): PhaseTimer {
        val s = startMs ?: return this
        if (endMs != null || pausedSinceMs != null) return this
        return copy(pausedSinceMs = maxOf(ts, s), pauseReason = reason)
    }

    fun resume(ts: Long): PhaseTimer {
        val since = pausedSinceMs ?: return this
        val d = maxOf(0L, ts - since)
        return if (pauseReason == REASON_STOP) {
            copy(stoppedMs = stoppedMs + d, pausedSinceMs = null, pauseReason = REASON_NONE)
        } else {
            copy(pausedMs = pausedMs + d, pausedSinceMs = null, pauseReason = REASON_NONE)
        }
    }

    fun complete(ts: Long): PhaseTimer {
        val s = startMs ?: return this
        if (endMs != null) return this
        return resume(ts).copy(endMs = maxOf(ts, s), origEndMs = ts)
    }

    /** Corrección manual; conserva los valores originales. Devuelve null si es incoherente. */
    fun corrected(newStart: Long?, newEnd: Long?): PhaseTimer? {
        val s = newStart ?: startMs ?: return null
        val e = newEnd ?: endMs
        if (e != null && e < s) return null
        return copy(
            startMs = s,
            endMs = e,
            pausedSinceMs = if (e != null) null else pausedSinceMs,
            pauseReason = if (e != null) REASON_NONE else pauseReason,
            origStartMs = origStartMs ?: startMs,
            origEndMs = origEndMs ?: endMs
        )
    }

    companion object {
        const val REASON_NONE = 0
        const val REASON_MANUAL = 1
        const val REASON_STOP = 2
    }
}
