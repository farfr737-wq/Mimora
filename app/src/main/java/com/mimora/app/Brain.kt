package com.mimora.app

import android.graphics.Color
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

internal const val PIF = 3.14159265f

enum class Mood {
    NORMAL, ENERGETIC, TIRED, SLEEP, ANGRY, HAPPY, SICK, MAP, MUSIC, STARTLED,
    LOVE, DIZZY, HOT, HUNGRY, LONELY, BORED, SUNNY, DARK, FULL, SULK, RAINBOW, PARTY
}

/** Короткие «причуды»: случайные действия поверх настроения. */
enum class Quirk(val ms: Long) {
    NONE(0), HOP(750), SPIN(950), WINK(520), STRETCH(1300), YAWN(1900), SNEEZE(1200),
    PEEK(1500), SHIVER(900), LOOK_AROUND(2500), EYE_ROLL(1500), WIGGLE(850),
    DOUBLE_BLINK(480), HEARTS(1600), GIGGLE(900)
}

/** Состояние окружающего мира (общее для всех Mimora). */
class Env {
    @Volatile var battery = 100
    @Volatile var charging = false
    @Volatile var sickUntil = 0L
    @Volatile var happyUntil = 0L
    @Volatile var far = false
    @Volatile var music = false
    @Volatile var distance = -1f
    @Volatile var tempC = 25f
    @Volatile var lux = -1f          // -1 = датчика нет / ещё нет данных
    @Volatile var online = true
    @Volatile var headset = false
    @Volatile var tiltX = 0f         // сглаженное ускорение по оси X, м/с²
}

class Particle(
    var x: Float, var y: Float, var vx: Float, var vy: Float,
    var life: Float, val maxLife: Float, val type: Int, val size: Float,
    val color: Int, val g: Float
)

/** Состояние одного конкретного питомца. */
class PetRt {
    var petId = ""
    var lookX = 0f; var lookY = 0f; var tx = 0f; var ty = 0f
    var nextLook = 0L
    var blinkStart = -10_000L; var nextBlink = 0L; var blinkMs = 260L

    var angryUntil = 0L; var startledUntil = 0L; var happyUntil = 0L
    var loveUntil = 0L; var dizzyUntil = 0L; var sulkUntil = 0L
    var rainbowUntil = 0L; var partyUntil = 0L
    var poseUntil = 0L; var poseDir = 0
    var lastT = 0L
    var lastTouch = System.currentTimeMillis()
    var affection = 10f
    val taps = ArrayList<Long>()
    val phase = Random.nextFloat() * 6.28f

    var cur = Mood.NORMAL
    var moodSince = 0L
    var bdayStamp = -1
    var bday = false

    var quirk = Quirk.NONE
    var quirkStart = 0L
    var nextQuirk = 0L
    var qEvents = 0
    var winkSide = 1

    // сглаженная поза
    var dx = 0f; var dy = 0f; var rot = 0f; var sx = 1f; var sy = 1f
    var eyeMul = 1f; var mouthAdd = 0f
    var lean = 0f; var leanS = 0f

    // сглаженное лицо
    var open = 1f; var arc = 0f; var spiral = 0f; var anger = 0f; var heart = 0f
    var shades = 0f; var curve = 0.15f; var mouthOpen = 0f; var wave = 0f
    var blush = 0f; var mouthVis = 1f; var glow = 0f
    var tintAmt = 0f; val tint = floatArrayOf(0f, 0f, 0f)
    var eyeAmt = 0f; val eyeCol = floatArrayOf(255f, 255f, 255f)

    val parts = ArrayList<Particle>()
    var acc1 = 0f; var acc2 = 0f; var acc3 = 0f
}

/** Игра в самолётики и нежности между двумя Mimora в виджете 2×4. */
class PairRt {
    var phase = 0 // 0 ждём, 1 замах, 2 полёт
    var thrower = 0
    var phaseStart = 0L
    var nextAt = 0L
    var chain = 0
    var hit = false
    var hug = 0f
    var hugUntil = 0L
    var stuckUntil = 0L
    var stuckTarget = 0
    var lastT = 0L
    val seqT = ArrayList<Long>()
    val seqS = ArrayList<Int>()
    val prevAngry = BooleanArray(2)
}

object Clock {
    var hour = 12; var dow = 1; var month = 1; var day = 1; var year = 2026
    private var last = 0L

    fun refresh(now: Long) {
        if (last != 0L && now - last < 15_000L) return
        last = now
        val c = Calendar.getInstance()
        hour = c.get(Calendar.HOUR_OF_DAY)
        dow = c.get(Calendar.DAY_OF_WEEK)
        month = c.get(Calendar.MONTH) + 1
        day = c.get(Calendar.DAY_OF_MONTH)
        year = c.get(Calendar.YEAR)
    }

    fun santaSeason() = (month == 12 && day >= 20) || (month == 1 && day <= 7)
    fun newYearNight() = (month == 12 && day == 31 && hour >= 22) || (month == 1 && day == 1 && hour < 2)
    fun valentine() = month == 2 && day == 14
    fun weekendEvening() = (dow == Calendar.FRIDAY || dow == Calendar.SATURDAY) && hour in 18..23
}

object Brain {
    const val P_HEART = 0; const val P_NOTE = 1; const val P_SPARK = 2; const val P_STAR = 3
    const val P_Z = 4; const val P_DROP = 5; const val P_CONF = 6; const val P_PUFF = 7; const val P_BUB = 8

