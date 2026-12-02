package br.geomaps.map

import br.geomaps.core.Json
import br.geomaps.core.jObj
import br.geomaps.core.jStr
import br.geomaps.data.Net
import br.geomaps.data.SettingsStore

/** Definição de uma base cartográfica. */
data class BaseMap(
    val id: String,
    val name: String,
    val group: String,
    /** Modelos de URL de tiles raster (null para estilo vetorial). */
    val tiles: List<String>? = null,
    val styleUrl: String? = null,
    val attribution: String = "",
    val maxZoom: Int = 19,
    val tileSize: Int = 256,
    /** Permite baixar áreas para uso offline. */
    val offline: Boolean = false,
    val needsKey: String? = null,
    val overlay: Boolean = false,
    val opacity: Float = 1f,
)

object BaseMaps {
    const val OSM_VECTOR_STYLE = "https://tiles.openfreemap.org/styles/liberty"

    val builtIn = listOf(
        BaseMap("g_road", "Google — Padrão", "Google", needsKey = "google", attribution = "© Google", maxZoom = 21),
        BaseMap("g_terrain", "Google — Terreno", "Google", needsKey = "google", attribution = "© Google", maxZoom = 21),
        BaseMap("g_sat", "Google — Satélite", "Google", needsKey = "google", attribution = "© Google", maxZoom = 21),
        BaseMap(
            "esri", "Esri — World Imagery", "Esri",
            tiles = listOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"),
            attribution = "Esri, Maxar, Earthstar Geographics", maxZoom = 19, offline = true,
        ),
        BaseMap("osm", "OpenStreetMap — Padrão", "OpenStreetMap", tiles = listOf("https://tile.openstreetmap.org/{z}/{x}/{y}.png"), attribution = "© OpenStreetMap", maxZoom = 19),
        BaseMap("osm_hot", "OpenStreetMap — Humanitário (HOT)", "OpenStreetMap",
            tiles = listOf("https://a.tile.openstreetmap.fr/hot/{z}/{x}/{y}.png", "https://b.tile.openstreetmap.fr/hot/{z}/{x}/{y}.png"),
            attribution = "© OpenStreetMap, HOT", maxZoom = 19),
        BaseMap("otm", "OpenTopoMap (relevo)", "OpenStreetMap",
            tiles = listOf("https://a.tile.opentopomap.org/{z}/{x}/{y}.png", "https://b.tile.opentopomap.org/{z}/{x}/{y}.png", "https://c.tile.opentopomap.org/{z}/{x}/{y}.png"),
            attribution = "© OpenStreetMap, SRTM | OpenTopoMap (CC-BY-SA)", maxZoom = 17),
        BaseMap("osm_vec", "OpenStreetMap — Vetorial", "OpenStreetMap", styleUrl = OSM_VECTOR_STYLE,
            attribution = "© OpenMapTiles © OpenStreetMap | OpenFreeMap", maxZoom = 20, offline = true),
    )

