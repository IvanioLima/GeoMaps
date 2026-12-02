package br.geomaps.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import br.geomaps.core.CoordFormat
import br.geomaps.core.CoordPrefs
import br.geomaps.core.GeoFeature
import br.geomaps.core.GeoMath
import br.geomaps.core.Geom
import br.geomaps.core.GeomType
import br.geomaps.core.Profile
import br.geomaps.core.Stats
import br.geomaps.core.Utm
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Gerador nativo de Relatório de Campo em PDF (A4) usando android.graphics.pdf.PdfDocument.
 * Inclui cabeçalho técnico, mapa capturado, tabela de pontos (UTM + Lat/Lon), resumo e perfil
 * altimétrico de trilhas/áreas, além do registro fotográfico georreferenciado.
 */
object PdfReport {
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 36f
    private const val CONTENT_W = PAGE_W - MARGIN * 2

    fun generate(
        title: String,
        features: List<GeoFeature>,
        prefs: CoordPrefs,
        useKm: Boolean,
        media: MediaStore,
        demSampler: ((Double, Double) -> Double?)?,
        mapSnapshot: Bitmap?,
    ): ByteArray {
        val doc = PdfDocument()
        var pageNum = 0
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = MARGIN

        val navy = Color.rgb(13, 59, 102)
        val orange = Color.rgb(245, 124, 0)
        val textDark = Color.rgb(30, 35, 42)
        val textMuted = Color.rgb(95, 105, 118)
        val rowAlt = Color.rgb(243, 246, 250)
        val borderGray = Color.rgb(210, 216, 224)

        val pTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 15f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pSub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(215, 232, 248); textSize = 9f }
        val pH2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = navy; textSize = 11.5f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pBody = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textDark; textSize = 8.5f }
        val pBold = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textDark; textSize = 8.5f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pMono = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textDark; textSize = 7.8f; typeface = Typeface.MONOSPACE }
        val pMuted = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textMuted; textSize = 7.5f }
        val pBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = borderGray; style = Paint.Style.STROKE; strokeWidth = 0.7f }
        val pFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        fun finishPage() {
            val pg = page ?: return
            val cv = canvas ?: return
            cv.drawLine(MARGIN, PAGE_H - 28f, PAGE_W - MARGIN, PAGE_H - 28f, pBorder)
            cv.drawText("GeoMaps · Relatório de Campo · ${prefs.datum.label}", MARGIN, PAGE_H - 16f, pMuted)
            val numTxt = "Página $pageNum"
            cv.drawText(numTxt, PAGE_W - MARGIN - pMuted.measureText(numTxt), PAGE_H - 16f, pMuted)
            doc.finishPage(pg)
            page = null
            canvas = null
        }

        fun newPage() {
            finishPage()
            pageNum++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNum).create())
            canvas = page!!.canvas
            y = MARGIN
        }

        fun ensureSpace(needed: Float) {
            if (canvas == null || y + needed > PAGE_H - 40f) newPage()
        }

        fun section(heading: String) {
            ensureSpace(26f)
            y += 6f
            val cv = canvas!!
            cv.drawText(heading, MARGIN, y + 11f, pH2)
            pFill.color = orange
            cv.drawRect(MARGIN, y + 15f, MARGIN + 38f, y + 17f, pFill)
            cv.drawLine(MARGIN + 38f, y + 16f, PAGE_W - MARGIN, y + 16f, pBorder)
            y += 23f
        }

        fun clipText(txt: String, paint: Paint, maxW: Float): String {
            if (paint.measureText(txt) <= maxW) return txt
            var s = txt
            while (s.length > 1 && paint.measureText("$s…") > maxW) s = s.dropLast(1)
            return "$s…"
        }

        // ------------------------------------------------------------------ Página 1: Cabeçalho + Resumo + Mapa
        newPage()
        run {
            val cv = canvas!!
            val headerH = 54f
            pFill.color = navy
            cv.drawRoundRect(RectF(MARGIN, y, PAGE_W - MARGIN, y + headerH), 6f, 6f, pFill)
            cv.drawText(clipText(title.ifBlank { "Relatório GeoMaps" }, pTitle, CONTENT_W - 24f), MARGIN + 12f, y + 23f, pTitle)
            val stamp = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(System.currentTimeMillis())
            val all = features.flatMap { it.geom.allCoords() }
            val zoneInfo = if (all.isNotEmpty()) {
                val c = GeoMath.centroid(all)
                val z = prefs.fixedZone ?: Utm.zoneFor(c.lat, c.lon)
                val s = if (prefs.fixedZone != null) prefs.fixedSouth else c.lat < 0
                " · UTM $z${if (s) "S" else "N"}"
            } else ""
            cv.drawText("Gerado em $stamp · Datum: ${prefs.datum.label}$zoneInfo", MARGIN + 12f, y + 40f, pSub)
            y += headerH + 10f

            // Cartões de resumo
            val pts = features.filter { it.type == GeomType.POINT }
            val lines = features.filter { it.type == GeomType.LINE }
            val polys = features.filter { it.type == GeomType.POLYGON }
            val totalLen = lines.sumOf { GeoMath.length(it.geom) }
            val totalArea = polys.sumOf {
                GeoMath.area(it.geom as Geom.Poly, prefs.fixedZone, if (prefs.fixedZone != null) prefs.fixedSouth else null)
            }
            val cards = listOf(
                "Elementos" to features.size.toString(),
                "Pontos" to pts.size.toString(),
                "Trilhas" to if (lines.isEmpty()) "0" else "${lines.size} (${CoordFormat.distance(totalLen, useKm)})",
                "Áreas" to if (polys.isEmpty()) "0" else "${polys.size} (${CoordFormat.area(totalArea, useKm)})",
            )
            val cw = (CONTENT_W - 18f) / 4f
            cards.forEachIndexed { i, (k, v) ->
                val x = MARGIN + i * (cw + 6f)
                pFill.color = rowAlt
                cv.drawRoundRect(RectF(x, y, x + cw, y + 36f), 4f, 4f, pFill)
                cv.drawRoundRect(RectF(x, y, x + cw, y + 36f), 4f, 4f, pBorder)
                cv.drawText(k, x + 7f, y + 13f, pMuted)
                cv.drawText(clipText(v, pBold, cw - 14f), x + 7f, y + 27f, pBold)
            }
            y += 44f

            // Captura do mapa (se disponível)
            if (mapSnapshot != null && !mapSnapshot.isRecycled) {
                val mapH = 220f
                val dst = RectF(MARGIN, y, PAGE_W - MARGIN, y + mapH)
                val srcRatio = mapSnapshot.width.toFloat() / mapSnapshot.height.coerceAtLeast(1)
                val dstRatio = dst.width() / dst.height()
                val srcRect = if (srcRatio > dstRatio) {
                    val cropW = (mapSnapshot.height * dstRatio).toInt()
                    val left = ((mapSnapshot.width - cropW) / 2).coerceAtLeast(0)
                    Rect(left, 0, (left + cropW).coerceAtMost(mapSnapshot.width), mapSnapshot.height)
                } else {
                    val cropH = (mapSnapshot.width / dstRatio).toInt()
                    val top = ((mapSnapshot.height - cropH) / 2).coerceAtLeast(0)
                    Rect(0, top, mapSnapshot.width, (top + cropH).coerceAtMost(mapSnapshot.height))
                }
                cv.drawBitmap(mapSnapshot, srcRect, dst, null)
                cv.drawRect(dst, pBorder)
                y += mapH + 10f
            }
        }

        // ------------------------------------------------------------------ Tabela de Pontos
        val points = features.filter { it.geom is Geom.Pt }
        if (points.isNotEmpty()) {
            section("Pontos (${points.size})")
            val colX = floatArrayOf(MARGIN, MARGIN + 125f, MARGIN + 295f, MARGIN + 425f, MARGIN + 472f)
            val colW = floatArrayOf(121f, 166f, 126f, 44f, CONTENT_W - 472f)

            fun drawPointHeader() {
                ensureSpace(18f)
                val cv = canvas!!
                pFill.color = navy
                cv.drawRect(MARGIN, y, PAGE_W - MARGIN, y + 16f, pFill)
                val pHead = Paint(pBold).apply { color = Color.WHITE; textSize = 8f }
                listOf("Nome", "UTM (${prefs.datum.label})", "Lat, Lon", "Alt.", "Cat. / Obs.").forEachIndexed { i, h ->
                    cv.drawText(h, colX[i] + 3f, y + 11.5f, pHead)
                }
                y += 16f
            }

            drawPointHeader()
            points.forEachIndexed { idx, f ->
                if (y + 16f > PAGE_H - 40f) {
                    newPage()
                    drawPointHeader()
                }
                val cv = canvas!!
                if (idx % 2 == 1) {
                    pFill.color = rowAlt
                    cv.drawRect(MARGIN, y, PAGE_W - MARGIN, y + 15f, pFill)
                }
                val c = (f.geom as Geom.Pt).c
                val u = CoordFormat.toUtm(c.lat, c.lon, prefs)
                val utmStr = String.format(Locale.US, "%d%s %.2f %.2f", u.zone, u.hemisphere, u.e, u.n)
                val llStr = String.format(Locale.US, "%.6f, %.6f", c.lat, c.lon)
                val eleStr = c.ele?.let { String.format(Locale.US, "%.1fm", it) } ?: "—"
                val obs = listOf(f.category, f.description.replace('\n', ' ')).filter { it.isNotBlank() }.joinToString(" · ")
                val vals = listOf(f.name.ifBlank { "(sem nome)" }, utmStr, llStr, eleStr, obs.ifBlank { "—" })
                vals.forEachIndexed { i, v ->
                    val pt = if (i == 1 || i == 2 || i == 3) pMono else pBody
                    cv.drawText(clipText(v, pt, colW[i] - 4f), colX[i] + 3f, y + 10.5f, pt)
                }
                cv.drawLine(MARGIN, y + 15f, PAGE_W - MARGIN, y + 15f, pBorder)
                y += 15f
            }
            y += 6f
        }

        // ------------------------------------------------------------------ Trilhas e Áreas + Perfil Altimétrico
        val linesAndPolys = features.filter { it.type != GeomType.POINT }
        if (linesAndPolys.isNotEmpty()) {
            section("Trilhas e Áreas (${linesAndPolys.size})")
            for (f in linesAndPolys) {
                val parts = when (val g = f.geom) {
                    is Geom.Line -> g.parts
                    is Geom.Poly -> g.polys.map { it.first() + it.first().first() }
                    else -> emptyList()
                }
                val prof = if (parts.isNotEmpty()) {
                    val hasEle = parts.flatten().any { it.ele != null }
                    Profile.build(parts, useDem = !hasEle && demSampler != null, sampler = demSampler, maxStep = if (!hasEle) 40.0 else 0.0)
                } else null
                val blockH = if (prof != null) 118f else 44f
                ensureSpace(blockH)
                val cv = canvas!!
                pFill.color = rowAlt
                cv.drawRoundRect(RectF(MARGIN, y, PAGE_W - MARGIN, y + blockH - 4f), 4f, 4f, pFill)
                cv.drawRoundRect(RectF(MARGIN, y, PAGE_W - MARGIN, y + blockH - 4f), 4f, 4f, pBorder)
                cv.drawText(clipText("${f.type.label}: ${f.name.ifBlank { "(sem nome)" }}", pBold, CONTENT_W - 16f), MARGIN + 8f, y + 14f, pBold)

                val summary = when (val g = f.geom) {
                    is Geom.Line -> {
                        val st = Stats.track(g.parts)
                        buildString {
                            append("Comp.: ${CoordFormat.distance(st.length, useKm)} · ${st.points} vértices")
                            st.duration?.let { append(" · Duração: ${CoordFormat.duration(it)}") }
                            if (st.minEle != null && st.maxEle != null) {
                                append(" · Alt: %.0f–%.0f m (↑%.0f / ↓%.0f m)".format(Locale.US, st.minEle, st.maxEle, st.ascent, st.descent))
                            }
                        }
                    }
                    is Geom.Poly -> {
                        val a = GeoMath.area(g, prefs.fixedZone, if (prefs.fixedZone != null) prefs.fixedSouth else null)
                        val p = GeoMath.perimeter(g)
                        "Área: ${CoordFormat.area(a, useKm)} · Perímetro: ${CoordFormat.distance(p, useKm)} · ${g.allCoords().size} vértices"
                    }
                    else -> ""
                }
                cv.drawText(clipText(summary, pBody, CONTENT_W - 16f), MARGIN + 8f, y + 27f, pBody)
                if (f.description.isNotBlank()) {
                    cv.drawText(clipText(f.description.replace('\n', ' '), pMuted, CONTENT_W - 16f), MARGIN + 8f, y + 37f, pMuted)
                }

                if (prof != null && prof.total > 0) {
                    drawProfileChart(cv, prof, MARGIN + 10f, y + 44f, CONTENT_W - 20f, 62f, navy, pMuted, pBorder, useKm)
                }
                y += blockH
            }
        }

        // ------------------------------------------------------------------ Registro Fotográfico
        val photoItems = ArrayList<Triple<GeoFeature, String, Int>>()
        for (f in features) {
            f.photos.forEachIndexed { idx, p -> if (media.photoFile(p).exists()) photoItems += Triple(f, p, idx + 1) }
        }
        if (photoItems.isNotEmpty()) {
            section("Registro Fotográfico (${photoItems.size})")
            val colW = (CONTENT_W - 12f) / 2f
            val imgH = 148f
            val cardH = imgH + 34f
            var i = 0
            while (i < photoItems.size) {
                ensureSpace(cardH + 8f)
                val cv = canvas!!
                for (col in 0..1) {
                    val idx = i + col
                    if (idx >= photoItems.size) break
                    val (f, ph, num) = photoItems[idx]
                    val x = MARGIN + col * (colW + 12f)
                    val rect = RectF(x, y, x + colW, y + cardH)
                    pFill.color = Color.WHITE
                    cv.drawRoundRect(rect, 4f, 4f, pFill)
                    cv.drawRoundRect(rect, 4f, 4f, pBorder)
                    val bmp = media.decodeSampled(media.photoFile(ph), 800)
                    if (bmp != null) {
                        val imgRect = RectF(x + 4f, y + 4f, x + colW - 4f, y + 4f + imgH)
                        val rSrc = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                        val rDst = imgRect.width() / imgRect.height()
                        val fit = if (rSrc > rDst) {
                            val hFit = imgRect.width() / rSrc
                            val padY = (imgRect.height() - hFit) / 2f
                            RectF(imgRect.left, imgRect.top + padY, imgRect.right, imgRect.bottom - padY)
                        } else {
                            val wFit = imgRect.height() * rSrc
                            val padX = (imgRect.width() - wFit) / 2f
                            RectF(imgRect.left + padX, imgRect.top, imgRect.right - padX, imgRect.bottom)
                        }
                        cv.drawBitmap(bmp, null, fit, null)
                        bmp.recycle()
                    }
                    val caption = "${f.name.ifBlank { "Elemento" }} (foto $num)"
                    cv.drawText(clipText(caption, pBold, colW - 10f), x + 6f, y + imgH + 16f, pBold)
                    val c = (f.geom as? Geom.Pt)?.c ?: GeoMath.centroid(f.geom.allCoords())
                    val cStr = CoordFormat.format(c.lat, c.lon, prefs)
                    cv.drawText(clipText(cStr, pMuted, colW - 10f), x + 6f, y + imgH + 27f, pMuted)
                }
                y += cardH + 8f
                i += 2
            }
        }

        finishPage()
        val out = ByteArrayOutputStream()
        doc.writeTo(out)
        doc.close()
        return out.toByteArray()
    }

    private fun drawProfileChart(
        cv: Canvas,
        prof: Profile,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        color: Int,
        labelPaint: Paint,
        borderPaint: Paint,
        useKm: Boolean,
    ) {
        val minE = prof.ele.minOrNull() ?: return
        val maxE = prof.ele.maxOrNull() ?: return
        val range = (maxE - minE).coerceAtLeast(1.0)
        val plotLeft = left + 34f
        val plotW = width - 38f
        val plotH = height - 14f

        val bg = Paint().apply { this.color = Color.WHITE }
        cv.drawRect(plotLeft, top, plotLeft + plotW, top + plotH, bg)
        cv.drawRect(plotLeft, top, plotLeft + plotW, top + plotH, borderPaint)

        val path = Path()
        val fill = Path()
        fill.moveTo(plotLeft, top + plotH)
        for (i in 0 until prof.size) {
            val px = plotLeft + (prof.dist[i] / prof.total * plotW).toFloat()
            val py = top + plotH - ((prof.ele[i] - minE) / range * (plotH - 4f)).toFloat() - 2f
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            fill.lineTo(px, py)
        }
        fill.lineTo(plotLeft + plotW, top + plotH)
        fill.close()

        cv.drawPath(fill, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.argb(40, Color.red(color), Color.green(color), Color.blue(color)) })
        cv.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = 1.4f })

        cv.drawText("%.0fm".format(Locale.US, maxE), left, top + 8f, labelPaint)
        cv.drawText("%.0fm".format(Locale.US, minE), left, top + plotH, labelPaint)
        val distTxt = CoordFormat.distance(prof.total, useKm)
        cv.drawText("0", plotLeft, top + height - 2f, labelPaint)
        cv.drawText(distTxt, plotLeft + plotW - labelPaint.measureText(distTxt), top + height - 2f, labelPaint)
    }
}
