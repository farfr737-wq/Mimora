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
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

enum class Mood { NORMAL, ENERGETIC, TIRED, SLEEP, ANGRY, HAPPY, SICK, MAP, MUSIC, STARTLED }

/** Состояние окружающего мира (общее для всех Mimora). */
class Env {
    @Volatile var battery = 100
    @Volatile var charging = false
    @Volatile var sickUntil = 0L
    @Volatile var happyUntil = 0L
    @Volatile var far = false
    @Volatile var music = false
    @Volatile var distance = -1f
}

/** Состояние одного конкретного питомца. */
class PetRt(var blinkMs: Long = 420L) {
    var lookX = 0f
    var lookY = 0f
    var tx = 0f
    var ty = 0f
    var nextLook = 0L
    var blinkStart = 0L
    var nextBlink = 0L
    var angryUntil = 0L
    var startledUntil = 0L
    var happyUntil = 0L
    var poseUntil = 0L
    var poseDir = 0
    var lastT = 0L
}

/** Игра в самолётики между двумя Mimora в виджете 2×4. */
class PairRt {
    var phase = 0 // 0 ждём, 1 замах, 2 полёт
    var thrower = 0
    var phaseStart = 0L
    var nextAt = 0L
    var chain = 0
    var hit = false
}

object Brain {
    fun mood(rt: PetRt, env: Env, now: Long): Mood {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when {
            now < env.sickUntil -> Mood.SICK
            now < rt.angryUntil -> Mood.ANGRY
            now < rt.startledUntil -> Mood.STARTLED
            now < rt.happyUntil || now < env.happyUntil -> Mood.HAPPY
            hour in 0..5 && !env.charging -> Mood.SLEEP
            env.battery <= 30 && !env.charging -> Mood.TIRED
            env.far -> Mood.MAP
            env.music -> Mood.MUSIC
            env.charging || env.battery >= 80 -> Mood.ENERGETIC
            else -> Mood.NORMAL
        }
    }

    private fun rnd() = Random.nextFloat() * 2f - 1f

    fun animate(rt: PetRt, mood: Mood, now: Long) {
        val dt = if (rt.lastT == 0L) 0.1f else ((now - rt.lastT) / 1000f).coerceIn(0f, 1f)
        rt.lastT = now
        if (now >= rt.nextLook) {
            when (mood) {
                Mood.ENERGETIC, Mood.HAPPY, Mood.MUSIC -> {
                    rt.tx = rnd(); rt.ty = rnd()
                    rt.nextLook = now + Random.nextLong(450, 1000)
                }
                Mood.NORMAL -> {
                    rt.tx = rnd(); rt.ty = rnd() * 0.6f
                    rt.nextLook = now + Random.nextLong(1200, 3000)
                }
                Mood.TIRED -> {
                    rt.tx = rnd() * 0.5f; rt.ty = 0.7f
                    rt.nextLook = now + Random.nextLong(2500, 4500)
                }
                Mood.MAP -> {
                    rt.tx = if (rt.tx > 0f) -0.9f else 0.9f; rt.ty = 1f
                    rt.nextLook = now + 900
                }
                Mood.STARTLED -> {
                    rt.tx = 0f; rt.ty = -0.5f
                    rt.nextLook = now + 500
                }
                else -> {
                    rt.tx = 0f; rt.ty = 0f
                    rt.nextLook = now + 600
                }
            }
        }
        val k = 1f - exp(-dt * 10f)
        rt.lookX += (rt.tx - rt.lookX) * k
        rt.lookY += (rt.ty - rt.lookY) * k
        if (now >= rt.nextBlink) {
            rt.blinkStart = now
            rt.nextBlink = now + if (mood == Mood.TIRED) Random.nextLong(1500, 3000) else Random.nextLong(2200, 5500)
        }
    }
}

object Engine {
    const val STEP_MS = 450L
    private const val WIND_MS = 400L
    private const val FLY_MS = 1800L

    val env = Env()

    @Volatile
    var appVisible = false

    enum class Kind(val cls: String, val slots: Int, val w: Int, val h: Int) {
        S1(Widget1x1::class.java.name, 1, 240, 240),
        S2(Widget2x2::class.java.name, 1, 360, 360),
        S3(Widget3x3::class.java.name, 1, 480, 480),
        W24(Widget2x4::class.java.name, 2, 720, 360)
    }

    private val rts = HashMap<String, PetRt>()
    private val pairs = HashMap<Int, PairRt>()