    private val URGENT = setOf(
        Mood.ANGRY, Mood.STARTLED, Mood.SICK, Mood.DIZZY, Mood.LOVE,
        Mood.HAPPY, Mood.RAINBOW, Mood.SULK
    )
    private val CALM = setOf(
        Mood.NORMAL, Mood.ENERGETIC, Mood.MUSIC, Mood.BORED, Mood.SUNNY, Mood.FULL, Mood.PARTY
    )
    private val confetti = intArrayOf(
        0xFFFF5C8A.toInt(), 0xFFFFD60A.toInt(), 0xFF30D158.toInt(),
        0xFF0A84FF.toInt(), 0xFFBF5AF2.toInt(), 0xFFFF9F0A.toInt()
    )

    private fun rnd() = Random.nextFloat() * 2f - 1f

    // ───────────────────────── выбор настроения ─────────────────────────

    private fun isBirthday(pet: Pet, rt: PetRt): Boolean {
        if (pet.born <= 0L) return false
        val stamp = Clock.month * 100 + Clock.day
        if (rt.bdayStamp != stamp) {
            rt.bdayStamp = stamp
            val c = Calendar.getInstance().apply { timeInMillis = pet.born }
            rt.bday = c.get(Calendar.MONTH) + 1 == Clock.month &&
                c.get(Calendar.DAY_OF_MONTH) == Clock.day && c.get(Calendar.YEAR) < Clock.year
        }
        return rt.bday
    }

    private fun raw(pet: Pet, rt: PetRt, env: Env, now: Long): Mood {
        Clock.refresh(now)
        val h = Clock.hour
        val lux = env.lux
        val nightSleep = h in 0..5 || (lux in 0f..1.5f && (h >= 22 || h < 7))
        return when {
            now < rt.sulkUntil -> Mood.SULK
            now < env.sickUntil -> Mood.SICK
            now < rt.dizzyUntil -> Mood.DIZZY
            now < rt.angryUntil -> Mood.ANGRY
            now < rt.rainbowUntil -> Mood.RAINBOW
            now < rt.startledUntil -> Mood.STARTLED
            now < rt.loveUntil -> Mood.LOVE
            now < rt.happyUntil || now < env.happyUntil -> Mood.HAPPY
            nightSleep && !env.charging -> Mood.SLEEP
            env.battery <= 30 && !env.charging -> Mood.TIRED
            env.tempC >= 41f -> Mood.HOT
            env.far -> Mood.MAP
            !env.online -> Mood.LONELY
            env.music -> Mood.MUSIC
            lux in 0f..3f && h in 7..21 -> Mood.DARK
            lux > 12_000f -> Mood.SUNNY
            env.battery >= 100 && env.charging -> Mood.FULL
            now < rt.partyUntil || isBirthday(pet, rt) || Clock.newYearNight() -> Mood.PARTY
            env.battery in 31..55 && !env.charging && (h in 12..14 || h in 18..20) -> Mood.HUNGRY
            now - rt.lastTouch > 10 * 60_000L && env.battery < 80 -> Mood.BORED
            env.charging || env.battery >= 80 -> Mood.ENERGETIC
            else -> Mood.NORMAL
        }
    }

    /** Настроение с «гистерезисом»: фоновые настроения не дёргаются чаще раза в 1.5 с. */
    fun current(pet: Pet, rt: PetRt, env: Env, now: Long): Mood {
        val m = raw(pet, rt, env, now)
        if (m != rt.cur) {
            if (m !in URGENT && rt.cur !in URGENT && now - rt.moodSince < 1500L) return rt.cur
            rt.cur = m
            rt.moodSince = now
        }
        return rt.cur
    }

    fun startQuirk(rt: PetRt, q: Quirk, now: Long) {
        rt.quirk = q
        rt.quirkStart = now
        rt.qEvents = 0
        rt.winkSide = if (Random.nextBoolean()) 1 else -1
    }

    // ───────────────────────── главный цикл анимации ─────────────────────────

    fun animate(pet: Pet, rt: PetRt, mood: Mood, env: Env, now: Long) {
        val dt = if (rt.lastT == 0L) 0.05f else ((now - rt.lastT) / 1000f).coerceIn(0.001f, 0.25f)
        rt.lastT = now
        val t = now / 1000f + rt.phase
        updateQuirk(rt, mood, env, now)
        updateGaze(rt, mood, env, now, dt)
        updateBlink(rt, mood, now)
        pose(rt, mood, env, now, t, dt)
        face(rt, mood, env, now, t, dt)
        particles(rt, mood, env, now, dt)
    }

    // ───────────────────────── взгляд и моргание ─────────────────────────

