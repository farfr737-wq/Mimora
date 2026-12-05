package com.mimora.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.BatteryManager
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.RemoteViews
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

enum class Mood {
    NORMAL, ENERGETIC, TIRED, SLEEP, ANGRY, HAPPY, SICK, MAP, MUSIC, STARTLED,
    LOVE, HOT, THINK, WALK, GLOW, SQUINT, DANCE
}

/** Состояние окружающего мира (общее для всех Mimora). */
class Env {
    @Volatile var battery = 100
    @Volatile var charging = false
    @Volatile var temp = 30f
    @Volatile var sickUntil = 0L
    @Volatile var happyUntil = 0L
    @Volatile var loveUntil = 0L
    @Volatile var far = false
    @Volatile var music = false
    @Volatile var distance = -1f
    @Volatile var moving = false
    @Volatile var lux = -1f
    @Volatile var winter = false
    @Volatile var cells = 0
    @Volatile var stars = 0

    @Volatile var speech: String? = null
    @Volatile var speechUntil = 0L
    @Volatile var speechPrio = 0
    @Volatile var speechSlot = 0

    @Volatile var pendingPlaceId: String? = null
    @Volatile var pendingUntil = 0L

    @Volatile var lookHint = 0f
    @Volatile var lookHintUntil = 0L

    /** Уровень исследователя: 0 — ничего, 1 — антенна, 2 — кепка, 3 — корона. */
    val level: Int
        get() = when {
            cells >= 1000 -> 3
            cells >= 250 -> 2
            cells >= 40 -> 1
            else -> 0
        }
}

/** Состояние одного конкретного питомца. */
class PetRt {
    var lookX = 0f
    var lookY = 0f
    var tx = 0f
    var ty = 0f
    var nextLook = 0L
    var blinkStart = -10_000L
    var nextBlink = 0L
    var angryUntil = 0L
    var startledUntil = 0L
    var happyUntil = 0L
    var loveUntil = 0L
    var danceUntil = 0L
    var rainbowUntil = 0L
    var poseUntil = 0L
    var poseDir = 0
    var lastT = 0L

    // плавное визуальное состояние (обновляется в Renderer)
    var drawT = 0L
    var phase = 0f
    var bob = 0f
    var freq = 2f
    var rot = 0f
    var sway = 0f
    var open = 1f
    var droop = 0f
    var lift = 0f
    var tilt = 0f
    var pose = 0f
    var angry = 0f
    var sick = 0f
    var happy = 0f
    var love = 0f
    var hot = 0f
    var glow = 0f
    var squint = 0f
    var blush = 0f
    var lastMood = Mood.NORMAL
    var fade = 1f

    // секретные серии нажатий
    var tapCount = 0
    var tapFirst = 0L
}

/** Состояние одного виджета на рабочем столе. */
class WRt {
    var bubbleK = 0f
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

object Chatter {
    private val idle = arrayOf(
        "Привет!", "Чем займёмся?", "Я тут, если что.", "Как дела?",
        "Хочу гулять!", "Смотри, как я умею моргать!", "Не тыкай, я щекотки боюсь…"
    )

    fun pick(env: Env): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val l = ArrayList<String>()
        if (env.charging) {
            l.add("Ммм, заряжаемся!")
            l.add("Энергия течёт!")
        }
        if (!env.charging && env.battery <= 15) {
            l.add("Мне совсем плохо… зарядку бы.")
            l.add("Силы на нуле…")
        } else if (!env.charging && env.battery <= 30) {
            l.add("Что-то я устал…")
        }
        if (env.temp >= 41f) l.add("Жарко! Дай остыть!")
        if (hour in 0..4) l.add("Zzz… почему ты не спишь?")
        if (hour in 5..9) l.add("Доброе утро!")
        if (hour in 22..23) l.add("Пора спать?")
        if (env.far) l.add("Как далеко мы ушли!")
        if (env.music) l.add("Классная песня!")
        if (env.winter) l.add("Скоро Новый год!")
        if (env.stars > 0) l.add("Я уже нашёл звёздочек: ${env.stars}!")
        if (env.cells < 40) l.add("Давай погуляем и откроем карту!")
        for (s in idle) l.add(s)
        return l[Random.nextInt(l.size)]
    }
}

