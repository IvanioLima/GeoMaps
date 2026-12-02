package br.geomaps.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordAveragerTest {

    @Test
    fun weightedAverageFavorsHigherAccuracySamples() {
        val avg = CoordAverager()
        // Amostra precisa (acc = 1m -> peso 1.0) em (-15.0, -47.0), alt = 1000
        avg.add(-15.0, -47.0, 1000.0, 1.0, time = 1000L)
        // Amostra ruidosa (acc = 10m -> peso 0.01) deslocada
        val snap = avg.add(-15.001, -47.001, 1020.0, 10.0, time = 2500L)

        assertEquals(2, snap.count)
        assertNotNull(snap.coord)
        // Peso total = 1.01; resultado deve ficar muito mais próximo da amostra de 1m
        val expectedLat = (-15.0 * 1.0 + -15.001 * 0.01) / 1.01
        val expectedLon = (-47.0 * 1.0 + -47.001 * 0.01) / 1.01
        val expectedEle = (1000.0 * 1.0 + 1020.0 * 0.01) / 1.01
        assertEquals(expectedLat, snap.coord!!.lat, 1e-9)
        assertEquals(expectedLon, snap.coord!!.lon, 1e-9)
        assertEquals(expectedEle, snap.coord!!.ele!!, 1e-6)
        assertEquals(1.0, snap.bestAcc!!, 1e-9)
        assertEquals(10.0, snap.lastAcc!!, 1e-9)
        assertEquals(1500L, snap.elapsedMs)
        assertNotNull(snap.rmsMeters)
        assertTrue(snap.rmsMeters!! > 0.0)
        assertNotNull(snap.eleStdMeters)
        assertTrue(snap.eleStdMeters!! > 0.0)
    }

    @Test
    fun identicalSamplesProduceZeroRmsAndStdDev() {
        val avg = CoordAverager()
        avg.add(-23.5505, -46.6333, 760.0, 3.0, time = 100L)
        avg.add(-23.5505, -46.6333, 760.0, 3.0, time = 200L)
        val snap = avg.add(-23.5505, -46.6333, 760.0, 3.0, time = 300L)

        assertEquals(3, snap.count)
        assertEquals(0.0, snap.rmsMeters!!, 1e-6)
        assertEquals(0.0, snap.eleStdMeters!!, 1e-6)
    }

    @Test
    fun resetClearsAccumulatedSamples() {
        val avg = CoordAverager()
        avg.add(-10.0, -40.0, 500.0, 2.0, time = 1000L)
        avg.reset()
        val snap = avg.snapshot(now = 5000L)
        assertEquals(0, snap.count)
        assertNull(snap.coord)
        assertNull(snap.rmsMeters)
        assertEquals(0L, snap.elapsedMs)
    }
}
