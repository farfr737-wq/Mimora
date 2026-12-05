package com.mimora.app

import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class Step(
    val lat: Double,
    val lon: Double,
    val type: String,
    val mod: String,
    val name: String,
    var idx: Int
)

class Route(
    val pts: List<DoubleArray>,
    val steps: List<Step>,
    val straight: Boolean,
    val dest: Place,
    val fromMe: Boolean
) {
    val cum = DoubleArray(pts.size)
    val man: List<Step>

    init {
        for (i in 1 until pts.size) {
            cum[i] = cum[i - 1] + Geo.dist(pts[i - 1][0], pts[i - 1][1], pts[i][0], pts[i][1])
        }
        man = steps.filter { Nav.speakable(it) }
    }

    val lengthM: Double get() = if (cum.isEmpty()) 0.0 else cum[cum.size - 1]
}

/**
 * Пешеходная навигация. Маршрут берётся с routing.openstreetmap.de (профиль foot, данные OSM).
 * Без интернета Mimora ведёт «по стрелке»: сравнивает твой курс с азимутом на цель.
 */
object Nav {
    @Volatile var route: Route? = null
    @Volatile var remainingM = 0.0
    val active: Boolean get() = route != null

    val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    private var cursor = 0
    private var pre = BooleanArray(0)
    private var nowS = BooleanArray(0)
    private var offCount = 0
    private var closeSaid = false
    private var nearSaid = false
    private var lastDir = ""
    private var lastStraightSay = 0L
    private var lastCat = -1
    private var catCount = 0
    private var lastSaid = -1
    private var lastCatSay = 0L
    private var rerouting = false

    /** Крупная подсказка для баннера на карте. */
    @Volatile var bannerIc: Ic = Ic.ARR_UP
    @Volatile var bannerTitle: String = ""
    @Volatile var bannerSub: String = ""

    private fun setBanner(ic: Ic, title: String, sub: String) {
        bannerIc = ic
        bannerTitle = title
        bannerSub = sub
    }

    private fun icOf(s: Step): Ic = when {
        s.type.contains("roundabout") || s.type.contains("rotary") -> Ic.ARR_UP
        s.mod == "uturn" -> Ic.UTURN
        s.mod.contains("left") -> Ic.TURN_L
        s.mod.contains("right") -> Ic.TURN_R
        else -> Ic.ARR_UP
    }

    private fun cap(t: String) = if (t.isEmpty()) t else t.substring(0, 1).uppercase() + t.substring(1)

    fun notifyChange() {
        for (l in listeners) main.post { l() }
    }

    fun speakable(s: Step): Boolean {
        if (s.type == "depart" || s.type == "arrive") return false
        if (s.type.contains("roundabout") || s.type.contains("rotary")) return true
        return s.mod.isNotEmpty() && s.mod != "straight"
    }

    private fun phrase(s: Step): String {
        if (s.type.contains("roundabout") || s.type.contains("rotary")) return "на круге — по съезду"
        return when (s.mod) {
            "left" -> "налево"
            "right" -> "направо"
            "slight left" -> "чуть левее"
            "slight right" -> "чуть правее"
            "sharp left" -> "резко налево"
            "sharp right" -> "резко направо"
            "uturn" -> "разворот"
            else -> "дальше по дороге"
        }
    }

    private fun dirOf(s: Step): String = when {
        s.mod.contains("left") -> "L"
        s.mod.contains("right") -> "R"
        else -> ""
    }

    private fun instruct(text: String, hint: Int, prio: Int = 2) {
        Engine.say(text, 6500, prio)
        Engine.env.lookHint = hint.toFloat()
        Engine.env.lookHintUntil = System.currentTimeMillis() + 3500
    }

    // ---------- построение маршрута ----------

    fun startTo(
        ctx: Context, dest: Place, fromLat: Double, fromLon: Double, fromMe: Boolean,
        done: ((Boolean) -> Unit)? = null
    ) {
        val app = ctx.applicationContext
        Thread {
            var r: Route? = try {
                fetch(fromLat, fromLon, dest, fromMe)
            } catch (_: Exception) {
                null
            }
            val real = r != null
            if (r == null) r = straight(fromLat, fromLon, dest, fromMe)
            val fin = r
            main.post {
                val min = max(1, (fin.lengthM / 80.0).roundToInt())
                val msg = if (real) {
                    "Идём ${dest.goPhrase()}! ${Geo.fmtDist(fin.lengthM)}, около $min мин"
                } else {
                    "Нет интернета — веду ${dest.goPhrase()} по стрелке"
                }
                apply(fin, msg)
                MimoraService.start(app)
                done?.invoke(real)
            }
        }.start()
    }

