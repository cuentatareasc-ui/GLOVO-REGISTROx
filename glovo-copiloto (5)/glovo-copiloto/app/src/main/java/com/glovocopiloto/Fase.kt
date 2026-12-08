package com.glovocopiloto

enum class Fase(val etiqueta: String) {
    IDLE("Sin pedido"),
    HACIA_RESTAURANTE("Camino a local"),
    EN_RECOGIDA("En local"),
    HACIA_CLIENTE("Camino a cliente"),
    EN_ENTREGA("En destino")
}

/**
 * Palabras clave que se buscan en el texto de la pantalla de Glovo.
 * IMPORTANTE: son suposiciones. Ajústalas viendo las pantallas reales
 * (revisa el CSV/log de texto OCR) porque cambian con cada versión.
 */
object FaseDetector {
    private val enEntrega = listOf("confirmar entrega", "has llegado al cliente", "entrega el pedido", "deliver the order")
    private val enRecogida = listOf("confirmar recogida", "has llegado al restaurante", "has llegado al local", "recoge el pedido", "pick up the order")
    private val haciaCliente = listOf("entregar a", "ve al cliente", "ir al cliente", "deliver to")
    private val haciaLocal = listOf("recoger en", "ve al restaurante", "ve al local", "pick up at")

    fun detectar(texto: String): Fase? {
        val t = texto.lowercase()
        return when {
            enEntrega.any { it in t } -> Fase.EN_ENTREGA
            enRecogida.any { it in t } -> Fase.EN_RECOGIDA
            haciaCliente.any { it in t } -> Fase.HACIA_CLIENTE
            haciaLocal.any { it in t } -> Fase.HACIA_RESTAURANTE
            else -> null
        }
    }

    /** Intenta sacar una dirección: el texto tras la palabra clave + la línea siguiente. */
    fun extraerDireccion(texto: String, fase: Fase): String? {
        val claves = if (fase == Fase.HACIA_RESTAURANTE) haciaLocal else haciaCliente
        val lineas = texto.lines()
        for ((i, l) in lineas.withIndex()) {
            val low = l.lowercase()
            val k = claves.firstOrNull { it in low } ?: continue
            val resto = l.substring(low.indexOf(k) + k.length).trim()
            val sig = lineas.getOrNull(i + 1)?.trim().orEmpty()
            val dir = "$resto $sig".trim()
            if (dir.length > 6) return dir
        }
        return null
    }
}
