package com.mimora.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh

/** Плитки OpenStreetMap с дисковым кэшем. Грузятся только для уже открытых (не в тумане) областей. */
object Tiles {
    private val mem = LruCache<String, Bitmap>(160)
    private val pending = HashSet<String>()
    private val failed = HashMap<String, Long>()
    private val pool = Executors.newFixedThreadPool(3)
    private val lock = Any()

    fun get(ctx: Context, z: Int, x: Int, y: Int, onLoaded: () -> Unit): Bitmap? {
        val key = "$z/$x/$y"
        val hit = mem.get(key)
        if (hit != null) return hit
        synchronized(lock) {
            if (pending.contains(key)) return null
            val f = failed[key]
            if (f != null && System.currentTimeMillis() - f < 20_000L) return null
            pending.add(key)
        }
        val app = ctx.applicationContext
        pool.execute {
            var bmp: Bitmap? = null
            try {
                val file = File(File(app.cacheDir, "tiles"), "${z}_${x}_$y.png")
                if (file.exists()) bmp = BitmapFactory.decodeFile(file.path)
                if (bmp == null) {
                    file.parentFile?.mkdirs()
                    val con = URL("https://tile.openstreetmap.org/$z/$x/$y.png").openConnection() as HttpURLConnection
                    try {
                        con.connectTimeout = 8000
                        con.readTimeout = 8000
                        con.setRequestProperty("User-Agent", "MimoraApp/1.0 (Android widget pets)")
                        if (con.responseCode == 200) {
                            val bytes = con.inputStream.use { it.readBytes() }
                            file.writeBytes(bytes)
                            bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        }
                    } finally {
                        con.disconnect()
                    }
                }
            } catch (_: Exception) {
            }
            synchronized(lock) {
                pending.remove(key)
                if (bmp == null) failed[key] = System.currentTimeMillis()
            }
            val b = bmp
            if (b != null) {
                mem.put(key, b)
                Handler(Looper.getMainLooper()).post { onLoaded() }
            }
        }
        return null
    }
}

/**
 * Карта: плитки OSM + туман войны + места + маршрут. Жесты: сдвиг, щипок, двойной тап — приближение,
 * тап — выбрать точку, долгий тап — выбрать и предложить сохранить.
 */
class MapView(ctx: Context) : View(ctx) {
    companion object {
        const val MIN_ZOOM = 13.0
        const val MAX_ZOOM = 19.0
    }

