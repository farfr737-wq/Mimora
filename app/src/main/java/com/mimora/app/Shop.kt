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

/**
 * value — скрытая «валюта» предмета (1…200), нужна только для логики апгрейдера, пользователю не показывается.
 * price — цена в звёздах; 0 значит «в магазине не продаётся, можно получить только в апгрейдере».
 */
class Acc(val id: String, val name: String, val desc: String, val price: Int, val slot: Slot, val value: Int = price)

/** Магазин: аксессуары и темы за найденные на карте звёзды. */
object Shop {
    val accs = listOf(
        // продаются в магазине
        Acc("bow", "Бантик", "Аккуратный красный бант", 1, Slot.HEAD, 1),
        Acc("santa", "Новогодняя шапка", "Тёплая, с помпоном", 1, Slot.HEAD, 1),
        Acc("glasses", "Очки", "Круглые, как у умников", 1, Slot.FACE, 1),
        Acc("web", "Паутина", "Для Хэллоуина", 1, Slot.FACE, 1),
        Acc("tophat", "Цилиндр", "Для особых случаев", 2, Slot.HEAD, 2),
        Acc("witch", "Шляпа ведьмы", "Хэллоуин круглый год", 2, Slot.HEAD, 2),
        Acc("phones", "Наушники", "Музыка всегда с собой", 2, Slot.HEAD, 2),
        Acc("scarf", "Шарф", "Полосатый и тёплый", 2, Slot.BODY, 2),
        Acc("hoodie", "Худи", "Повседневка", 2, Slot.BODY, 2),
        // только из апгрейдера: голова
        Acc("cap", "Кепка", "Козырьком вперёд", 0, Slot.HEAD, 3),
        Acc("beanie", "Шапка-бини", "С отворотом и помпоном", 0, Slot.HEAD, 5),
        Acc("headband", "Повязка", "Для спорта и драйва", 0, Slot.HEAD, 7),
        Acc("flower", "Цветок", "Весна прямо на макушке", 0, Slot.HEAD, 9),
        Acc("catears", "Кошачьи ушки", "Мур-мяу", 0, Slot.HEAD, 12),
        Acc("bunnyears", "Ушки зайца", "Длинные и мягкие", 0, Slot.HEAD, 15),
        Acc("propeller", "Пропеллер", "Крутится от радости", 0, Slot.HEAD, 19),
        Acc("cowboy", "Ковбойская шляпа", "Дикий Запад", 0, Slot.HEAD, 24),
        Acc("chef", "Колпак повара", "Шеф на связи", 0, Slot.HEAD, 29),
        Acc("pirate", "Треуголка пирата", "Йо-хо-хо", 0, Slot.HEAD, 35),
        Acc("wizard", "Шляпа волшебника", "Со звёздами", 0, Slot.HEAD, 42),
        Acc("horns", "Рожки", "Маленький бес", 0, Slot.HEAD, 50),
        Acc("halo", "Нимб", "Почти ангел", 0, Slot.HEAD, 60),
        Acc("viking", "Шлем викинга", "С рогами и характером", 0, Slot.HEAD, 72),
        Acc("crown", "Корона", "Золотая, с рубином", 0, Slot.HEAD, 95),
        Acc("unicorn", "Рог единорога", "Радужная магия", 0, Slot.HEAD, 140),
        Acc("diadem", "Алмазная корона", "Самая редкая из всех", 0, Slot.HEAD, 200),
        // только из апгрейдера: лицо
        Acc("mustache", "Усы", "Солидные", 0, Slot.FACE, 4),
        Acc("eyepatch", "Повязка на глаз", "Суровый вид", 0, Slot.FACE, 6),
        Acc("clownnose", "Красный нос", "Цирк приехал", 0, Slot.FACE, 8),
        Acc("monocle", "Монокль", "Для настоящих аристократов", 0, Slot.FACE, 11),
        Acc("glasses3d", "3D-очки", "Красный и синий", 0, Slot.FACE, 14),
        Acc("heromask", "Маска героя", "Тайная личность", 0, Slot.FACE, 18),
        Acc("shades", "Тёмные очки", "Круто и точка", 0, Slot.FACE, 26),
        Acc("vr", "VR-шлем", "Виртуальная реальность", 0, Slot.FACE, 38),
        Acc("visor", "Кибер-визор", "Светящаяся полоса", 0, Slot.FACE, 80),
        // только из апгрейдера: тело
        Acc("bowtie", "Бабочка", "Строго и красиво", 0, Slot.BODY, 13),
        Acc("tie", "Галстук", "Деловой стиль", 0, Slot.BODY, 17),
        Acc("medal", "Медаль", "За заслуги", 0, Slot.BODY, 22),
        Acc("apron", "Фартук", "Готовим вместе", 0, Slot.BODY, 31),
        Acc("cape", "Красный плащ", "Развевается на ветру", 0, Slot.BODY, 46),
        Acc("wings", "Крылья", "Лёгкие и белые", 0, Slot.BODY, 68),
        Acc("chain", "Золотая цепь", "Тяжёлая и блестящая", 0, Slot.BODY, 85),
        Acc("armor", "Доспехи", "Рыцарская броня", 0, Slot.BODY, 115),
        Acc("jetpack", "Реактивный ранец", "Готов к взлёту", 0, Slot.BODY, 165)
    )

    /** Что продаётся в магазине за звёзды. */
    val forSale: List<Acc> get() = accs.filter { it.price > 0 }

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

    /** Выдать предмет без списания звёзд (выигрыш в апгрейдере). */
    fun grant(c: Context, id: String) {
        val set = ownedSet(c) + id
        prefs(c).edit().putString("owned", set.joinToString(",")).apply()
    }

    /** Забрать предмет (проигрыш в апгрейдере) и снять его со всех Mimora. */
    fun take(c: Context, id: String) {
        val set = ownedSet(c) - id
        prefs(c).edit().putString("owned", set.joinToString(",")).apply()
        for (p in Store.pets(c)) {
            if (p.acc.contains(id)) Store.updatePet(c, p.id, acc = p.acc.filter { it != id })
        }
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
