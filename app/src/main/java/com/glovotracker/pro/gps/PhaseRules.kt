package com.glovotracker.pro.gps

import com.glovotracker.pro.core.MotionState
import com.glovotracker.pro.core.OrderState

/** Reglas de tiempos del seguimiento automático por GPS (todas en un solo sitio para ajustarlas fácilmente). */
object PhaseRules {
    /** Parada de al menos 5 min tras recorrer distancia = llegada (restaurante o cliente). Menos = semáforo/tráfico. */
    const val ARRIVAL_STOP_MS = 5 * 60_000L

    /** Movimiento sostenido necesario para dar por iniciado un desplazamiento. */
    const val MOVE_CONFIRM_MS = 10_000L

    /** Distancia mínima para abrir el primer desplazamiento (al restaurante). */
    const val MIN_START_M = 50.0

    /** Distancia mínima recorrida en un desplazamiento para aceptar una parada larga como llegada. */
    const val MIN_ARRIVAL_TRAVEL_M = 100.0

    /** Aviso de retraso: parado en el restaurante / en el punto de entrega. */
    const val RESTAURANT_DELAY_MS = 10 * 60_000L
    const val CUSTOMER_DELAY_MS = 7 * 60_000L
}

enum class DelayKind(val label: String, val thresholdMs: Long) {
    RESTAURANT("Retraso del restaurante", PhaseRules.RESTAURANT_DELAY_MS),
    CUSTOMER("Retraso en el punto de entrega", PhaseRules.CUSTOMER_DELAY_MS)
}

object DelayAlert {
    /** stoppedMs = tiempo que lleva la parada actual (desde que empezó de verdad). */
    fun check(state: OrderState?, motion: MotionState, stoppedMs: Long): DelayKind? = when {
        motion != MotionState.STOPPED -> null
        state == OrderState.EN_RESTAURANTE && stoppedMs >= DelayKind.RESTAURANT.thresholdMs -> DelayKind.RESTAURANT
        state == OrderState.EN_PUNTO_ENTREGA && stoppedMs >= DelayKind.CUSTOMER.thresholdMs -> DelayKind.CUSTOMER
        else -> null
    }
}