    private fun straight(la: Double, lo: Double, dest: Place, fromMe: Boolean) =
        Route(listOf(doubleArrayOf(la, lo), doubleArrayOf(dest.lat, dest.lon)), emptyList(), true, dest, fromMe)

    private fun apply(r: Route, announce: String?) {
        route = r
        cursor = 0
        pre = BooleanArray(r.man.size)
        nowS = BooleanArray(r.man.size)
        offCount = 0
        closeSaid = false
        nearSaid = false
        lastDir = ""
        lastCat = -1
        catCount = 0
        lastSaid = -1
        lastCatSay = 0L
        lastStraightSay = System.currentTimeMillis()
        remainingM = r.lengthM
        Engine.env.pendingPlaceId = null
        setBanner(Ic.ARR_UP, "Идём ${r.dest.goPhrase()}", "Осталось ${Geo.fmtDist(r.lengthM)}")
        if (announce != null) Engine.say(announce, 7000, 2)
        notifyChange()
    }

    fun stop(speak: Boolean) {
        if (route == null) return
        route = null
        rerouting = false
        if (speak) Engine.say("Маршрут отменён", 3500, 2)
        notifyChange()
    }

    private fun fetch(fromLat: Double, fromLon: Double, dest: Place, fromMe: Boolean): Route? {
        val url = URL(
            "https://routing.openstreetmap.de/routed-foot/route/v1/foot/" +
                "$fromLon,$fromLat;${dest.lon},${dest.lat}?overview=full&geometries=geojson&steps=true"
        )
        val con = url.openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 8000
            con.readTimeout = 12000
            con.setRequestProperty("User-Agent", "MimoraApp/1.0 (Android widget pets)")
            if (con.responseCode != 200) return null
            val txt = con.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(txt)
            if (root.optString("code") != "Ok") return null
            val rt = root.getJSONArray("routes").getJSONObject(0)
            val coords = rt.getJSONObject("geometry").getJSONArray("coordinates")
            val pts = ArrayList<DoubleArray>()
            for (i in 0 until coords.length()) {
                val p = coords.getJSONArray(i)
                pts.add(doubleArrayOf(p.getDouble(1), p.getDouble(0)))
            }
            if (pts.size < 2) return null
            val steps = ArrayList<Step>()
            val legs = rt.getJSONArray("legs")
            var last = 0
            for (li in 0 until legs.length()) {
                val st = legs.getJSONObject(li).getJSONArray("steps")
                for (si in 0 until st.length()) {
                    val s = st.getJSONObject(si)
                    val m = s.getJSONObject("maneuver")
                    val loc = m.getJSONArray("location")
                    val la = loc.getDouble(1)
                    val lo = loc.getDouble(0)
                    var bi = last
                    var bd = Double.MAX_VALUE
                    for (k in last until pts.size) {
                        val d = Geo.dist(la, lo, pts[k][0], pts[k][1])
                        if (d < bd) {
                            bd = d
                            bi = k
                        }
                        if (d < 1.0) break
                    }
                    last = bi
                    steps.add(Step(la, lo, m.optString("type"), m.optString("modifier"), s.optString("name"), bi))
                }
            }
            return Route(pts, steps, false, dest, fromMe)
        } finally {
            con.disconnect()
        }
    }

    // ---------- ведение по маршруту ----------

    fun onFix(ctx: Context, loc: Location) {
        val r = route ?: return
        val now = System.currentTimeMillis()
        val toDest = Geo.dist(loc.latitude, loc.longitude, r.dest.lat, r.dest.lon)
        if (toDest <= 35.0) {
            arrive(r)
            return
        }
        if (r.straight) {
            straightGuide(r, loc, toDest, now)
            return
        }
        val s = Geo.snap(r.pts, r.cum, loc.latitude, loc.longitude)
        remainingM = max(0.0, r.lengthM - s.along)

        if (s.dist > 65.0 && loc.accuracy < 60f) offCount++ else if (s.dist < 40.0) offCount = 0
        if (offCount >= 3 && r.fromMe && !rerouting) {
            reroute(ctx, r, loc)
            return
        }

        if (cursor < r.man.size) {
            val st = r.man[cursor]
            val dm = r.cum[st.idx] - s.along
            if (dm < -25.0) {
                cursor++
            } else if (dm <= 38.0 && !nowS[cursor]) {
                nowS[cursor] = true
                pre[cursor] = true
                val d = dirOf(st)
                val text = when {
                    d.isNotEmpty() && d == lastDir -> "Опять ${phrase(st)}!"
                    else -> "Теперь ${phrase(st)}!"
                }
                lastDir = d
                instruct(text, if (d == "L") -1 else if (d == "R") 1 else 0)
            } else if (dm <= 170.0 && dm > 60.0 && !pre[cursor]) {
                pre[cursor] = true
                instruct("Через ${(dm / 10.0).roundToInt() * 10} м ${phrase(st)}", 0, 1)
            }
        }

        if (cursor < r.man.size) {
            val st = r.man[cursor]
            val dm = max(0.0, r.cum[st.idx] - s.along)
            val nm = if (st.name.isNotBlank()) " · ${st.name}" else ""
            setBanner(icOf(st), cap(phrase(st)), "через ${Geo.fmtDist(dm)}$nm")
        } else {
            setBanner(Ic.ARR_UP, "Идём прямо", "до цели ${Geo.fmtDist(remainingM)}")
        }

        if (remainingM < 140.0 && !closeSaid) {
            closeSaid = true
            Engine.say("Уже близко!", 4500, 2)
        } else if (remainingM < 60.0 && !nearSaid) {
            nearSaid = true
            Engine.say("Почти пришли!", 4000, 2)
        } else if (now - lastStraightSay > 70_000L) {
            val nextFar = cursor >= r.man.size || r.cum[r.man[cursor].idx] - s.along > 250.0
            if (nextFar) {
                lastStraightSay = now
                Engine.say("Идём дальше, осталось ${Geo.fmtDist(remainingM)}", 4500, 1)
            }
        }
    }

    private fun straightGuide(r: Route, loc: Location, toDest: Double, now: Long) {
        remainingM = toDest
        if (toDest < 140.0 && !closeSaid) {
            closeSaid = true
            Engine.say("Уже близко!", 4500, 2)
            return
        }
        val brg = Geo.bearing(loc.latitude, loc.longitude, r.dest.lat, r.dest.lon)
        val hd = Locator.heading
        if (hd.isNaN()) {
            setBanner(Ic.COMPASS, "Цель на ${Geo.compass(brg)}", "до цели ${Geo.fmtDist(toDest)}")
            if (now - lastCatSay > 20_000L) {
                lastCatSay = now
                Engine.say("Нам на ${Geo.compass(brg)}, ${Geo.fmtDist(toDest)}", 5000, 1)
            }
            return
        }
        val rel = Geo.angleDiff(hd.toDouble(), brg)
        val cat = when {
            abs(rel) < 30.0 -> 0
            abs(rel) > 150.0 -> 3
            rel > 0 -> 1
            else -> 2
        }
        when (cat) {
            0 -> setBanner(Ic.ARR_UP, "Прямо", "до цели ${Geo.fmtDist(toDest)}")
            1 -> setBanner(Ic.TURN_R, "Направо", "до цели ${Geo.fmtDist(toDest)}")
            2 -> setBanner(Ic.TURN_L, "Налево", "до цели ${Geo.fmtDist(toDest)}")
            else -> setBanner(Ic.UTURN, "Разворот", "до цели ${Geo.fmtDist(toDest)}")
        }
        if (cat == lastCat) catCount++ else {
            lastCat = cat
            catCount = 1
        }
        if (catCount >= 2 && (cat != lastSaid || now - lastCatSay > 40_000L)) {
            val repeat = cat == lastSaid
            lastSaid = cat
            lastCatSay = now
            when (cat) {
                0 -> instruct("Всё верно, иди прямо", 0, 1)
                1 -> instruct(if (repeat) "Опять направо!" else "Теперь направо!", 1)
                2 -> instruct(if (repeat) "Опять налево!" else "Теперь налево!", -1)
                else -> instruct("Развернись, нам в другую сторону", 0)
            }
        }
    }

    private fun reroute(ctx: Context, r: Route, loc: Location) {
        rerouting = true
        offCount = 0
        Engine.say("Ой, свернули. Считаю заново…", 4000, 2)
        val la = loc.latitude
        val lo = loc.longitude
        val dest = r.dest
        Thread {
            val nr: Route? = try {
                fetch(la, lo, dest, true)
            } catch (_: Exception) {
                null
            }
            main.post {
                rerouting = false
                val cur = route
                if (cur != null && cur.dest.id == dest.id) apply(nr ?: straight(la, lo, dest, true), null)
            }
        }.start()
    }

    private fun arrive(r: Route) {
        route = null
        rerouting = false
        val now = System.currentTimeMillis()
        Engine.say("Пришли! ${r.dest.title()} — мы на месте!", 7000, 3)
        Engine.env.happyUntil = now + 6000
        Engine.env.loveUntil = now + 3000
        notifyChange()
    }
}
