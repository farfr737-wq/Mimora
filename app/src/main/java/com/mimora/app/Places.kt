package com.mimora.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class PType(val label: String, val ic: Ic, val go: String) {
    HOME("Дом", Ic.HOME, "домой"),
    SCHOOL("Школа", Ic.SCHOOL, "в школу"),
    WORK("Работа", Ic.WORK, "на работу"),
    SHOP("Магазин", Ic.CART, "в магазин"),
    MALL("ТЦ", Ic.MALL, "в ТЦ"),
    PARK("Парк", Ic.TREE, "в парк"),
    FRIEND("Друг", Ic.PERSON, "к другу"),
    OTHER("Место", Ic.PIN, "туда")
}

class Place(
    val id: String,
    val name: String,
    val type: PType,
    val lat: Double,
    val lon: Double,
    val radius: Float = 90f,
    var visits: Int = 0,
    var lastVisit: Long = 0L
) {
    fun title(): String = name.ifBlank { type.label }

    /** «домой», «в школу», «в «Школа №5»» и т.п. */
    fun goPhrase(): String = when {
        type == PType.HOME -> "домой"
        name.isBlank() || name.equals(type.label, ignoreCase = true) -> type.go
        else -> {
            val pre = when (type) {
                PType.WORK -> "на"
                PType.FRIEND -> "к"
                else -> "в"
            }
            "$pre «$name»"
        }
    }
}

object Places {
    private var cache: MutableList<Place>? = null

    private fun prefs(c: Context) = c.getSharedPreferences("mimora", Context.MODE_PRIVATE)

    @Synchronized
    private fun stored(c: Context): MutableList<Place> {
        cache?.let { return it }
        val out = ArrayList<Place>()
        val raw = prefs(c).getString("places", null)
        if (raw != null) {
            try {
                val a = JSONArray(raw)
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    out.add(
                        Place(
                            o.getString("id"), o.getString("name"),
                            try { PType.valueOf(o.getString("type")) } catch (_: Exception) { PType.OTHER },
                            o.getDouble("lat"), o.getDouble("lon"),
                            o.optDouble("r", 90.0).toFloat(),
                            o.optInt("v", 0), o.optLong("t", 0L)
                        )
                    )
                }
            } catch (_: Exception) {
            }
        }
        cache = out
        return out
    }

    @Synchronized
    private fun save(c: Context) {
        val a = JSONArray()
        for (p in stored(c)) {
            a.put(
                JSONObject().put("id", p.id).put("name", p.name).put("type", p.type.name)
                    .put("lat", p.lat).put("lon", p.lon).put("r", p.radius.toDouble())
                    .put("v", p.visits).put("t", p.lastVisit)
            )
        }
        prefs(c).edit().putString("places", a.toString()).apply()
    }

    /** Все места: дом (если задан) + сохранённые. */
    @Synchronized
    fun all(c: Context): List<Place> {
        val out = ArrayList<Place>()
        val h = Store.home(c)
        if (h != null) {
            out.add(
                Place(
                    "home", "Дом", PType.HOME, h.first, h.second, 110f,
                    prefs(c).getInt("home_visits", 0), prefs(c).getLong("home_last", 0L)
                )
            )
        }
        out.addAll(stored(c))
        return out
    }

    @Synchronized
    fun reset() {
        cache = null
    }

    fun find(c: Context, id: String): Place? = all(c).firstOrNull { it.id == id }

    @Synchronized
    fun add(c: Context, name: String, type: PType, lat: Double, lon: Double): Place {
        val p = Place(UUID.randomUUID().toString(), name, type, lat, lon)
        stored(c).add(p)
        save(c)
        return p
    }

    @Synchronized
    fun remove(c: Context, id: String) {
        stored(c).removeAll { it.id == id }
        save(c)
    }

    @Synchronized
    fun markVisit(c: Context, p: Place) {
        val now = System.currentTimeMillis()
        if (p.id == "home") {
            prefs(c).edit().putInt("home_visits", prefs(c).getInt("home_visits", 0) + 1)
                .putLong("home_last", now).apply()
        } else {
            val s = stored(c).firstOrNull { it.id == p.id } ?: return
            s.visits++
            s.lastVisit = now
            save(c)
        }
    }
}
