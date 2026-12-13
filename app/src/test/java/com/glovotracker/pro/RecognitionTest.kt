package com.glovotracker.pro

import com.glovotracker.pro.core.MotionState
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.SignalSource
import com.glovotracker.pro.orders.OrderStateMachine
import com.glovotracker.pro.recognition.Cue
import com.glovotracker.pro.recognition.Observation
import com.glovotracker.pro.recognition.RecognitionDictionary
import com.glovotracker.pro.recognition.RecognitionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecognitionTest {
    @Test fun dictionaryIgnoresCaseAndAccents() {
        assertTrue(Cue.PICKUP_READY in RecognitionDictionary.classify("YA SE PUEDE RECOGER"))
        assertTrue(Cue.DELIVERY_CONFIRMED in RecognitionDictionary.classify("Entrega  completada"))
        assertTrue(Cue.ORDER_INFO in RecognitionDictionary.classify("Información del pedido"))
        assertTrue(RecognitionDictionary.classify("hola mundo").isEmpty())
    }

    @Test fun oneSourceOnlySuggests() {
        val e = RecognitionEngine()
        e.record(Observation(SignalSource.ACCESSIBILITY, 1000, Cue.DELIVERY_CONFIRMED))
        val ev = e.evaluate(OrderState.EN_PUNTO_ENTREGA, 2000, 0.0)
        assertNull(ev.decision)
        assertEquals(OrderState.ENTREGA_CONFIRMADA, ev.suggestion!!.target)
    }

    @Test fun twoSourcesConfirm() {
        val e = RecognitionEngine()
        e.record(Observation(SignalSource.ACCESSIBILITY, 1000, Cue.DELIVERY_CONFIRMED))
        e.record(Observation(SignalSource.OCR, 1500, Cue.DELIVERY_CONFIRMED))
        val ev = e.evaluate(OrderState.EN_PUNTO_ENTREGA, 2000, 0.0)
        assertNotNull(ev.decision)
        assertEquals(1000L, ev.decision!!.effectiveTs)
    }

    @Test fun sameSourceRepeatedDoesNotCountTwice() {
        val e = RecognitionEngine()
        e.record(Observation(SignalSource.OCR, 1000, Cue.DELIVERY_CONFIRMED))
        e.record(Observation(SignalSource.OCR, 2000, Cue.ORDER_COMPLETED))
        assertNull(e.evaluate(OrderState.EN_PUNTO_ENTREGA, 3000, 0.0).decision)
    }

    @Test fun arrivalNeedsStopDistanceAndCue() {
        val e = RecognitionEngine()
        e.setMotion(MotionState.STOPPED, 0)
        e.record(Observation(SignalSource.ACCESSIBILITY, 50_000, Cue.PICKUP_READY))
        assertNull(e.evaluate(OrderState.DESPLAZAMIENTO_RESTAURANTE, 60_000, 50.0).decision)
        val ok = e.evaluate(OrderState.DESPLAZAMIENTO_RESTAURANTE, 60_000, 500.0)
        assertEquals(OrderState.EN_RESTAURANTE, ok.decision!!.target)
        assertEquals(0L, ok.decision!!.effectiveTs)
    }

    @Test fun gpsStopWithoutTextIsOnlySuggestion() {
        val e = RecognitionEngine()
        e.setMotion(MotionState.STOPPED, 0)
        val ev = e.evaluate(OrderState.DESPLAZAMIENTO_RESTAURANTE, 60_000, 500.0)
        assertNull(ev.decision)
        assertNotNull(ev.suggestion)
    }

    @Test fun oldObservationsExpire() {
        val e = RecognitionEngine(windowMs = 30_000)
        e.record(Observation(SignalSource.ACCESSIBILITY, 0, Cue.DELIVERY_CONFIRMED))
        e.record(Observation(SignalSource.OCR, 0, Cue.DELIVERY_CONFIRMED))
        assertNull(e.evaluate(OrderState.EN_PUNTO_ENTREGA, 100_000, 0.0).decision)
    }

    @Test fun stateMachineOnlyMovesForward() {
        assertTrue(OrderStateMachine.canTransition(OrderState.PEDIDO_DISPONIBLE, OrderState.EN_RESTAURANTE))
        assertFalse(OrderStateMachine.canTransition(OrderState.EN_RESTAURANTE, OrderState.PEDIDO_DISPONIBLE))
        assertFalse(OrderStateMachine.canTransition(OrderState.PEDIDO_COMPLETADO, OrderState.EN_RESTAURANTE))
        assertTrue(OrderStateMachine.canTransition(OrderState.EN_RESTAURANTE, OrderState.ESTADO_DESCONOCIDO))
        assertTrue(OrderStateMachine.canTransition(OrderState.ESTADO_DESCONOCIDO, OrderState.EN_PUNTO_ENTREGA))
        assertEquals(OrderState.EN_RESTAURANTE, OrderStateMachine.next(OrderState.DESPLAZAMIENTO_RESTAURANTE))
    }
}
