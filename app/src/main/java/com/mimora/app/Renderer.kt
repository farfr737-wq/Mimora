package com.mimora.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Рисует Mimora. Координаты в «юнитах»: тело — квадрат от -50 до 50 с центром (0,0).
 * Все параметры (подпрыгивание, глаза, цвет, румянец…) плавно доезжают до целевых значений
 * по времени, поэтому смена настроения выглядит как переход, а не как переключение кадров.
 */
object Renderer {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val rect = RectF()
    private val hsv = FloatArray(3)
    private val cornerFx = CornerPathEffect(2.2f)
    private val TWO_PI = (2.0 * PI).toFloat()

    private fun mix(a: Int, b: Int, t0: Float): Int {
        val t = t0.coerceIn(0f, 1f)
        val r = (Color.red(a) * (1 - t) + Color.red(b) * t).toInt()
        val g = (Color.green(a) * (1 - t) + Color.green(b) * t).toInt()
        val bl = (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt()
        return Color.rgb(r, g, bl)
    }

    private fun al(col: Int, a: Float): Int =
        (col and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255f).toInt() shl 24)

    private fun ease(cur: Float, target: Float, k: Float) = cur + (target - cur) * k

    fun draw(c: Canvas, cx: Float, cy: Float, size: Float, pet: Pet, rt: PetRt, mood: Mood, env: Env, now: Long) {
        val s = size / 100f
        val dt = if (rt.drawT == 0L) 0.016f else ((now - rt.drawT) / 1000f).coerceIn(0f, 0.3f)
        rt.drawT = now
        val tt = (now % 100_000_000L) / 1000f

        // ---- целевые значения для текущего настроения ----
        var bob = 0.6f
        var freq = 2f
        var rot = 0f
        var sway = 0f
        var open = 1f
        var droop = 0f
        var lift = 0f
        var tilt = 0f
        var angry = 0f
        var sick = 0f
        var happy = 0f
        var love = 0f
        var hot = 0f
        var glow = 0f
        var squint = 0f
        var blush = 0f
        when (mood) {
            Mood.ENERGETIC -> { bob = 6f; freq = 7f; open = 1.08f }
            Mood.HAPPY -> { bob = 5f; freq = 8f; happy = 1f; blush = 0.8f }
            Mood.ANGRY -> { angry = 1f; blush = 1f; sway = 1.6f; freq = 34f; bob = 0f }
            Mood.SICK -> { sick = 1f; rot = 7f; freq = 3.2f; bob = 0.8f }
            Mood.TIRED -> { open = if (env.battery <= 15) 0.3f else 0.5f; droop = 1f; bob = 0.9f; freq = 1.2f; tilt = -2f }
            Mood.SLEEP -> { open = 0.05f; droop = 1f; bob = 1f; freq = 1f }
            Mood.MAP -> { open = 0.8f; bob = 0.5f }
            Mood.MUSIC -> { rot = 6f; bob = 3f; freq = 5.5f }
            Mood.STARTLED -> { open = 1.15f; lift = 5f; bob = 0f }
            Mood.LOVE -> { love = 1f; blush = 0.9f; bob = 3f; freq = 3.6f }
            Mood.HOT -> { hot = 1f; open = 0.55f; bob = 0.8f; freq = 10f; blush = 0.6f }
            Mood.THINK -> { tilt = 5f; bob = 0.7f }
            Mood.WALK -> { bob = 3f; freq = 9f; rot = 2f; tilt = 2f }
            Mood.GLOW -> { glow = 1f; open = 1.1f; bob = 0.5f }
            Mood.SQUINT -> { squint = 1f; open = 0.35f; bob = 0.4f }
            Mood.DANCE -> { rot = 11f; bob = 5.5f; freq = 6.5f; happy = 0.7f; blush = 0.6f }
            else -> {}
        }

        // ---- плавное движение к целям ----
        val k = 1f - exp(-dt * 6f)
        rt.bob = ease(rt.bob, bob, k)
        rt.freq = ease(rt.freq, freq, k)
        rt.rot = ease(rt.rot, rot, k)
        rt.sway = ease(rt.sway, sway, k)
        rt.open = ease(rt.open, open, k)
        rt.droop = ease(rt.droop, droop, k)
        rt.lift = ease(rt.lift, lift, 1f - exp(-dt * 14f))
        rt.tilt = ease(rt.tilt, tilt, k)
        rt.angry = ease(rt.angry, angry, 1f - exp(-dt * 12f))
        rt.sick = ease(rt.sick, sick, k)
        rt.happy = ease(rt.happy, happy, 1f - exp(-dt * 9f))
        rt.love = ease(rt.love, love, k)
        rt.hot = ease(rt.hot, hot, k)
        rt.glow = ease(rt.glow, glow, k)
        rt.squint = ease(rt.squint, squint, k)
        rt.blush = ease(rt.blush, blush, k)
        rt.pose = ease(rt.pose, if (now < rt.poseUntil) 1f else 0f, 1f - exp(-dt * 12f))
        if (mood != rt.lastMood) {
            rt.lastMood = mood
            rt.fade = 0f
        }
        rt.fade = min(1f, rt.fade + dt * 3.5f)
        val fd = rt.fade
        rt.phase += dt * rt.freq
        if (rt.phase > TWO_PI * 100f) rt.phase -= TWO_PI * 100f

        // ---- преобразование ----
        val hop = abs(sin(rt.phase)).pow(0.8f)
        val frac = min(1f, rt.bob / 6f)
        val sy = 1f - 0.07f * frac * (1f - hop).pow(3) + 0.03f * frac * hop
        val sx = 1f / sqrt(sy)
        val dy = -rt.bob * hop - rt.lift - 4f * rt.pose
        val rotNow = rt.rot * sin(rt.phase) + rt.poseDir * 7f * rt.pose + rt.tilt
        val swayX = rt.sway * sin(rt.phase)

        // ---- цвета ----
        var body = pet.bodyColor
        var eye = pet.eyeColor
        if (rt.angry > 0.01f) {
            body = mix(body, 0xFFB3261E.toInt(), 0.55f * rt.angry)
            eye = mix(eye, 0xFFFF3B30.toInt(), rt.angry)
        }
        if (rt.sick > 0.01f) {
            body = mix(body, 0xFF3F8F3F.toInt(), 0.5f * rt.sick)
            eye = mix(eye, 0xFFD7F5A8.toInt(), rt.sick)
        }
        if (rt.hot > 0.01f) body = mix(body, 0xFFD9482B.toInt(), 0.45f * rt.hot)
        if (now < rt.rainbowUntil) {
            hsv[0] = (tt * 140f) % 360f; hsv[1] = 0.75f; hsv[2] = 0.75f
            body = Color.HSVToColor(hsv)
            hsv[0] = (tt * 140f + 180f) % 360f; hsv[1] = 0.6f; hsv[2] = 1f
            eye = Color.HSVToColor(hsv)
        }

        c.save()
        c.translate(cx + swayX * s, cy + dy * s)
        c.rotate(rotNow)
        c.scale(s, s)
        c.translate(0f, 50f)
        c.scale(sx, sy)
        c.translate(0f, -50f)

        // тело
        fill.color = body
        rect.set(-50f, -50f, 50f, 50f)
        c.drawRoundRect(rect, 13f, 13f, fill)
        line.color = mix(body, Color.WHITE, 0.18f)
        line.strokeWidth = 1.2f
        rect.set(-49.4f, -49.4f, 49.4f, 49.4f)
        c.drawRoundRect(rect, 12.4f, 12.4f, line)

        // румянец
        if (rt.blush > 0.02f) {
            fill.color = al(mix(0xFFFF7A9C.toInt(), 0xFFFF2D2D.toInt(), rt.angry), 0.65f * rt.blush)
            rect.set(-36f, 10f, -24f, 18f); c.drawOval(rect, fill)
            rect.set(24f, 10f, 36f, 18f); c.drawOval(rect, fill)
        }

        drawEyes(c, rt, eye, tt, now)
        if (rt.squint > 0.02f) drawSunglasses(c, rt.squint)
        drawMouth(c, mood, eye, fd, tt)
        drawExtras(c, mood, eye, fd, tt, env)
        drawAccessory(c, env, eye, tt, pet, body)
        drawStatus(c, env, tt)

        c.restore()
    }