    private fun updateGaze(rt: PetRt, mood: Mood, env: Env, now: Long, dt: Float) {
        val qp = ((now - rt.quirkStart) / maxOf(1L, rt.quirk.ms).toFloat()).coerceIn(0f, 1f)
        if (rt.quirk == Quirk.LOOK_AROUND) {
            val xs = floatArrayOf(-0.9f, 0.9f, 0f, -0.6f, 0.8f, 0f)
            val i = (qp * 5.99f).toInt()
            rt.tx = xs[i]; rt.ty = if (i % 2 == 0) -0.2f else 0.3f
            rt.nextLook = now + 200
        } else if (rt.quirk == Quirk.EYE_ROLL) {
            val a = qp * 2f * PIF
            rt.tx = kotlin.math.cos(a) * 0.95f; rt.ty = sin(a) * 0.85f
            rt.nextLook = now + 200
        } else if (now >= rt.nextLook) {
            when (mood) {
                Mood.ENERGETIC, Mood.HAPPY, Mood.MUSIC, Mood.LOVE, Mood.PARTY, Mood.FULL, Mood.RAINBOW -> {
                    rt.tx = rnd(); rt.ty = rnd(); rt.nextLook = now + Random.nextLong(450, 1000)
                }
                Mood.NORMAL, Mood.SUNNY -> {
                    rt.tx = rnd(); rt.ty = rnd() * 0.6f; rt.nextLook = now + Random.nextLong(1200, 3000)
                }
                Mood.TIRED -> {
                    rt.tx = rnd() * 0.5f; rt.ty = 0.7f; rt.nextLook = now + Random.nextLong(2500, 4500)
                }
                Mood.MAP -> {
                    rt.tx = if (rt.tx > 0f) -0.9f else 0.9f; rt.ty = 1f; rt.nextLook = now + 900
                }
                Mood.STARTLED -> {
                    rt.tx = 0f; rt.ty = -0.5f; rt.nextLook = now + 500
                }
                Mood.HUNGRY -> {
                    rt.tx = rnd() * 0.4f; rt.ty = 0.7f; rt.nextLook = now + Random.nextLong(1200, 2400)
                }
                Mood.LONELY -> {
                    rt.tx = rnd() * 0.4f; rt.ty = 0.8f; rt.nextLook = now + Random.nextLong(2000, 4000)
                }
                Mood.BORED -> {
                    rt.tx = if (rt.tx > 0f) -0.9f else 0.9f; rt.ty = -0.2f; rt.nextLook = now + Random.nextLong(1800, 3200)
                }
                Mood.DARK -> {
                    rt.tx = rnd(); rt.ty = rnd(); rt.nextLook = now + Random.nextLong(250, 650)
                }
                Mood.HOT -> {
                    rt.tx = rnd() * 0.3f; rt.ty = 0.3f; rt.nextLook = now + 1200
                }
                Mood.SULK -> {
                    rt.tx = 0.95f; rt.ty = 0.2f; rt.nextLook = now + 1500
                }
                else -> {
                    rt.tx = 0f; rt.ty = 0f; rt.nextLook = now + 600
                }
            }
        }
        // наклон телефона: взгляд скатывается в сторону наклона
        if (mood != Mood.SLEEP && mood != Mood.SICK && mood != Mood.DIZZY &&
            rt.quirk != Quirk.LOOK_AROUND && rt.quirk != Quirk.EYE_ROLL && abs(env.tiltX) > 2.2f
        ) {
            rt.tx = (-env.tiltX / 6f).coerceIn(-1f, 1f)
            rt.nextLook = maxOf(rt.nextLook, now + 300)
        }
        val k = 1f - exp(-dt * 10f)
        rt.lookX += (rt.tx - rt.lookX) * k
        rt.lookY += (rt.ty - rt.lookY) * k
    }

    private fun updateBlink(rt: PetRt, mood: Mood, now: Long) {
        if (now >= rt.nextBlink) {
            rt.blinkStart = now
            rt.blinkMs = if (mood == Mood.TIRED) 380L else 260L
            rt.nextBlink = now + if (mood == Mood.TIRED) Random.nextLong(1500, 3000) else Random.nextLong(2200, 5500)
        }
    }

    // ───────────────────────── причуды ─────────────────────────

    private fun gap(mood: Mood): Long = when (mood) {
        Mood.ENERGETIC, Mood.HAPPY, Mood.PARTY, Mood.FULL, Mood.LOVE -> Random.nextLong(1800, 4500)
        Mood.NORMAL, Mood.BORED, Mood.SUNNY -> Random.nextLong(3500, 8000)
        else -> Random.nextLong(5000, 11000)
    }

