package br.geomaps.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackOpsDemTest {

    @Test
    fun applyElevationOnlyFillsMissingWhenOverwriteFalse() {
        val line = Geom.Line.of(
            listOf(
                Coord(-15.0, -47.0, ele = 900.0),
                Coord(-15.01, -47.01, ele = null),
                Coord(-15.02, -47.02, ele = null),
            )
        )
        val sampler: (Double, Double) -> Double? = { lat, _ -> if (lat < -15.015) null else 1050.0 }

        val (filled, count) = TrackOps.applyElevation(line, overwrite = false, sampler = sampler)
        assertEquals(1, count)
        val coords = (filled as Geom.Line).main
        assertEquals(900.0, coords[0].ele!!, 1e-6)
        assertEquals(1050.0, coords[1].ele!!, 1e-6)
        assertEquals(null, coords[2].ele)

        val (overwritten, countOver) = TrackOps.applyElevation(line, overwrite = true, sampler = sampler)
        assertEquals(2, countOver)
        val overCoords = (overwritten as Geom.Line).main
        assertEquals(1050.0, overCoords[0].ele!!, 1e-6)
        assertEquals(1050.0, overCoords[1].ele!!, 1e-6)
    }

    @Test
    fun irradiateMovesCorrectDistanceAndAzimuthAndDeltaEle() {
        val origin = Coord(-15.0, -47.0, ele = 800.0)
        val target = TrackOps.irradiate(origin, bearingDeg = 90.0, distanceM = 1000.0, deltaEleM = 15.5)

        val dist = GeoMath.distance(origin, target)
        val brg = GeoMath.bearing(origin, target)
        assertEquals(1000.0, dist, 1.5)
        assertEquals(90.0, brg, 0.5)
        assertEquals(815.5, target.ele!!, 1e-6)
    }

    @Test
    fun exportOptionsFiltersByTypeCategoryAndFolder() {
        val fs = listOf(
            GeoFeature(name = "A", category = "Marco", folder = "Lote1", geom = Geom.Pt(Coord(0.0, 0.0))),
            GeoFeature(name = "B", category = "Poste", folder = "Lote1", geom = Geom.Pt(Coord(0.0, 0.1))),
            GeoFeature(name = "C", category = "Marco", folder = "Lote2", geom = Geom.Line.of(listOf(Coord(0.0, 0.0), Coord(0.1, 0.1)))),
        )
        val filtered = ExportOptions(
            types = setOf(GeomType.POINT),
            category = "Marco",
            folder = "Lote1",
        ).filter(fs)

        assertEquals(1, filtered.size)
        assertEquals("A", filtered[0].name)

        val all = ExportOptions().filter(fs)
        assertTrue(all.size == 3)
    }
}
