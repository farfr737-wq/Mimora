package com.mimora.app

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor

/**
 * Туман войны. Мир поделён на клетки ~100×100 м. Клетка «открыта», когда телефон
 * побывал в радиусе ~190 м от неё. Открытые клетки сохраняются в files/fog.bin.
 */
object Fog {
    const val LAT_STEP = 0.0009
    private const val REVEAL_R = 190.0
    const val CELL_KM2 = 0.01004

    private val cells = HashSet<Long>()
    private var loaded = false
    private var lonStepV = 0.0

    @Volatile var version = 0
    @Volatile var count = 0
    @Volatile var stars = 0

    private fun prefs(c: Context) = c.getSharedPreferences("mimora", Context.MODE_PRIVATE)

    fun key(ci: Int, cj: Int): Long = (ci.toLong() shl 32) or (cj.toLong() and 0xFFFFFFFFL)

    /** Клетка со звёздочкой-секретом (примерно каждая 50-я). */
    fun isStar(k: Long): Boolean = ((k * -7046029254386353131L) ushr 40) % 50L == 0L

    @Synchronized
    fun load(c: Context) {
        if (loaded) return
        lonStepV = prefs(c).getString("fog_lon", null)?.toDoubleOrNull() ?: 0.0
        val f = File(c.filesDir, "fog.bin")
        if (f.exists()) {
            try {
                val bb = ByteBuffer.wrap(f.readBytes())
                while (bb.remaining() >= 8) {
                    val k = bb.long
                    if (cells.add(k) && isStar(k)) stars++
                }
            } catch (_: Exception) {
            }
        }
        count = cells.size
        loaded = true
    }

    /** Забывает загруженное состояние (после восстановления из резервной копии). */
    @Synchronized
    fun reset() {
        cells.clear()
        loaded = false
        lonStepV = 0.0
        count = 0
        stars = 0
        version++
    }

    fun lonStep(): Double = lonStepV

    fun ci(lat: Double): Int = floor(lat / LAT_STEP).toInt()
    fun cj(lon: Double): Int = if (lonStepV > 0.0) floor(lon / lonStepV).toInt() else 0

    @Synchronized
    fun has(ci: Int, cj: Int): Boolean = cells.contains(key(ci, cj))

    @Synchronized
    fun isRevealed(c: Context, lat: Double, lon: Double): Boolean {
        load(c)
        if (lonStepV <= 0.0) return false
        return cells.contains(key(ci(lat), cj(lon)))
    }

    @Synchronized
    fun snapshot(): LongArray {
        val a = LongArray(cells.size)
        var i = 0
        for (k in cells) a[i++] = k
        return a
    }

    /** Открывает клетки вокруг точки. Возвращает число новых клеток. */
    @Synchronized
    fun reveal(c: Context, lat: Double, lon: Double): Int {
        load(c)
        if (lonStepV <= 0.0) {
            lonStepV = LAT_STEP / cos(Math.toRadians(lat))
            prefs(c).edit().putString("fog_lon", lonStepV.toString()).apply()
        }
        val cosLat = cos(Math.toRadians(lat))
        val mLat = LAT_STEP * 111320.0
        val mLon = lonStepV * 111320.0 * cosLat
        val rows = ceil(REVEAL_R / mLat).toInt() + 1
        val cols = ceil(REVEAL_R / mLon).toInt() + 1
        val ci0 = ci(lat)
        val cj0 = cj(lon)
        val fresh = ArrayList<Long>()
        for (di in -rows..rows) {
            for (dj in -cols..cols) {
                val i = ci0 + di
                val j = cj0 + dj
                val cLat = (i + 0.5) * LAT_STEP
                val cLon = (j + 0.5) * lonStepV
                val dy = (cLat - lat) * 111320.0
                val dx = (cLon - lon) * 111320.0 * cosLat
                if (dx * dx + dy * dy <= REVEAL_R * REVEAL_R) {
                    val k = key(i, j)
                    if (cells.add(k)) {
                        fresh.add(k)
                        if (isStar(k)) stars++
                    }
                }
            }
        }
        if (fresh.isNotEmpty()) {
            try {
                val bb = ByteBuffer.allocate(fresh.size * 8)
                for (k in fresh) bb.putLong(k)
                FileOutputStream(File(c.filesDir, "fog.bin"), true).use { it.write(bb.array()) }
            } catch (_: Exception) {
            }
            count = cells.size
            version++
        }
        return fresh.size
    }

    fun areaKm2(): Double = count * CELL_KM2
}
