package br.geomaps.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import br.geomaps.core.Coord
import br.geomaps.core.CoordFormat
import br.geomaps.core.CoordSystem
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Estampa opcional de metadados técnicos (coordenada UTM/LatLon, datum, altitude, precisão, data e nome)
 * na faixa inferior de uma foto de campo, preservando orientação EXIF.
 */
object PhotoWatermark {

    fun stampToFile(
        src: File,
        dst: File,
        coord: Coord?,
        settings: Settings,
        label: String = "",
        maxDim: Int = 2048,
        media: MediaStore,
    ): Boolean {
        val base = media.decodeSampled(src, maxDim) ?: return false
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        if (out !== base) base.recycle()
        return try {
            drawStamp(out, coord, settings, label)
            dst.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (coord != null) media.writeExif(dst, coord)
            true
        } finally {
            out.recycle()
        }
    }

    fun stampBytes(
        src: File,
        coord: Coord?,
        settings: Settings,
        label: String = "",
        maxDim: Int = 2048,
        media: MediaStore,
    ): ByteArray? {
        val base = media.decodeSampled(src, maxDim) ?: return null
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        if (out !== base) base.recycle()
        return try {
            drawStamp(out, coord, settings, label)
            ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        } finally {
            out.recycle()
        }
    }

    private fun drawStamp(bmp: Bitmap, coord: Coord?, settings: Settings, label: String) {
        val cv = Canvas(bmp)
        val w = bmp.width.toFloat()
        val h = bmp.height.toFloat()
        val scale = (minOf(w, h) / 1000f).coerceIn(0.65f, 3.0f)

        val lines = ArrayList<String>()
        val time = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale("pt", "BR")).format(coord?.time ?: System.currentTimeMillis())
        lines += if (label.isNotBlank()) "$label  ·  $time" else "GeoMaps  ·  $time"
        if (coord != null) {
            lines += CoordFormat.format(coord.lat, coord.lon, settings.coordPrefs) + "  (${settings.datum.label})"
            if (settings.coordSystem != CoordSystem.DD) {
                lines += "Lat/Lon: " + CoordFormat.dd(coord.lat, coord.lon)
            }
            val meta = ArrayList<String>()
            coord.ele?.let { meta += "Alt: ${"%.1f".format(Locale.US, it)} m" }
            coord.acc?.let { meta += "Precisão: ±${"%.1f".format(Locale.US, it)} m" }
            if (meta.isNotEmpty()) lines += meta.joinToString("  ·  ")
        }

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f * scale
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setShadowLayer(2f * scale, 1f * scale, 1f * scale, Color.BLACK)
        }
        val titlePaint = Paint(textPaint).apply {
            textSize = 26f * scale
            color = Color.rgb(255, 209, 128)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val pad = 18f * scale
        val lineGap = 8f * scale
        val totalTextH = titlePaint.textSize + (lines.size - 1) * (textPaint.textSize + lineGap)
        val barH = totalTextH + pad * 2.2f
        val barTop = (h - barH).coerceAtLeast(0f)

        val bg = Paint().apply { color = Color.argb(175, 18, 24, 30) }
        cv.drawRect(RectF(0f, barTop, w, h), bg)

        var y = barTop + pad + titlePaint.textSize * 0.85f
        lines.forEachIndexed { idx, txt ->
            val p = if (idx == 0) titlePaint else textPaint
            cv.drawText(txt, pad, y, p)
            y += textPaint.textSize + lineGap
        }
    }
}