object Brain {
    fun mood(rt: PetRt, env: Env, now: Long): Mood {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when {
            now < env.sickUntil -> Mood.SICK
            now < rt.angryUntil -> Mood.ANGRY
            now < rt.startledUntil -> Mood.STARTLED
            now < rt.danceUntil -> Mood.DANCE
            now < rt.loveUntil || now < env.loveUntil -> Mood.LOVE
            now < rt.happyUntil || now < env.happyUntil -> Mood.HAPPY
            env.pendingPlaceId != null && now < env.pendingUntil -> Mood.THINK
            hour in 0..5 && !env.charging && !Nav.active -> Mood.SLEEP
            env.temp >= 41f -> Mood.HOT
            env.battery <= 30 && !env.charging -> Mood.TIRED
            Nav.active -> Mood.MAP
            env.moving -> Mood.WALK
            env.far -> Mood.MAP
            env.lux in 0f..6f -> Mood.GLOW
            env.lux > 25000f -> Mood.SQUINT
            env.music -> Mood.MUSIC
            env.charging || env.battery >= 80 -> Mood.ENERGETIC
            else -> Mood.NORMAL
        }
    }

    private fun rnd() = Random.nextFloat() * 2f - 1f

    fun animate(rt: PetRt, env: Env, mood: Mood, now: Long) {
        val dt = if (rt.lastT == 0L) 0.1f else ((now - rt.lastT) / 1000f).coerceIn(0f, 1f)
        rt.lastT = now
        if (now < env.lookHintUntil && mood != Mood.SLEEP) {
            rt.tx = env.lookHint
            rt.ty = 0.2f
            rt.nextLook = now + 200
        } else if (now >= rt.nextLook) {
            when (mood) {
                Mood.ENERGETIC, Mood.HAPPY, Mood.MUSIC, Mood.DANCE -> {
                    rt.tx = rnd(); rt.ty = rnd()
                    rt.nextLook = now + Random.nextLong(450, 1000)
                }
                Mood.NORMAL, Mood.GLOW, Mood.SQUINT -> {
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
                Mood.THINK -> {
                    rt.tx = 0.8f; rt.ty = -0.8f
                    rt.nextLook = now + 600
                }
                Mood.WALK -> {
                    rt.tx = rnd() * 0.6f; rt.ty = 0.1f
                    rt.nextLook = now + Random.nextLong(700, 1500)
                }
                Mood.STARTLED -> {
                    rt.tx = 0f; rt.ty = -0.5f
                    rt.nextLook = now + 500
                }
                Mood.HOT -> {
                    rt.tx = rnd() * 0.3f; rt.ty = 0.3f
                    rt.nextLook = now + 800
                }
                else -> {
                    rt.tx = 0f; rt.ty = 0f
                    rt.nextLook = now + 600
                }
            }
        }
        val k = 1f - exp(-dt * 9f)
        rt.lookX += (rt.tx - rt.lookX) * k
        rt.lookY += (rt.ty - rt.lookY) * k
        if (now >= rt.nextBlink) {
            rt.blinkStart = now
            rt.nextBlink = now + if (mood == Mood.TIRED) Random.nextLong(1500, 3000) else Random.nextLong(2200, 5500)
        }
    }
}

object Engine {
    const val FRAME_BUSY_MS = 140L
    const val FRAME_CALM_MS = 240L
    private const val WIND_MS = 400L
    private const val FLY_MS = 1800L

    val env = Env()

    @Volatile var appVisible = false
    @Volatile var sayHook: ((String, Int) -> Unit)? = null

    enum class Kind(val cls: String, val slots: Int, val w: Int, val h: Int) {
        S1(Widget1x1::class.java.name, 1, 220, 220),
        S2(Widget2x2::class.java.name, 1, 340, 340),
        S3(Widget3x3::class.java.name, 1, 440, 440),
        W24(Widget2x4::class.java.name, 2, 660, 330)
    }

    private val rts = HashMap<String, PetRt>()
    private val wrts = HashMap<Int, WRt>()
    private val pairs = HashMap<Int, PairRt>()
    private var busy = false
    private var lastSlow = 0L
    private var nextChatter = 0L
    private var lastSayAt = 0L
    private var sayCounter = 0

    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val bpath = Path()
    private val brect = RectF()

    private fun rt(id: Int, slot: Int) = rts.getOrPut("$id:$slot") { PetRt() }

    fun forget(id: Int) {
        rts.keys.removeAll { it.startsWith("$id:") }
        pairs.remove(id)
        wrts.remove(id)
    }

