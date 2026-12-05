package com.mimora.app

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.File

/** Резервная копия: Mimora, места, дом, настройки и открытая карта — в один JSON-файл. */
object Backup {
    fun export(ctx: Context): String {
        val p = ctx.getSharedPreferences("mimora", Context.MODE_PRIVATE)
        val prefs = JSONObject()
        for ((k, v) in p.all) {
            if (k.startsWith("w_")) continue // привязки к виджетам после переустановки теряют смысл
            val e = JSONObject()
            when (v) {
                is String -> e.put("t", "s").put("v", v)
                is Int -> e.put("t", "i").put("v", v)
                is Long -> e.put("t", "l").put("v", v)
                is Boolean -> e.put("t", "b").put("v", v)
                else -> continue
            }
            prefs.put(k, e)
        }
        val o = JSONObject().put("app", "mimora").put("v", 1).put("prefs", prefs)
        val f = File(ctx.filesDir, "fog.bin")
        if (f.exists()) o.put("fog", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
        return o.toString()
    }

    /** true — копия восстановлена. */
    fun restore(ctx: Context, text: String): Boolean {
        return try {
            val o = JSONObject(text)
            if (o.optString("app") != "mimora") return false
            val prefs = o.getJSONObject("prefs")
            val ed = ctx.getSharedPreferences("mimora", Context.MODE_PRIVATE).edit()
            val keys = prefs.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val e = prefs.getJSONObject(k)
                when (e.getString("t")) {
                    "s" -> ed.putString(k, e.getString("v"))
                    "i" -> ed.putInt(k, e.getInt("v"))
                    "l" -> ed.putLong(k, e.getLong("v"))
                    "b" -> ed.putBoolean(k, e.getBoolean("v"))
                }
            }
            ed.commit()
            if (o.has("fog")) {
                File(ctx.filesDir, "fog.bin").writeBytes(Base64.decode(o.getString("fog"), Base64.NO_WRAP))
            }
            Store.reset()
            Places.reset()
            Fog.reset()
            Engine.syncWorld(ctx)
            true
        } catch (_: Exception) {
            false
        }
    }
}
