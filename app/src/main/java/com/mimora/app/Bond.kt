package com.mimora.app

import android.content.Context

/**
 * Привязанность Mimora к хозяину. Растёт сама, пока хозяин заглядывает в приложение (≈3 дня без ласки),
 * быстрее — если гладить (≈1 день при ежедневных поглаживаниях), медленнее — если тыкать грубо.
 * Пока очков меньше 100, Mimora на тычки не радуется. Хранится в тех же настройках, что и всё остальное
 * (очки ×100 в Int — чтобы попадало в резервную копию).
 */
object Bond {
    const val NEED = 100
    private const val MAX = 130
    private const val DAY_MS = 86_400_000L
    private const val HOUR_MS = 3_600_000L

    private fun prefs(c: Context) = c.getSharedPreferences("mimora", Context.MODE_PRIVATE)

    /** Очки доверия 0..130 (до сотых). */
    private fun raw(c: Context): Int = prefs(c).getInt("bond_pts100", 0)

    fun points(c: Context): Float = raw(c) / 100f

    fun used(c: Context): Boolean = raw(c) >= NEED * 100

    /** Доля шкалы 0..1 для индикатора. */
    fun fraction(c: Context): Float = (points(c) / NEED).coerceIn(0f, 1f)

    fun statusName(c: Context): String {
        val p = points(c)
        return when {
            p >= NEED -> "Привык к тебе"
            p >= 70 -> "Почти привык"
            p >= 35 -> "Привыкает"
            else -> "Присматривается"
        }
    }

    private fun put(c: Context, pts: Float) {
        prefs(c).edit().putInt("bond_pts100", (pts.coerceIn(0f, MAX.toFloat()) * 100).toInt()).apply()
    }

    private fun roughToday(c: Context): Int {
        val p = prefs(c)
        val today = (System.currentTimeMillis() / DAY_MS).toInt()
        return if (p.getInt("bond_rough_day", -1) == today) p.getInt("bond_rough", 0) else 0
    }

    /**
     * Хозяин «появился»: начисляем время, проведённое вместе.
     * Возвращает true, если Mimora только что привык.
     */
    fun visit(c: Context): Boolean {
        val p = prefs(c)
        val now = System.currentTimeMillis()
        val last = p.getLong("bond_last", 0L)
        p.edit().putLong("bond_last", now).apply()
        if (last == 0L || now <= last) return false
        val before = points(c)
        val hours = minOf(now - last, 36 * HOUR_MS).toFloat() / HOUR_MS
        var rate = 1.4f // 100 очков примерно за 71 час
        if (roughToday(c) >= 3) rate *= 0.5f // с ним сегодня грубо обращались
        val after = before + hours * rate
        put(c, after)
        return before < NEED && after >= NEED
    }

    /** Одно поглаживание (один «мазок» пальцем). Возвращает true, если Mimora только что привык. */
    fun pet(c: Context): Boolean {
        val p = prefs(c)
        val joined = visit(c)
        val today = (System.currentTimeMillis() / DAY_MS).toInt()
        val gain = if (p.getInt("bond_gain_day", -1) == today) p.getInt("bond_gain100", 0) / 100f else 0f
        val add = minOf(1.2f, 60f - gain)
        if (add <= 0f) return joined
        val before = points(c)
        put(c, before + add)
        p.edit().putInt("bond_gain_day", today).putInt("bond_gain100", ((gain + add) * 100).toInt()).apply()
        return joined || (before < NEED && before + add >= NEED)
    }

    /** Грубое обращение (частое тыканье): доверие падает. */
    fun rough(c: Context) {
        val p = prefs(c)
        val today = (System.currentTimeMillis() / DAY_MS).toInt()
        val n = roughToday(c) + 1
        p.edit().putInt("bond_rough_day", today).putInt("bond_rough", n).apply()
        put(c, points(c) - 4f)
    }
}
