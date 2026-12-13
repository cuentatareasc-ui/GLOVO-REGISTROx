package com.glovotracker.pro

import com.glovotracker.pro.core.Formatters
import com.glovotracker.pro.core.GeoPt
import com.glovotracker.pro.core.GeoUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

class GeoAndFormatTest {
    @Test fun oneDegreeOfLatitudeIsAbout111Km() {
        assertEquals(111_195.0, GeoUtils.distanceM(0.0, 0.0, 1.0, 0.0), 100.0)
    }

    @Test fun zeroDistance() {
        assertEquals(0.0, GeoUtils.distanceM(40.0, -3.0, 40.0, -3.0), 0.001)
    }

    @Test fun bearingNorthAndEast() {
        assertEquals(0.0, GeoUtils.bearingDeg(GeoPt(0.0, 0.0), GeoPt(1.0, 0.0)), 0.5)
        assertEquals(90.0, GeoUtils.bearingDeg(GeoPt(0.0, 0.0), GeoPt(0.0, 1.0)), 0.5)
    }

    @Test fun durationsFormat() {
        assertEquals("02:05", Formatters.mmss(125_000))
        assertEquals("75:00", Formatters.mmss(4_500_000))
        assertEquals("1:02:03", Formatters.hms(3_723_000))
        assertEquals("00:00", Formatters.mmss(-5))
    }

    @Test fun parseTimeOnSameDay() {
        val zone = ZoneId.of("UTC")
        val ref = 1_700_000_000_000L
        val parsed = Formatters.parseOnDateOf(ref, "10:30:15", zone)!!
        assertEquals("10:30:15", Formatters.clock(parsed, zone))
        assertNull(Formatters.parseOnDateOf(ref, "abc", zone))
    }
}
