package com.glovotracker.pro

import com.glovotracker.pro.core.EventType
import com.glovotracker.pro.core.MotionState
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.SignalSource
import com.glovotracker.pro.recognition.Cue
import com.glovotracker.pro.recognition.Observation
import com.glovotracker.pro.recognition.RecognitionDictionary
import com.glovotracker.pro.recognition.RecognitionEngine
import com.glovotracker.pro.tracking.TrackingCoordinator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Textos tomados de capturas reales de Glovo Rider (sin datos personales). */
class RealScreensTest {
    @Test fun acceptedToast() {
        assertTrue(Cue.ORDER_ACCEPTED in RecognitionDictionary.classify("Pedido aceptado correctamente"))
    }

    @Test fun pickupDialog() {
        val cues = RecognitionDictionary.classify("¿Confirmas que has recogido el pedido 123? Confirmar recogida Cancelar")
        assertTrue(Cue.PICKUP_CONFIRM_PROMPT in cues)
    }

    @Test fun deliveryDialog() {
        val cues = RecognitionDictionary.classify("¿Confirmas la entrega del pedido 123? Confirmar entrega Cancelar")
        assertTrue(Cue.DELIVERY_CONFIRM_PROMPT in cues)
    }

    @Test fun customerAbsentScreen() {
        val cues = RecognitionDictionary.classify(
            "Cliente no disponible 1 Informa al cliente de que has llegado Chat 2 Avisa 3 Espera Da un poco de tiempo al cliente para responder 10:00 4 Cancelar pedido"
        )
        assertTrue(Cue.CUSTOMER_ABSENT in cues)
    }

    @Test fun restaurantAndCustomerPanelsAreNotArrivalSignals() {
        // Estos paneles se ven durante todo el trayecto: no deben disparar ninguna señal de llegada.
        val panel = RecognitionDictionary.classify("Restaurante 1 pedido Rúa Nova, 26, Santiago Empresa: X Estará listo pronto")
        assertFalse(Cue.PICKUP_CONFIRM_PROMPT in panel)
        assertFalse(Cue.PICKUP_READY in panel)
        val customer = RecognitionDictionary.classify("Rúa da Choupana s/n En la entrada del Hall Traducir 1 producto Pago")
        assertTrue(customer.isEmpty())
    }

    @Test fun customerAbsentPlusStopConfirmsArrivalAtDelivery() {
        val e = RecognitionEngine()
        e.setMotion(MotionState.STOPPED, 0)
        e.record(Observation(SignalSource.ACCESSIBILITY, 50_000, Cue.CUSTOMER_ABSENT))
        val ev = e.evaluate(OrderState.DESPLAZAMIENTO_CLIENTE, 60_000, 500.0)
        assertEquals(OrderState.EN_PUNTO_ENTREGA, ev.decision!!.target)
    }

    @Test fun customerAbsentIsLoggedOnceAsIncident() = runTest {
        val clock = TestClock()
        val store = FakeStore()
        val c = TrackingCoordinator(store, clock)
        c.startShift()
        c.manualStartOrder()
        c.onSignal(Observation(SignalSource.ACCESSIBILITY, clock.now, Cue.CUSTOMER_ABSENT))
        c.onSignal(Observation(SignalSource.OCR, clock.now + 1000, Cue.CUSTOMER_ABSENT))
        val id = c.order.value!!.id
        assertEquals(1, store.events(id).count { it.type == EventType.INCIDENT })
    }
}
