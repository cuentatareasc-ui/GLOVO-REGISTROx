package com.glovotracker.pro

import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.database.OrderFile
import com.glovotracker.pro.database.ScreenshotRecord
import com.glovotracker.pro.database.Shift
import com.glovotracker.pro.export.Exporter
import com.glovotracker.pro.export.Sheet
import com.glovotracker.pro.orders.OrderDeduplicator
import com.glovotracker.pro.orders.OrderHistory
import com.glovotracker.pro.screenshots.ScreenshotKind
import com.glovotracker.pro.screenshots.ScreenshotPolicy
import com.glovotracker.pro.screenshots.ScreenshotStatus
import com.glovotracker.pro.statistics.Statistics
import com.glovotracker.pro.timers.OrderTimers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.util.zip.ZipInputStream

class StatisticsExportTest {
    private val utc = ZoneId.of("UTC")
    private val base = 1_700_000_000_000L

    private fun done(id: String, at: Long, restaurant: String? = null): OrderFile {
        val t = OrderTimers()
            .enter(OrderState.DESPLAZAMIENTO_RESTAURANTE, at + 1_000)
            .enter(OrderState.EN_RESTAURANTE, at + 61_000)
            .enter(OrderState.RECOGIDA_CONFIRMADA, at + 181_000)
            .enter(OrderState.EN_PUNTO_ENTREGA, at + 481_000)
            .enter(OrderState.ENTREGA_CONFIRMADA, at + 541_000)
        return OrderFile(
            id = id, shiftId = 1, state = OrderState.PEDIDO_COMPLETADO, createdAt = at,
            completedAt = at + 541_000, restaurant = restaurant, timers = t, distanceM = 2500.0
        )
    }

    private val shift = Shift(id = 1, startMs = base - 3_600_000, endMs = base, distanceM = 10_000.0, stoppedMs = 60_000)

    @Test fun statisticsSummary() {
        val s = Statistics.summary(listOf(done("a", base), done("b", base + 1000)), listOf(shift), base + 10_000_000)
        assertEquals(2, s.orders)
        assertEquals(540_000L, s.avgOrderMs)
        assertEquals(120_000L, s.avgPickupMs)
        assertEquals(60_000L, s.avgToRestMs)
        assertEquals(300_000L, s.avgToCustMs)
        assertEquals(60_000L, s.avgDeliveryMs)
        assertEquals(10.0, s.km, 0.001)
        assertEquals(3_600_000L, s.workedMs)
        assertEquals(60_000L, s.stoppedMs)
        assertEquals(100.0, s.phasePct.values.sum(), 0.001)
    }

    @Test fun emptyStatisticsDoNotCrash() {
        val s = Statistics.summary(emptyList(), emptyList(), base)
        assertEquals(0, s.orders)
        assertEquals(0L, s.avgOrderMs)
    }

    @Test fun inProgressOrdersAreNotCounted() {
        val open = done("x", base).copy(completedAt = null)
        assertEquals(0, Statistics.summary(listOf(open), emptyList(), base).orders)
    }

    @Test fun comparisonByDay() {
        val days = Statistics.byDay(listOf(done("a", base), done("b", base + 1000)), listOf(shift), base + 1, utc)
        assertEquals(1, days.size)
        assertEquals(2, days[0].orders)
        assertEquals(10.0, days[0].km, 0.001)
    }

    @Test fun historyGroupedByDayNewestFirst() {
        val day = 86_400_000L
        val groups = OrderHistory.groupByDay(listOf(done("a", base), done("b", base + day), done("c", base + day + 5000)), utc)
        assertEquals(2, groups.size)
        assertTrue(groups[0].first > groups[1].first)
        assertEquals("c", groups[0].second.first().id)
    }

    @Test fun csvEscaping() {
        val csv = Exporter.csv(listOf(listOf("a,b", "dijo \"hola\"", "x\ny", 5, null)))
        assertEquals("\"a,b\",\"dijo \"\"hola\"\"\",\"x\ny\",5,\r\n", csv)
    }

    @Test fun orderRowsRespectPrivacyOption() {
        val o = done("a", base, "Bar, Pepe").copy(client = "Ana", deliveryAddress = "Calle 1")
        val plain = Exporter.orderRows(listOf(o), false, utc)
        val full = Exporter.orderRows(listOf(o), true, utc)
        assertEquals(plain[0].size + 3, full[0].size)
        assertFalse(plain[0].contains("Cliente"))
        assertEquals("Bar, Pepe", plain[1][2])
        assertTrue(plain[1].contains(120L))
        assertTrue(plain[1].contains(540L))
        assertFalse(plain.flatten().contains("Ana"))
        assertTrue(full.flatten().contains("Ana"))
    }

    @Test fun xlsxIsValidZipWithEscapedContent() {
        val out = ByteArrayOutputStream()
        Exporter.writeXlsx(listOf(Sheet("Pedidos", listOf(listOf("A&B <x>", 3, null, "ok")))), out)
        val names = mutableListOf<String>()
        var sheet = ""
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z ->
            var e = z.nextEntry
            while (e != null) {
                names += e.name
                if (e.name == "xl/worksheets/sheet1.xml") sheet = String(z.readBytes(), Charsets.UTF_8)
                e = z.nextEntry
            }
        }
        assertTrue(names.containsAll(listOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/worksheets/sheet1.xml")))
        assertTrue(sheet.contains("A&amp;B &lt;x&gt;"))
        assertTrue(sheet.contains("<c r=\"B1\"><v>3</v></c>"))
        assertTrue(sheet.contains("r=\"D1\""))
    }

    @Test fun screenshotPolicyAvoidsDuplicates() {
        fun rec(kind: ScreenshotKind, ts: Long, st: ScreenshotStatus) =
            ScreenshotRecord(orderId = "o", kind = kind, ts = ts, path = null, status = st)
        assertTrue(ScreenshotPolicy.shouldCapture(ScreenshotKind.PICKUP, emptyList(), 1000))
        assertFalse(ScreenshotPolicy.shouldCapture(ScreenshotKind.PICKUP, listOf(rec(ScreenshotKind.PICKUP, 0, ScreenshotStatus.SAVED)), 100_000))
        assertTrue(ScreenshotPolicy.shouldCapture(ScreenshotKind.PICKUP, listOf(rec(ScreenshotKind.PICKUP, 0, ScreenshotStatus.BLOCKED)), 100_000))
        assertFalse(ScreenshotPolicy.shouldCapture(ScreenshotKind.EXTRA, listOf(rec(ScreenshotKind.EXTRA, 0, ScreenshotStatus.SAVED)), 2_000))
        assertTrue(ScreenshotPolicy.shouldCapture(ScreenshotKind.EXTRA, listOf(rec(ScreenshotKind.EXTRA, 0, ScreenshotStatus.SAVED)), 10_000))
    }

    @Test fun deduplicatorRules() {
        assertFalse(OrderDeduplicator.shouldCreate(1000, true, null, true))
        assertFalse(OrderDeduplicator.shouldCreate(10_000, false, 5_000, false))
        assertTrue(OrderDeduplicator.shouldCreate(10_000, false, 5_000, true))
        assertTrue(OrderDeduplicator.shouldCreate(100_000, false, 5_000, false))
    }
}
