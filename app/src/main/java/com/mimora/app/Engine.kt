package com.mimora.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.BatteryManager
import android.widget.RemoteViews
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

object Engine {
    /** Период перерисовки виджетов, мс (≈11 кадров/с). Меньше — плавнее, но больше нагрузка на батарею. */
    const val STEP_MS = 90L
    private const val WIND_MS = 450L
    private const val FLY_MS = 1900L

    /** Какую часть виджета занимает тело (остальное — запас под прыжки, шляпы, частицы). */
    const val BODY_K = 0.76f

    val env = Env()

    @Volatile
    var appVisible = false

    enum class Kind(val cls: String, val slots: Int, val w: Int, val h: Int) {
        S1(Widget1x1::class.java.name, 1, 240, 240),
        S2(Widget2x2::class.java.name, 1, 340, 340),
        S3(Widget3x3::class.java.name, 1, 440, 440),
        W24(Widget2x4::class.java.name, 2, 680, 320)
    }

    private val rts = HashMap<String, PetRt>()
    private val pairs = HashMap<Int, PairRt>()

    private fun rt(ctx: Context, id: Int, slot: Int, pet: Pet): PetRt {
        val r = rts.getOrPut("$id:$slot") { PetRt() }
        if (r.petId != pet.id) {
            r.petId = pet.id
            r.affection = Store.affection(ctx, pet.id)
        }
        return r
    }

    fun forget(id: Int) {
        rts.keys.removeAll { it.startsWith("$id:") }
        pairs.remove(id)
    }

    fun kindOf(mgr: AppWidgetManager, id: Int): Kind? {
        val n = mgr.getAppWidgetInfo(id)?.provider?.className ?: return null
        return Kind.values().firstOrNull { it.cls == n }
    }

    fun widgetCount(ctx: Context): Int {
        val m = AppWidgetManager.getInstance(ctx)
        return Kind.values().sumOf { m.getAppWidgetIds(ComponentName(ctx.packageName, it.cls)).size }
    }