    var zoom = 16.0
    var cx = 0.5
    var cy = 0.5
    var selLat = Double.NaN
    var selLon = Double.NaN
    var selPlace: Place? = null
    var onPick: ((Double, Double, Place?) -> Unit)? = null
    var onLongPick: ((Double, Double, Place?) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val bgColor = 0xFF263248.toInt()
    private val fogColor = 0xF2080C12.toInt()

    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val clearPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val dst = RectF()
    private val path = Path()

    private var snap = LongArray(0)
    private var snapVer = -1
    private var starCells = LongArray(0)
    private val tileOk = HashMap<String, Long>()

    private var leftN = 0.0
    private var topN = 0.0
    private var wp = 1.0

    private fun nx(lon: Double) = (lon + 180.0) / 360.0
    private fun ny(lat: Double): Double {
        val s = sin(Math.toRadians(lat)).coerceIn(-0.9999, 0.9999)
        return 0.5 - ln((1 + s) / (1 - s)) / (4 * PI)
    }
    private fun lonOf(n: Double) = n * 360.0 - 180.0
    private fun latOf(n: Double) = Math.toDegrees(atan(sinh(PI * (1 - 2 * n))))

    private fun worldPx() = 256.0 * 2.0.pow(zoom)
    private fun px(lon: Double) = ((nx(lon) - leftN) * wp).toFloat()
    private fun py(lat: Double) = ((ny(lat) - topN) * wp).toFloat()

    fun centerOn(lat: Double, lon: Double, z: Double = zoom) {
        zoom = z.coerceIn(MIN_ZOOM, MAX_ZOOM)
        cx = nx(lon)
        cy = ny(lat)
        invalidate()
    }

    fun fitRoute(r: Route) {
        var minLa = 90.0; var maxLa = -90.0; var minLo = 180.0; var maxLo = -180.0
        for (p in r.pts) {
            minLa = min(minLa, p[0]); maxLa = max(maxLa, p[0])
            minLo = min(minLo, p[1]); maxLo = max(maxLo, p[1])
        }
        cx = (nx(minLo) + nx(maxLo)) / 2
        cy = (ny(minLa) + ny(maxLa)) / 2
        if (width > 0 && height > 0) {
            val dx = max(1e-7, nx(maxLo) - nx(minLo))
            val dy = max(1e-7, ny(minLa) - ny(maxLa))
            val zx = ln(width * 0.8 / (dx * 256.0)) / ln(2.0)
            val zy = ln(height * 0.45 / (dy * 256.0)) / ln(2.0)
            zoom = min(zx, zy).coerceIn(MIN_ZOOM, 18.0)
        }
        invalidate()
    }

    fun select(lat: Double, lon: Double, p: Place?) {
        selLat = lat
        selLon = lon
        selPlace = p
        invalidate()
    }

    fun clearSelection() {
        selLat = Double.NaN
        selLon = Double.NaN
        selPlace = null
        invalidate()
    }

    private fun tileRevealed(z: Int, x: Int, y: Int): Boolean {
        val key = "$z/$x/$y"
        val ver = Fog.version
        val cached = tileOk[key]
        if (cached != null && (cached shr 1).toInt() == ver) return (cached and 1L) == 1L
        val ls = Fog.lonStep()
        var ok = false
        if (ls > 0.0) {
            val n = 1 shl z
            val lonL = x.toDouble() / n * 360.0 - 180.0
            val lonR = (x + 1.0) / n * 360.0 - 180.0
            val latT = latOf(y.toDouble() / n)
            val latB = latOf((y + 1.0) / n)
            val ci0 = Fog.ci(latB)
            val ci1 = Fog.ci(latT)
            val cj0 = Fog.cj(lonL)
            val cj1 = Fog.cj(lonR)
            loop@ for (i in ci0..ci1) {
                for (j in cj0..cj1) {
                    if (Fog.has(i, j)) {
                        ok = true
                        break@loop
                    }
                }
            }
        }
        if (tileOk.size > 3000) tileOk.clear()
        tileOk[key] = (ver.toLong() shl 1) or (if (ok) 1L else 0L)
        return ok
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        wp = worldPx()
        leftN = cx - w / 2.0 / wp
        topN = cy - h / 2.0 / wp
        val rightN = cx + w / 2.0 / wp
        val botN = cy + h / 2.0 / wp
        c.drawColor(bgColor)

        // ---- плитки ----
        val tz = floor(zoom).toInt().coerceIn(3, 19)
        val n = 1 shl tz
        val tilePx = (wp / n).toFloat()
        val x0 = floor(leftN * n).toInt()
        val x1 = floor(rightN * n).toInt()
        val y0 = max(0, floor(topN * n).toInt())
        val y1 = min(n - 1, floor(botN * n).toInt())
        for (ty in y0..y1) {
            for (tx in x0..x1) {
                val wx = ((tx % n) + n) % n
                if (!tileRevealed(tz, wx, ty)) continue
                val sx = ((tx.toDouble() / n - leftN) * wp).toFloat()
                val sy = ((ty.toDouble() / n - topN) * wp).toFloat()
                dst.set(sx, sy, sx + tilePx + 0.5f, sy + tilePx + 0.5f)
                val bm = Tiles.get(context, tz, wx, ty) { postInvalidate() }
                if (bm != null) {
                    c.drawBitmap(bm, null, dst, bmpPaint)
                } else {
                    fill.color = 0xFF2E3B55.toInt()
                    c.drawRect(dst, fill)
                }
            }
        }

        drawFog(c, w, h, rightN, botN)
        drawStars(c, w, h)
        drawRoute(c)
        drawPlaces(c, w, h)
        drawSelection(c)
        drawMe(c)
    }

    private fun drawFog(c: Canvas, w: Float, h: Float, rightN: Double, botN: Double) {
        val ls = Fog.lonStep()
        val sc = c.saveLayer(0f, 0f, w, h, null)
        c.drawColor(fogColor)
        if (ls > 0.0) {
            if (snapVer != Fog.version) {
                snap = Fog.snapshot()
                snapVer = Fog.version
                starCells = snap.filter { Fog.isStar(it) }.toLongArray()
            }
            val ciMin = Fog.ci(latOf(botN))
            val ciMax = Fog.ci(latOf(topN))
            val cjMin = Fog.cj(lonOf(leftN))
            val cjMax = Fog.cj(lonOf(rightN))
            if (ciMax - ciMin < 800 && cjMax - cjMin < 800) {
                val rows = ciMax - ciMin + 1
                val cols = cjMax - cjMin + 1
                val ya = FloatArray(rows)
                val yb = FloatArray(rows)
                for (r in 0 until rows) {
                    val ci = ciMin + r
                    ya[r] = py((ci + 1) * Fog.LAT_STEP) - 0.5f
                    yb[r] = py(ci * Fog.LAT_STEP) + 0.5f
                }
                val xa = FloatArray(cols)
                val xb = FloatArray(cols)
                for (q in 0 until cols) {
                    val cj = cjMin + q
                    xa[q] = px(cj * ls) - 0.5f
                    xb[q] = px((cj + 1) * ls) + 0.5f
                }
                for (k in snap) {
                    val ci = (k shr 32).toInt()
                    val cj = k.toInt()
                    if (ci < ciMin || ci > ciMax || cj < cjMin || cj > cjMax) continue
                    c.drawRect(xa[cj - cjMin], ya[ci - ciMin], xb[cj - cjMin], yb[ci - ciMin], clearPaint)
                }
            }
        }
        c.restoreToCount(sc)
    }

    private fun drawStars(c: Canvas, w: Float, h: Float) {
        if (zoom < 14.5 || starCells.isEmpty()) return
        val ls = Fog.lonStep()
        if (ls <= 0.0) return
        text.textSize = 16f * d
        text.color = Color.WHITE
        for (k in starCells) {
            val ci = (k shr 32).toInt()
            val cj = k.toInt()
            val x = px((cj + 0.5) * ls)
            val y = py((ci + 0.5) * Fog.LAT_STEP)
            if (x < -20f || y < -20f || x > w + 20f || y > h + 20f) continue
            c.drawText("⭐", x, y + 6f * d, text)
        }
    }

    private fun drawRoute(c: Canvas) {
        val r = Nav.route ?: return
        path.reset()
        for ((i, p) in r.pts.withIndex()) {
            val x = px(p[1])
            val y = py(p[0])
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        stroke.style = Paint.Style.STROKE
        stroke.color = Color.WHITE
        stroke.strokeWidth = 9f * d
        c.drawPath(path, stroke)
        stroke.color = if (r.straight) 0xFFFFA726.toInt() else 0xFF22B8E8.toInt()
        stroke.strokeWidth = 5.5f * d
        c.drawPath(path, stroke)
        fill.color = Color.WHITE
        for (s in r.man) {
            c.drawCircle(px(s.lon), py(s.lat), 3.5f * d, fill)
        }
        text.textSize = 20f * d
        text.color = Color.WHITE
        c.drawText("🏁", px(r.dest.lon), py(r.dest.lat) - 4f * d, text)
    }

    private fun pin(c: Canvas, x: Float, y: Float, emoji: String, label: String?, selected: Boolean) {
        fill.color = if (selected) 0xFFFFD60A.toInt() else 0xFF1F6FEB.toInt()
        path.reset()
        path.moveTo(x - 7f * d, y - 14f * d)
        path.lineTo(x, y)
        path.lineTo(x + 7f * d, y - 14f * d)
        path.close()
        c.drawPath(path, fill)
        c.drawCircle(x, y - 22f * d, 16f * d, fill)
        fill.color = 0xFF10151C.toInt()
        c.drawCircle(x, y - 22f * d, 13f * d, fill)
        text.color = Color.WHITE
        text.textSize = 17f * d
        c.drawText(emoji, x, y - 16f * d, text)
        if (label != null && zoom >= 15.0) {
            text.textSize = 12f * d
            stroke.style = Paint.Style.STROKE
            stroke.strokeWidth = 3f * d
            stroke.color = 0xFF10151C.toInt()
            val old = text.style
            text.style = Paint.Style.STROKE
            text.strokeWidth = 3f * d
            text.color = 0xFF10151C.toInt()
            c.drawText(label, x, y + 14f * d, text)
            text.style = old
            text.color = Color.WHITE
            c.drawText(label, x, y + 14f * d, text)
        }
    }

    private fun drawPlaces(c: Canvas, w: Float, h: Float) {
        for (p in Places.all(context)) {
            val x = px(p.lon)
            val y = py(p.lat)
            if (x < -40f || y < -60f || x > w + 40f || y > h + 40f) continue
            pin(c, x, y, p.type.emoji, p.title(), selPlace?.id == p.id)
        }
    }

    private fun drawSelection(c: Canvas) {
        if (selLat.isNaN() || selPlace != null) return
        pin(c, px(selLon), py(selLat), "📍", null, true)
    }

    private fun drawMe(c: Canvas) {
        val l = Locator.last ?: return
        val x = px(l.longitude)
        val y = py(l.latitude)
        val mpp = 40075016.686 * kotlin.math.cos(Math.toRadians(l.latitude)) / wp
        val ar = (l.accuracy / mpp).toFloat().coerceIn(6f * d, 120f * d)
        fill.color = 0x331F6FEB
        c.drawCircle(x, y, ar, fill)
        val hd = Locator.heading
        if (!hd.isNaN() && Locator.speed > 0.6f) {
            c.save()
            c.rotate(hd, x, y)
            fill.color = 0xFF1F6FEB.toInt()
            path.reset()
            path.moveTo(x, y - 20f * d)
            path.lineTo(x - 7f * d, y - 7f * d)
            path.lineTo(x + 7f * d, y - 7f * d)
            path.close()
            c.drawPath(path, fill)
            c.restore()
        }
        fill.color = Color.WHITE
        c.drawCircle(x, y, 9f * d, fill)
        fill.color = 0xFF1F6FEB.toInt()
        c.drawCircle(x, y, 6.5f * d, fill)
    }

    // ---------- жесты ----------

    private val scaleDet = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoom = (zoom + ln(detector.scaleFactor.toDouble()) / ln(2.0)).coerceIn(MIN_ZOOM, MAX_ZOOM)
            invalidate()
            return true
        }
    })

    private val gest = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scaleDet.isInProgress) return true
            val s = worldPx()
            cx += dx / s
            cy = (cy + dy / s).coerceIn(0.001, 0.999)
            invalidate()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            pick(e.x, e.y, false)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            pick(e.x, e.y, true)
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            zoom = (zoom + 1.0).coerceIn(MIN_ZOOM, MAX_ZOOM)
            invalidate()
            return true
        }
    })

    private fun pick(x: Float, y: Float, long: Boolean) {
        val s = worldPx()
        val lat = latOf(cy + (y - height / 2.0) / s)
        val lon = lonOf(cx + (x - width / 2.0) / s)
        // свой пересчёт для попадания по маркеру
        val lN = cx - width / 2.0 / s
        val tN = cy - height / 2.0 / s
        var hit: Place? = null
        var best = 30f * d
        for (p in Places.all(context)) {
            val mx = ((nx(p.lon) - lN) * s).toFloat()
            val my = ((ny(p.lat) - tN) * s).toFloat() - 20f * d
            val dd = kotlin.math.hypot(mx - x, my - y)
            if (dd < best) {
                best = dd
                hit = p
            }
        }
        val pl = hit
        if (pl != null) {
            select(pl.lat, pl.lon, pl)
            if (long) onLongPick?.invoke(pl.lat, pl.lon, pl) else onPick?.invoke(pl.lat, pl.lon, pl)
        } else {
            select(lat, lon, null)
            if (long) onLongPick?.invoke(lat, lon, null) else onPick?.invoke(lat, lon, null)
        }
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        scaleDet.onTouchEvent(ev)
        gest.onTouchEvent(ev)
        return true
    }
}