    private fun rt(id: Int, slot: Int) = rts.getOrPut("$id:$slot") { PetRt() }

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
    }

    /** Новый друг: все радуются. */
    fun celebrate() {
        env.happyUntil = System.currentTimeMillis() + 4500
    }

    fun tap(ctx: Context, id: Int, slot: Int) {
        val now = System.currentTimeMillis()
        rt(id, slot).angryUntil = now + 3000
        if (pairs.containsKey(id)) rt(id, 1 - slot).startledUntil = now + 1000
        try {
            render(ctx, AppWidgetManager.getInstance(ctx), id, false)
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

    private fun updatePair(pr: PairRt, rts: Array<PetRt>, moods: Array<Mood>, now: Long) {
        if (pr.nextAt == 0L) pr.nextAt = now + Random.nextLong(2500, 6000)
        val calm = moods.all { it == Mood.NORMAL || it == Mood.ENERGETIC || it == Mood.MUSIC }
        when (pr.phase) {
            0 -> if (now >= pr.nextAt && calm) {
                if (pr.chain == 0) pr.thrower = Random.nextInt(2)
                pr.phase = 1
                pr.phaseStart = now
                rts[pr.thrower].poseUntil = now + WIND_MS + 200
                rts[pr.thrower].poseDir = if (pr.thrower == 0) 1 else -1
                rts[0].tx = 1f; rts[0].ty = 0f; rts[0].nextLook = now + 2400
                rts[1].tx = -1f; rts[1].ty = 0f; rts[1].nextLook = now + 2400
            }
            1 -> if (now - pr.phaseStart >= WIND_MS) {
                pr.phase = 2
                pr.phaseStart = now
                pr.hit = Random.nextFloat() < 0.3f
            }
            2 -> if (now - pr.phaseStart >= FLY_MS) {
                val t = 1 - pr.thrower
                if (pr.hit) {
                    if (Random.nextFloat() < 0.5f) rts[t].startledUntil = now + 1300
                    else rts[t].angryUntil = now + 3200
                    pr.chain = 0
                    pr.nextAt = now + Random.nextLong(9000, 15000)
                } else {
                    rts[t].happyUntil = now + 1400
                    pr.chain++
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

    fun render(ctx: Context, mgr: AppWidgetManager, id: Int, full: Boolean) {
        val kind = kindOf(mgr, id) ?: return
        val pets = Store.widgetPets(ctx, id, kind.slots)
        val bmp = Bitmap.createBitmap(kind.w, kind.h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val now = System.currentTimeMillis()
        val step = (now / STEP_MS).toInt()

        if (kind.slots == 1) {
            val r = rt(id, 0)
            val m = Brain.mood(r, env, now)
            Brain.animate(r, m, now)
            Renderer.draw(c, kind.w / 2f, kind.h / 2f, min(kind.w, kind.h) * 0.86f, pets[0], r, m, env, step, now)
        } else {
            val pr = pairs.getOrPut(id) { PairRt() }
            val r = arrayOf(rt(id, 0), rt(id, 1))
            updatePair(pr, r, arrayOf(Brain.mood(r[0], env, now), Brain.mood(r[1], env, now)), now)
            val m = arrayOf(Brain.mood(r[0], env, now), Brain.mood(r[1], env, now))
            Brain.animate(r[0], m[0], now)
            Brain.animate(r[1], m[1], now)
            val w = kind.w.toFloat()
            val h = kind.h.toFloat()
            val size = h * 0.86f
            Renderer.draw(c, w * 0.25f, h / 2f, size, pets[0], r[0], m[0], env, step, now)
            Renderer.draw(c, w * 0.75f, h / 2f, size, pets[1], r[1], m[1], env, step, now)
            if (pr.phase >= 1) {
                val dir = if (pr.thrower == 0) 1f else -1f
                val fromX = w * (if (pr.thrower == 0) 0.25f else 0.75f) + dir * size * 0.34f
                val toX = w * (if (pr.thrower == 0) 0.75f else 0.25f) - dir * size * 0.30f
                val y0 = h * 0.5f - size * 0.05f
                if (pr.phase == 1) {
                    Renderer.drawPlane(c, fromX, y0, if (dir > 0) -20f else 200f, size * 0.17f, dir < 0)
                } else {
                    val p = ((now - pr.phaseStart) / FLY_MS.toFloat()).coerceIn(0f, 1f)
                    val arc = size * 0.28f
                    val x = fromX + (toX - fromX) * p
                    val y = y0 - (sin(PI * p) * arc).toFloat()
                    val dxp = toX - fromX
                    val dyp = -(arc * PI * cos(PI * p)).toFloat()
                    val ang = Math.toDegrees(atan2(dyp.toDouble(), dxp.toDouble())).toFloat()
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