    private fun pickQuirk(rt: PetRt, mood: Mood, env: Env): Quirk {
        val h = Clock.hour
        val lively = mood == Mood.ENERGETIC || mood == Mood.HAPPY || mood == Mood.PARTY ||
            mood == Mood.FULL || mood == Mood.MUSIC || mood == Mood.LOVE
        val idle = mood == Mood.NORMAL || mood == Mood.BORED || mood == Mood.SUNNY
        val w = FloatArray(Quirk.values().size)
        fun add(q: Quirk, v: Float) { w[q.ordinal] += v }
        if (lively) {
            add(Quirk.HOP, 3f); add(Quirk.WIGGLE, 2f); add(Quirk.WINK, 1.5f); add(Quirk.DOUBLE_BLINK, 1f)
            if (rt.affection >= 20f || env.charging) add(Quirk.SPIN, 1.5f)
        }
        if (idle) {
            add(Quirk.LOOK_AROUND, 3f); add(Quirk.DOUBLE_BLINK, 2f); add(Quirk.WINK, 1.5f)
            add(Quirk.HOP, 1f); add(Quirk.PEEK, 1f); add(Quirk.SNEEZE, 0.5f); add(Quirk.STRETCH, 2f)
        }
        if (mood == Mood.BORED) { add(Quirk.EYE_ROLL, 4f); add(Quirk.YAWN, 3f) }
        if (mood == Mood.TIRED) {
            add(Quirk.YAWN, 4f); add(Quirk.STRETCH, 1.5f)
            if (env.battery <= 15) add(Quirk.SHIVER, 3f)
        }
        if (mood == Mood.DARK || mood == Mood.LONELY) add(Quirk.SHIVER, 2.5f)
        if (mood == Mood.HUNGRY) { add(Quirk.WIGGLE, 1.5f); add(Quirk.LOOK_AROUND, 1.5f) }
        if (mood == Mood.HOT) { add(Quirk.WIGGLE, 2f); add(Quirk.STRETCH, 1f) }
        if (h in 6..9 && (lively || idle)) { add(Quirk.STRETCH, 3f); add(Quirk.YAWN, 3f) }
        else if ((h >= 22 || h <= 5) && (lively || idle)) add(Quirk.YAWN, 2f)
        if (rt.affection >= 60f && (lively || idle)) add(Quirk.HEARTS, 3f)
        if (Clock.valentine() && (lively || idle)) add(Quirk.HEARTS, 3f)
        val sum = w.sum()
        if (sum <= 0f) return Quirk.NONE
        var r = Random.nextFloat() * sum
        for (i in w.indices) {
            r -= w[i]
            if (r <= 0f) return Quirk.values()[i]
        }
        return Quirk.NONE
    }

    private fun updateQuirk(rt: PetRt, mood: Mood, env: Env, now: Long) {
        if (rt.quirk != Quirk.NONE) {
            val p = (now - rt.quirkStart) / rt.quirk.ms.toFloat()
            if (p >= 1f) {
                rt.quirk = Quirk.NONE
                rt.nextQuirk = now + gap(mood)
                return
            }
            when (rt.quirk) {
                Quirk.HOP -> if (p > 0.85f && rt.qEvents == 0) {
                    rt.qEvents = 1
                    sp(rt, P_PUFF, -30f, 46f, -8f, -2f, 0.5f, 3f, 0x99C8CFD8.toInt())
                    sp(rt, P_PUFF, 30f, 46f, 8f, -2f, 0.5f, 3f, 0x99C8CFD8.toInt())
                }
                Quirk.SNEEZE -> if (p > 0.55f && rt.qEvents == 0) {
                    rt.qEvents = 1
                    for (i in 0..4) sp(rt, P_DROP, rnd() * 8f, 28f, rnd() * 26f, 16f + rnd() * 10f, 0.7f, 2.2f, 0xFF9AD4FF.toInt(), 50f)
                    sp(rt, P_PUFF, 0f, 30f, 0f, 6f, 0.6f, 4f, 0x88FFFFFF.toInt())
                }
                Quirk.HEARTS -> {
                    val want = if (p >= 0.75f) 3 else if (p >= 0.45f) 2 else if (p >= 0.15f) 1 else 0
                    while (rt.qEvents < want) {
                        rt.qEvents++
                        sp(rt, P_HEART, rnd() * 28f, -50f, rnd() * 8f, -15f, 1.6f, 6f, 0xFFFF5C8A.toInt())
                    }
                }
                Quirk.DOUBLE_BLINK -> {
                    if (rt.qEvents == 0) { rt.qEvents = 1; rt.blinkStart = now; rt.blinkMs = 200L }
                    else if (rt.qEvents == 1 && p >= 0.5f) { rt.qEvents = 2; rt.blinkStart = now; rt.blinkMs = 200L }
                }
                else -> {}
            }
            return
        }
        if (rt.nextQuirk == 0L) { rt.nextQuirk = now + Random.nextLong(1500, 4000); return }
        if (now < rt.nextQuirk) return
        if (mood == Mood.SLEEP || mood == Mood.MAP || mood == Mood.ANGRY || mood == Mood.SICK ||
            mood == Mood.DIZZY || mood == Mood.STARTLED || mood == Mood.SULK || mood == Mood.RAINBOW
        ) {
            rt.nextQuirk = now + 1500
            return
        }
        // по выходным вечером иногда затевают вечеринку
        if (Clock.weekendEvening() && (mood == Mood.NORMAL || mood == Mood.ENERGETIC) && Random.nextFloat() < 0.12f) {
            rt.partyUntil = now + 9000
            rt.nextQuirk = now + 4000
            return
        }
        val q = pickQuirk(rt, mood, env)
        if (q == Quirk.NONE) rt.nextQuirk = now + gap(mood) else startQuirk(rt, q, now)
    }

    // ───────────────────────── поза (плавная) ─────────────────────────

    private class Pose {
        var dx = 0f; var dy = 0f; var rot = 0f; var sx = 1f; var sy = 1f
        var eyeMul = 1f; var mouthAdd = 0f
        fun reset() { dx = 0f; dy = 0f; rot = 0f; sx = 1f; sy = 1f; eyeMul = 1f; mouthAdd = 0f }
    }

    private val pz = Pose()

    private fun fract(x: Float) = x - kotlin.math.floor(x)
    private fun easeInOut(x: Float) = x * x * (3f - 2f * x)
    private fun easeOut(x: Float): Float { val i = 1f - x; return 1f - i * i * i }

