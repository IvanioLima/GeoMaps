package br.geomaps.map

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import br.geomaps.core.GeoMath
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Servidor HTTP local mínimo (127.0.0.1 apenas) para servir tiles raster de arquivos MBTiles (.mbtiles)
 * diretamente para o MapLibre Native, sem expor nada à rede externa.
 */
class LocalTileServer(private val context: Context) {
    data class MbTilesMeta(
        val name: String,
        val format: String,
        val minZoom: Int,
        val maxZoom: Int,
        val bounds: GeoMath.Bounds?,
        val scheme: String, // "tms" (padrão MBTiles) ou "xyz"
    )

    val mbtilesDir = File(context.filesDir, "mbtiles").apply { mkdirs() }

    @Volatile private var server: ServerSocket? = null
    @Volatile var port: Int = 0
        private set
    private val pool = Executors.newFixedThreadPool(4)
    private val dbs = ConcurrentHashMap<String, Pair<SQLiteDatabase, MbTilesMeta>>()

    @Synchronized
    fun ensureStarted(): Int {
        if (server != null && port > 0) return port
        val ss = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        server = ss
        port = ss.localPort
        Thread({
            while (!ss.isClosed) {
                val client = runCatching { ss.accept() }.getOrNull() ?: break
                pool.execute { handle(client) }
            }
        }, "geomaps-mbtiles-http").apply { isDaemon = true; start() }
        return port
    }

    fun tileUrlTemplate(fileName: String): String {
        val p = ensureStarted()
        val enc = java.net.URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
        return "http://127.0.0.1:$p/mbtiles/$enc/{z}/{x}/{y}"
    }

    fun fileFor(fileName: String): File = File(mbtilesDir, fileName.substringAfterLast('/'))

    fun inspect(file: File): MbTilesMeta {
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            val map = HashMap<String, String>()
            runCatching {
                db.rawQuery("SELECT name, value FROM metadata", null).use { c ->
                    while (c.moveToNext()) map[c.getString(0).lowercase()] = c.getString(1) ?: ""
                }
            }
            val bounds = map["bounds"]?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() }?.takeIf { it.size == 4 }?.let {
                GeoMath.Bounds(minLat = it[1], minLon = it[0], maxLat = it[3], maxLon = it[2])
            }
            var minZ = map["minzoom"]?.toIntOrNull()
            var maxZ = map["maxzoom"]?.toIntOrNull()
            if (minZ == null || maxZ == null) {
                runCatching {
                    db.rawQuery("SELECT MIN(zoom_level), MAX(zoom_level) FROM tiles", null).use { c ->
                        if (c.moveToFirst()) {
                            if (minZ == null) minZ = c.getInt(0)
                            if (maxZ == null) maxZ = c.getInt(1)
                        }
                    }
                }
            }
            return MbTilesMeta(
                name = map["name"]?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension,
                format = map["format"]?.lowercase() ?: "png",
                minZoom = (minZ ?: 0).coerceIn(0, 22),
                maxZoom = (maxZ ?: 19).coerceIn(0, 22),
                bounds = bounds,
                scheme = map["scheme"]?.lowercase() ?: "tms",
            )
        } finally {
            db.close()
        }
    }

    fun closeFile(fileName: String) {
        dbs.remove(fileName)?.first?.let { runCatching { it.close() } }
    }

    private fun openDb(fileName: String): Pair<SQLiteDatabase, MbTilesMeta>? {
        dbs[fileName]?.let { return it }
        val f = fileFor(fileName)
        if (!f.exists()) return null
        return runCatching {
            val meta = inspect(f)
            val db = SQLiteDatabase.openDatabase(f.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            val pair = db to meta
            dbs.putIfAbsent(fileName, pair)?.also { runCatching { db.close() } } ?: pair
        }.getOrNull()
    }

    private fun handle(sock: Socket) {
        sock.use { s ->
            runCatching {
                s.soTimeout = 5000
                val br = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.US_ASCII))
                val reqLine = br.readLine() ?: return
                // Consome cabeçalhos HTTP
                while (true) {
                    val h = br.readLine()
                    if (h.isNullOrEmpty()) break
                }
                val path = reqLine.split(' ').getOrNull(1)?.substringBefore('?') ?: return
                val parts = path.trimStart('/').split('/')
                if (parts.size == 5 && parts[0] == "mbtiles") {
                    val name = java.net.URLDecoder.decode(parts[1], "UTF-8").substringAfterLast('/')
                    val z = parts[2].toIntOrNull()
                    val x = parts[3].toIntOrNull()
                    val y = parts[4].toIntOrNull()
                    if (z != null && x != null && y != null) {
                        val entry = openDb(name)
                        if (entry != null) {
                            val (db, meta) = entry
                            val row = if (meta.scheme == "xyz") y else ((1 shl z) - 1 - y)
                            val data: ByteArray? = runCatching {
                                db.rawQuery(
                                    "SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=?",
                                    arrayOf(z.toString(), x.toString(), row.toString()),
                                ).use { c -> if (c.moveToFirst()) c.getBlob(0) else null }
                            }.getOrNull()
                            if (data != null) {
                                val mime = when (meta.format) {
                                    "jpg", "jpeg" -> "image/jpeg"
                                    "webp" -> "image/webp"
                                    else -> "image/png"
                                }
                                writeResponse(s, 200, "OK", mime, data)
                                return
                            }
                        }
                    }
                }
                writeResponse(s, 404, "Not Found", "text/plain", ByteArray(0))
            }
        }
    }

    private fun writeResponse(s: Socket, code: Int, reason: String, mime: String, body: ByteArray) {
        val out = s.getOutputStream()
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: $mime\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) out.write(body)
        out.flush()
    }
}
