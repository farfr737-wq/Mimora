package com.mimora.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Pet(val id: String, val name: String, val bodyColor: Int, val eyeColor: Int)

object Store {
    /** Радиус «дома» в метрах: дальше этого Mimora достаёт карту. */
    const val HOME_RADIUS_M = 300f

    @Volatile
    private var cache: List<Pet>? = null

    private fun prefs(c: Context) = c.getSharedPreferences("mimora", Context.MODE_PRIVATE)

    fun pets(c: Context): List<Pet> {
        cache?.let { return it }
        val out = ArrayList<Pet>()
        val raw = prefs(c).getString("pets", null)
        if (raw != null) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    out.add(Pet(o.getString("id"), o.getString("name"), o.getInt("body"), o.getInt("eye")))
                }
            } catch (_: Exception) {
            }
        }
        if (out.isEmpty()) {
            out.add(Pet(UUID.randomUUID().toString(), "Mimo", 0xFF000000.toInt(), 0xFF00AAFF.toInt()))
            save(c, out)
        }
        cache = out
        return out
    }

    private fun save(c: Context, list: List<Pet>) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(
                JSONObject().put("id", p.id).put("name", p.name)
                    .put("body", p.bodyColor).put("eye", p.eyeColor)
            )
        }
        prefs(c).edit().putString("pets", arr.toString()).apply()
        cache = list.toList()
    }

    fun addPet(c: Context, name: String, body: Int, eye: Int): Pet {
        val list = pets(c).toMutableList()
        val p = Pet(UUID.randomUUID().toString(), name.ifBlank { "Mimo" }, body, eye)
        list.add(p)
        save(c, list)
        return p
    }

    fun removePet(c: Context, id: String) {
        val list = pets(c).filter { it.id != id }
        if (list.isNotEmpty()) save(c, list)
    }

    fun setWidgetPets(c: Context, widgetId: Int, ids: List<String>) {
        prefs(c).edit().putString("w_$widgetId", ids.joinToString(",")).apply()
    }

    fun widgetPetIds(c: Context, widgetId: Int): List<String> =
        (prefs(c).getString("w_$widgetId", "") ?: "").split(",").filter { it.isNotEmpty() }

    fun widgetPets(c: Context, widgetId: Int, slots: Int): List<Pet> {
        val all = pets(c)
        val saved = widgetPetIds(c, widgetId)
        return List(slots) { i -> all.firstOrNull { it.id == saved.getOrNull(i) } ?: all[i % all.size] }
    }

    fun removeWidget(c: Context, widgetId: Int) {
        prefs(c).edit().remove("w_$widgetId").apply()
    }

    fun setHome(c: Context, lat: Double, lon: Double) {
        prefs(c).edit().putString("home_lat", lat.toString()).putString("home_lon", lon.toString()).apply()
        Fog.reveal(c, lat, lon)
        Engine.env.cells = Fog.count
    }

    fun voice(c: Context): Boolean = prefs(c).getBoolean("voice", false)

    fun setVoice(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("voice", on).apply()
    }

    fun clearHome(c: Context) {
        prefs(c).edit().remove("home_lat").remove("home_lon").apply()
    }

    fun home(c: Context): Pair<Double, Double>? {
        val la = prefs(c).getString("home_lat", null)?.toDoubleOrNull()
        val lo = prefs(c).getString("home_lon", null)?.toDoubleOrNull()
        return if (la != null && lo != null) Pair(la, lo) else null
    }
}
