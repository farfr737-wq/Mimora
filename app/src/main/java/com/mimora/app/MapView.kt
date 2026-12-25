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
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh

/** Плитки OpenStreetMap с дисковым кэшем. Грузятся по мере просмотра карты. */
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
 * Карта: плитки OSM (открыта вся) + звёзды рядом + места + найденные точки + маршрут. Жесты: сдвиг, щипок, двойной тап — приближение,
 * тап — выбрать точку, долгий тап — выбрать и предложить сохранить.
 */
class MapView(ctx: Context) : View(ctx) {
    companion object {
        const val MIN_ZOOM = 5.0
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
    var hits: List<Hit> = emptyList()
        set(v) {
            field = v
            invalidate()
        }
    var selHit: Hit? = null
    var onHitPick: ((Hit) -> Unit)? = null

    fun centerLat(): Double = latOf(cy)
    fun centerLon(): Double = lonOf(cx)

    /** Показать все точки в кадре. */
    fun fitPoints(pts: List<Hit>) {
        if (pts.isEmpty()) return
        var minLa = 90.0; var maxLa = -90.0; var minLo = 180.0; var maxLo = -180.0
        for (p in pts) {
            minLa = min(minLa, p.lat); maxLa = max(maxLa, p.lat)
            minLo = min(minLo, p.lon); maxLo = max(maxLo, p.lon)
        }
        val tcx = (nx(minLo) + nx(maxLo)) / 2
        val tcy = (ny(minLa) + ny(maxLa)) / 2
        setFollow(false)
        if (width > 0 && height > 0) {
            val dx = max(1e-7, nx(maxLo) - nx(minLo))
            val dy = max(1e-7, ny(minLa) - ny(maxLa))
            val zx = ln(width * 0.7 / (dx * 256.0)) / ln(2.0)
            val zy = ln(height * 0.4 / (dy * 256.0)) / ln(2.0)
            zoomTgt = min(zx, zy).coerceIn(12.0, 17.0)
            flyCx = tcx
            flyCy = tcy
        } else {
            cx = tcx
            cy = tcy
        }
        invalidate()
    }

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
    private var starLat = 0.0
    private var starLon = 0.0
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

    // ---------- камера: слежение и плавные перелёты ----------

    /** Камера следует за мной. Любой сдвиг карты пальцем ставит слежение на паузу. */
    var following = false
        private set
    var onFollowChange: ((Boolean) -> Unit)? = null

    /** Во время маршрута слежение само возвращается через 15 с без касаний. */
    var autoResume = false

    /** Пока открыта карточка выбранного места, автовозврат не мешает смотреть карту. */
    var resumeBlocked = false

    private var lastTouch = 0L
    private var meLat = Double.NaN
    private var meLon = Double.NaN
    private var flyCx = Double.NaN
    private var flyCy = Double.NaN
    private var zoomTgt = Double.NaN
    private var lastFrame = 0L

    private fun setFollow(v: Boolean) {
        if (following != v) {
            following = v
            onFollowChange?.invoke(v)
        }
    }

    fun startFollow(z: Double = 17.0) {
        val l = Locator.last ?: return
        if (meLat.isNaN()) {
            meLat = l.latitude
            meLon = l.longitude
        }
        flyCx = Double.NaN
        zoomTgt = if (zoom < 15.8 || zoom > 18.6) z else Double.NaN
        setFollow(true)
        invalidate()
    }

    fun stopFollow() = setFollow(false)

    fun flyTo(lat: Double, lon: Double, z: Double = zoom) {
        setFollow(false)
        flyCx = nx(lon)
        flyCy = ny(lat)
        zoomTgt = z.coerceIn(MIN_ZOOM, MAX_ZOOM)
        invalidate()
    }

    /** Возвращает true, если нужен следующий кадр анимации. */
    private fun stepCamera(): Boolean {
        val nowN = System.nanoTime()
        val dt = if (lastFrame == 0L) 0.016 else ((nowN - lastFrame) / 1e9).coerceIn(0.0, 0.1)
        lastFrame = nowN
        var busy = false
        val l = Locator.last
        if (l != null) {
            if (meLat.isNaN()) {
                meLat = l.latitude
                meLon = l.longitude
            } else {
                val k = 1.0 - exp(-dt * 3.5)
                meLat += (l.latitude - meLat) * k
                meLon += (l.longitude - meLon) * k
                if (abs(l.latitude - meLat) * 111000.0 > 0.4 || abs(l.longitude - meLon) * 70000.0 > 0.4) busy = true
            }
            if (!following && autoResume && !resumeBlocked && lastTouch > 0L &&
                System.currentTimeMillis() - lastTouch > 15_000L
            ) startFollow()
        }
        if (!zoomTgt.isNaN()) {
            zoom += (zoomTgt - zoom) * (1.0 - exp(-dt * 6.0))
            if (abs(zoomTgt - zoom) < 0.01) {
                zoom = zoomTgt
                zoomTgt = Double.NaN
            } else {
                busy = true
            }
        }
        if (following && !meLat.isNaN()) {
            val wpNow = worldPx()
            val off = if (Nav.active) height * 0.14 / wpNow else 0.0
            val kc = 1.0 - exp(-dt * 5.0)
            cx += (nx(meLon) - cx) * kc
            cy += (ny(meLat) - off - cy) * kc
            busy = true
        } else if (!flyCx.isNaN()) {
            val kc = 1.0 - exp(-dt * 6.0)
            cx += (flyCx - cx) * kc
            cy += (flyCy - cy) * kc
            if (abs(flyCx - cx) * worldPx() < 0.6 && abs(flyCy - cy) * worldPx() < 0.6) {
                cx = flyCx
                cy = flyCy
                flyCx = Double.NaN
                flyCy = Double.NaN
            } else {
                busy = true
            }
        }
        return busy
    }

    fun fitRoute(r: Route) {
        var minLa = 90.0; var maxLa = -90.0; var minLo = 180.0; var maxLo = -180.0
        for (p in r.pts) {
            minLa = min(minLa, p[0]); maxLa = max(maxLa, p[0])
            minLo = min(minLo, p[1]); maxLo = max(maxLo, p[1])
        }
        val tcx = (nx(minLo) + nx(maxLo)) / 2
        val tcy = (ny(minLa) + ny(maxLa)) / 2
        setFollow(false)
        if (width > 0 && height > 0) {
            val dx = max(1e-7, nx(maxLo) - nx(minLo))
            val dy = max(1e-7, ny(minLa) - ny(maxLa))
            val zx = ln(width * 0.8 / (dx * 256.0)) / ln(2.0)
            val zy = ln(height * 0.45 / (dy * 256.0)) / ln(2.0)
            zoomTgt = min(zx, zy).coerceIn(MIN_ZOOM, 18.0)
            flyCx = tcx
            flyCy = tcy
        } else {
            cx = tcx
            cy = tcy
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
        selHit = null
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val busy = stepCamera()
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

        drawStars(c, w, h)
        drawHits(c)
        drawRoute(c)
        drawPlaces(c, w, h)
        drawSelection(c)
        drawMe(c)
        if (busy) postInvalidateOnAnimation()
    }

    /** Звёзды показываются только рядом с тобой (~1 км); подойди на 190 м, и звезда твоя. */
    private fun refreshNearStars() {
        val me = Locator.last ?: return
        val ls = Fog.lonStep()
        if (ls <= 0.0) return
        val moved = kotlin.math.abs(me.latitude - starLat) + kotlin.math.abs(me.longitude - starLon)
        if (snapVer == Fog.version && moved < 0.0006) return
        snapVer = Fog.version
        starLat = me.latitude
        starLon = me.longitude
        val ci0 = Fog.ci(me.latitude)
        val cj0 = Fog.cj(me.longitude)
        val out = ArrayList<Long>()
        for (i in ci0 - 11..ci0 + 11) {
            for (j in cj0 - 11..cj0 + 11) {
                val k = Fog.key(i, j)
                if (Fog.isStar(k) && !Fog.has(i, j)) out.add(k)
            }
        }
        starCells = out.toLongArray()
    }

    private fun drawStars(c: Canvas, w: Float, h: Float) {
        if (zoom < 14.0) return
        refreshNearStars()
        if (starCells.isEmpty()) return
        val ls = Fog.lonStep()
        if (ls <= 0.0) return
        for (k in starCells) {
            val ci = (k shr 32).toInt()
            val cj = k.toInt()
            val x = px((cj + 0.5) * ls)
            val y = py((ci + 0.5) * Fog.LAT_STEP)
            if (x < -20f || y < -20f || x > w + 20f || y > h + 20f) continue
            fill.color = 0x33FFD60A
            c.drawCircle(x, y, 13f * d, fill)
            Icons.draw(c, Ic.STAR, x, y, 17f * d, 0xFFFFC107.toInt())
        }
    }

    private fun drawHits(c: Canvas) {
        val sel = selHit
        for (hh in hits) {
            val x = px(hh.lon)
            val y = py(hh.lat)
            if (x < -40f || y < -60f || x > width + 40f || y > height + 40f) continue
            if (hh === sel) continue
            pin(c, x, y, hh.cat.ic, if (zoom >= 15.5) hh.name else null, false, 0xFFE8590C.toInt())
        }
        if (sel != null) {
            pin(c, px(sel.lon), py(sel.lat), sel.cat.ic, sel.name, true)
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
        val fx = px(r.dest.lon)
        val fy = py(r.dest.lat)
        path.reset()
        path.moveTo(fx - 6f * d, fy - 12f * d)
        path.lineTo(fx, fy)
        path.lineTo(fx + 6f * d, fy - 12f * d)
        path.close()
        fill.color = 0xFF22B8E8.toInt()
        c.drawPath(path, fill)
        c.drawCircle(fx, fy - 20f * d, 15f * d, fill)
        stroke.style = Paint.Style.STROKE
        stroke.color = Color.WHITE
        stroke.strokeWidth = 2.5f * d
        c.drawCircle(fx, fy - 20f * d, 15f * d, stroke)
        Icons.draw(c, Ic.FLAG, fx, fy - 20f * d, 17f * d, Color.WHITE)
    }

    private fun pin(c: Canvas, x: Float, y: Float, ic: Ic?, label: String?, selected: Boolean, base: Int = 0xFF1F6FEB.toInt()) {
        fill.color = if (selected) 0xFFFFD60A.toInt() else base
        path.reset()
        path.moveTo(x - 7f * d, y - 14f * d)
        path.lineTo(x, y)
        path.lineTo(x + 7f * d, y - 14f * d)
        path.close()
        c.drawPath(path, fill)
        c.drawCircle(x, y - 22f * d, 16f * d, fill)
        fill.color = 0xFF10151C.toInt()
        c.drawCircle(x, y - 22f * d, 13f * d, fill)
        if (ic != null) {
            Icons.draw(c, ic, x, y - 22f * d, 18f * d, if (selected) 0xFFFFD60A.toInt() else Color.WHITE)
        } else {
            fill.color = 0xFFFFD60A.toInt()
            c.drawCircle(x, y - 22f * d, 5f * d, fill)
        }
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
            pin(c, x, y, p.type.ic, p.title(), selPlace?.id == p.id)
        }
    }

    private fun drawSelection(c: Canvas) {
        if (selLat.isNaN() || selPlace != null || selHit != null) return
        pin(c, px(selLon), py(selLat), null, null, true)
    }

    private fun drawMe(c: Canvas) {
        val l = Locator.last ?: return
        val x = px(if (meLon.isNaN()) l.longitude else meLon)
        val y = py(if (meLat.isNaN()) l.latitude else meLat)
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
            zoomTgt = Double.NaN
            lastTouch = System.currentTimeMillis()
            zoom = (zoom + ln(detector.scaleFactor.toDouble()) / ln(2.0)).coerceIn(MIN_ZOOM, MAX_ZOOM)
            invalidate()
            return true
        }
    })

    private val gest = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            lastTouch = System.currentTimeMillis()
            flyCx = Double.NaN
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scaleDet.isInProgress) return true
            setFollow(false)
            flyCx = Double.NaN
            zoomTgt = Double.NaN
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
            zoomTgt = (zoom + 1.0).coerceIn(MIN_ZOOM, MAX_ZOOM)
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
        var bh: Hit? = null
        var bd = 30f * d
        for (hh in hits) {
            val mx = ((nx(hh.lon) - lN) * s).toFloat()
            val my = ((ny(hh.lat) - tN) * s).toFloat() - 20f * d
            val dd = kotlin.math.hypot(mx - x, my - y)
            if (dd < bd) {
                bd = dd
                bh = hh
            }
        }
        val hh0 = bh
        if (hh0 != null && !long) {
            selHit = hh0
            select(hh0.lat, hh0.lon, null)
            onHitPick?.invoke(hh0)
            return
        }
        selHit = null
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