    private fun pose(rt: PetRt, mood: Mood, env: Env, now: Long, t: Float, dt: Float) {
        pz.reset()
        when (mood) {
            Mood.NORMAL, Mood.SUNNY -> {
                pz.sy = 1f + 0.012f * sin(t * 2f); pz.rot = 0.6f * sin(t * 0.8f)
            }
            Mood.ENERGETIC, Mood.FULL -> {
                val h = sin(PIF * fract(t * 2.2f))
                pz.dy = -8f * h; pz.sy = 0.95f + 0.1f * h; pz.sx = 1.05f - 0.07f * h
            }
            Mood.HAPPY, Mood.PARTY -> {
                val h = sin(PIF * fract(t * 3f))
                pz.dy = -10f * h; pz.sy = 0.94f + 0.12f * h; pz.sx = 1.06f - 0.08f * h
                pz.rot = 4f * sin(t * 6f)
            }
            Mood.RAINBOW -> {
                val h = sin(PIF * fract(t * 3.4f))
                pz.dy = -10f * h; pz.rot = 8f * sin(t * 5f); pz.sy = 0.95f + 0.1f * h
            }
            Mood.ANGRY -> {
                pz.dx = 1.6f * sin(t * 38f); pz.sx = 1f + 0.03f * sin(t * 5f); pz.sy = 1f - 0.02f * sin(t * 5f)
            }
            Mood.SICK -> {
                pz.rot = 7f * sin(t * 3f); pz.dx = 1.5f * sin(t * 1.5f); pz.sy = 1f + 0.02f * sin(t * 4f)
            }
            Mood.MUSIC -> {
                val b = sin(t * 6.5f)
                pz.rot = 6f * b; pz.dy = -3f * abs(b); pz.sy = 1f + 0.03f * abs(b)
            }
            Mood.TIRED -> {
                pz.sy = 0.975f + 0.02f * sin(t * 1.2f); pz.dy = 2f; pz.rot = 2f * sin(t * 0.6f)
            }
            Mood.SLEEP -> {
                pz.sy = 1f + 0.03f * sin(t * 1.1f); pz.dy = 2f; pz.rot = 1f * sin(t * 0.5f)
            }
            Mood.STARTLED -> {
                val since = ((now - rt.moodSince) / 220f).coerceIn(0f, 1f)
                pz.dy = -5f * (1f - 0.4f * since); pz.sx = 1f + 0.05f * (1f - since); pz.sy = pz.sx
                pz.dx = 0.8f * sin(t * 40f)
            }
            Mood.LOVE -> {
                val beat = maxOf(0f, sin(t * 7f))
                pz.sx = 1f + 0.05f * beat; pz.sy = pz.sx; pz.rot = 2f * sin(t * 2f)
            }
            Mood.DIZZY -> {
                pz.rot = 10f * sin(t * 2.2f); pz.dx = 4f * sin(t * 2.2f + 1f); pz.sy = 1f + 0.02f * sin(t * 4f)
            }
            Mood.HOT -> {
                pz.sy = 1f + 0.03f * sin(t * 9f); pz.sx = 1f - 0.02f * sin(t * 9f); pz.rot = 1.5f * sin(t * 1.3f)
            }
            Mood.HUNGRY -> {
                pz.sy = 1f + 0.025f * sin(t * 3f); pz.dx = 0.7f * sin(t * 17f) * maxOf(0f, sin(t * 0.7f))
            }
            Mood.LONELY -> {
                pz.dy = 2f; pz.sy = 0.985f + 0.01f * sin(t * 1.4f); pz.rot = 1f * sin(t * 0.9f)
            }
            Mood.BORED -> {
                pz.rot = 3f * sin(t * 0.5f); pz.sy = 1f + 0.01f * sin(t * 1.5f)
            }
            Mood.DARK -> {
                pz.dx = 0.8f * sin(t * 30f); pz.sy = 1.02f
            }
            Mood.SULK -> {
                pz.sx = 0.78f; pz.dx = 6f; pz.dy = 3f; pz.sy = 0.98f + 0.01f * sin(t * 1.5f)
            }
            Mood.MAP -> {
                pz.rot = 2f * sin(t * 1.1f); pz.sy = 1f + 0.01f * sin(t * 2f)
            }
        }

        // причуды
        if (rt.quirk != Quirk.NONE) {
            val p = ((now - rt.quirkStart) / rt.quirk.ms.toFloat()).coerceIn(0f, 1f)
            when (rt.quirk) {
                Quirk.HOP -> {
                    if (p < 0.2f) {
                        val e = easeInOut(p / 0.2f); pz.sy *= 1f - 0.12f * e; pz.sx *= 1f + 0.08f * e; pz.dy += 5f * e
                    } else if (p < 0.85f) {
                        val h = sin(PIF * (p - 0.2f) / 0.65f)
                        pz.dy -= 10f * h; pz.sy *= 1f + 0.07f * h; pz.sx *= 1f - 0.04f * h
                    } else {
                        val e = (p - 0.85f) / 0.15f
                        pz.sy *= 0.9f + 0.1f * e; pz.sx *= 1.07f - 0.07f * e
                    }
                }
                Quirk.SPIN -> {
                    val e = easeInOut(p)
                    pz.rot += 360f * e
                    val s = 1f - 0.2f * sin(PIF * e)
                    pz.sx *= s; pz.sy *= s
                    pz.dy -= 4f * sin(PIF * e)
                }
                Quirk.WINK -> {
                    pz.rot += 3f * sin(PIF * p) * rt.winkSide
                }
                Quirk.STRETCH -> {
                    val e = sin(PIF * p)
                    pz.sy *= 1f + 0.1f * e; pz.sx *= 1f - 0.05f * e; pz.dy -= 3f * e
                    pz.eyeMul = 1f - 0.6f * e
                }
                Quirk.YAWN -> {
                    val e = sin(PIF * p)
                    pz.eyeMul = 1f - 0.85f * e; pz.mouthAdd = e; pz.sy *= 1f + 0.04f * e
                }
                Quirk.SNEEZE -> {
                    if (p < 0.55f) {
                        val e = easeOut(p / 0.55f)
                        pz.rot -= 5f * e; pz.dy -= 2f * e; pz.sy *= 1f + 0.05f * e; pz.eyeMul = 1f - 0.6f * e
                    } else {
                        val e = (p - 0.55f) / 0.45f
                        pz.rot += 8f * (1f - e); pz.dy += 2f * (1f - e); pz.eyeMul = 0.1f; pz.mouthAdd = 1f - e
                    }
                }
                Quirk.PEEK -> {
                    val e = if (p < 0.3f) easeInOut(p / 0.3f) else if (p < 0.65f) 1f else 1f - easeInOut((p - 0.65f) / 0.35f)
                    val ks = 1f - 0.55f * e
                    pz.sy *= ks; pz.dy += 50f * (1f - ks)
                }
                Quirk.SHIVER -> {
                    pz.dx += 1.4f * sin(t * 55f); pz.rot += 1f * sin(t * 47f)
                }
                Quirk.LOOK_AROUND -> {
                    pz.rot += rt.lookX * 2f
                }
                Quirk.EYE_ROLL -> {
                    pz.rot += rt.lookX * 1.5f
                }
                Quirk.WIGGLE -> {
                    pz.rot += 8f * sin(p * PIF * 6f) * (1f - p)
                }
                Quirk.GIGGLE -> {
                    pz.sy *= 1f + 0.05f * sin(p * PIF * 8f); pz.rot += 3f * sin(p * PIF * 8f)
                }
                else -> {}
            }
        }

        // наклон телефона + прижимание к соседу
        val tilt = (env.tiltX / 9.8f).coerceIn(-1f, 1f)
        if (mood != Mood.SLEEP) {
            pz.rot += -tilt * 5f
            pz.dx += -tilt * 4f
        }
        rt.leanS += (rt.lean - rt.leanS) * (1f - exp(-dt * 4f))
        pz.rot += rt.leanS * 5f
        pz.dx += rt.leanS * 3f

        if (now < rt.poseUntil) {
            pz.dy -= 4f
            pz.rot += rt.poseDir * 7f
        }

        val k = 1f - exp(-dt * 14f)
        val kq = 1f - exp(-dt * 20f)
        rt.dx += (pz.dx.coerceIn(-10f, 10f) - rt.dx) * k
        rt.dy += (pz.dy.coerceIn(-12f, 10f) - rt.dy) * k
        rt.sx += (pz.sx - rt.sx) * k
        rt.sy += (pz.sy - rt.sy) * k
        if (rt.quirk != Quirk.SPIN) {
            rt.rot %= 360f
            if (rt.rot > 180f) rt.rot -= 360f else if (rt.rot < -180f) rt.rot += 360f
        }
        // угол без сглаживания у вращения, чтобы не «откатывался» назад на полном обороте
        rt.rot = if (rt.quirk == Quirk.SPIN) pz.rot else rt.rot + (pz.rot - rt.rot) * k
        rt.eyeMul += (pz.eyeMul - rt.eyeMul) * kq
        rt.mouthAdd += (pz.mouthAdd - rt.mouthAdd) * kq
    }

