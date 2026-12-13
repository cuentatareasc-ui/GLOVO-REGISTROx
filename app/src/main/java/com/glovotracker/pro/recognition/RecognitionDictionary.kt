package com.glovotracker.pro.recognition

import java.text.Normalizer

enum class Cue {
    NEW_ORDER, ORDER_ACCEPTED, ORDER_INFO, NAV_INFO,
    PICKUP_READY, PICKUP_CONFIRM_PROMPT, PICKUP_CONFIRMED,
    DELIVERY_INFO, DELIVERY_CONFIRM_PROMPT, DELIVERY_CONFIRMED, ORDER_COMPLETED,
    /** Pantalla "Cliente no disponible" de Glovo Rider: solo se abre ya en el punto de entrega. */
    CUSTOMER_ABSENT
}

/**
 * Frases de referencia (sin tildes, en minúsculas). Calibradas parcialmente con capturas reales de Glovo Rider (español, 2026):
 * aviso "Pedido aceptado correctamente", diálogos "¿Confirmas que has recogido...?" / "¿Confirmas la entrega...?" y la
 * pantalla "Cliente no disponible". Las demás siguen siendo aproximaciones.
 * Ojo: los paneles del restaurante y del cliente (nombre, dirección, "Empresa:", "Traducir"...) se ven durante todo el
 * trayecto, no solo al llegar; por eso NO se usan como señal de llegada (un semáforo > 30 s los confundiría).
 */
object RecognitionDictionary {
    val phrases: Map<Cue, List<String>> = mapOf(
        Cue.NEW_ORDER to listOf("nuevo pedido", "tienes un pedido", "pedido disponible", "aceptar pedido"),
        Cue.ORDER_ACCEPTED to listOf("pedido aceptado", "has aceptado"),
        Cue.ORDER_INFO to listOf("informacion del pedido", "detalles del pedido", "numero de pedido"),
        Cue.NAV_INFO to listOf("ir al restaurante", "iniciar navegacion", "como llegar", "ruta hacia"),
        Cue.PICKUP_READY to listOf("ya se puede recoger", "listo para recoger"),
        Cue.PICKUP_CONFIRM_PROMPT to listOf("confirmar recogida", "confirmas que has recogido"),
        Cue.PICKUP_CONFIRMED to listOf("recogida confirmada", "pedido recogido"),
        Cue.DELIVERY_INFO to listOf("entregar a", "direccion de entrega", "ir al cliente"),
        Cue.DELIVERY_CONFIRM_PROMPT to listOf("confirmar entrega", "confirmas la entrega"),
        Cue.DELIVERY_CONFIRMED to listOf("entrega completada", "entrega confirmada"),
        Cue.ORDER_COMPLETED to listOf("pedido completado", "has completado"),
        Cue.CUSTOMER_ABSENT to listOf(
            "informa al cliente de que has llegado", "da un poco de tiempo al cliente", "cliente no disponible"
        )
    )

    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .replace(Regex("\\s+"), " ")
            .trim()

    fun classify(text: String): Set<Cue> {
        val n = normalize(text)
        if (n.isEmpty()) return emptySet()
        return phrases.filter { (_, list) -> list.any { n.contains(it) } }.keys
    }
}
