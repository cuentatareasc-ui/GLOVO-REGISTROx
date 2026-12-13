package com.glovotracker.pro.core

enum class OrderState(val label: String) {
    SIN_PEDIDO("SIN PEDIDO"),
    PEDIDO_DISPONIBLE("PEDIDO DISPONIBLE"),
    DESPLAZAMIENTO_RESTAURANTE("DESPLAZAMIENTO AL RESTAURANTE"),
    EN_RESTAURANTE("EN RESTAURANTE"),
    RECOGIDA_CONFIRMADA("RECOGIDA CONFIRMADA"),
    DESPLAZAMIENTO_CLIENTE("DESPLAZAMIENTO AL CLIENTE"),
    EN_PUNTO_ENTREGA("EN PUNTO DE ENTREGA"),
    ENTREGA_CONFIRMADA("ENTREGA CONFIRMADA"),
    PEDIDO_COMPLETADO("PEDIDO COMPLETADO"),
    ESTADO_DESCONOCIDO("ESTADO DESCONOCIDO")
}

enum class TimerKind(val number: Int, val label: String) {
    PICKUP(1, "Recogida"),
    TO_RESTAURANT(2, "Desplazamiento al restaurante"),
    TO_CUSTOMER(3, "Desplazamiento al cliente"),
    AT_DELIVERY(4, "Tiempo en el punto de entrega")
}

enum class TimerStatus { PENDING, ACTIVE, PAUSED, COMPLETED }

enum class SignalSource { ACCESSIBILITY, OCR, NOTIFICATION, GPS, MANUAL }

enum class MotionState { MOVING, STOPPED }

data class GeoPt(val lat: Double, val lon: Double)

object EventType {
    const val ORDER_CREATED = "ORDER_CREATED"
    const val TRANSITION = "TRANSITION"
    const val MOTION_STOP = "MOTION_STOP"
    const val MOTION_MOVE = "MOTION_MOVE"
    const val PAUSE = "PAUSE"
    const val RESUME = "RESUME"
    const val CORRECTION = "CORRECTION"
    const val INCIDENT = "INCIDENT"
    const val SCREENSHOT = "SCREENSHOT"
    const val ORDER_CLOSED = "ORDER_CLOSED"
    const val RESTORED = "RESTORED"
    const val DETAILS = "DETAILS"
}
