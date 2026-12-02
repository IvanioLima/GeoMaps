package br.geomaps.data

import android.database.sqlite.SQLiteDatabase
import br.geomaps.core.Codec
import br.geomaps.core.Coord
import br.geomaps.core.CoordPrefs
import br.geomaps.core.Crs
import br.geomaps.core.DatumChoice
import br.geomaps.core.FeatureStyle
import br.geomaps.core.GeoFeature
import br.geomaps.core.GeoFormatException
import br.geomaps.core.GeoMath
import br.geomaps.core.Geom
import br.geomaps.core.GeomType
import br.geomaps.core.ImportResult
import br.geomaps.core.TransverseMercator
import br.geomaps.core.Utm
import br.geomaps.core.Wkb
import java.io.File

/** Leitura e escrita de GeoPackage (OGC) usando o SQLite do Android. */
object Gpkg {

    private fun qIdent(s: String) = "\"" + s.replace("\"", "\"\"") + "\""

    private fun transformGeom(g: Geom, f: (Coord) -> Coord): Geom = when (g) {
        is Geom.Pt -> Geom.Pt(f(g.c))
        is Geom.Line -> Geom.Line(g.parts.map { p -> p.map(f) })
        is Geom.Poly -> Geom.Poly(g.polys.map { poly -> poly.map { r -> r.map(f) } })
    }

