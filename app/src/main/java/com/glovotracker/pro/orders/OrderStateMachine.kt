package com.glovotracker.pro.orders

import com.glovotracker.pro.core.OrderState

object OrderStateMachine {
    private val linear = listOf(
        OrderState.SIN_PEDIDO,
        OrderState.PEDIDO_DISPONIBLE,
        OrderState.DESPLAZAMIENTO_RESTAURANTE,
        OrderState.EN_RESTAURANTE,
        OrderState.RECOGIDA_CONFIRMADA,
        OrderState.DESPLAZAMIENTO_CLIENTE,
        OrderState.EN_PUNTO_ENTREGA,
        OrderState.ENTREGA_CONFIRMADA,
        OrderState.PEDIDO_COMPLETADO
    )

    fun canTransition(from: OrderState, to: OrderState): Boolean {
        if (from == OrderState.PEDIDO_COMPLETADO) return false
        if (to == OrderState.SIN_PEDIDO || to == OrderState.PEDIDO_COMPLETADO) return false
        if (to == OrderState.ESTADO_DESCONOCIDO) return from != OrderState.ESTADO_DESCONOCIDO
        if (from == OrderState.ESTADO_DESCONOCIDO) return true
        return linear.indexOf(to) > linear.indexOf(from)
    }

    fun next(from: OrderState): OrderState? = when (from) {
        OrderState.ESTADO_DESCONOCIDO, OrderState.PEDIDO_COMPLETADO -> null
        OrderState.ENTREGA_CONFIRMADA -> null
        else -> linear.getOrNull(linear.indexOf(from) + 1)
    }

    fun reachable(from: OrderState): List<OrderState> =
        OrderState.values().filter { canTransition(from, it) }
}