    // ───────────────────────── лицо (плавное) ─────────────────────────

    private class FaceT {
        var open = 1f; var arc = 0f; var spiral = 0f; var anger = 0f; var heart = 0f
        var shades = 0f; var curve = 0.15f; var mouthOpen = 0f; var wave = 0f
        var blush = 0f; var mouthVis = 1f; var glow = 0f
        var tintAmt = 0f; var tr = 0f; var tg = 0f; var tb = 0f
        var eyeAmt = 0f; var er = 255f; var eg = 255f; var eb = 255f
        fun reset() {
            open = 1f; arc = 0f; spiral = 0f; anger = 0f; heart = 0f; shades = 0f; curve = 0.15f
            mouthOpen = 0f; wave = 0f; blush = 0f; mouthVis = 1f; glow = 0f; tintAmt = 0f; eyeAmt = 0f
        }
        fun tint(c: Int, a: Float) { tintAmt = a; tr = Color.red(c).toFloat(); tg = Color.green(c).toFloat(); tb = Color.blue(c).toFloat() }
        fun eye(c: Int, a: Float) { eyeAmt = a; er = Color.red(c).toFloat(); eg = Color.green(c).toFloat(); eb = Color.blue(c).toFloat() }
    }

    private val ft = FaceT()
    private val hsv = FloatArray(3)

