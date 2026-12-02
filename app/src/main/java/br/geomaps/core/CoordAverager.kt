package br.geomaps.core

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Acumulador de média ponderada de coordenadas GPS (Waypoint Averaging).
 * Cada amostra recebe peso w = 1 / max(precisão, 1.0)², reduzindo o impacto de leituras ruidosas.
 */
class CoordAverager {
    data class Sample(
        val lat: Double,
        val lon: Double,
        val ele: Double?,
        val acc: Double?,
        val time: Long,
    )

    data class Snapshot(
        val count: Int,
        val coord: Coord?,
        val rmsMeters: Double?,
        val eleStdMeters: Double?,
        val bestAcc: Double?,
        val lastAcc: Double?,
        val elapsedMs: Long,
    )

    private val samples = ArrayList<Sample>()
    private var startedAt: Long = 0L

    fun reset() {
        samples.clear()
        startedAt = 0L
    }

    fun add(lat: Double, lon: Double, ele: Double?, acc: Double?, time: Long = System.currentTimeMillis()): Snapshot {
        if (startedAt == 0L) startedAt = time
        samples += Sample(lat, lon, ele, acc, time)
        return snapshot(time)
    }

    fun snapshot(now: Long = System.currentTimeMillis()): Snapshot {
        val n = samples.size
        if (n == 0) return Snapshot(0, null, null, null, null, null, 0L)
        var wSum = 0.0
        var latSum = 0.0
        var lonSum = 0.0
        var eleWSum = 0.0
        var eleSum = 0.0
        var bestAcc: Double? = null
        for (s in samples) {
            val a = s.acc?.takeIf { it > 0.0 }
            if (a != null && (bestAcc == null || a < bestAcc)) bestAcc = a
            val w = if (a != null) 1.0 / (max(a, 1.0) * max(a, 1.0)) else 1.0
            wSum += w
            latSum += s.lat * w
            lonSum += s.lon * w
            if (s.ele != null) {
                eleWSum += w
                eleSum += s.ele * w
            }
        }
        val avgLat = latSum / wSum
        val avgLon = lonSum / wSum
        val avgEle = if (eleWSum > 0.0) eleSum / eleWSum else null

        val rms = if (n >= 2) {
            val local = GeoMath.Local(Coord(avgLat, avgLon))
            var sq = 0.0
            for (s in samples) {
                val dx = local.x(Coord(s.lat, s.lon))
                val dy = local.y(Coord(s.lat, s.lon))
                sq += dx * dx + dy * dy
            }
            sqrt(sq / n)
        } else null

        val eles = samples.mapNotNull { it.ele }
        val eleStd = if (eles.size >= 2 && avgEle != null) {
            val sq = eles.sumOf { (it - avgEle) * (it - avgEle) }
            sqrt(sq / eles.size)
        } else null

        val last = samples.last()
        val estAcc = rms ?: bestAcc ?: last.acc
        return Snapshot(
            count = n,
            coord = Coord(avgLat, avgLon, avgEle, now, estAcc),
            rmsMeters = rms,
            eleStdMeters = eleStd,
            bestAcc = bestAcc,
            lastAcc = last.acc,
            elapsedMs = (now - startedAt).coerceAtLeast(0L),
        )
    }
}