    fun frameMs(): Long = if (busy) FRAME_BUSY_MS else FRAME_CALM_MS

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
        env.temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) / 10f
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val ch = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        if (ch && !env.charging) env.happyUntil = maxOf(env.happyUntil, System.currentTimeMillis() + 2500)
        env.charging = ch
    }

    /** Подгружает карту-туман, чтобы знать уровень исследователя. */
    fun syncWorld(ctx: Context) {
        Fog.load(ctx)
        env.cells = Fog.count
        env.stars = Fog.stars
    }

    /** Новый друг: все радуются. */
    fun celebrate() {
        env.happyUntil = System.currentTimeMillis() + 4500
    }

    // ---------- речь ----------

    fun say(text: String, ms: Long = 5500L, prio: Int = 1) {
        val now = System.currentTimeMillis()
        if (now < env.speechUntil && prio < env.speechPrio) return
        if (prio < 2 && now - lastSayAt < 7000L) return
        env.speech = text
        env.speechUntil = now + ms
        env.speechPrio = prio
        env.speechSlot = sayCounter++ % 2
        lastSayAt = now
        sayHook?.invoke(text, prio)
    }

    /** Вопрос про место: тапни по Mimora в течение ~25 секунд — и он поведёт. */
    fun ask(p: Place, text: String) {
        val now = System.currentTimeMillis()
        env.pendingPlaceId = p.id
        env.pendingUntil = now + 25_000L
        say("$text Тапни — поведу!", 9000L, 2)
    }

    // ---------- нажатия ----------

    fun tap(ctx: Context, id: Int, slot: Int) {
        val now = System.currentTimeMillis()
        val r = rt(id, slot)

        val pid = env.pendingPlaceId
        if (pid != null && now < env.pendingUntil) {
            env.pendingPlaceId = null
            val p = Places.find(ctx, pid)
            val l = Locator.last
            if (p != null && l != null) {
                say("Тогда идём ${p.goPhrase()}!", 4000L, 3)
                Nav.startTo(ctx, p, l.latitude, l.longitude, true)
            } else {
                say("Не вижу, где мы… включи геолокацию", 5000L, 3)
            }
            safeRender(ctx, id)
            return
        }

        if (now - r.tapFirst > 1400L) {
            r.tapFirst = now
            r.tapCount = 0
        }
        r.tapCount++
        val used = try {
            Bond.visit(ctx)
            Bond.used(ctx)
        } catch (_: Exception) {
            true
        }
        when {
            // радуется тапам, только когда привык к хозяину
            used && r.tapCount >= 12 -> {
                r.rainbowUntil = now + 12_000L
                r.danceUntil = now + 12_000L
                r.angryUntil = 0L
                r.tapCount = 0
                say("Секрет! Радужный режим!", 5000L, 3)
            }
            used && r.tapCount >= 7 -> {
                r.danceUntil = now + 8000L
                r.angryUntil = 0L
                say("Танцуем!", 3500L, 3)
            }
            used && r.tapCount == 3 -> {
                r.angryUntil = 0L
                r.happyUntil = now + 2500L
                say("Хи-хи, щекотно!", 2500L, 3)
            }
            used -> {
                r.angryUntil = 0L
                r.happyUntil = now + 2200L
                if (Random.nextInt(4) == 0) r.loveUntil = now + 2000L
            }
            else -> {
                r.angryUntil = now + 3000L
                if (pairs.containsKey(id)) rt(id, 1 - slot).startledUntil = now + 1000L
                if (r.tapCount == 5) {
                    try {
                        Bond.rough(ctx)
                    } catch (_: Exception) {
                    }
                    say("Не тыкай так! Я ещё не привык к тебе…", 4500L, 3)
                }
            }
        }
        safeRender(ctx, id)
    }

    private fun safeRender(ctx: Context, id: Int) {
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

    // ---------- главный цикл ----------

    fun tick(ctx: Context) {
        val now = System.currentTimeMillis()
        busy = false
        if (now - lastSlow >= 30_000L) {
            lastSlow = now
            val cal = Calendar.getInstance()
            val m = cal.get(Calendar.MONTH)
            val d = cal.get(Calendar.DAY_OF_MONTH)
            env.winter = (m == Calendar.DECEMBER && d >= 15) || (m == Calendar.JANUARY && d <= 10)
            try {
                PlaceBrain.timeNudge(ctx)
            } catch (_: Exception) {
            }
        }
        if (nextChatter == 0L) nextChatter = now + 30_000L
        if (now >= nextChatter) {
            nextChatter = now + Random.nextLong(70_000L, 150_000L)
            say(Chatter.pick(env), 4500L, 0)
        }
        env.moving = Locator.isMoving(now)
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

    private fun calm(m: Mood) =
        m == Mood.NORMAL || m == Mood.SLEEP || m == Mood.TIRED || m == Mood.MAP || m == Mood.GLOW

    private fun updatePair(pr: PairRt, rts: Array<PetRt>, moods: Array<Mood>, now: Long) {
        if (pr.nextAt == 0L) pr.nextAt = now + Random.nextLong(2500, 6000)
        val ok = moods.all { it == Mood.NORMAL || it == Mood.ENERGETIC || it == Mood.MUSIC }
        when (pr.phase) {
            0 -> if (now >= pr.nextAt && ok) {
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
                    if (pr.chain >= 3) {
                        // серия поймана — оба влюблённо радуются
                        rts[0].loveUntil = now + 3000
                        rts[1].loveUntil = now + 3000
                        pr.chain = 0
                        pr.nextAt = now + Random.nextLong(12000, 20000)
                    } else if (Random.nextFloat() < 0.85f) {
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
        val w = kind.w.toFloat()
        val h = kind.h.toFloat()

        val wr = wrts.getOrPut(id) { WRt() }
        val dt = if (wr.lastT == 0L) 0.05f else ((now - wr.lastT) / 1000f).coerceIn(0f, 0.5f)
        wr.lastT = now
        val speaking = env.speech != null && now < env.speechUntil
        wr.bubbleK += ((if (speaking) 1f else 0f) - wr.bubbleK) * (1f - exp(-dt * 7f))
        val bk = wr.bubbleK
        val ke = bk * bk * (3f - 2f * bk)
        if (speaking || bk > 0.02f) busy = true
        val sizeF = 0.78f - 0.22f * ke
        val cyF = 0.5f + 0.17f * ke

        if (kind.slots == 1) {
            val r = rt(id, 0)
            val m = Brain.mood(r, env, now)
            Brain.animate(r, env, m, now)
            if (!calm(m) || r.fade < 1f) busy = true
            val size = min(w, h) * sizeF
            Renderer.draw(c, w / 2f, h * cyF, size, pets[0], r, m, env, now)
            if (bk > 0.02f) env.speech?.let { drawBubble(c, it, w * 0.03f, h * 0.03f, w * 0.94f, h * 0.30f, w / 2f, bk) }
        } else {
            val pr = pairs.getOrPut(id) { PairRt() }
            val r = arrayOf(rt(id, 0), rt(id, 1))
            updatePair(pr, r, arrayOf(Brain.mood(r[0], env, now), Brain.mood(r[1], env, now)), now)
            val m = arrayOf(Brain.mood(r[0], env, now), Brain.mood(r[1], env, now))
            Brain.animate(r[0], env, m[0], now)
            Brain.animate(r[1], env, m[1], now)
            if (!calm(m[0]) || !calm(m[1]) || r[0].fade < 1f || r[1].fade < 1f) busy = true
            val size = h * sizeF
            val cy = h * cyF
            Renderer.draw(c, w * 0.25f, cy, size, pets[0], r[0], m[0], env, now)
            Renderer.draw(c, w * 0.75f, cy, size, pets[1], r[1], m[1], env, now)
            if (pr.phase >= 1) {
                busy = true
                val dir = if (pr.thrower == 0) 1f else -1f
                val fromX = w * (if (pr.thrower == 0) 0.25f else 0.75f) + dir * size * 0.34f
                val toX = w * (if (pr.thrower == 0) 0.75f else 0.25f) - dir * size * 0.30f
                val y0 = cy - size * 0.05f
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
            if (bk > 0.02f) {
                val slot = env.speechSlot % 2
                val px = w * (if (slot == 0) 0.25f else 0.75f)
                val bw = w * 0.56f
                val bx = (px - bw / 2f).coerceIn(w * 0.02f, w * 0.98f - bw)
                env.speech?.let { drawBubble(c, it, bx, h * 0.03f, bw, h * 0.30f, px, bk) }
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

    /** Речевой пузырь: белая плашка с хвостиком и текстом, который сам подбирает размер. */
    private fun drawBubble(c: Canvas, text: String, x: Float, y: Float, w: Float, h: Float, tailX: Float, alpha: Float) {
        val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        val r = h * 0.28f
        bubblePaint.color = Color.argb(a, 255, 255, 255)
        brect.set(x, y, x + w, y + h)
        c.drawRoundRect(brect, r, r, bubblePaint)
        val tw = h * 0.16f
        val tx = tailX.coerceIn(x + r, x + w - r)
        bpath.reset()
        bpath.moveTo(tx - tw, y + h - 1f)
        bpath.lineTo(tx, y + h + h * 0.22f)
        bpath.lineTo(tx + tw, y + h - 1f)
        bpath.close()
        c.drawPath(bpath, bubblePaint)

        val pad = h * 0.10f
        val innerW = (w - 2f * pad).toInt().coerceAtLeast(10)
        val innerH = h - 2f * pad
        var sz = h * 0.34f
        val minSz = h * 0.14f
        textPaint.color = Color.argb(a, 16, 21, 28)
        textPaint.typeface = Typeface.DEFAULT_BOLD
        var lay: StaticLayout
        while (true) {
            textPaint.textSize = sz
            lay = StaticLayout.Builder.obtain(text, 0, text.length, textPaint, innerW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .build()
            if (lay.height <= innerH || sz <= minSz) break
            sz -= 1.5f
        }
        c.save()
        c.clipRect(x, y, x + w, y + h)
        c.translate(x + pad, y + pad + (innerH - lay.height) / 2f)
        lay.draw(c)
        c.restore()
    }
}
