package com.glovotracker.pro

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glovotracker.pro.core.KeystoreFieldCipher
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.SystemClockImpl
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.database.AppDatabase
import com.glovotracker.pro.database.OrderFile
import com.glovotracker.pro.orders.OrderRepository
import com.glovotracker.pro.timers.OrderTimers
import com.glovotracker.pro.tracking.TrackingCoordinator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Pruebas que requieren dispositivo/emulador Android (Room real y Android Keystore). */
@RunWith(AndroidJUnit4::class)
class DeviceTests {
    private lateinit var db: AppDatabase
    private lateinit var repo: OrderRepository

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = OrderRepository(db, KeystoreFieldCipher())
    }

    @After fun tearDown() { db.close() }

    @Test fun timersPersistAndReload() = runBlocking {
        val timers = OrderTimers().enter(OrderState.DESPLAZAMIENTO_RESTAURANTE, 1000).enter(OrderState.EN_RESTAURANTE, 5000)
        val o = OrderFile(id = "1", shiftId = 1, state = OrderState.EN_RESTAURANTE, createdAt = 1000, timers = timers, distanceM = 123.0)
        repo.saveOrder(o)
        val back = repo.getOrder("1")!!
        assertEquals(o, back)
        assertEquals(4000L, back.timers[TimerKind.TO_RESTAURANT].elapsedMs(9999))
    }

    @Test fun personalFieldsAreEncryptedAtRest() = runBlocking {
        repo.saveOrder(OrderFile(id = "2", shiftId = 1, state = OrderState.PEDIDO_DISPONIBLE, createdAt = 1, client = "Ana García"))
        assertNotEquals("Ana García", db.orderDao().get("2")!!.client)
        assertEquals("Ana García", repo.getOrder("2")!!.client)
    }

    @Test fun coordinatorRecoversFromRoom() = runBlocking {
        val c1 = TrackingCoordinator(repo, SystemClockImpl)
        c1.startShift()
        c1.manualStartOrder()
        c1.manualTransition(OrderState.DESPLAZAMIENTO_RESTAURANTE)
        val c2 = TrackingCoordinator(repo, SystemClockImpl)
        c2.restore()
        assertEquals(c1.order.value, c2.order.value)
    }

    @Test fun purgeRemovesOldCompletedOrders() = runBlocking {
        repo.saveOrder(OrderFile(id = "old", shiftId = 1, state = OrderState.PEDIDO_COMPLETADO, createdAt = 0, completedAt = 10))
        repo.purge(30, System.currentTimeMillis(), { })
        assertNull(repo.getOrder("old"))
    }
}