    private fun drawEyes(c: Canvas, rt: PetRt, eye: Int, tt: Float, now: Long) {
        val lx = rt.lookX * 4f
        val ly = rt.lookY * 3f
        val since = now - rt.blinkStart
        val bl = when {
            since < 0L -> 0f
            since < 70L -> since / 70f
            since < 170L -> 1f - (since - 70L) / 100f
            else -> 0f
        }
        val openEff = rt.open * (1f - 0.93f * bl)
        val rectA = ((1f - rt.happy) * (1f - rt.love) * (1f - rt.sick)).coerceIn(0f, 1f)
        for (side in intArrayOf(-1, 1)) {
            val ex = side * 22f + lx
            if (rectA > 0.02f) {
                val hh = max(1.1f, 20.5f * openEff)
                val cyE = (-9.5f + ly) + ((11f - hh + ly) - (-9.5f + ly)) * rt.droop
                val top = cyE - hh
                val bot = cyE + hh
                if (rt.glow > 0.02f) {
                    for (j in 1..3) {
                        fill.color = al(eye, 0.10f * rt.glow * (4 - j) * rectA)
                        rect.set(ex - 11f - j * 3f, top - j * 3f, ex + 11f + j * 3f, bot + j * 3f)
                        c.drawRoundRect(rect, 4f + j * 2f, 4f + j * 2f, fill)
                    }
                }
                val slant = 11f * rt.angry
                val tl = top + if (side > 0) slant else 0f
                val trr = top + if (side < 0) slant else 0f
                path.reset()
                path.moveTo(ex - 11f, tl)
                path.lineTo(ex + 11f, trr)
                path.lineTo(ex + 11f, bot)
                path.lineTo(ex - 11f, bot)
                path.close()
                fill.color = al(eye, rectA)
                fill.pathEffect = cornerFx
                c.drawPath(path, fill)
                fill.pathEffect = null
                if (rt.open > 1.05f && hh > 8f) {
                    fill.color = al(Color.WHITE, 0.8f * rectA * min(1f, (rt.open - 1.05f) / 0.03f))
                    rect.set(ex - 8f, top + 3f, ex - 3.5f, top + 8f)
                    c.drawRoundRect(rect, 1f, 1f, fill)
                }
            }
            if (rt.happy > 0.02f) {
                line.color = al(eye, rt.happy)
                line.strokeWidth = 5f
                path.reset()
                path.moveTo(ex - 10f, -2f + ly * 0.5f)
                path.quadTo(ex, -24f + ly * 0.5f, ex + 10f, -2f + ly * 0.5f)
                c.drawPath(path, line)
            }
            if (rt.love > 0.02f) {
                val r = 7f * (1f + 0.12f * sin(tt * 8f))
                val y = -8f + ly * 0.5f
                fill.color = al(0xFFFF4D79.toInt(), rt.love)
                c.drawCircle(ex - r * 0.9f, y - r * 0.4f, r, fill)
                c.drawCircle(ex + r * 0.9f, y - r * 0.4f, r, fill)
                path.reset()
                path.moveTo(ex - r * 1.78f, y - r * 0.1f)
                path.lineTo(ex + r * 1.78f, y - r * 0.1f)
                path.lineTo(ex, y + r * 2.1f)
                path.close()
                c.drawPath(path, fill)
            }
            if (rt.sick > 0.02f) {
                path.reset()
                val ph = tt * 7f
                for (i in 0..56) {
                    val th = i * 0.38f
                    val r = 0.46f * th
                    val x = ex + r * cos(th + ph)
                    val y = -9.5f + r * sin(th + ph)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                line.color = al(eye, rt.sick)
                line.strokeWidth = 2.6f
                c.drawPath(path, line)
            }
        }
    }

    private fun drawSunglasses(c: Canvas, a: Float) {
        fill.color = al(0xFF0B0B0B.toInt(), 0.93f * a)
        rect.set(-41f, -24f, -4f, 3f); c.drawRoundRect(rect, 7f, 7f, fill)
        rect.set(4f, -24f, 41f, 3f); c.drawRoundRect(rect, 7f, 7f, fill)
        line.color = al(0xFF0B0B0B.toInt(), a)
        line.strokeWidth = 3f
        c.drawLine(-4f, -15f, 4f, -15f, line)
        line.color = al(Color.WHITE, 0.5f * a)
        line.strokeWidth = 1.6f
        c.drawLine(-35f, -19f, -28f, -19f, line)
        c.drawLine(10f, -19f, 17f, -19f, line)
    }

    private fun drawMouth(c: Canvas, mood: Mood, eye: Int, fd: Float, tt: Float) {
        line.color = al(eye, fd)
        line.strokeWidth = 3f
        fill.color = al(eye, fd)
        path.reset()
        when (mood) {
            Mood.HAPPY, Mood.SQUINT -> {
                path.moveTo(-9f, 26f); path.quadTo(0f, 38f, 9f, 26f)
                c.drawPath(path, line)
            }
            Mood.MUSIC, Mood.WALK, Mood.ENERGETIC -> {
                path.moveTo(-6f, 28f); path.quadTo(0f, 34f, 6f, 28f)
                c.drawPath(path, line)
            }
            Mood.ANGRY -> {
                path.moveTo(-8f, 34f); path.quadTo(0f, 26f, 8f, 34f)
                c.drawPath(path, line)
            }
            Mood.SICK -> {
                path.moveTo(-10f, 31f); path.quadTo(-5f, 25f, 0f, 31f); path.quadTo(5f, 37f, 10f, 31f)
                c.drawPath(path, line)
            }
            Mood.TIRED -> {
                if ((tt * 0.8f) % 5f < 0.6f) {
                    rect.set(-5f, 26f, 5f, 38f)
                    c.drawOval(rect, fill)
                } else {
                    c.drawLine(-5f, 31f, 5f, 31f, line)
                }
            }
            Mood.SLEEP -> {
                line.strokeWidth = 2f
                c.drawCircle(0f, 31f, 2.7f + 0.9f * sin(tt * 1.5f), line)
            }
            Mood.STARTLED -> {
                line.strokeWidth = 2.6f
                rect.set(-5f, 26f, 5f, 38f)
                c.drawOval(rect, line)
            }
            Mood.LOVE -> {
                path.moveTo(-8f, 28f); path.quadTo(-4f, 35f, 0f, 28f); path.quadTo(4f, 35f, 8f, 28f)
                c.drawPath(path, line)
            }
            Mood.HOT -> {
                rect.set(-6f, 27f, 6f, 33f + 5f * abs(sin(tt * 6f)))
                c.drawOval(rect, fill)
            }
            Mood.THINK -> c.drawLine(-3f, 31f, 9f, 29f, line)
            Mood.DANCE -> {
                path.moveTo(-11f, 26f); path.quadTo(0f, 46f, 11f, 26f); path.close()
                c.drawPath(path, fill)
            }
            Mood.GLOW -> {
                line.strokeWidth = 2.4f
                c.drawCircle(0f, 31f, 3f, line)
            }
            else -> {}
        }
    }

    private fun drawExtras(c: Canvas, mood: Mood, eye: Int, fd: Float, tt: Float, env: Env) {
        when (mood) {
            Mood.SLEEP -> {
                fill.typeface = Typeface.DEFAULT_BOLD
                for (i in 0..1) {
                    val p = (tt * 0.6f + i * 0.5f) % 1f
                    fill.color = al(eye, fd * (1f - p))
                    fill.textSize = 10f + 5f * (1 - i)
                    c.drawText(if (i == 0) "Z" else "z", 30f + p * 14f + i * 6f, -30f - p * 18f, fill)
                }
            }
            Mood.MAP -> {
                c.save()
                c.rotate(-4f, 0f, 30f)
                fill.color = al(0xFFF3E5C3.toInt(), fd)
                rect.set(-30f, 14f, 30f, 47f)
                c.drawRoundRect(rect, 3f, 3f, fill)
                line.color = al(0xFF9C7A3C.toInt(), fd)
                line.strokeWidth = 1.2f
                c.drawRoundRect(rect, 3f, 3f, line)
                c.drawLine(-10f, 14f, -10f, 47f, line)
                c.drawLine(10f, 14f, 10f, 47f, line)
                line.color = al(0xFFD9534F.toInt(), fd)
                line.strokeWidth = 1.6f
                path.reset()
                path.moveTo(-22f, 40f); path.lineTo(-6f, 30f); path.lineTo(4f, 38f); path.lineTo(20f, 22f)
                c.drawPath(path, line)
                fill.color = al(0xFFD9534F.toInt(), fd)
                c.drawCircle(20f, 22f, 3f, fill)
                fill.color = al(Color.WHITE, fd)
                c.drawCircle(20f, 22f, 1.1f, fill)
                c.restore()
                if (!Nav.active && sin(tt * 4f) > 0f) {
                    fill.color = al(eye, fd)
                    fill.typeface = Typeface.DEFAULT_BOLD
                    fill.textSize = 16f
                    c.drawText("?", 36f, -34f, fill)
                }
            }
            Mood.MUSIC -> {
                for (i in 0..1) {
                    val p = (tt * 0.7f + i * 0.5f) % 1f
                    note(c, 45f - i * 89f, -22f - p * 24f, al(eye, fd * (1f - p)))
                }
            }
            Mood.DANCE -> {
                for (i in 0..1) {
                    val p = (tt * 0.8f + i * 0.5f) % 1f
                    note(c, 46f - i * 92f, -20f - p * 26f, al(eye, fd * (1f - p)))
                }
                for (i in 0..7) {
                    val x = -46f + (i * 13f) % 92f
                    val y = ((tt * 28f + i * 19f) % 110f) - 55f
                    hsv[0] = (i * 45f + tt * 60f) % 360f; hsv[1] = 0.8f; hsv[2] = 1f
                    fill.color = al(Color.HSVToColor(hsv), fd)
                    c.save()
                    c.translate(x, y)
                    c.rotate(tt * 200f + i * 40f)
                    rect.set(-1.5f, -2.5f, 1.5f, 2.5f)
                    c.drawRect(rect, fill)
                    c.restore()
                }
            }
            Mood.HAPPY -> {
                val col = al(0xFFFFE066.toInt(), fd)
                for (i in 0..2) {
                    val r = 2.5f + 2f * abs(sin(tt * 5f + i * 2f))
                    val x = floatArrayOf(-43f, 43f, -41f)[i]
                    val y = floatArrayOf(-36f, -38f, 22f)[i]
                    spark(c, x, y, r, col)
                }
            }
            Mood.ANGRY -> {
                val kk = 1f + 0.3f * sin(tt * 14f)
                line.color = al(0xFFFF3B30.toInt(), fd)
                line.strokeWidth = 2.2f
                for (i in 0..3) {
                    val ang = (45.0 + 90.0 * i) * PI / 180.0
                    val ca = cos(ang).toFloat()
                    val sa = sin(ang).toFloat()
                    c.drawLine(34f + ca * 3f * kk, -40f + sa * 3f * kk, 34f + ca * 8f * kk, -40f + sa * 8f * kk, line)
                }
            }
            Mood.STARTLED -> {
                fill.color = al(eye, fd)
                fill.typeface = Typeface.DEFAULT_BOLD
                fill.textSize = 20f
                c.drawText("!", 36f, -32f, fill)
            }
            Mood.LOVE -> {
                for (i in 0..3) {
                    val p = (tt * 0.5f + i * 0.25f) % 1f
                    val x = -38f + i * 25f + 4f * sin(tt * 3f + i)
                    val y = -20f - p * 32f
                    miniHeart(c, x, y, 3f + (i % 2), al(0xFFFF4D79.toInt(), fd * (1f - p)))
                }
            }
            Mood.HOT -> {
                for (i in 0..1) {
                    val p = (tt * 0.9f + i * 0.5f) % 1f
                    val x = -34f + i * 68f
                    val y = -30f + p * 50f
                    fill.color = al(0xFF7FD4FF.toInt(), fd * (1f - p * 0.6f))
                    c.drawCircle(x, y, 3f, fill)
                    path.reset()
                    path.moveTo(x - 2.4f, y - 1.5f); path.lineTo(x, y - 7f); path.lineTo(x + 2.4f, y - 1.5f); path.close()
                    c.drawPath(path, fill)
                }
                line.color = al(Color.WHITE, 0.45f * fd * abs(sin(tt * 3f)))
                line.strokeWidth = 2f
                for (i in 0..1) {
                    val x = -14f + i * 28f
                    path.reset()
                    path.moveTo(x, -50f)
                    path.quadTo(x + 4f, -54f, x, -57f)
                    path.quadTo(x - 4f, -60f, x, -62f)
                    c.drawPath(path, line)
                }
            }
            Mood.THINK -> {
                val n = (tt * 2f).toInt() % 4
                for (i in 0..2) {
                    fill.color = al(eye, fd * if (n > i) 1f else 0.2f)
                    c.drawCircle(28f + i * 8f, -42f - i * 4f, 2.2f + i * 0.5f, fill)
                }
            }
            Mood.WALK -> {
                line.color = al(Color.WHITE, 0.4f * fd)
                line.strokeWidth = 2f
                for (i in 0..2) {
                    val p = (tt * 2.2f + i * 0.33f) % 1f
                    val y = -14f + i * 18f
                    val x = -60f + p * 8f
                    c.drawLine(x, y, x + 7f, y, line)
                    c.drawLine(-x, y, -x - 7f, y, line)
                }
            }
            else -> {}
        }
    }

    private fun lum(col: Int): Float =
        (Color.red(col) * 0.299f + Color.green(col) * 0.587f + Color.blue(col) * 0.114f) / 255f

    /** Купленная одежда и аксессуары. Возвращает true, если надет головной убор. */
    private fun drawWear(c: Canvas, pet: Pet, body: Int, eye: Int): Boolean {
        if (pet.acc.isEmpty()) return false
        val ink = if (lum(body) > 0.55f) 0xFF2B3440.toInt() else 0xFFE8EEF4.toInt()
        var head = false
        for (id in pet.acc) {
            when (id) {
                "hoodie" -> {
                    fill.color = 0xFF5C6BC0.toInt()
                    rect.set(-50f, 34f, 50f, 50f)
                    c.drawRoundRect(rect, 13f, 13f, fill)
                    rect.set(-50f, 34f, 50f, 42f)
                    c.drawRect(rect, fill)
                    fill.color = 0xFF3F4C9A.toInt()
                    rect.set(-14f, 41f, 14f, 50f)
                    c.drawRect(rect, fill)
                    line.color = Color.WHITE
                    line.strokeWidth = 1.8f
                    c.drawLine(-7f, 34f, -7f, 42f, line)
                    c.drawLine(7f, 34f, 7f, 42f, line)
                }
                "scarf" -> {
                    fill.color = 0xFFE53935.toInt()
                    rect.set(-50f, 34f, 50f, 43f)
                    c.drawRect(rect, fill)
                    rect.set(22f, 42f, 35f, 50f)
                    c.drawRect(rect, fill)
                    fill.color = Color.WHITE
                    var x = -44f
                    while (x < 46f) {
                        rect.set(x, 34f, x + 4f, 43f)
                        c.drawRect(rect, fill)
                        x += 14f
                    }
                    rect.set(26f, 42f, 30f, 50f)
                    c.drawRect(rect, fill)
                }
                "glasses" -> {
                    line.color = ink
                    line.strokeWidth = 2.6f
                    c.drawCircle(-22f, -9.5f, 16f, line)
                    c.drawCircle(22f, -9.5f, 16f, line)
                    c.drawLine(-6f, -12f, 6f, -12f, line)
                }
                "web" -> {
                    line.color = al(ink, 0.75f)
                    line.strokeWidth = 1.2f
                    val ang = floatArrayOf(0f, 0.39f, 0.785f, 1.18f, 1.571f)
                    for (a in ang) c.drawLine(-50f, -50f, -50f + 40f * cos(a), -50f + 40f * sin(a), line)
                    for (rad in floatArrayOf(12f, 22f, 32f)) {
                        path.reset()
                        for ((i, a) in ang.withIndex()) {
                            val x = -50f + rad * cos(a)
                            val y = -50f + rad * sin(a)
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        c.drawPath(path, line)
                    }
                }
                "bow" -> {
                    head = true
                    fill.color = 0xFFFF4D8D.toInt()
                    path.reset()
                    path.moveTo(22f, -52f); path.lineTo(7f, -61f); path.lineTo(7f, -43f)
                    path.moveTo(22f, -52f); path.lineTo(37f, -61f); path.lineTo(37f, -43f)
                    c.drawPath(path, fill)
                    fill.color = 0xFFC2185B.toInt()
                    c.drawCircle(22f, -52f, 4.5f, fill)
                }
                "santa" -> {
                    head = true
                }
                "tophat" -> {
                    head = true
                    fill.color = 0xFF1C1C22.toInt()
                    rect.set(-19f, -68f, 19f, -49f)
                    c.drawRoundRect(rect, 3f, 3f, fill)
                    rect.set(-30f, -53f, 30f, -46f)
                    c.drawRoundRect(rect, 3.5f, 3.5f, fill)
                    fill.color = 0xFFD32F2F.toInt()
                    rect.set(-19f, -58f, 19f, -53f)
                    c.drawRect(rect, fill)
                }
                "witch" -> {
                    head = true
                    fill.color = 0xFF4A148C.toInt()
                    path.reset()
                    path.moveTo(-21f, -49f); path.lineTo(-2f, -74f); path.quadTo(4f, -74f, 10f, -66f)
                    path.lineTo(21f, -49f); path.close()
                    c.drawPath(path, fill)
                    rect.set(-37f, -53f, 37f, -45f)
                    c.drawOval(rect, fill)
                    fill.color = 0xFFFFB300.toInt()
                    rect.set(-19f, -58f, 19f, -52f)
                    c.drawRect(rect, fill)
                }
                "phones" -> {
                    head = true
                    val col = 0xFF37474F.toInt()
                    line.color = col
                    line.strokeWidth = 4.5f
                    path.reset()
                    path.moveTo(-45f, -14f)
                    path.cubicTo(-45f, -66f, 45f, -66f, 45f, -14f)
                    c.drawPath(path, line)
                    fill.color = col
                    rect.set(-52f, -16f, -39f, 10f); c.drawRoundRect(rect, 5f, 5f, fill)
                    rect.set(39f, -16f, 52f, 10f); c.drawRoundRect(rect, 5f, 5f, fill)
                    fill.color = eye
                    rect.set(-49f, -10f, -42f, 4f); c.drawRoundRect(rect, 3f, 3f, fill)
                    rect.set(42f, -10f, 49f, 4f); c.drawRoundRect(rect, 3f, 3f, fill)
                }
            }
        }
        return head
    }

    private fun drawSantaHat(c: Canvas) {
        fill.color = 0xFFD32F2F.toInt()
        path.reset()
        path.moveTo(-32f, -47f)
        path.quadTo(-26f, -62f, 12f, -60f)
        path.quadTo(28f, -58f, 30f, -52f)
        path.lineTo(32f, -47f)
        path.close()
        c.drawPath(path, fill)
        fill.color = Color.WHITE
        c.drawCircle(30f, -52f, 4.5f, fill)
        rect.set(-35f, -49f, 35f, -43f)
        c.drawRoundRect(rect, 3f, 3f, fill)
    }

    private fun drawAccessory(c: Canvas, env: Env, eye: Int, tt: Float, pet: Pet, body: Int) {
        if (drawWear(c, pet, body, eye)) {
            if (pet.acc.contains("santa")) drawSantaHat(c)
            return
        }
        if (env.winter) {
            fill.color = 0xFFD32F2F.toInt()
            path.reset()
            path.moveTo(-32f, -47f)
            path.quadTo(-26f, -62f, 12f, -60f)
            path.quadTo(28f, -58f, 30f, -52f)
            path.lineTo(32f, -47f)
            path.close()
            c.drawPath(path, fill)
            fill.color = Color.WHITE
            c.drawCircle(30f, -52f, 4.5f, fill)
            rect.set(-35f, -49f, 35f, -43f)
            c.drawRoundRect(rect, 3f, 3f, fill)
            return
        }
        when {
            env.level >= 3 -> {
                fill.color = 0xFFFFC83D.toInt()
                path.reset()
                path.moveTo(-24f, -47f); path.lineTo(-24f, -58f); path.lineTo(-12f, -51f)
                path.lineTo(0f, -61f); path.lineTo(12f, -51f); path.lineTo(24f, -58f); path.lineTo(24f, -47f)
                path.close()
                c.drawPath(path, fill)
                fill.color = 0xFFE53935.toInt()
                c.drawCircle(0f, -53f, 2.4f, fill)
                fill.color = 0xFF29B6F6.toInt()
                c.drawCircle(-14f, -51f, 1.7f, fill)
                c.drawCircle(14f, -51f, 1.7f, fill)
            }
            env.level == 2 -> {
                val cap = mix(eye, Color.BLACK, 0.35f)
                fill.color = cap
                path.reset()
                path.moveTo(-32f, -47f)
                path.quadTo(-32f, -60f, 0f, -60f)
                path.quadTo(32f, -60f, 32f, -47f)
                path.close()
                c.drawPath(path, fill)
                fill.color = mix(eye, Color.BLACK, 0.2f)
                rect.set(8f, -51f, 46f, -46f)
                c.drawRoundRect(rect, 2.5f, 2.5f, fill)
                fill.color = Color.WHITE
                c.drawCircle(0f, -60f, 2f, fill)
            }
            env.level == 1 -> {
                val sw = sin(tt * 2.2f) * 3f
                line.color = 0xFF9AA5B1.toInt()
                line.strokeWidth = 2f
                c.drawLine(0f, -50f, sw, -57f, line)
                fill.color = eye
                c.drawCircle(sw, -58.5f, 2.6f, fill)
            }
        }
    }

    private fun note(c: Canvas, x: Float, y: Float, col: Int) {
        fill.color = col
        rect.set(x - 3f, y - 2.2f, x + 3f, y + 2.2f)
        c.drawOval(rect, fill)
        line.color = col
        line.strokeWidth = 1.6f
        c.drawLine(x + 2.6f, y, x + 2.6f, y - 11f, line)
        c.drawLine(x + 2.6f, y - 11f, x + 8f, y - 8f, line)
    }

    private fun spark(c: Canvas, x: Float, y: Float, r: Float, col: Int) {
        line.color = col
        line.strokeWidth = 1.6f
        c.drawLine(x - r, y, x + r, y, line)
        c.drawLine(x, y - r, x, y + r, line)
    }

    private fun miniHeart(c: Canvas, x: Float, y: Float, r: Float, col: Int) {
        fill.color = col
        c.drawCircle(x - r * 0.9f, y - r * 0.4f, r, fill)
        c.drawCircle(x + r * 0.9f, y - r * 0.4f, r, fill)
        path.reset()
        path.moveTo(x - r * 1.78f, y - r * 0.1f)
        path.lineTo(x + r * 1.78f, y - r * 0.1f)
        path.lineTo(x, y + r * 2.1f)
        path.close()
        c.drawPath(path, fill)
    }

    private fun drawStatus(c: Canvas, env: Env, tt: Float) {
        if (env.charging) {
            val x = 38f
            val y = 39f
            path.reset()
            path.moveTo(x + 2f, y - 7f)
            path.lineTo(x - 4f, y + 1.5f)
            path.lineTo(x, y + 1.5f)
            path.lineTo(x - 2f, y + 8f)
            path.lineTo(x + 4f, y - 1.5f)
            path.lineTo(x, y - 1.5f)
            path.close()
            fill.color = al(0xFFFFD60A.toInt(), 0.75f + 0.25f * sin(tt * 4f))
            c.drawPath(path, fill)
        } else if (env.battery <= 15) {
            val red = al(0xFFFF453A.toInt(), 0.5f + 0.5f * abs(sin(tt * 2.5f)))
            line.color = red
            line.strokeWidth = 1.6f
            rect.set(28f, 34f, 43f, 44f)
            c.drawRoundRect(rect, 1.5f, 1.5f, line)
            fill.color = red
            rect.set(43f, 37f, 45.5f, 41f)
            c.drawRect(rect, fill)
            rect.set(30f, 36f, 33.5f, 42f)
            c.drawRect(rect, fill)
        }
    }

    /** Бумажный самолётик в координатах виджета. */
    fun drawPlane(c: Canvas, x: Float, y: Float, angleDeg: Float, size: Float, flip: Boolean) {
        c.save()
        c.translate(x, y)
        c.rotate(angleDeg)
        if (flip) c.scale(1f, -1f)
        val k = size / 20f
        c.scale(k, k)
        path.reset()
        path.moveTo(10f, 0f); path.lineTo(-10f, -7f); path.lineTo(-5f, 0f); path.lineTo(-10f, 7f)
        path.close()
        fill.color = 0xFFF5F5F5.toInt()
        c.drawPath(path, fill)
        path.reset()
        path.moveTo(10f, 0f); path.lineTo(-5f, 0f); path.lineTo(-10f, 7f)
        path.close()
        fill.color = 0xFFC3CCD6.toInt()
        c.drawPath(path, fill)
        c.restore()
    }
}
