package com.mimora.app

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object Geo {
    private const val R = 6371000.0

    fun dist(la1: Double, lo1: Double, la2: Double, lo2: Double): Double {
        val p1 = Math.toRadians(la1)
        val p2 = Math.toRadians(la2)
        val dp = p2 - p1
        val dl = Math.toRadians(lo2 - lo1)
        val a = sin(dp / 2).pow(2) + cos(p1) * cos(p2) * sin(dl / 2).pow(2)
        return 2 * R * asin(min(1.0, sqrt(a)))
    }

    /** Азимут 0..360 от точки 1 к точке 2. */
    fun bearing(la1: Double, lo1: Double, la2: Double, lo2: Double): Double {
        val p1 = Math.toRadians(la1)
        val p2 = Math.toRadians(la2)
        val dl = Math.toRadians(lo2 - lo1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /** Разница углов b - a в диапазоне -180..180 (плюс = вправо). */
    fun angleDiff(a: Double, b: Double): Double {
        var d = (b - a) % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return d
    }

    fun compass(brg: Double): String {
        val names = arrayOf("север", "северо-восток", "восток", "юго-восток", "юг", "юго-запад", "запад", "северо-запад")
        return names[(((brg + 22.5) % 360.0) / 45.0).toInt().coerceIn(0, 7)]
    }

    class Snap(val seg: Int, val dist: Double, val along: Double)

    /** Ближайшая точка на ломаной pts (каждая точка [lat, lon]); cum — накопленная длина. */
    fun snap(pts: List<DoubleArray>, cum: DoubleArray, lat: Double, lon: Double): Snap {
        if (pts.size < 2) return Snap(0, dist(lat, lon, pts[0][0], pts[0][1]), 0.0)
        val kx = cos(Math.toRadians(lat)) * 111320.0
        val ky = 110540.0
        var bestD = Double.MAX_VALUE
        var bestSeg = 0
        var bestAlong = 0.0
        for (i in 0 until pts.size - 1) {
            val ax = (pts[i][1] - lon) * kx
            val ay = (pts[i][0] - lat) * ky
            val bx = (pts[i + 1][1] - lon) * kx
            val by = (pts[i + 1][0] - lat) * ky
            val dx = bx - ax
            val dy = by - ay
            val l2 = dx * dx + dy * dy
            var t = if (l2 < 1e-9) 0.0 else (-ax * dx - ay * dy) / l2
            if (t < 0.0) t = 0.0
            if (t > 1.0) t = 1.0
            val px = ax + t * dx
            val py = ay + t * dy
            val d = sqrt(px * px + py * py)
            if (d < bestD) {
                bestD = d
                bestSeg = i
                bestAlong = cum[i] + t * (cum[i + 1] - cum[i])
            }
        }
        return Snap(bestSeg, bestD, bestAlong)
    }

    fun fmtDist(m: Double): String =
        if (m >= 950) "%.1f км".format(m / 1000.0).replace('.', ',') else "${(Math.round(m / 10.0) * 10).toInt()} м"

    @Suppress("unused")
    private val unused = PI
}
