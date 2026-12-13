package com.glovotracker.pro.screenshots

import com.glovotracker.pro.database.ScreenshotRecord

enum class ScreenshotKind { PICKUP, DELIVERY, EXTRA }

enum class ScreenshotStatus { SAVED, BLOCKED, UNAVAILABLE, FAILED }

data class ScreenshotRequest(
    val orderId: String,
    val kind: ScreenshotKind,
    val ts: Long,
    val lat: Double?,
    val lon: Double?
)

object ScreenshotPolicy {
    const val MIN_GAP_MS = 5_000L

    /** Evita capturas duplicadas de recogida/entrega y ráfagas de capturas extra. */
    fun shouldCapture(kind: ScreenshotKind, existing: List<ScreenshotRecord>, now: Long): Boolean {
        val same = existing.filter { it.kind == kind }
        if (kind != ScreenshotKind.EXTRA && same.any { it.status == ScreenshotStatus.SAVED }) return false
        if (same.any { now - it.ts < MIN_GAP_MS }) return false
        return true
    }
}