    private fun face(rt: PetRt, mood: Mood, env: Env, now: Long, t: Float, dt: Float) {
        val f = ft
        f.reset()
        when (mood) {
            Mood.NORMAL -> { f.curve = 0.15f }
            Mood.ENERGETIC -> { f.open = 1.1f; f.curve = 0.5f }
            Mood.TIRED -> { f.open = if (env.battery <= 15) 0.32f else 0.55f; f.curve = -0.1f }
            Mood.SLEEP -> { f.open = 0.06f; f.curve = 0f; f.mouthOpen = 0.12f + 0.1f * sin(t * 1.1f) }
            Mood.ANGRY -> {
                f.anger = 1f; f.curve = -0.6f; f.blush = 0.7f
                f.tint(0xFFB3261E.toInt(), 0.55f); f.eye(0xFFFF3B30.toInt(), 1f)
            }
            Mood.HAPPY -> { f.arc = 1f; f.curve = 1f; f.blush = 1f }
            Mood.SICK -> {
                f.spiral = 1f; f.curve = -0.3f; f.wave = 1f
                f.tint(0xFF3F8F3F.toInt(), 0.5f); f.eye(0xFFD7F5A8.toInt(), 1f)
            }
            Mood.MAP -> { f.open = 0.8f; f.mouthVis = 0f }
            Mood.MUSIC -> { f.open = 1f; f.arc = 0.35f; f.curve = 0.6f; f.mouthOpen = 0.25f + 0.2f * abs(sin(t * 6.5f)) }
            Mood.STARTLED -> { f.open = 1.15f; f.mouthOpen = 1f; f.curve = 0f }
            Mood.LOVE -> { f.heart = 1f; f.curve = 0.9f; f.blush = 1f; f.tint(0xFFFF7AA8.toInt(), 0.12f) }
            Mood.DIZZY -> { f.spiral = 1f; f.curve = if (sin(t * 2.2f) > 0f) -0.3f else 0.3f }
            Mood.HOT -> {
                f.open = 0.7f; f.curve = -0.4f; f.mouthOpen = 0.4f + 0.15f * sin(t * 9f)
                f.blush = 0.5f; f.tint(0xFFFF8A3D.toInt(), 0.38f)
            }
            Mood.HUNGRY -> { f.open = 0.9f; f.curve = -0.2f; f.mouthOpen = 0.18f + 0.14f * sin(t * 3f) }
            Mood.LONELY -> { f.open = 0.85f; f.curve = -0.7f; f.tint(0xFF4A7BD0.toInt(), 0.15f) }
            Mood.BORED -> { f.open = 0.55f; f.curve = -0.15f }
            Mood.SUNNY -> { f.shades = 1f; f.curve = 0.5f }
            Mood.DARK -> { f.open = 1.2f; f.curve = -0.1f; f.glow = 1f; f.eye(0xFFFFFFFF.toInt(), 0.45f) }
            Mood.FULL -> { f.arc = 0.6f; f.curve = 1f; f.blush = 0.6f; f.tint(0xFF30D158.toInt(), 0.1f) }
            Mood.SULK -> { f.open = 0.12f; f.curve = -0.8f; f.tint(0xFF6B7885.toInt(), 0.25f) }
            Mood.RAINBOW -> {
                f.arc = 1f; f.curve = 1f; f.blush = 0.8f
                hsv[0] = (now / 6f) % 360f; hsv[1] = 0.55f; hsv[2] = 0.95f
                f.tint(Color.HSVToColor(hsv), 0.75f)
                hsv[0] = (hsv[0] + 180f) % 360f; hsv[1] = 0.9f; hsv[2] = 1f
                f.eye(Color.HSVToColor(hsv), 1f)
            }
            Mood.PARTY -> { f.arc = 0.8f; f.curve = 1f; f.blush = 0.7f }
        }
        if (rt.affection >= 70f && f.blush < 0.25f && mood != Mood.ANGRY && mood != Mood.SICK) f.blush = 0.25f

        val k = 1f - exp(-dt * 9f)
        rt.open += (f.open - rt.open) * k
        rt.arc += (f.arc - rt.arc) * k
        rt.spiral += (f.spiral - rt.spiral) * k
        rt.anger += (f.anger - rt.anger) * k
        rt.heart += (f.heart - rt.heart) * k
        rt.shades += (f.shades - rt.shades) * k
        rt.curve += (f.curve - rt.curve) * k
        rt.mouthOpen += (f.mouthOpen - rt.mouthOpen) * k
        rt.wave += (f.wave - rt.wave) * k
        rt.blush += (f.blush - rt.blush) * k
        rt.mouthVis += (f.mouthVis - rt.mouthVis) * k
        rt.glow += (f.glow - rt.glow) * k
        if (f.tintAmt > 0f) {
            rt.tint[0] += (f.tr - rt.tint[0]) * k; rt.tint[1] += (f.tg - rt.tint[1]) * k; rt.tint[2] += (f.tb - rt.tint[2]) * k
        }
        if (f.eyeAmt > 0f) {
            rt.eyeCol[0] += (f.er - rt.eyeCol[0]) * k; rt.eyeCol[1] += (f.eg - rt.eyeCol[1]) * k; rt.eyeCol[2] += (f.eb - rt.eyeCol[2]) * k
        }
        rt.tintAmt += (f.tintAmt - rt.tintAmt) * k
        rt.eyeAmt += (f.eyeAmt - rt.eyeAmt) * k
    }

    // ───────────────────────── частицы ─────────────────────────

