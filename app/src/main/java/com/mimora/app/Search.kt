package com.mimora.app

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Найденная на карте точка. */
class Hit(val name: String, val lat: Double, val lon: Double, val cat: SCat, val dist: Double)

/** Категории поиска: подпись, иконка, тип места при сохранении и фильтры OSM. */
enum class SCat(val label: String, val ic: Ic, val ptype: PType, val filters: List<String>) {
    SHOPS("Магазины", Ic.CART, PType.SHOP, listOf("shop~\"^(supermarket|convenience|general|grocery|greengrocer|department_store|variety_store|clothes|kiosk)$\"")),
    MALLS("ТЦ", Ic.MALL, PType.MALL, listOf("shop=mall")),
    SCHOOLS("Школы", Ic.SCHOOL, PType.SCHOOL, listOf("amenity=school")),
    UNI("Вузы и колледжи", Ic.SCHOOL, PType.SCHOOL, listOf("amenity~\"^(college|university)$\"")),
    PHARMACY("Аптеки", Ic.MED, PType.OTHER, listOf("amenity=pharmacy")),
    HOSPITAL("Больницы", Ic.MED, PType.OTHER, listOf("amenity~\"^(hospital|clinic|doctors)$\"")),
    CAFE("Кафе", Ic.COFFEE, PType.OTHER, listOf("amenity~\"^(cafe|restaurant|fast_food)$\"")),
    PARKS("Парки", Ic.TREE, PType.PARK, listOf("leisure~\"^(park|garden)$\"")),
    BUS("Остановки", Ic.BUS, PType.OTHER, listOf("highway=bus_stop")),
    BANK("Банки", Ic.WORK, PType.OTHER, listOf("amenity~\"^(bank|atm)$\"")),
    ANY("Поиск", Ic.SEARCH, PType.OTHER, emptyList())
}

object PlaceSearch {
    private const val UA = "MimoraApp/1.0 (Android widget pets)"
    private val main = Handler(Looper.getMainLooper())

    private fun get(u: String): String? {
        val con = URL(u).openConnection() as HttpURLConnection
        return try {
            con.connectTimeout = 8000
            con.readTimeout = 20000
            con.setRequestProperty("User-Agent", UA)
            if (con.responseCode != 200) null else con.inputStream.bufferedReader().use { it.readText() }
        } finally {
            con.disconnect()
        }
    }

    /** Категория вокруг точки. [done] вызывается в главном потоке; null = нет сети/ошибка. */
    fun byCategory(cat: SCat, lat: Double, lon: Double, radius: Int = 4000, done: (List<Hit>?) -> Unit) {
        Thread {
            var res: List<Hit>? = null
            try {
                val sb = StringBuilder("[out:json][timeout:20];(")
                for (f in cat.filters) sb.append("nwr[$f](around:$radius,$lat,$lon);")
                sb.append(");out center 60;")
                val q = URLEncoder.encode(sb.toString(), "UTF-8")
                var txt: String? = null
                for (host in listOf("https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter")) {
                    try {
                        txt = get("$host?data=$q")
                    } catch (_: Exception) {
                    }
                    if (txt != null) break
                }
                if (txt != null) res = parseOverpass(txt, cat, lat, lon)
            } catch (_: Exception) {
            }
            main.post { done(res) }
        }.start()
    }

    private fun parseOverpass(txt: String, cat: SCat, lat: Double, lon: Double): List<Hit> {
        val arr: JSONArray = JSONObject(txt).optJSONArray("elements") ?: return emptyList()
        val out = ArrayList<Hit>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val tags = o.optJSONObject("tags") ?: continue
            var la = o.optDouble("lat", Double.NaN)
            var lo = o.optDouble("lon", Double.NaN)
            val ce = o.optJSONObject("center")
            if (ce != null) {
                la = ce.optDouble("lat", Double.NaN)
                lo = ce.optDouble("lon", Double.NaN)
            }
            if (la.isNaN() || lo.isNaN()) continue
            var name = tags.optString("name:ru", "").ifBlank { tags.optString("name", "") }
                .ifBlank { tags.optString("brand", "") }.ifBlank { tags.optString("operator", "") }
            if (name.isBlank()) {
                if (cat != SCat.BUS && cat != SCat.BANK) continue
                name = cat.label.dropLast(1)
            }
            val key = name + "|" + (la * 2000).toLong() + "|" + (lo * 2000).toLong()
            if (!seen.add(key)) continue
            out.add(Hit(name, la, lo, cat, Geo.dist(lat, lon, la, lo)))
        }
        out.sortBy { it.dist }
        return out.take(40)
    }

    /** Поиск по названию (Nominatim) рядом с центром карты. */
    fun byName(q: String, lat: Double, lon: Double, done: (List<Hit>?) -> Unit) {
        Thread {
            var res: List<Hit>? = null
            try {
                val d = 0.3
                val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=15&accept-language=ru" +
                    "&viewbox=${lon - d},${lat + d},${lon + d},${lat - d}&q=" + URLEncoder.encode(q, "UTF-8")
                val txt = get(url)
                if (txt != null) {
                    val arr = JSONArray(txt)
                    val out = ArrayList<Hit>()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val la = o.optString("lat").toDoubleOrNull() ?: continue
                        val lo = o.optString("lon").toDoubleOrNull() ?: continue
                        val nm = o.optString("name", "").ifBlank { o.optString("display_name", "").substringBefore(",") }
                        out.add(Hit(nm.ifBlank { q }, la, lo, SCat.ANY, Geo.dist(lat, lon, la, lo)))
                    }
                    out.sortBy { it.dist }
                    res = out
                }
            } catch (_: Exception) {
            }
            main.post { done(res) }
        }.start()
    }
}
