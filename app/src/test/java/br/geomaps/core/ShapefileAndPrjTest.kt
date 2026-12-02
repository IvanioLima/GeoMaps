package br.geomaps.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapefileAndPrjTest {

    @Test
    fun prjUtmRoundTripSirgas2000AndWgs84() {
        val lat = -15.793889
        val lon = -47.882778 // Brasília -> Zona 23S

        for (datum in listOf(DatumChoice.SIRGAS2000, DatumChoice.WGS84)) {
            val wkt = Crs.prjUtm(zone = 23, south = true, datum = datum)
            assertTrue(wkt.contains("Transverse_Mercator"))
            assertTrue(wkt.contains("Central_Meridian\",-45.0"))
            assertTrue(wkt.contains("False_Northing\",10000000.0"))
            assertTrue(wkt.contains("EPSG"))

            val crs = Crs.parse(wkt)
            val tm = Utm.tm(23, true, datum.ellipsoid)
            val (e, n) = tm.forward(lat, lon)
            val (latBack, lonBack) = crs.toGeographic(e, n)
            assertEquals(lat, latBack, 1e-6)
            assertEquals(lon, lonBack, 1e-6)
        }
    }

    @Test
    fun shapefile3dGeographicRoundTripPreservesZ() {
        val pt = GeoFeature(
            name = "Marco 01",
            description = "Teste 3D",
            category = "Marco",
            geom = Geom.Pt(Coord(-15.7938, -47.8827, ele = 1125.5)),
        )
        val line = GeoFeature(
            name = "Trilha Z",
            geom = Geom.Line.of(
                listOf(
                    Coord(-15.7900, -47.8800, ele = 1000.0),
                    Coord(-15.7910, -47.8810, ele = 1050.25),
                    Coord(-15.7920, -47.8820, ele = 1100.75),
                )
            ),
        )
        val poly = GeoFeature(
            name = "Gleba Z",
            geom = Geom.Poly.of(
                listOf(
                    Coord(-15.8000, -47.8900, ele = 980.0),
                    Coord(-15.8000, -47.8880, ele = 985.0),
                    Coord(-15.8020, -47.8880, ele = 990.0),
                    Coord(-15.8020, -47.8900, ele = 982.0),
                )
            ),
        )

        val zip = Shapefile.writeZip(
            features = listOf(pt, line, poly),
            baseName = "campo3d",
            useUtm = false,
            includeZ = true,
        )
        val imported = Shapefile.readZip(zip, "campo3d.zip")
        assertEquals(3, imported.features.size)

        val rPt = imported.features.first { it.type == GeomType.POINT }.geom as Geom.Pt
        assertEquals(-15.7938, rPt.c.lat, 1e-6)
        assertEquals(-47.8827, rPt.c.lon, 1e-6)
        assertNotNull(rPt.c.ele)
        assertEquals(1125.5, rPt.c.ele!!, 1e-3)

        val rLine = imported.features.first { it.type == GeomType.LINE }.geom as Geom.Line
        assertEquals(3, rLine.main.size)
        assertEquals(1050.25, rLine.main[1].ele!!, 1e-3)
        assertEquals(1100.75, rLine.main[2].ele!!, 1e-3)

        val rPoly = imported.features.first { it.type == GeomType.POLYGON }.geom as Geom.Poly
        assertEquals(4, rPoly.outer.size)
        assertTrue(rPoly.outer.all { it.ele != null && it.ele!! >= 979.0 })
    }

    @Test
    fun shapefileUtmExportAndImportRoundTrip() {
        val prefs = CoordPrefs(system = CoordSystem.UTM, datum = DatumChoice.SIRGAS2000)
        val pt = GeoFeature(
            name = "P1 UTM",
            geom = Geom.Pt(Coord(-22.9068, -43.1729, ele = 42.3)),
        )
        val zip = Shapefile.writeZip(
            features = listOf(pt),
            baseName = "rio_utm",
            useUtm = true,
            prefs = prefs,
            includeZ = true,
        )
        val imported = Shapefile.readZip(zip, "rio_utm.zip")
        assertEquals(1, imported.features.size)
        val rPt = (imported.features[0].geom as Geom.Pt).c
        assertEquals(-22.9068, rPt.lat, 1e-5)
        assertEquals(-43.1729, rPt.lon, 1e-5)
        assertEquals(42.3, rPt.ele!!, 1e-2)
    }
}