    fun sp(rt: PetRt, type: Int, x: Float, y: Float, vx: Float, vy: Float, life: Float, size: Float, col: Int, g: Float = 0f) {
        if (rt.parts.size < 30) rt.parts.add(Particle(x, y, vx, vy, life, life, type, size, col, g))
    }

    private fun particles(rt: PetRt, mood: Mood, env: Env, now: Long, dt: Float) {
        val it = rt.parts.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life -= dt
            if (p.life <= 0f) { it.remove(); continue }
            p.vy += p.g * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
        }
        val rate1 = when (mood) {
            Mood.LOVE -> 2.5f; Mood.HAPPY -> 4f; Mood.PARTY -> 7f; Mood.RAINBOW -> 8f
            Mood.MUSIC -> 2.2f; Mood.SLEEP -> 0.45f; Mood.SICK -> 1.2f; Mood.HOT -> 1.4f
            Mood.ANGRY -> 5f; Mood.LONELY -> 0.5f; Mood.HUNGRY -> 0.5f; Mood.FULL -> 2f
            Mood.SULK -> 0.6f; else -> 0f
        }
        rt.acc1 += rate1 * dt
        while (rt.acc1 >= 1f) {
            rt.acc1 -= 1f
            when (mood) {
                Mood.LOVE -> sp(rt, P_HEART, rnd() * 30f, -50f, rnd() * 6f, -14f, 1.6f, 5f + Random.nextFloat() * 2f, 0xFFFF5C8A.toInt())
                Mood.HAPPY -> sp(rt, P_SPARK, rnd() * 50f, -45f + rnd() * 20f, rnd() * 8f, -8f, 0.9f, 4f, 0xFFFFE066.toInt())
                Mood.PARTY -> sp(rt, P_CONF, rnd() * 55f, -62f, rnd() * 10f, 14f + Random.nextFloat() * 6f, 2.2f, 2.6f, confetti[Random.nextInt(confetti.size)])
                Mood.RAINBOW -> {
                    hsv[0] = Random.nextFloat() * 360f; hsv[1] = 0.6f; hsv[2] = 1f
                    sp(rt, P_STAR, rnd() * 52f, rnd() * 52f, rnd() * 8f, -6f, 1.0f, 4f, Color.HSVToColor(hsv))
                }
                Mood.MUSIC -> { val s = if (Random.nextBoolean()) 1f else -1f; sp(rt, P_NOTE, s * 45f, -26f, s * 6f, -14f, 1.5f, 1f, 0) }
                Mood.SLEEP -> sp(rt, P_Z, 28f + rnd() * 4f, -30f, 6f, -9f, 2.6f, 8f, 0)
                Mood.SICK -> sp(rt, P_BUB, rnd() * 14f, 24f, rnd() * 5f, -10f, 1.4f, 3.5f, 0xFFB8F27C.toInt())
                Mood.HOT -> sp(rt, P_DROP, (if (Random.nextBoolean()) -1f else 1f) * (22f + Random.nextFloat() * 8f), -40f, rnd() * 4f, 8f, 1.2f, 3f, 0xFF7DD3FF.toInt(), 40f)
                Mood.ANGRY -> { val s = if (Random.nextBoolean()) 1f else -1f; sp(rt, P_PUFF, s * 30f, -48f, s * 5f, -12f, 0.8f, 3f, 0xCCFF5A4F.toInt()) }
                Mood.LONELY -> { val s = if (Random.nextBoolean()) 1f else -1f; sp(rt, P_DROP, s * 22f + rt.lookX * 4f, 8f, 0f, 10f, 1.3f, 3f, 0xFF7DB7FF.toInt(), 60f) }
                Mood.HUNGRY -> sp(rt, P_DROP, 6f, 36f, 0f, 4f, 1.1f, 2.4f, 0xFFB5E3FF.toInt(), 30f)
                Mood.FULL -> sp(rt, P_SPARK, rnd() * 50f, rnd() * 40f - 10f, 0f, -6f, 0.9f, 3.5f, 0xFFFFE066.toInt())
                Mood.SULK -> sp(rt, P_PUFF, 20f, 20f, 6f, -10f, 1.2f, 3f, 0x88AAB4C0.toInt())
                else -> {}
            }
        }
        // нежность: любимчики пускают сердечки сами, в День святого Валентина — все
        val fond = (rt.affection >= 70f || Clock.valentine()) && (mood == Mood.NORMAL || mood == Mood.ENERGETIC || mood == Mood.BORED)
        rt.acc2 += (if (fond) (if (Clock.valentine()) 0.6f else 0.35f) else 0f) * dt
        while (rt.acc2 >= 1f) {
            rt.acc2 -= 1f
            sp(rt, P_HEART, rnd() * 36f, -48f, rnd() * 5f, -12f, 1.5f, 4.5f, 0xFFFF7AA8.toInt())
        }
        // искры у молнии при зарядке
        rt.acc3 += (if (env.charging && mood != Mood.SLEEP) 1.3f else 0f) * dt
        while (rt.acc3 >= 1f) {
            rt.acc3 -= 1f
            sp(rt, P_SPARK, 38f + rnd() * 5f, 39f + rnd() * 5f, rnd() * 8f, -8f, 0.7f, 2.5f, 0xFFFFD60A.toInt())
        }
    }
}