    /**
     * Sessão da Map Tiles API (2D) do Google. O token vale ~2 semanas e fica guardado.
     * O cache dos tiles é o cache HTTP do MapLibre, que respeita os cabeçalhos Cache-Control.
     */
    fun googleSession(settings: SettingsStore, id: String): String? {
        val key = settings.value.googleKeyEffective
        if (key.isBlank()) return null
        val cacheKey = "gsession_${id}_${key.hashCode()}"
        val cached = settings.getString(cacheKey)
        val exp = settings.getLong("${cacheKey}_exp")
        if (cached != null && exp > System.currentTimeMillis() / 1000 + 3600) return cached
        val body = when (id) {
            "g_sat" -> """{"mapType":"satellite","language":"pt-BR","region":"BR"}"""
            "g_terrain" -> """{"mapType":"terrain","language":"pt-BR","region":"BR","layerTypes":["layerRoadmap"]}"""
            else -> """{"mapType":"roadmap","language":"pt-BR","region":"BR"}"""
        }
        return runCatching {
            val c = Net.open("https://tile.googleapis.com/v1/createSession?key=$key")
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
            if (c.responseCode !in 200..299) {
                val err = c.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                throw IllegalStateException("Google Map Tiles API: HTTP ${c.responseCode} $err")
            }
            val m = Json.parse(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }).jObj()!!
            val session = m["session"].jStr()!!
            val expiry = m["expiry"].jStr()?.toLongOrNull() ?: (System.currentTimeMillis() / 1000 + 7 * 86400)
            settings.putString(cacheKey, session)
            settings.putLong("${cacheKey}_exp", expiry)
            session
        }.getOrElse { throw it }
    }

    fun googleTiles(session: String, key: String) = listOf("https://tile.googleapis.com/v1/2dtiles/{z}/{x}/{y}?session=$session&key=$key")

    /** Converte uma fonte personalizada salva no banco (XYZ, WMS ou MBTiles) em BaseMap utilizável pelo MapLibre. */
    fun fromCustomSource(s: br.geomaps.data.Db.CustomSource, tileServer: LocalTileServer): BaseMap {
        val tileUrl = when (s.type.lowercase()) {
            "mbtiles" -> tileServer.tileUrlTemplate(s.url)
            "wms" -> buildWmsTileUrl(s.url, s.layers, s.tileSize)
            else -> s.url
        }
        val group = when (s.type.lowercase()) {
            "mbtiles" -> "MBTiles (offline)"
            "wms" -> "Personalizadas (WMS)"
            else -> "Personalizadas (XYZ)"
        }
        return BaseMap(
            id = "custom_${s.id}",
            name = s.name,
            group = group,
            tiles = listOf(tileUrl),
            attribution = if (s.type.equals("mbtiles", true)) "MBTiles local" else "Fonte personalizada",
            maxZoom = s.maxZoom.coerceIn(1, 22),
            tileSize = s.tileSize.coerceIn(128, 512),
            offline = s.allowOffline && !s.type.equals("mbtiles", true),
            overlay = s.overlay,
            opacity = s.opacity.coerceIn(0.05f, 1f),
        )
    }

    /** Monta URL de tile WMS 1.1.1/1.3.0 usando o placeholder {bbox-epsg-3857} do MapLibre. */
    fun buildWmsTileUrl(baseUrl: String, layers: String, tileSize: Int = 256): String {
        val u = baseUrl.trim()
        if (u.contains("{bbox-epsg-3857}", true)) return u
        val sep = if (u.contains('?')) (if (u.endsWith('?') || u.endsWith('&')) "" else "&") else "?"
        val l = java.net.URLEncoder.encode(layers.trim(), "UTF-8")
        return "${u}${sep}SERVICE=WMS&VERSION=1.1.1&REQUEST=GetMap&FORMAT=image/png&TRANSPARENT=true&SRS=EPSG:3857&STYLES=&WIDTH=$tileSize&HEIGHT=$tileSize&LAYERS=$l&BBOX={bbox-epsg-3857}"
    }

    /** Monta o JSON de estilo para bases raster (+ sobreposições e áreas offline). */
    fun rasterStyle(
        base: BaseMap, tiles: List<String>, overlays: List<BaseMap>, offlineLayers: List<OfflineRasterLayer>, glyphs: String,
    ): String {
        val sources = LinkedHashMap<String, Any?>()
        val layers = ArrayList<Any?>()
        layers += mapOf("id" to "background", "type" to "background", "paint" to mapOf("background-color" to "#e8e4dc"))
        sources["base"] = mapOf("type" to "raster", "tiles" to tiles, "tileSize" to base.tileSize, "maxzoom" to base.maxZoom, "attribution" to base.attribution)
        layers += mapOf("id" to "base", "type" to "raster", "source" to "base")
        for (o in offlineLayers) {
            sources[o.id] = mapOf(
                "type" to "raster", "tiles" to listOf(o.urlTemplate), "tileSize" to 256, "minzoom" to o.minZoom, "maxzoom" to o.maxZoom,
                "bounds" to listOf(o.west, o.south, o.east, o.north),
            )
            layers += mapOf("id" to o.id, "type" to "raster", "source" to o.id)
        }
        overlays.forEachIndexed { i, o ->
            val id = "ovl_$i"
            sources[id] = mapOf("type" to "raster", "tiles" to (o.tiles ?: emptyList()), "tileSize" to o.tileSize, "maxzoom" to o.maxZoom, "attribution" to o.attribution)
            layers += mapOf("id" to id, "type" to "raster", "source" to id, "paint" to mapOf("raster-opacity" to o.opacity.toDouble()))
        }
        return Json.write(mapOf(
            "version" to 8, "name" to base.name,
            "glyphs" to glyphs,
            "sources" to sources, "layers" to layers,
        ))
    }
}

data class OfflineRasterLayer(
    val id: String, val urlTemplate: String, val minZoom: Int, val maxZoom: Int,
    val south: Double, val west: Double, val north: Double, val east: Double,
)
