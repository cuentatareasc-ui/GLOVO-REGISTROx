package com.glovotracker.pro

import com.glovotracker.pro.core.MotionState
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.gps.DelayAlert
import com.glovotracker.pro.gps.DelayKind
import com.glovotracker.pro.gps.StopClassifier
import com.glovotracker.pro.gps.StopReason
import com.glovotracker.pro.gps.StopSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StopRulesTest {
    private fun snap(state: OrderState, moved: Double = 500.0, recent: Int = 0) = StopSnapshot(0L, state, moved, recent)

    @Test fun shortStopWhileTravellingIsTrafficLight() {
        assertEquals(StopReason.TRAFFIC_LIGHT, StopClassifier.classify(snap(OrderState.DESPLAZAMIENTO_RESTAURANTE), 40_000L))
        assertEquals(StopReason.TRAFFIC_LIGHT, StopClassifier.classify(snap(OrderState.DESPLAZAMIENTO_CLIENTE), 290_000L))
    }

    @Test fun longStopAfterTravellingIsArrival() {
        assertEquals(StopReason.ARRIVING_RESTAURANT, StopClassifier.classify(snap(OrderState.DESPLAZAMIENTO_RESTAURANTE), 301_000L))
        assertEquals(StopReason.ARRIVING_CUSTOMER, StopClassifier.classify(snap(OrderState.DESPLAZAMIENTO_CLIENTE), 301_000L))
    }

    @Test fun longStopWithoutTravelIsJustALongStop() {
        assertEquals(StopReason.LONG_STOP, StopClassifier.classify(snap(OrderState.DESPLAZAMIENTO_RESTAURANTE, moved = 20.0), 301_000L))
        assertEquals(StopReason.LONG_STOP, StopClassifier.classify(snap(OrderState.SIN_PEDIDO), 400_000L))
    }

    @Test fun repeatedNearbyStopsAreTrafficJam() {
        assertEquals(StopReason.TRAFFIC_JAM, StopClassifier.classify(snap(OrderState.DESPLAZAMIENTO_CLIENTE, recent = 2), 100_000L))
    }

    @Test fun confirmedPhasesAreRestaurantAndCustomer() {
        assertEquals(StopReason.AT_RESTAURANT, StopClassifier.classify(snap(OrderState.EN_RESTAURANTE), 10_000L))
        assertEquals(StopReason.AT_CUSTOMER, StopClassifier.classify(snap(OrderState.EN_PUNTO_ENTREGA), 10_000L))
    }

    @Test fun delayAlertsFireAtTenAndSevenMinutes() {
        val m = 60_000L
        assertNull(DelayAlert.check(OrderState.EN_RESTAURANTE, MotionState.STOPPED, 10 * m - 1))
        assertEquals(DelayKind.RESTAURANT, DelayAlert.check(OrderState.EN_RESTAURANTE, MotionState.STOPPED, 10 * m))
        assertNull(DelayAlert.check(OrderState.EN_PUNTO_ENTREGA, MotionState.STOPPED, 7 * m - 1))
        assertEquals(DelayKind.CUSTOMER, DelayAlert.check(OrderState.EN_PUNTO_ENTREGA, MotionState.STOPPED, 7 * m))
    }

    @Test fun noDelayAlertWhileMovingOrTravelling() {
        assertNull(DelayAlert.check(OrderState.EN_RESTAURANTE, MotionState.MOVING, 20 * 60_000L))
        assertNull(DelayAlert.check(OrderState.DESPLAZAMIENTO_RESTAURANTE, MotionState.STOPPED, 20 * 60_000L))
        assertNull(DelayAlert.check(null, MotionState.STOPPED, 20 * 60_000L))
    }
}
