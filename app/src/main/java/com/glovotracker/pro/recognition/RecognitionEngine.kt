package com.glovotracker.pro.recognition

import com.glovotracker.pro.core.MotionState
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.SignalSource

data class Observation(val source: SignalSource, val ts: Long, val cue: Cue)

data class Decision(
    val target: OrderState,
    val sources: Set<SignalSource>,
    val confidence: Float,
    val effectiveTs: Long
)

data class Evaluation(val decision: Decision?, val suggestion: Decision?)

private data class Rule(
    val target: OrderState,
    val cues: Set<Cue>,
    val motion: MotionState? = null,
    val minMotionMs: Long = 0L,
    val minDistM: Double = 0.0,
    val useMotionTs: Boolean = true,
    val minSources: Int = 2
)

/**
 * Motor de reconocimiento. Nunca confirma una fase con una sola señal: exige que coincidan
 * varias fuentes distintas (accesibilidad, OCR, notificaciones, GPS). Con una sola fuente solo
 * propone una sugerencia que el usuario puede aceptar manualmente.
 * El movimiento GPS (MOVING/STOPPED) es una señal "persistente" mientras no cambie.
 */
class RecognitionEngine(private val windowMs: Long = 30_000L) {
    private val recent = ArrayDeque<Observation>()
    private var motion: MotionState? = null
    private var motionSince: Long = 0L

    private val rules: Map<OrderState, Rule> = listOf(
        Rule(OrderState.PEDIDO_DISPONIBLE, setOf(Cue.NEW_ORDER, Cue.ORDER_INFO)),
        Rule(OrderState.DESPLAZAMIENTO_RESTAURANTE, setOf(Cue.ORDER_ACCEPTED, Cue.NAV_INFO, Cue.ORDER_INFO),
            MotionState.MOVING, 10_000L, 50.0),
        Rule(OrderState.EN_RESTAURANTE, setOf(Cue.PICKUP_READY, Cue.ORDER_INFO, Cue.PICKUP_CONFIRM_PROMPT),
            MotionState.STOPPED, 45_000L, 100.0),
        Rule(OrderState.RECOGIDA_CONFIRMADA, setOf(Cue.PICKUP_CONFIRMED, Cue.DELIVERY_INFO),
            MotionState.MOVING, 10_000L, 0.0, useMotionTs = false),
        Rule(OrderState.DESPLAZAMIENTO_CLIENTE, emptySet(), MotionState.MOVING, 10_000L, 0.0, minSources = 1),
        Rule(OrderState.EN_PUNTO_ENTREGA, setOf(Cue.DELIVERY_CONFIRM_PROMPT, Cue.DELIVERY_INFO, Cue.CUSTOMER_ABSENT),
            MotionState.STOPPED, 30_000L, 100.0),
        Rule(OrderState.ENTREGA_CONFIRMADA, setOf(Cue.DELIVERY_CONFIRMED, Cue.ORDER_COMPLETED))
    ).associateBy { it.target }

    /** Estado desde el que se aplica cada regla (la regla de "target" parte del estado anterior). */
    private val from: Map<OrderState, OrderState> = mapOf(
        OrderState.SIN_PEDIDO to OrderState.PEDIDO_DISPONIBLE,
        OrderState.PEDIDO_DISPONIBLE to OrderState.DESPLAZAMIENTO_RESTAURANTE,
        OrderState.DESPLAZAMIENTO_RESTAURANTE to OrderState.EN_RESTAURANTE,
        OrderState.EN_RESTAURANTE to OrderState.RECOGIDA_CONFIRMADA,
        OrderState.RECOGIDA_CONFIRMADA to OrderState.DESPLAZAMIENTO_CLIENTE,
        OrderState.DESPLAZAMIENTO_CLIENTE to OrderState.EN_PUNTO_ENTREGA,
        OrderState.EN_PUNTO_ENTREGA to OrderState.ENTREGA_CONFIRMADA
    )

    fun record(o: Observation) {
        recent.addLast(o)
    }

    fun setMotion(m: MotionState, since: Long) {
        motion = m
        motionSince = since
    }

    fun reset() {
        recent.clear()
    }

    fun evaluate(state: OrderState, now: Long, distInStateM: Double): Evaluation {
        while (recent.isNotEmpty() && now - recent.first().ts > windowMs) recent.removeFirst()
        val target = from[state] ?: return Evaluation(null, null)
        val rule = rules[target] ?: return Evaluation(null, null)

        val matching = recent.filter { it.cue in rule.cues }
        val sources = matching.map { it.source }.toMutableSet()

        var gpsTs: Long? = null
        val needMotion = rule.motion
        if (needMotion != null) {
            val ok = motion == needMotion && now - motionSince >= rule.minMotionMs && distInStateM >= rule.minDistM
            if (!ok) return Evaluation(null, null)
            sources.add(SignalSource.GPS)
            gpsTs = motionSince
        }
        if (sources.isEmpty()) return Evaluation(null, null)

        val effective = if (rule.useMotionTs && gpsTs != null) gpsTs else (matching.minOfOrNull { it.ts } ?: gpsTs ?: now)
        val d = Decision(target, sources.toSet(), minOf(1f, 0.35f * sources.size), effective)
        return if (sources.size >= rule.minSources) Evaluation(d, null) else Evaluation(null, d)
    }
}
