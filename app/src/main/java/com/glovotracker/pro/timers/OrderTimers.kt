package com.glovotracker.pro.timers

import androidx.room.Embedded
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.core.TimerStatus

/** Los cuatro cronómetros independientes de un pedido. */
data class OrderTimers(
    @Embedded(prefix = "t1_") val pickup: PhaseTimer = PhaseTimer(),
    @Embedded(prefix = "t2_") val toRestaurant: PhaseTimer = PhaseTimer(),
    @Embedded(prefix = "t3_") val toCustomer: PhaseTimer = PhaseTimer(),
    @Embedded(prefix = "t4_") val atDelivery: PhaseTimer = PhaseTimer()
) {
    operator fun get(kind: TimerKind): PhaseTimer = when (kind) {
        TimerKind.PICKUP -> pickup
        TimerKind.TO_RESTAURANT -> toRestaurant
        TimerKind.TO_CUSTOMER -> toCustomer
        TimerKind.AT_DELIVERY -> atDelivery
    }

    fun with(kind: TimerKind, t: PhaseTimer): OrderTimers = when (kind) {
        TimerKind.PICKUP -> copy(pickup = t)
        TimerKind.TO_RESTAURANT -> copy(toRestaurant = t)
        TimerKind.TO_CUSTOMER -> copy(toCustomer = t)
        TimerKind.AT_DELIVERY -> copy(atDelivery = t)
    }

    /** Aplica la entrada en una fase. Es idempotente y tolera saltos de fase (correcciones manuales). */
    fun enter(state: OrderState, ts: Long): OrderTimers = when (state) {
        OrderState.DESPLAZAMIENTO_RESTAURANTE -> copy(toRestaurant = toRestaurant.start(ts))
        OrderState.EN_RESTAURANTE -> copy(
            toRestaurant = toRestaurant.start(ts).complete(ts),
            pickup = pickup.start(ts)
        )
        OrderState.RECOGIDA_CONFIRMADA, OrderState.DESPLAZAMIENTO_CLIENTE -> copy(
            toRestaurant = toRestaurant.start(ts).complete(ts),
            pickup = pickup.start(ts).complete(ts),
            toCustomer = toCustomer.start(ts)
        )
        OrderState.EN_PUNTO_ENTREGA -> enter(OrderState.DESPLAZAMIENTO_CLIENTE, ts).let {
            it.copy(toCustomer = it.toCustomer.complete(ts), atDelivery = it.atDelivery.start(ts))
        }
        OrderState.ENTREGA_CONFIRMADA, OrderState.PEDIDO_COMPLETADO -> enter(OrderState.EN_PUNTO_ENTREGA, ts).let {
            it.copy(atDelivery = it.atDelivery.complete(ts))
        }
        else -> this
    }

    /** Parada detectada: los cronómetros de desplazamiento activos se pausan (la parada no es desplazamiento). */
    fun autoStop(ts: Long): OrderTimers = copy(
        toRestaurant = stopIfActive(toRestaurant, ts),
        toCustomer = stopIfActive(toCustomer, ts)
    )

    /** Reanudación del movimiento: solo reanuda las pausas causadas por parada. */
    fun autoResume(ts: Long): OrderTimers = copy(
        toRestaurant = resumeIfStop(toRestaurant, ts),
        toCustomer = resumeIfStop(toCustomer, ts)
    )

    private fun stopIfActive(t: PhaseTimer, ts: Long) =
        if (t.status() == TimerStatus.ACTIVE) t.pause(ts, PhaseTimer.REASON_STOP) else t

    private fun resumeIfStop(t: PhaseTimer, ts: Long) =
        if (t.status() == TimerStatus.PAUSED && t.pauseReason == PhaseTimer.REASON_STOP) t.resume(ts) else t

    /** Suma del tiempo efectivo de las cuatro fases. */
    fun activeSumMs(now: Long): Long = TimerKind.values().sumOf { this[it].elapsedMs(now) }

    fun firstStartMs(): Long? = TimerKind.values().mapNotNull { this[it].startMs }.minOrNull()

    /** Tiempo total del pedido: desde el primer inicio hasta la entrega (o ahora), incluyendo paradas. */
    fun totalMs(now: Long): Long {
        val s = firstStartMs() ?: return 0L
        val e = atDelivery.endMs ?: now
        return maxOf(0L, e - s)
    }
}
