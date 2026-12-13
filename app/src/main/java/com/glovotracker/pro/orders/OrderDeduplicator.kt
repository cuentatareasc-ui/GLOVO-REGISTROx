package com.glovotracker.pro.orders

object OrderDeduplicator {
    const val COOLDOWN_MS = 90_000L

    /**
     * La pantalla de un pedido recién entregado puede seguir mostrando textos de pedido:
     * no se abre otro expediente automáticamente hasta pasado el periodo de enfriamiento.
     */
    fun shouldCreate(now: Long, activeExists: Boolean, lastCompletedAt: Long?, manual: Boolean): Boolean {
        if (activeExists) return false
        if (manual) return true
        return lastCompletedAt == null || now - lastCompletedAt >= COOLDOWN_MS
    }
}
