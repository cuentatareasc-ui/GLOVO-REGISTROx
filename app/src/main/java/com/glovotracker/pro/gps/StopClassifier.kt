package com.glovotracker.pro.gps

import com.glovotracker.pro.core.OrderState

/** Motivo probable de una parada del GPS. */
enum class StopReason(val label: String) {
    TRAFFIC_LIGHT("Semáforo / parada corta"),
    TRAFFIC_JAM("Atasco / tráfico"),
    ARRIVING_RESTAURANT("Posible llegada al restaurante"),
    ARRIVING_CUSTOMER("Posible llegada al cliente"),
    AT_RESTAURANT("En el restaurante"),
    AT_CUSTOMER("En el cliente"),
    LONG_STOP("Parada larga / descanso"),
    OTHER("Parada")
}

/**
 * Datos de la parada en curso.
 * since = inicio real de la parada; movedInStateM = metros recorridos en la fase actual antes de parar;
 * recentStops = paradas anteriores (últimos 3 min y a menos de 200 m) para reconocer tráfico "arranca-y-para".
 */
data class StopSnapshot(
    val since: Long,
    val state: OrderState,
    val movedInStateM: Double,
    val recentStops: Int
)

/**
 * Clasifica una parada combinando duración, fase del pedido y paradas recientes.
 * El GPS por sí solo no sabe dónde está el restaurante o el cliente: por eso la llegada es "posible"
 * (parada larga tras recorrer distancia en un desplazamiento) hasta que la fase cambia a EN_RESTAURANTE / EN_PUNTO_ENTREGA.
 */
object StopClassifier {
    /** Un semáforo/atasco no supera 5 min; una recogida o entrega sí. */
    const val LIGHT_MAX_MS = PhaseRules.ARRIVAL_STOP_MS
    const val LONG_STOP_MS = PhaseRules.ARRIVAL_STOP_MS
    const val ARRIVAL_MIN_DIST_M = PhaseRules.MIN_ARRIVAL_TRAVEL_M
    const val JAM_STOPS = 2

    fun classify(s: StopSnapshot, now: Long): StopReason {
        val d = (now - s.since).coerceAtLeast(0L)
        if (s.state == OrderState.EN_RESTAURANTE) return StopReason.AT_RESTAURANT
        if (s.state == OrderState.EN_PUNTO_ENTREGA) return StopReason.AT_CUSTOMER

        val toRestaurant = s.state == OrderState.DESPLAZAMIENTO_RESTAURANTE
        val toCustomer = s.state == OrderState.DESPLAZAMIENTO_CLIENTE
        val jam = s.recentStops >= JAM_STOPS && d < LONG_STOP_MS
        if ((toRestaurant || toCustomer) && !jam && d >= LIGHT_MAX_MS && s.movedInStateM >= ARRIVAL_MIN_DIST_M) {
            return if (toRestaurant) StopReason.ARRIVING_RESTAURANT else StopReason.ARRIVING_CUSTOMER
        }
        return when {
            d >= LONG_STOP_MS -> StopReason.LONG_STOP
            jam -> StopReason.TRAFFIC_JAM
            d < LIGHT_MAX_MS -> StopReason.TRAFFIC_LIGHT
            else -> StopReason.OTHER
        }
    }
}
