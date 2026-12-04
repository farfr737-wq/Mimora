package com.mimora.app

import android.content.Context
import android.location.Location
import java.util.Calendar
import kotlin.math.abs

/** Общее состояние позиции: последняя точка, курс, скорость. */
object Locator {
    @Volatile var last: Location? = null
    @Volatile var heading = Float.NaN
    @Volatile var speed = 0f
    @Volatile var mapVisible = false

    fun wantFast(): Boolean = mapVisible || Nav.active

    fun update(l: Location) {
        val p = last
        if (p != null) {
            if (l.time < p.time) return
            val dt = (l.time - p.time) / 1000f
            val d = p.distanceTo(l)
            if (dt > 0.5f) {
                var sp = if (l.hasSpeed()) l.speed else d / dt
                if (sp > 15f) sp = 15f
                speed = speed * 0.4f + sp * 0.6f
                if (d >= 8f) heading = (p.bearingTo(l) + 360f) % 360f
            }
        }
        last = l
    }

    fun isMoving(now: Long): Boolean {
        val l = last ?: return false
        return now - l.time < 90_000L && speed > 0.8f
    }
}

/**
 * Логика мест: прибытие, «о, идём в школу?» по направлению движения и по времени суток.
 */
object PlaceBrain {
    private val inside = HashSet<String>()
    private var initialized = false
    private val asked = HashMap<String, Long>()
    private var lastPredict = 0L
    private var lastNudge = 0L

    fun onFix(ctx: Context, loc: Location) {
        if (loc.accuracy > 110f) return
        val now = System.currentTimeMillis()
        val places = Places.all(ctx)
        val first = !initialized
        initialized = true
        for (p in places) {
            val d = Geo.dist(loc.latitude, loc.longitude, p.lat, p.lon)
            val isIn = inside.contains(p.id)
            if (!isIn && d <= p.radius) {
                inside.add(p.id)
                if (!first) arrive(ctx, p)
            } else if (isIn && d > p.radius * 1.4) {
                inside.remove(p.id)
                leave(p)
            }
        }
        val ids = places.map { it.id }.toSet()
        inside.retainAll(ids)
        predict(ctx, loc, places, now)
    }

    private fun arrive(ctx: Context, p: Place) {
        val firstTime = p.visits == 0
        Places.markVisit(ctx, p)
        val navHere = Nav.route?.dest?.id == p.id
        val now = System.currentTimeMillis()
        Engine.env.happyUntil = now + 5000
        if (navHere) return
        val text = when (p.type) {
            PType.HOME -> "Дом, милый дом!"
            PType.SCHOOL -> "Мы в школе! Удачи на уроках!"
            PType.WORK -> "Мы на работе… бодрее!"
            PType.SHOP -> "Магазин! Что берём?"
            PType.MALL -> "О, ТЦ! Погуляем?"
            PType.PARK -> "Парк! Обожаю гулять!"
            PType.FRIEND -> "Привет, друг!"
            PType.OTHER -> "Мы на месте: ${p.title()}"
        }
        Engine.say(if (firstTime && p.type != PType.HOME) "$text Новое место!" else text, 6500, 2)
    }

    private fun leave(p: Place) {
        if (p.type == PType.HOME && !Nav.active) Engine.say("Пока, дом! Куда идём?", 4500, 1)
    }

    /** Идём в сторону сохранённого места — спросим, не туда ли. */
    private fun predict(ctx: Context, loc: Location, places: List<Place>, now: Long) {
        if (Nav.active || !Engine.env.moving) return
        val hd = Locator.heading
        if (hd.isNaN()) return
        if (now - lastPredict < 60_000L) return
        var best: Place? = null
        var bestAng = 999.0
        for (p in places) {
            if (inside.contains(p.id)) continue
            if (now - (asked[p.id] ?: 0L) < 25 * 60_000L) continue
            val d = Geo.dist(loc.latitude, loc.longitude, p.lat, p.lon)
            if (d < 150.0 || d > 6000.0) continue
            val ang = abs(Geo.angleDiff(hd.toDouble(), Geo.bearing(loc.latitude, loc.longitude, p.lat, p.lon)))
            if (ang < 28.0 && ang < bestAng) {
                best = p
                bestAng = ang
            }
        }
        if (best != null) {
            lastPredict = now
            asked[best.id] = now
            Engine.ask(best, "О, идём ${best.goPhrase()}?")
        }
    }

    /** Подсказки по времени: пора в школу, заглянуть в магазин и т.п. */
    fun timeNudge(ctx: Context) {
        val now = System.currentTimeMillis()
        if (now - lastNudge < 5 * 60_000L) return
        lastNudge = now
        if (Nav.active || Engine.env.moving) return
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val doy = cal.get(Calendar.DAY_OF_YEAR).toLong()
        val weekday = dow in Calendar.MONDAY..Calendar.FRIDAY
        val weekend = !weekday
        for (p in Places.all(ctx)) {
            if (inside.contains(p.id)) continue
            val text: String? = when (p.type) {
                PType.SCHOOL -> if (weekday && hour in 6..7) "Пора в школу, не опоздай!" else null
                PType.WORK -> if (weekday && hour in 7..8) "Пора на работу!" else null
                PType.SHOP -> if (hour in 16..19) "Может, заглянем в магазин?" else null
                PType.MALL -> if (weekend && hour in 11..17) "Выходной! Может, в ТЦ?" else null
                PType.PARK -> if (hour in 17..19) "Погуляем в парке?" else null
                else -> null
            }
            if (text == null) continue
            val key = "day:${p.id}"
            if (asked[key] == doy) continue
            asked[key] = doy
            Engine.ask(p, text)
            return
        }
    }
}