    fun readBattery(ctx: Context) {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level >= 0 && scale > 0) env.battery = level * 100 / scale
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val ch = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        if (ch && !env.charging) env.happyUntil = maxOf(env.happyUntil, System.currentTimeMillis() + 2500)
        env.charging = ch
        val temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
        if (temp > 0) env.tempC = temp / 10f
    }

    /** Новый друг: все радуются. */
    fun celebrate() {
        env.happyUntil = System.currentTimeMillis() + 4500
    }

    // ───────────────────────── нажатия ─────────────────────────

    /**
     * Ветвистая реакция на нажатие. Зависит от: серии нажатий (спам, ритм, дабл-тап),
     * текущего настроения, привязанности питомца, времени суток.
     */
    fun reactTap(ctx: Context, pet: Pet, rt: PetRt, now: Long) {
        val taps = rt.taps
        taps.add(now)
        while (taps.isNotEmpty() && now - taps[0] > 10_000L) taps.removeAt(0)
        rt.lastTouch = now
        val mood = Brain.current(pet, rt, env, now)
        fun aff(d: Float) {
            rt.affection = (rt.affection + d).coerceIn(0f, 100f)
            if (pet.id != "draft") Store.setAffection(ctx, pet.id, rt.affection)
        }
        val n = taps.size
        val burst = taps.count { now - it <= 1500L }
        var rhythm = n >= 7
        if (rhythm) for (i in n - 6 until n) {
            val g = taps[i] - taps[i - 1]
            if (g < 500L || g > 2000L) rhythm = false
        }
        when {
            n >= 12 -> { // заспамили: обиделись и отвернулись
                rt.sulkUntil = now + 7000L; aff(-3f); taps.clear(); rt.quirk = Quirk.NONE
            }
            rhythm -> { // секрет: 7 нажатий в неторопливом ритме → радужный режим
                rt.rainbowUntil = now + 10_000L; aff(2f); taps.clear()
            }
            burst >= 5 -> { // 5 нажатий за 1.5 с → закружилась голова
                rt.dizzyUntil = now + 5000L; aff(-1f)
            }
            n >= 2 && now - taps[n - 2] <= 450L && mood != Mood.SLEEP -> { // дабл-тап → любовь
                rt.loveUntil = now + 3500L; aff(2.5f)
            }
            else -> when (mood) {
                Mood.SLEEP -> { rt.angryUntil = now + 1800L; aff(-0.5f) } // разбудили
                Mood.TIRED -> Brain.startQuirk(rt, Quirk.YAWN, now)
                Mood.SICK -> Brain.startQuirk(rt, Quirk.SHIVER, now)
                Mood.MUSIC, Mood.ENERGETIC, Mood.FULL, Mood.PARTY, Mood.HAPPY -> {
                    rt.happyUntil = now + 1400L; Brain.startQuirk(rt, Quirk.HOP, now); aff(0.5f)
                }
                Mood.LOVE -> rt.loveUntil = now + 3000L
                Mood.LONELY -> { rt.loveUntil = now + 3500L; aff(1.5f) } // обрадовался, что о нём вспомнили
                Mood.BORED -> { rt.happyUntil = now + 1600L; Brain.startQuirk(rt, Quirk.SPIN, now); aff(0.5f) }
                Mood.MAP, Mood.DARK, Mood.HOT -> rt.startledUntil = now + 850L
                Mood.HUNGRY -> Brain.startQuirk(rt, Quirk.WIGGLE, now)
                Mood.SUNNY -> rt.happyUntil = now + 1200L
                else -> when {
                    rt.affection >= 40f -> { rt.happyUntil = now + 1500L; Brain.startQuirk(rt, Quirk.GIGGLE, now); aff(0.3f) }
                    rt.affection >= 15f -> { rt.startledUntil = now + 800L; aff(0.2f) }
                    else -> { rt.angryUntil = now + 3000L; aff(-0.2f) }
                }
            }
        }
    }

    fun tap(ctx: Context, id: Int, slot: Int) {
        val now = System.currentTimeMillis()
        val mgr = AppWidgetManager.getInstance(ctx)
        val slots = kindOf(mgr, id)?.slots ?: 1
        val pets = Store.widgetPets(ctx, id, slots)
        val me = slot.coerceIn(0, slots - 1)
        val r = rt(ctx, id, me, pets[me])
        reactTap(ctx, pets[me], r, now)
        if (slots == 2) {
            val other = 1 - me
            val o = rt(ctx, id, other, pets[other])
            val om = Brain.current(pets[other], o, env, now)
            if (om != Mood.SLEEP && om != Mood.SICK) o.startledUntil = maxOf(o.startledUntil, now + 900L)
            // секрет: лево-право-лево-право за 3.5 с → обнимашки
            val pr = pairs.getOrPut(id) { PairRt() }
            pr.seqT.add(now); pr.seqS.add(me)
            while (pr.seqT.isNotEmpty() && now - pr.seqT[0] > 3500L) { pr.seqT.removeAt(0); pr.seqS.removeAt(0) }
            val m = pr.seqS.size
            if (m >= 4 && pr.seqS[m - 1] != pr.seqS[m - 2] && pr.seqS[m - 2] != pr.seqS[m - 3] && pr.seqS[m - 3] != pr.seqS[m - 4]) {
                pr.hugUntil = now + 4500L
                for (i in 0..1) {
                    val pt = pets[i]
                    val rr = rt(ctx, id, i, pt)
                    rr.startledUntil = 0L; rr.angryUntil = 0L; rr.dizzyUntil = 0L
                    rr.loveUntil = now + 4500L
                    rr.affection = (rr.affection + 2f).coerceIn(0f, 100f)
                    Store.setAffection(ctx, pt.id, rr.affection)
                }
                pr.seqT.clear(); pr.seqS.clear()
            }
        }
        try {
            render(ctx, mgr, id, false)
        } catch (_: Exception) {
        }
    }

    fun tapIntent(ctx: Context, id: Int, slot: Int): PendingIntent {
        val i = Intent(ctx, TapReceiver::class.java).putExtra("id", id).putExtra("slot", slot)
        return PendingIntent.getBroadcast(
            ctx, id * 4 + slot, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun tick(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        for (k in Kind.values()) {
            for (id in mgr.getAppWidgetIds(ComponentName(ctx.packageName, k.cls))) {
                try {
                    render(ctx, mgr, id, false)
                } catch (_: Exception) {
                }
            }
        }
    }

    // ───────────────────────── пара в виджете 2×4 ─────────────────────────

    private val CALM2 = setOf(
        Mood.NORMAL, Mood.ENERGETIC, Mood.MUSIC, Mood.BORED, Mood.SUNNY, Mood.FULL, Mood.PARTY
    )

    private fun updatePair(pr: PairRt, rts: Array<PetRt>, moods: Array<Mood>, now: Long) {
        val dt = if (pr.lastT == 0L) 0.05f else ((now - pr.lastT) / 1000f).coerceIn(0.001f, 0.25f)
        pr.lastT = now
        if (pr.nextAt == 0L) pr.nextAt = now + Random.nextLong(2500, 6000)

        val hugging = now < pr.hugUntil
        pr.hug += ((if (hugging) 1f else 0f) - pr.hug) * (1f - exp(-dt * 4f))
        val cuddle = hugging || (moods[0] == Mood.SLEEP && moods[1] == Mood.SLEEP)
        rts[0].lean = if (cuddle) 1f else 0f
        rts[1].lean = if (cuddle) -1f else 0f

        // один разозлился — второй пугается
        for (i in 0..1) {
            val ang = moods[i] == Mood.ANGRY
            if (ang && !pr.prevAngry[i] && moods[1 - i] != Mood.SLEEP) {
                rts[1 - i].startledUntil = maxOf(rts[1 - i].startledUntil, now + 800L)
            }
            pr.prevAngry[i] = ang
        }

        val calm = moods.all { it in CALM2 }
        when (pr.phase) {
            0 -> if (now >= pr.nextAt && calm && !hugging) {
                val fond = rts[0].affection >= 50f && rts[1].affection >= 50f
                if (fond && Random.nextFloat() < 0.25f) {
                    pr.hugUntil = now + 4000L
                    rts[0].loveUntil = now + 4000L; rts[1].loveUntil = now + 4000L
                    pr.nextAt = now + Random.nextLong(9000, 15000)
                } else {
                    if (pr.chain == 0) pr.thrower = Random.nextInt(2)
                    pr.phase = 1
                    pr.phaseStart = now
                    rts[pr.thrower].poseUntil = now + WIND_MS + 200
                    rts[pr.thrower].poseDir = if (pr.thrower == 0) 1 else -1
                    rts[0].tx = 1f; rts[0].ty = 0f; rts[0].nextLook = now + 2400
                    rts[1].tx = -1f; rts[1].ty = 0f; rts[1].nextLook = now + 2400
                }
            }
            1 -> if (now - pr.phaseStart >= WIND_MS) {
                pr.phase = 2
                pr.phaseStart = now
                pr.hit = Random.nextFloat() < 0.3f
            }
            2 -> if (now - pr.phaseStart >= FLY_MS) {
                val t = 1 - pr.thrower
                if (pr.hit) {
                    pr.stuckUntil = now + 1500L
                    pr.stuckTarget = t
                    if (Random.nextFloat() < 0.5f) rts[t].startledUntil = now + 1300L
                    else rts[t].angryUntil = now + 3200L
                    pr.chain = 0
                    pr.nextAt = now + Random.nextLong(9000, 15000)
                } else {
                    rts[t].happyUntil = now + 1400L
                    Brain.startQuirk(rts[t], Quirk.HOP, now)
                    pr.chain++
                    if (pr.chain == 3) {
                        rts[0].happyUntil = now + 2600L; rts[1].happyUntil = now + 2600L
                    }
                    if (pr.chain < 5 && Random.nextFloat() < 0.8f) {
                        pr.thrower = t
                        pr.nextAt = now + 1200
                    } else {
                        pr.chain = 0
                        pr.nextAt = now + Random.nextLong(9000, 15000)
                    }
                }
                pr.phase = 0
            }
        }
    }

    // ───────────────────────── отрисовка виджета ─────────────────────────

    fun render(ctx: Context, mgr: AppWidgetManager, id: Int, full: Boolean) {
        val kind = kindOf(mgr, id) ?: return
        val pets = Store.widgetPets(ctx, id, kind.slots)
        val bmp = Bitmap.createBitmap(kind.w, kind.h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val now = System.currentTimeMillis()

        if (kind.slots == 1) {
            val r = rt(ctx, id, 0, pets[0])
            val m = Brain.current(pets[0], r, env, now)
            Brain.animate(pets[0], r, m, env, now)
            Renderer.draw(c, kind.w / 2f, kind.h / 2f, min(kind.w, kind.h) * BODY_K, pets[0], r, m, env, now)
        } else {
            val pr = pairs.getOrPut(id) { PairRt() }
            val r = arrayOf(rt(ctx, id, 0, pets[0]), rt(ctx, id, 1, pets[1]))
            val m = arrayOf(Brain.current(pets[0], r[0], env, now), Brain.current(pets[1], r[1], env, now))
            updatePair(pr, r, m, now)
            Brain.animate(pets[0], r[0], m[0], env, now)
            Brain.animate(pets[1], r[1], m[1], env, now)
            val w = kind.w.toFloat()
            val h = kind.h.toFloat()
            val size = h * BODY_K
            val lx = w * 0.25f + w * 0.065f * pr.hug
            val rx = w * 0.75f - w * 0.065f * pr.hug
            Renderer.draw(c, lx, h / 2f, size, pets[0], r[0], m[0], env, now)
            Renderer.draw(c, rx, h / 2f, size, pets[1], r[1], m[1], env, now)

            // самолётик, застрявший на лице
            if (now < pr.stuckUntil) {
                val tx = if (pr.stuckTarget == 0) lx else rx
                Renderer.drawPlane(c, tx + (if (pr.stuckTarget == 0) 8f else -8f), h * 0.5f - size * 0.1f, if (pr.stuckTarget == 0) 200f else -20f, size * 0.17f, pr.stuckTarget == 0)
            }
            if (pr.phase >= 1) {
                val dir = if (pr.thrower == 0) 1f else -1f
                val fromX = (if (pr.thrower == 0) lx else rx) + dir * size * 0.34f
                val toX = (if (pr.thrower == 0) rx else lx) - dir * size * 0.30f
                val y0 = h * 0.5f - size * 0.05f
                if (pr.phase == 1) {
                    Renderer.drawPlane(c, fromX, y0, if (dir > 0) -20f else 200f, size * 0.17f, dir < 0)
                } else {
                    val arc = size * 0.28f
                    val p = ((now - pr.phaseStart) / FLY_MS.toFloat()).coerceIn(0f, 1f)
                    // след за самолётиком
                    for (k in 5 downTo 1) {
                        val pp = p - k * 0.035f
                        if (pp <= 0f) continue
                        val tx = fromX + (toX - fromX) * pp
                        val ty = y0 - (sin(PIF * pp) * arc)
                        Renderer.trailDot(c, tx, ty, size * 0.018f * (6 - k) / 5f, (0.35f * (6 - k) / 6f))
                    }
                    val x = fromX + (toX - fromX) * p
                    val y = y0 - (sin(PIF * p) * arc)
                    val dxp = toX - fromX
                    val dyp = -(arc * PIF * cos(PIF * p))
                    val ang = Math.toDegrees(atan2(dyp.toDouble(), dxp.toDouble())).toFloat() + 6f * sin(p * 18f)
                    Renderer.drawPlane(c, x, y, ang, size * 0.17f, dir < 0)
                }
            }
        }

        val views = RemoteViews(
            ctx.packageName,
            if (kind.slots == 1) R.layout.widget_single else R.layout.widget_double
        )
        views.setImageViewBitmap(R.id.pet_img, bmp)
        if (full) {
            if (kind.slots == 1) {
                views.setOnClickPendingIntent(R.id.pet_img, tapIntent(ctx, id, 0))
            } else {
                views.setOnClickPendingIntent(R.id.tap_left, tapIntent(ctx, id, 0))
                views.setOnClickPendingIntent(R.id.tap_right, tapIntent(ctx, id, 1))
            }
            mgr.updateAppWidget(id, views)
        } else {
            mgr.partiallyUpdateAppWidget(id, views)
        }
    }
}
