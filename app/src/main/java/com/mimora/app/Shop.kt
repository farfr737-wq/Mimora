package com.mimora.app

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Цветовая тема интерфейса. */
class Pal(
    val id: String, val name: String, val price: Int,
    val bg: Int, val card: Int, val accent: Int, val text: Int, val muted: Int,
    val line: Int, val bar: Int, val good: Int, val warn: Int, val light: Boolean
)

object Themes {
    private fun c(v: Long) = v.toInt()

    val all = listOf(
        Pal("dark", "Тёмная", 0, c(0xFF0F1318), c(0xFF171E27), c(0xFF00AAFF), c(0xFFE6EDF3), c(0xFF8B98A5), c(0xFF2A3440), c(0xFF121820), c(0xFF30D158), c(0xFFFF9F0A), false),
        Pal("light", "Светлая", 0, c(0xFFF2F5F9), c(0xFFFFFFFF), c(0xFF0A84FF), c(0xFF16202A), c(0xFF66727F), c(0xFFD9E0E8), c(0xFFFFFFFF), c(0xFF1FA84A), c(0xFFE58A00), true),
        Pal("neon", "Неон", 3, c(0xFF0B0714), c(0xFF1A1030), c(0xFFFF2BD6), c(0xFFF3E9FF), c(0xFF9A86B8), c(0xFF33224F), c(0xFF120A22), c(0xFF3DFFB5), c(0xFFFFB340), false),
        Pal("forest", "Лес", 3, c(0xFF0C1410), c(0xFF15221A), c(0xFF3DDC84), c(0xFFE4F2E8), c(0xFF86A394), c(0xFF244033), c(0xFF101A14), c(0xFF3DDC84), c(0xFFFFB340), false),
        Pal("sunset", "Закат", 3, c(0xFF1A0F12), c(0xFF2A1A1E), c(0xFFFF7A45), c(0xFFFFEDE3), c(0xFFB69488), c(0xFF4A2D31), c(0xFF22141A), c(0xFF5BD48A), c(0xFFFFC857), false),
        Pal("ocean", "Океан", 3, c(0xFF07131F), c(0xFF0E2236), c(0xFF29D3E6), c(0xFFE3F4FA), c(0xFF7FA3B5), c(0xFF1C3A52), c(0xFF0A1A2A), c(0xFF30D158), c(0xFFFF9F0A), false),
        Pal("sakura", "Сакура", 3, c(0xFFFFF1F5), c(0xFFFFFFFF), c(0xFFE5487C), c(0xFF3A1F2B), c(0xFF9A7683), c(0xFFF2D3DD), c(0xFFFFFFFF), c(0xFF1FA84A), c(0xFFE58A00), true)
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("mimora", Context.MODE_PRIVATE)

    fun cur(ctx: Context): Pal {
        val id = prefs(ctx).getString("theme", "dark") ?: "dark"
        val p = all.firstOrNull { it.id == id } ?: all[0]
        return if (Shop.owns(ctx, p.id) || p.price == 0) p else all[0]
    }

    fun set(ctx: Context, id: String) {
        prefs(ctx).edit().putString("theme", id).apply()
    }
}

enum class Slot { HEAD, FACE, BODY }

class Acc(val id: String, val name: String, val desc: String, val price: Int, val slot: Slot)

/** Магазин: аксессуары и темы за найденные на карте звёзды. */
object Shop {
    val accs = listOf(
        Acc("bow", "Бантик", "Аккуратный красный бант", 1, Slot.HEAD),
        Acc("santa", "Новогодняя шапка", "Тёплая, с помпоном", 1, Slot.HEAD),
        Acc("glasses", "Очки", "Круглые, как у умников", 1, Slot.FACE),
        Acc("web", "Паутина", "Для Хэллоуина", 1, Slot.FACE),
        Acc("tophat", "Цилиндр", "Для особых случаев", 2, Slot.HEAD),
        Acc("witch", "Шляпа ведьмы", "Хэллоуин круглый год", 2, Slot.HEAD),
        Acc("phones", "Наушники", "Музыка всегда с собой", 2, Slot.HEAD),
        Acc("scarf", "Шарф", "Полосатый и тёплый", 2, Slot.BODY),
        Acc("hoodie", "Худи", "Повседневка", 2, Slot.BODY)
    )

    fun find(id: String): Acc? = accs.firstOrNull { it.id == id }

    private fun prefs(c: Context) = c.getSharedPreferences("mimora", Context.MODE_PRIVATE)

    private fun ownedSet(c: Context): Set<String> =
        (prefs(c).getString("owned", "") ?: "").split(",").filter { it.isNotEmpty() }.toSet()

    fun owns(c: Context, id: String): Boolean = id == "dark" || id == "light" || ownedSet(c).contains(id)

    fun spent(c: Context): Int = prefs(c).getInt("stars_spent", 0)

    /** Звёзд на счету: найденные минус потраченные. */
    fun balance(c: Context): Int {
        Fog.load(c)
        return (Fog.stars - spent(c)).coerceAtLeast(0)
    }

    fun buy(c: Context, id: String, price: Int): Boolean {
        if (owns(c, id)) return true
        if (balance(c) < price) return false
        val set = ownedSet(c) + id
        prefs(c).edit().putString("owned", set.joinToString(",")).putInt("stars_spent", spent(c) + price).apply()
        return true
    }
}

/** Голос Mimora: набор «характеров» (высота и скорость) и необязательный системный голос. */
class VoiceP(val id: String, val name: String, val pitch: Float, val rate: Float)

object Voices {
    val all = listOf(
        VoiceP("normal", "Обычный", 1.0f, 1.0f),
        VoiceP("squeak", "Писклявый", 1.7f, 1.12f),
        VoiceP("baby", "Малыш", 2.0f, 1.25f),
        VoiceP("bass", "Басок", 0.6f, 0.92f),
        VoiceP("robot", "Робот", 0.75f, 0.8f),
        VoiceP("slow", "Сонный", 0.9f, 0.7f)
    )

    private fun prefs(c: Context) = c.getSharedPreferences("mimora", Context.MODE_PRIVATE)

    fun cur(c: Context): VoiceP {
        val id = prefs(c).getString("voice_profile", "normal")
        return all.firstOrNull { it.id == id } ?: all[0]
    }

    fun setProfile(c: Context, id: String) {
        prefs(c).edit().putString("voice_profile", id).apply()
    }

    fun sysName(c: Context): String = prefs(c).getString("voice_sys", "") ?: ""

    fun setSys(c: Context, name: String) {
        prefs(c).edit().putString("voice_sys", name).apply()
    }

    /** Применяет выбранный голос к движку озвучки. */
    fun apply(c: Context, tts: TextToSpeech?) {
        val t = tts ?: return
        try {
            t.language = Locale.forLanguageTag("ru-RU")
            val n = sysName(c)
            if (n.isNotEmpty()) {
                t.voices?.firstOrNull { it.name == n }?.let { t.voice = it }
            }
            val v = cur(c)
            t.setPitch(v.pitch)
            t.setSpeechRate(v.rate)
        } catch (_: Exception) {
        }
    }
}
