package br.geomaps.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NmeaParserTest {

    private fun withChecksum(body: String): String {
        var x = 0
        for (c in body) x = x xor c.code
        return String.format("$%s*%02X", body, x)
    }

    @Test
    fun parsesRtkGgaGstAndRmcSentences() {
        val parser = NmeaParser()
        val rmc = withChecksum("GNRMC,123519.00,A,1547.6333,S,04752.9667,W,0.0,0.0,011226,,,R")
        val gst = withChecksum("GNGST,123519.00,0.02,0.015,0.012,45.0,0.010,0.010,0.020")
        val gga = withChecksum("GNGGA,123519.00,1547.6333,S,04752.9667,W,4,18,0.6,1125.4,M,-12.3,M,1.0,0000")

        assertTrue(NmeaParser.checksumOk(gga))
        // RMC primeiro fornece data/vel; como lat ainda é null ele pode emitir fix autônomo
        parser.feed(rmc)
        assertNull(parser.feed(gst))
        val fix = parser.feed(gga)
        assertNotNull(fix)
        assertEquals(-15.0 - 47.6333 / 60.0, fix!!.lat, 1e-6)
        assertEquals(-47.0 - 52.9667 / 60.0, fix.lon, 1e-6)
        assertEquals(4, fix.quality)
        assertEquals("RTK fixo", fix.qualityLabel)
        assertEquals(18, fix.satellites)
        assertEquals(1125.4, fix.altMsl!!, 1e-6)
        assertEquals(-12.3, fix.geoidSep!!, 1e-6)
        assertEquals(Math.hypot(0.010, 0.010), fix.accuracy!!, 1e-6)
    }

    @Test
    fun rejectsCorruptedChecksum() {
        val bad = "\$GPGGA,123519,1547.63,S,04752.96,W,1,08,0.9,1100.0,M,-12.0,M,,*FF"
        assertFalse(NmeaParser.checksumOk(bad))
        assertNull(NmeaParser().feed(bad))
    }
}