    fun write(
        file: File,
        features: List<GeoFeature>,
        projectName: String,
        useUtm: Boolean = false,
        prefs: CoordPrefs = CoordPrefs(),
    ) {
        if (file.exists()) file.delete()
        val allCoords = features.flatMap { it.geom.allCoords() }
        val tm: TransverseMercator?
        val srsId: Int
        val srsName: String
        val srsWkt: String
        if (useUtm && allCoords.isNotEmpty()) {
            val c = GeoMath.centroid(allCoords)
            val zone = prefs.fixedZone ?: Utm.zoneFor(c.lat, c.lon)
            val south = if (prefs.fixedZone != null) prefs.fixedSouth else c.lat < 0
            tm = Utm.tm(zone, south, prefs.datum.ellipsoid)
            srsId = if (prefs.datum == DatumChoice.WGS84) Utm.wgsEpsg(zone, south)
            else Utm.sirgasEpsg(zone, south) ?: Utm.wgsEpsg(zone, south)
            srsName = "${prefs.datum.label} / UTM ${zone}${if (south) "S" else "N"}"
            srsWkt = Crs.prjUtm(zone, south, prefs.datum)
        } else {
            tm = null
            srsId = 4326
            srsName = "WGS 84 geodetic"
            srsWkt = """GEOGCS["WGS 84",DATUM["WGS_1984",SPHEROID["WGS 84",6378137,298.257223563,AUTHORITY["EPSG","7030"]],AUTHORITY["EPSG","6326"]],PRIMEM["Greenwich",0,AUTHORITY["EPSG","8901"]],UNIT["degree",0.0174532925199433,AUTHORITY["EPSG","9122"]],AUTHORITY["EPSG","4326"]]"""
        }

        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL("PRAGMA application_id = 1196444487")
            db.execSQL("PRAGMA user_version = 10300")
            db.execSQL("CREATE TABLE gpkg_spatial_ref_sys (srs_name TEXT NOT NULL, srs_id INTEGER PRIMARY KEY, organization TEXT NOT NULL, organization_coordsys_id INTEGER NOT NULL, definition TEXT NOT NULL, description TEXT)")
            db.execSQL("INSERT INTO gpkg_spatial_ref_sys VALUES ('Undefined cartesian SRS', -1, 'NONE', -1, 'undefined', NULL)")
            db.execSQL("INSERT INTO gpkg_spatial_ref_sys VALUES ('Undefined geographic SRS', 0, 'NONE', 0, 'undefined', NULL)")
            db.execSQL(
                "INSERT INTO gpkg_spatial_ref_sys VALUES ('WGS 84 geodetic', 4326, 'EPSG', 4326, ?, 'longitude/latitude WGS84')",
                arrayOf<Any>("""GEOGCS["WGS 84",DATUM["WGS_1984",SPHEROID["WGS 84",6378137,298.257223563,AUTHORITY["EPSG","7030"]],AUTHORITY["EPSG","6326"]],PRIMEM["Greenwich",0,AUTHORITY["EPSG","8901"]],UNIT["degree",0.0174532925199433,AUTHORITY["EPSG","9122"]],AUTHORITY["EPSG","4326"]]"""),
            )
            if (srsId != 4326) {
                db.execSQL(
                    "INSERT INTO gpkg_spatial_ref_sys VALUES (?, ?, 'EPSG', ?, ?, ?)",
                    arrayOf<Any>(srsName, srsId, srsId, srsWkt, srsName),
                )
            }
            db.execSQL("CREATE TABLE gpkg_contents (table_name TEXT NOT NULL PRIMARY KEY, data_type TEXT NOT NULL, identifier TEXT UNIQUE, description TEXT DEFAULT '', last_change DATETIME NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')), min_x DOUBLE, min_y DOUBLE, max_x DOUBLE, max_y DOUBLE, srs_id INTEGER)")
            db.execSQL("CREATE TABLE gpkg_geometry_columns (table_name TEXT NOT NULL, column_name TEXT NOT NULL, geometry_type_name TEXT NOT NULL, srs_id INTEGER NOT NULL, z TINYINT NOT NULL, m TINYINT NOT NULL, CONSTRAINT pk_geom_cols PRIMARY KEY (table_name, column_name))")

            val keys = LinkedHashSet<String>()
            features.forEach { keys.addAll(it.attrs.keys) }
            val reserved = setOf("fid", "geom", "nome", "descricao", "categoria", "pasta", "estilo")
            val attrCols = keys.filter { it.lowercase() !in reserved }
            for ((t, table, gtype) in listOf(
                Triple(GeomType.POINT, "pontos", "POINT"), Triple(GeomType.LINE, "trilhas", "GEOMETRY"), Triple(GeomType.POLYGON, "areas", "GEOMETRY"),
            )) {
                val fs = features.filter { it.type == t }
                if (fs.isEmpty()) continue
                val projected = if (tm != null) {
                    fs.map { f ->
                        f to transformGeom(f.geom) { c ->
                            val (x, y) = tm.forward(c.lat, c.lon)
                            // Wkb escreve (lon=x, lat=y), então guardamos (lat=y, lon=x) temporariamente para Wkb
                            Coord(y, x, c.ele)
                        }
                    }
                } else fs.map { it to it.geom }

                val cols = attrCols.joinToString("") { ", ${qIdent(it)} TEXT" }
                db.execSQL("CREATE TABLE $table (fid INTEGER PRIMARY KEY AUTOINCREMENT, geom BLOB, nome TEXT, descricao TEXT, categoria TEXT, pasta TEXT, estilo TEXT$cols)")
                val b = GeoMath.bounds(projected.flatMap { it.second.allCoords() })!!
                db.execSQL(
                    "INSERT INTO gpkg_contents (table_name, data_type, identifier, description, min_x, min_y, max_x, max_y, srs_id) VALUES (?, 'features', ?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any>(table, "$projectName - $table", projectName, b.minLon, b.minLat, b.maxLon, b.maxLat, srsId),
                )
                val hasZ = fs.any { f -> f.geom.allCoords().any { it.ele != null } }
                db.execSQL("INSERT INTO gpkg_geometry_columns VALUES (?, 'geom', ?, ?, ?, 0)", arrayOf<Any>(table, gtype, srsId, if (hasZ) 2 else 0))
                db.beginTransaction()
                try {
                    val placeholders = (attrCols.size + 6)
                    val sql = "INSERT INTO $table (geom, nome, descricao, categoria, pasta, estilo" +
                        attrCols.joinToString("") { ", ${qIdent(it)}" } + ") VALUES (" + List(placeholders) { "?" }.joinToString(",") + ")"
                    val st = db.compileStatement(sql)
                    for ((f, geom) in projected) {
                        st.clearBindings()
                        st.bindBlob(1, Wkb.gpkgBlob(geom, srsId))
                        st.bindString(2, f.name); st.bindString(3, f.description); st.bindString(4, f.category)
                        st.bindString(5, f.folder); st.bindString(6, Codec.styleToJson(f.style))
                        attrCols.forEachIndexed { i, k -> f.attrs[k]?.let { st.bindString(7 + i, it) } ?: st.bindNull(7 + i) }
                        st.executeInsert()
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        } finally {
            db.close()
        }
    }

    fun read(file: File, sourceName: String): ImportResult {
        val db = runCatching { SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY) }
            .getOrElse { throw GeoFormatException("GeoPackage inválido: ${it.message}") }
        val out = ArrayList<GeoFeature>()
        val warnings = ArrayList<String>()
        try {
            val srsDefs = HashMap<Int, String>()
            runCatching {
                db.rawQuery("SELECT srs_id, definition FROM gpkg_spatial_ref_sys", null).use { c ->
                    while (c.moveToNext()) {
                        val id = c.getInt(0)
                        val def = c.getString(1)
                        if (!def.isNullOrBlank()) srsDefs[id] = def
                    }
                }
            }
            val tables = ArrayList<Triple<String, String, Int>>()
            db.rawQuery("SELECT table_name, column_name, srs_id FROM gpkg_geometry_columns", null).use { c ->
                while (c.moveToNext()) tables += Triple(c.getString(0), c.getString(1), c.getInt(2))
            }
            if (tables.isEmpty()) throw GeoFormatException("GeoPackage sem tabelas vetoriais")
            for ((table, gcol, srs) in tables) {
                val crs: Crs? = if (srs in setOf(4326, 4674, 4258, 0, -1)) null else {
                    val wkt = srsDefs[srs]
                    val parsed = if (wkt != null) runCatching { Crs.parse(wkt) }.getOrNull() else null
                    if (parsed == null) warnings += "$table: SRS $srs não suportado para reprojeção automática"
                    parsed
                }
                db.rawQuery("SELECT * FROM ${qIdent(table)}", null).use { c ->
                    val names = c.columnNames
                    val gi = names.indexOfFirst { it.equals(gcol, true) }
                    while (c.moveToNext()) {
                        val blob = if (gi >= 0 && !c.isNull(gi)) c.getBlob(gi) else continue
                        val rawGeoms = runCatching { Wkb.fromGpkgBlob(blob) }.getOrNull()
                        if (rawGeoms == null) { warnings += "$table: geometria ilegível"; continue }
                        val geoms = if (crs != null) {
                            rawGeoms.map { g ->
                                transformGeom(g) { pt ->
                                    // Wkb devolve Coord(lat=y, lon=x)
                                    val (lat, lon) = crs.toGeographic(pt.lon, pt.lat)
                                    Coord(lat, lon, pt.ele, pt.time, pt.acc)
                                }
                            }
                        } else rawGeoms
                        val attrs = LinkedHashMap<String, String>()
                        var name = ""; var desc = ""; var cat = ""; var folder = table; var style: FeatureStyle? = null
                        for (i in names.indices) {
                            if (i == gi) continue
                            val n = names[i]
                            val v = when (c.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> continue
                                android.database.Cursor.FIELD_TYPE_BLOB -> continue
                                else -> c.getString(i) ?: continue
                            }
                            when (n.lowercase()) {
                                "fid" -> {}
                                "nome", "name" -> name = v
                                "descricao", "description" -> desc = v
                                "categoria", "category" -> cat = v
                                "pasta" -> folder = v
                                "estilo" -> style = Codec.styleFromJson(v)
                                else -> attrs[n] = v
                            }
                        }
                        for (g in geoms) {
                            if (g.allCoords().any { it.lat !in -90.0..90.0 || it.lon !in -180.0..180.0 }) {
                                warnings += "$table: elemento com coordenadas fora do intervalo geográfico"
                                continue
                            }
                            out += GeoFeature(
                                name = name.ifEmpty { "$table ${out.size + 1}" }, description = desc, category = cat, folder = folder,
                                geom = g, attrs = attrs, style = style ?: FeatureStyle(),
                            )
                        }
                    }
                }
            }
        } finally {
            db.close()
        }
        if (out.isEmpty()) throw GeoFormatException("Nenhum elemento no GeoPackage")
        return ImportResult(sourceName, out, emptyMap(), warnings.distinct())
    }
}
