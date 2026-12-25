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
                else -> {
                    drawNew(c, id, body, eye)
                    drawShopItem(c, id, body, eye)
                    drawGift(c, id, body, eye)
                    if (Shop.find(id)?.slot == Slot.HEAD) head = true
                }
            }
        }
        return head
    }

    // ---------- косметика из апгрейдера ----------

    private fun rr(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, col: Int) {
        fill.color = col
        rect.set(l, t, r, b)
        c.drawRoundRect(rect, rad, rad, fill)
    }

    private fun ov(c: Canvas, l: Float, t: Float, r: Float, b: Float, col: Int) {
        fill.color = col
        rect.set(l, t, r, b)
        c.drawOval(rect, fill)
    }

    private fun dot(c: Canvas, x: Float, y: Float, r: Float, col: Int) {
        fill.color = col
        c.drawCircle(x, y, r, fill)
    }

    private fun poly(c: Canvas, col: Int, vararg f: Float) {
        fill.color = col
        path.reset()
        path.moveTo(f[0], f[1])
        var i = 2
        while (i < f.size) {
            path.lineTo(f[i], f[i + 1]); i += 2
        }
        path.close()
        c.drawPath(path, fill)
    }

    private fun ln(c: Canvas, col: Int, w: Float, x1: Float, y1: Float, x2: Float, y2: Float) {
        line.color = col
        line.strokeWidth = w
        c.drawLine(x1, y1, x2, y2, line)
    }

    private fun drawNew(c: Canvas, id: String, body: Int, eye: Int) {
        val ts = System.currentTimeMillis() % 100000L / 1000f
        when (id) {
            // ---- голова ----
            "cap" -> {
                path.reset()
                path.moveTo(-30f, -47f); path.quadTo(-30f, -65f, 0f, -65f); path.quadTo(30f, -65f, 30f, -47f); path.close()
                fill.color = 0xFF1E88E5.toInt(); c.drawPath(path, fill)
                rr(c, 6f, -52f, 48f, -46f, 3f, 0xFF1565C0.toInt())
                dot(c, 0f, -65f, 2.6f, 0xFF0D47A1.toInt())
            }
            "beanie" -> {
                path.reset()
                path.moveTo(-32f, -48f); path.quadTo(-34f, -68f, 0f, -68f); path.quadTo(34f, -68f, 32f, -48f); path.close()
                fill.color = 0xFFEF5350.toInt(); c.drawPath(path, fill)
                rr(c, -34f, -54f, 34f, -45f, 4f, 0xFFC62828.toInt())
                dot(c, 0f, -69f, 6f, Color.WHITE)
            }
            "headband" -> {
                rr(c, -50f, -46f, 50f, -37f, 2f, 0xFFFF5252.toInt())
                rr(c, -50f, -43f, 50f, -40f, 0f, Color.WHITE)
            }
            "flower" -> {
                val fx = -28f; val fy = -53f
                for (i in 0 until 5) {
                    val a = i * TWO_PI / 5f
                    dot(c, fx + 7.5f * cos(a), fy + 7.5f * sin(a), 5.6f, 0xFFFF80AB.toInt())
                }
                dot(c, fx, fy, 4.6f, 0xFFFFD54F.toInt())
            }
            "catears" -> for (sd in intArrayOf(-1, 1)) {
                poly(c, 0xFF37474F.toInt(), sd * 44f, -47f, sd * 38f, -68f, sd * 16f, -49f)
                poly(c, 0xFFFF8FB1.toInt(), sd * 37f, -50f, sd * 35f, -62f, sd * 24f, -50f)
            }
            "bunnyears" -> for (sd in intArrayOf(-1, 1)) {
                val l = if (sd < 0) -32f else 16f
                ov(c, l, -74f, l + 16f, -46f, 0xFFF5F5F5.toInt())
                ov(c, l + 4f, -69f, l + 12f, -50f, 0xFFFFB3C7.toInt())
            }
            "propeller" -> {
                rr(c, -9f, -57f, 9f, -47f, 4f, 0xFFFFB300.toInt())
                ln(c, 0xFF455A64.toInt(), 3f, 0f, -57f, 0f, -62f)
                val k = abs(cos(ts * 14f))
                ln(c, 0xFFE53935.toInt(), 5f, -25f * k, -63f, 25f * k, -63f)
                dot(c, 0f, -62f, 3f, 0xFF455A64.toInt())
            }
            "cowboy" -> {
                val br = 0xFF8D6E63.toInt()
                ov(c, -42f, -56f, 42f, -43f, br)
                path.reset()
                path.moveTo(-20f, -50f); path.quadTo(-23f, -68f, -9f, -65f); path.quadTo(0f, -60f, 9f, -65f)
                path.quadTo(23f, -68f, 20f, -50f); path.close()
                fill.color = br; c.drawPath(path, fill)
                rr(c, -20.5f, -56f, 20.5f, -51f, 0f, 0xFF4E342E.toInt())
            }
            "chef" -> {
                rr(c, -20f, -60f, 20f, -46f, 3f, Color.WHITE)
                dot(c, -15f, -62f, 11f, Color.WHITE); dot(c, 0f, -68f, 12f, Color.WHITE); dot(c, 15f, -62f, 11f, Color.WHITE)
                rr(c, -20f, -53f, 20f, -49f, 0f, 0xFFE0E0E0.toInt())
            }
            "pirate" -> {
                path.reset()
                path.moveTo(-46f, -46f); path.quadTo(-36f, -70f, 0f, -63f); path.quadTo(36f, -70f, 46f, -46f)
                path.quadTo(0f, -53f, -46f, -46f); path.close()
                fill.color = 0xFF212121.toInt(); c.drawPath(path, fill)
                dot(c, 0f, -58f, 5f, Color.WHITE)
                dot(c, -2f, -58.5f, 1.2f, 0xFF212121.toInt()); dot(c, 2f, -58.5f, 1.2f, 0xFF212121.toInt())
                ln(c, Color.WHITE, 1.6f, -8f, -53f, 8f, -62f)
                ln(c, Color.WHITE, 1.6f, 8f, -53f, -8f, -62f)
            }
            "wizard" -> {
                poly(c, 0xFF3949AB.toInt(), -25f, -48f, 5f, -76f, 25f, -48f)
                ov(c, -38f, -54f, 38f, -43f, 0xFF303F9F.toInt())
                rr(c, -24f, -56f, 24f, -51f, 0f, 0xFFFFC107.toInt())
                dot(c, -2f, -66f, 2.6f, 0xFFFFEB3B.toInt()); dot(c, 9f, -57f, 2f, 0xFFFFEB3B.toInt())
            }
            "horns" -> for (sd in intArrayOf(-1, 1)) {
                poly(c, 0xFFD32F2F.toInt(), sd * 40f, -47f, sd * 47f, -67f, sd * 21f, -49f)
            }
            "halo" -> {
                val bob = sin(ts * 3f) * 1.5f
                line.color = al(0xFFFFE082.toInt(), 0.35f); line.strokeWidth = 9f
                rect.set(-23f, -68f + bob, 23f, -57f + bob); c.drawOval(rect, line)
                line.color = 0xFFFFD54F.toInt(); line.strokeWidth = 4f
                c.drawOval(rect, line)
            }
            "viking" -> {
                for (sd in intArrayOf(-1, 1)) {
                    path.reset()
                    path.moveTo(sd * 30f, -53f); path.quadTo(sd * 54f, -53f, sd * 52f, -72f)
                    path.lineTo(sd * 45f, -69f); path.quadTo(sd * 46f, -61f, sd * 26f, -60f); path.close()
                    fill.color = 0xFFFFF3E0.toInt(); c.drawPath(path, fill)
                }
                path.reset()
                path.moveTo(-32f, -47f); path.quadTo(-32f, -67f, 0f, -67f); path.quadTo(32f, -67f, 32f, -47f); path.close()
                fill.color = 0xFF90A4AE.toInt(); c.drawPath(path, fill)
                rr(c, -33f, -53f, 33f, -46f, 2f, 0xFF607D8B.toInt())
                ln(c, 0xFF607D8B.toInt(), 3f, 0f, -67f, 0f, -53f)
            }
            "crown" -> {
                poly(c, 0xFFFFC107.toInt(), -27f, -47f, -31f, -68f, -14f, -57f, 0f, -72f, 14f, -57f, 31f, -68f, 27f, -47f)
                rr(c, -27f, -53f, 27f, -47f, 0f, 0xFFFFA000.toInt())
                dot(c, 0f, -58f, 3.4f, 0xFFE53935.toInt())
                dot(c, -14f, -50f, 2.2f, 0xFF29B6F6.toInt()); dot(c, 14f, -50f, 2.2f, 0xFF29B6F6.toInt())
            }
            "unicorn" -> {
                poly(c, 0xFFFFF8E1.toInt(), -7f, -48f, 1f, -78f, 7f, -48f)
                val cols = intArrayOf(0xFFFF80AB.toInt(), 0xFF80D8FF.toInt(), 0xFFB9F6CA.toInt())
                for ((i, col) in cols.withIndex()) {
                    val y = -53f - i * 8f
                    ln(c, col, 2.6f, -4.5f + i * 1.7f, y + 2f, 4.5f - i * 1.7f, y - 2f)
                }
                dot(c, -13f, -50f, 4.5f, 0xFFFF80AB.toInt()); dot(c, 13f, -50f, 4.5f, 0xFF80D8FF.toInt())
            }
            "diadem" -> {
                poly(c, 0xFF81D4FA.toInt(), -28f, -47f, -33f, -70f, -15f, -58f, 0f, -75f, 15f, -58f, 33f, -70f, 28f, -47f)
                rr(c, -28f, -53f, 28f, -47f, 0f, 0xFF29B6F6.toInt())
                poly(c, Color.WHITE, 0f, -66f, -4.5f, -59f, 0f, -53f, 4.5f, -59f)
                dot(c, -17f, -50f, 2.4f, Color.WHITE); dot(c, 17f, -50f, 2.4f, Color.WHITE)
                for (i in 0 until 3) {
                    val a = (sin(ts * 5f + i * 2.1f) * 0.5f + 0.5f)
                    val sx = floatArrayOf(-26f, 22f, 4f)[i]; val sy = floatArrayOf(-64f, -66f, -78f)[i]
                    ln(c, al(Color.WHITE, a), 1.8f, sx - 4f, sy, sx + 4f, sy)
                    ln(c, al(Color.WHITE, a), 1.8f, sx, sy - 4f, sx, sy + 4f)
                }
            }
            // ---- лицо ----
            "mustache" -> {
                val col = if (lum(body) < 0.3f) 0xFFC8A27A.toInt() else 0xFF3E2723.toInt()
                for (sd in intArrayOf(-1, 1)) {
                    path.reset()
                    path.moveTo(0f, 14f); path.quadTo(sd * 9f, 9f, sd * 21f, 14f)
                    path.quadTo(sd * 26f, 22f, sd * 15f, 19f); path.quadTo(sd * 6f, 18f, 0f, 20f); path.close()
                    fill.color = col; c.drawPath(path, fill)
                }
            }
            "eyepatch" -> {
                ln(c, 0xFF111111.toInt(), 2.4f, -12f, -26f, 50f, -44f)
                ln(c, 0xFF111111.toInt(), 2.4f, -40f, -18f, -50f, -18f)
                rr(c, -40f, -28f, -6f, 11f, 8f, 0xFF111111.toInt())
            }
            "clownnose" -> {
                dot(c, 0f, 9f, 9f, 0xFFE53935.toInt())
                dot(c, -3f, 5.5f, 2.6f, al(Color.WHITE, 0.7f))
            }
            "monocle" -> {
                line.color = 0xFFFFC107.toInt(); line.strokeWidth = 2.8f
                c.drawCircle(22f, -9.5f, 19f, line)
                line.strokeWidth = 1.4f
                path.reset(); path.moveTo(36f, 4f); path.quadTo(46f, 26f, 34f, 46f); c.drawPath(path, line)
            }
            "glasses3d" -> {
                rr(c, -42f, -28f, -3f, 10f, 6f, al(0xFFFF1744.toInt(), 0.5f))
                rr(c, 3f, -28f, 42f, 10f, 6f, al(0xFF2979FF.toInt(), 0.5f))
                line.color = 0xFF212121.toInt(); line.strokeWidth = 2.4f
                rect.set(-42f, -28f, -3f, 10f); c.drawRoundRect(rect, 6f, 6f, line)
                rect.set(3f, -28f, 42f, 10f); c.drawRoundRect(rect, 6f, 6f, line)
                c.drawLine(-3f, -14f, 3f, -14f, line)
            }
            "heromask" -> {
                path.reset()
                path.fillType = Path.FillType.EVEN_ODD
                rect.set(-50f, -32f, 50f, 14f); path.addRoundRect(rect, 16f, 16f, Path.Direction.CW)
                rect.set(-38f, -28f, -6f, 8f); path.addOval(rect, Path.Direction.CW)
                rect.set(6f, -28f, 38f, 8f); path.addOval(rect, Path.Direction.CW)
                fill.color = 0xFF6A1B9A.toInt(); c.drawPath(path, fill)
                path.fillType = Path.FillType.WINDING
            }
            "shades" -> {
                rr(c, -44f, -29f, -3f, 12f, 9f, 0xFF111111.toInt())
                rr(c, 3f, -29f, 44f, 12f, 9f, 0xFF111111.toInt())
                ln(c, 0xFF111111.toInt(), 3f, -3f, -20f, 3f, -20f)
                ln(c, al(Color.WHITE, 0.45f), 2.2f, -36f, -22f, -26f, -22f)
                ln(c, al(Color.WHITE, 0.45f), 2.2f, 10f, -22f, 20f, -22f)
            }
            "vr" -> {
                ln(c, 0xFF37474F.toInt(), 5f, -48f, -10f, -52f, -10f)
                ln(c, 0xFF37474F.toInt(), 5f, 48f, -10f, 52f, -10f)
                rr(c, -47f, -31f, 47f, 14f, 10f, 0xFF263238.toInt())
                rr(c, -43f, -27f, 43f, 10f, 8f, al(eye, 0.3f))
                ln(c, 0xFF455A64.toInt(), 3f, 0f, -31f, 0f, 14f)
            }
            "visor" -> {
                val glow = 0.55f + 0.35f * sin(ts * 6f)
                rr(c, -48f, -27f, 48f, 7f, 12f, 0xFF10151C.toInt())
                rr(c, -44f, -16f, 44f, -8f, 4f, al(eye, 0.25f + 0.2f * glow))
                rr(c, -42f, -14f, 42f, -10f, 2f, mix(eye, Color.WHITE, 0.45f * glow))
            }
            // ---- тело ----
            "bowtie" -> {
                poly(c, 0xFFE53935.toInt(), 0f, 39f, -17f, 30f, -17f, 48f)
                poly(c, 0xFFE53935.toInt(), 0f, 39f, 17f, 30f, 17f, 48f)
                rr(c, -4.5f, 34f, 4.5f, 44f, 2.5f, 0xFFB71C1C.toInt())
            }
            "tie" -> {
                poly(c, Color.WHITE, -18f, 32f, 0f, 41f, -6f, 32f)
                poly(c, Color.WHITE, 18f, 32f, 0f, 41f, 6f, 32f)
                rr(c, -4.5f, 35f, 4.5f, 41f, 1.5f, 0xFF1565C0.toInt())
                poly(c, 0xFF1565C0.toInt(), -4f, 41f, 4f, 41f, 8f, 50f, -8f, 50f)
            }
            "medal" -> {
                ln(c, 0xFFE53935.toInt(), 5f, -9f, 32f, 0f, 44f)
                ln(c, 0xFF1E88E5.toInt(), 5f, 9f, 32f, 0f, 44f)
                dot(c, 0f, 46f, 7f, 0xFFFFC107.toInt())
                dot(c, 0f, 46f, 4.2f, 0xFFFFE082.toInt())
            }
            "apron" -> {
                poly(c, 0xFFFAFAFA.toInt(), -14f, 30f, 14f, 30f, 30f, 50f, -30f, 50f)
                ln(c, 0xFFBDBDBD.toInt(), 2.4f, -14f, 30f, -18f, 25f)
                ln(c, 0xFFBDBDBD.toInt(), 2.4f, 14f, 30f, 18f, 25f)
                rr(c, -10f, 40f, 10f, 48f, 2.5f, 0xFFE0E0E0.toInt())
            }
            "cape" -> {
                for (sd in intArrayOf(-1, 1)) poly(c, 0xFFD32F2F.toInt(), sd * 50f, 30f, sd * 63f, 64f, sd * 44f, 50f)
                rr(c, -50f, 31f, 50f, 40f, 3f, 0xFFC62828.toInt())
                dot(c, 0f, 35.5f, 3.8f, 0xFFFFC107.toInt())
            }
            "wings" -> for (sd in intArrayOf(-1, 1)) {
                val flap = sin(ts * 4f) * 2f
                path.reset()
                path.moveTo(sd * 50f, 14f); path.quadTo(sd * 69f, -4f + flap, sd * 63f, -26f + flap)
                path.quadTo(sd * 57f, -16f, sd * 53f, -19f); path.quadTo(sd * 57f, -6f, sd * 50f, -2f); path.close()
                fill.color = 0xFFFFFFFF.toInt(); c.drawPath(path, fill)
                line.color = 0xFFB0BEC5.toInt(); line.strokeWidth = 1.4f; c.drawPath(path, line)
            }
            "chain" -> {
                line.color = 0xFFFFC107.toInt(); line.strokeWidth = 3.2f
                path.reset(); path.moveTo(-26f, 31f); path.quadTo(0f, 58f, 26f, 31f); c.drawPath(path, line)
                dot(c, 0f, 46f, 5.5f, 0xFFFFC107.toInt())
                dot(c, -1.4f, 44.6f, 1.8f, al(Color.WHITE, 0.8f))
            }
            "armor" -> {
                rr(c, -47f, 28f, 47f, 50f, 9f, 0xFF90A4AE.toInt())
                ln(c, 0xFF607D8B.toInt(), 2.4f, 0f, 28f, 0f, 50f)
                ln(c, 0xFF607D8B.toInt(), 2.4f, -47f, 38f, 47f, 38f)
                dot(c, -47f, 31f, 8f, 0xFF78909C.toInt()); dot(c, 47f, 31f, 8f, 0xFF78909C.toInt())
                for (x in floatArrayOf(-30f, -16f, 16f, 30f)) dot(c, x, 44f, 1.6f, 0xFF546E7A.toInt())
            }
            "jetpack" -> {
                for (sd in intArrayOf(-1, 1)) {
                    val l = if (sd < 0) -61f else 45f
                    rr(c, l, -6f, l + 16f, 36f, 6f, 0xFF78909C.toInt())
                    rr(c, l, -6f, l + 16f, 3f, 5f, 0xFFE53935.toInt())
                    rr(c, l + 2f, 36f, l + 14f, 42f, 2f, 0xFF455A64.toInt())
                    val len = 11f + 5f * sin(ts * 38f + sd)
                    poly(c, 0xFFFFA726.toInt(), l + 2f, 42f, l + 14f, 42f, l + 8f, 42f + len)
                    poly(c, 0xFFFFEE58.toInt(), l + 5f, 42f, l + 11f, 42f, l + 8f, 42f + len * 0.55f)
                }
            }
        }
    }

    // ---------- косметика из категорий магазина ----------

    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private fun heart(c: Canvas, x: Float, y: Float, s: Float, col: Int) {
        dot(c, x - s * 0.25f, y - s * 0.1f, s * 0.28f, col)
        dot(c, x + s * 0.25f, y - s * 0.1f, s * 0.28f, col)
        poly(c, col, x - s * 0.51f, y - s * 0.02f, x + s * 0.51f, y - s * 0.02f, x, y + s * 0.55f)
    }

    private fun star4(c: Canvas, x: Float, y: Float, r: Float, col: Int) {
        poly(
            c, col, x, y - r, x + r * 0.25f, y - r * 0.25f, x + r, y, x + r * 0.25f, y + r * 0.25f,
            x, y + r, x - r * 0.25f, y + r * 0.25f, x - r, y, x - r * 0.25f, y - r * 0.25f
        )
    }

    private fun drawShopItem(c: Canvas, id: String, body: Int, eye: Int) {
        val ts = System.currentTimeMillis() % 100000L / 1000f
        val ink = if (lum(body) > 0.55f) 0xFF2B3440.toInt() else 0xFFE8EEF4.toInt()
        when (id) {
            // ---- повседневные ----
            "tshirt" -> {
                rr(c, -50f, 33f, 50f, 50f, 9f, 0xFF26A69A.toInt())
                poly(c, Color.WHITE, -9f, 33f, 9f, 33f, 0f, 42f)
                rr(c, -50f, 44f, 50f, 46f, 0f, al(Color.WHITE, 0.5f))
            }
            "backpack" -> {
                rr(c, -59f, 0f, -49f, 38f, 5f, 0xFF8D6E63.toInt())
                rr(c, 49f, 0f, 59f, 38f, 5f, 0xFF8D6E63.toInt())
                ln(c, 0xFF6D4C41.toInt(), 5f, -30f, 31f, -30f, 50f)
                ln(c, 0xFF6D4C41.toInt(), 5f, 30f, 31f, 30f, 50f)
                rr(c, -33f, 40f, -27f, 44f, 1f, 0xFFFFC107.toInt())
                rr(c, 27f, 40f, 33f, 44f, 1f, 0xFFFFC107.toInt())
            }
            "mask" -> {
                ln(c, 0xFFB0BEC5.toInt(), 2f, -26f, 14f, -44f, 4f)
                ln(c, 0xFFB0BEC5.toInt(), 2f, 26f, 14f, 44f, 4f)
                rr(c, -27f, 8f, 27f, 34f, 9f, 0xFFB3E5FC.toInt())
                for (y in floatArrayOf(15f, 21f, 27f)) ln(c, al(Color.WHITE, 0.8f), 1.4f, -22f, y, 22f, y)
            }
            "bandana" -> {
                rr(c, -50f, -48f, 50f, -36f, 3f, 0xFFD32F2F.toInt())
                var x = -44f
                while (x < 46f) { dot(c, x, -42f, 1.6f, Color.WHITE); x += 11f }
                poly(c, 0xFFB71C1C.toInt(), 48f, -44f, 62f, -54f, 62f, -34f)
            }
            "headset" -> {
                rr(c, -58f, -18f, -45f, 8f, 5f, 0xFF263238.toInt())
                line.color = 0xFF263238.toInt(); line.strokeWidth = 3.4f
                path.reset(); path.moveTo(-51f, 6f); path.quadTo(-48f, 30f, -16f, 27f); c.drawPath(path, line)
                dot(c, -14f, 27f, 4.6f, 0xFF263238.toInt())
                dot(c, -14f, 27f, 2f, 0xFFE53935.toInt())
            }
            "beret" -> {
                ov(c, -36f, -62f, 30f, -43f, 0xFF8E24AA.toInt())
                rr(c, -5f, -66f, 1f, -60f, 2f, 0xFF6A1B9A.toInt())
            }
            // ---- милые ----
            "hearts" -> {
                heart(c, -22f, -14f, 22f, 0xFFFF4081.toInt())
                heart(c, 22f, -14f, 22f, 0xFFFF4081.toInt())
                dot(c, -27f, -20f, 2.2f, al(Color.WHITE, 0.8f)); dot(c, 17f, -20f, 2.2f, al(Color.WHITE, 0.8f))
            }
            "whiskers" -> for (sd in intArrayOf(-1, 1)) for (k in -1..1) {
                ln(c, ink, 1.8f, sd * 34f, 13f + k * 5f, sd * 53f, 9f + k * 10f)
            }
            "starcheeks" -> {
                star4(c, -33f, 14f, 7f, 0xFFFFD54F.toInt()); star4(c, 33f, 14f, 7f, 0xFFFFD54F.toInt())
                star4(c, -42f, 22f, 3.5f, 0xFFFF80AB.toInt()); star4(c, 42f, 22f, 3.5f, 0xFFFF80AB.toInt())
            }
            "daisy" -> {
                ln(c, 0xFF66BB6A.toInt(), 3f, -44f, -46f, 44f, -46f)
                var x = -36f
                while (x <= 36f) {
                    for (i in 0 until 4) {
                        val a = i * TWO_PI / 4f
                        dot(c, x + 4.2f * cos(a), -49f + 4.2f * sin(a), 3.2f, Color.WHITE)
                    }
                    dot(c, x, -49f, 2.6f, 0xFFFFC107.toInt())
                    x += 18f
                }
            }
            "bearears" -> for (sd in intArrayOf(-1, 1)) {
                dot(c, sd * 34f, -50f, 11f, 0xFF8D6E63.toInt())
                dot(c, sd * 34f, -50f, 5.5f, 0xFFD7B59A.toInt())
            }
            "heartclip" -> heart(c, -30f, -54f, 17f, 0xFFFF4081.toInt())
            "lollipop" -> {
                ln(c, 0xFFF5F5F5.toInt(), 2.8f, 29f, 32f, 38f, 52f)
                dot(c, 27f, 25f, 10f, 0xFFFF4081.toInt())
                line.color = Color.WHITE; line.strokeWidth = 2f
                c.drawCircle(27f, 25f, 6f, line); c.drawCircle(27f, 25f, 2.2f, line)
            }
            "bell" -> {
                rr(c, -50f, 33f, 50f, 40f, 2f, 0xFFE53935.toInt())
                dot(c, 0f, 46f, 7f, 0xFFFFC107.toInt())
                ln(c, 0xFFFFA000.toInt(), 1.6f, -5f, 45f, 5f, 45f)
                dot(c, 0f, 49.5f, 1.5f, 0xFF3E2723.toInt())
            }
            "plaster" -> {
                c.save()
                c.rotate(-30f, 28f, 16f)
                rr(c, 12f, 10f, 44f, 22f, 4f, 0xFFFFCC80.toInt())
                rr(c, 23f, 10f, 33f, 22f, 0f, 0xFFFFE0B2.toInt())
                c.restore()
            }
            // ---- смешные ----
            "fakenose" -> {
                line.color = 0xFF212121.toInt(); line.strokeWidth = 3f
                c.drawCircle(-22f, -9.5f, 16f, line); c.drawCircle(22f, -9.5f, 16f, line)
                c.drawLine(-6f, -12f, 6f, -12f, line)
                ov(c, -9f, 0f, 9f, 22f, 0xFFFFCC9E.toInt())
                for (sd in intArrayOf(-1, 1)) {
                    path.reset()
                    path.moveTo(0f, 20f); path.quadTo(sd * 12f, 15f, sd * 26f, 22f)
                    path.quadTo(sd * 18f, 30f, 0f, 27f); path.close()
                    fill.color = 0xFF212121.toInt(); c.drawPath(path, fill)
                }
            }
            "banana" -> {
                line.color = 0xFFFFEB3B.toInt(); line.strokeWidth = 11f
                path.reset(); path.moveTo(-30f, -49f); path.quadTo(0f, -80f, 30f, -49f); c.drawPath(path, line)
                dot(c, -30f, -49f, 3.4f, 0xFF6D4C41.toInt()); dot(c, 30f, -49f, 3.4f, 0xFF6D4C41.toInt())
            }
            "pizza" -> {
                poly(c, 0xFFFFC107.toInt(), 0f, -47f, -27f, -72f, 27f, -72f)
                rr(c, -28f, -77f, 28f, -70f, 3.5f, 0xFFD2691E.toInt())
                dot(c, -8f, -65f, 4.2f, 0xFFD32F2F.toInt()); dot(c, 9f, -62f, 3.8f, 0xFFD32F2F.toInt()); dot(c, 0f, -54f, 3.2f, 0xFFD32F2F.toInt())
            }
            "cone" -> {
                rr(c, -21f, -52f, 21f, -46f, 2f, 0xFFE65100.toInt())
                poly(c, 0xFFFF6D00.toInt(), -14f, -52f, 14f, -52f, 5f, -76f, -5f, -76f)
                poly(c, Color.WHITE, -10f, -60f, 10f, -60f, 8f, -67f, -8f, -67f)
            }
            "duck" -> {
                ov(c, -16f, -63f, 16f, -46f, 0xFFFFEB3B.toInt())
                dot(c, 11f, -67f, 8f, 0xFFFFEB3B.toInt())
                poly(c, 0xFFFF9800.toInt(), 17f, -68f, 27f, -65f, 17f, -62f)
                dot(c, 12f, -69f, 1.5f, 0xFF212121.toInt())
                ov(c, -10f, -58f, 4f, -50f, 0xFFFBC02D.toInt())
            }
            "bucket" -> {
                line.color = 0xFF455A64.toInt(); line.strokeWidth = 2f
                path.reset(); path.moveTo(-22f, -72f); path.quadTo(0f, -88f, 22f, -72f); c.drawPath(path, line)
                poly(c, 0xFF90A4AE.toInt(), -29f, -46f, 29f, -46f, 23f, -72f, -23f, -72f)
                rr(c, -25f, -76f, 25f, -70f, 2f, 0xFFB0BEC5.toInt())
                rr(c, -28f, -58f, 28f, -55f, 0f, 0xFF607D8B.toInt())
            }
            // ---- Minecraft-стиль ----
            "mc_grass" -> {
                rr(c, -26f, -72f, 26f, -62f, 0f, 0xFF4CAF50.toInt())
                rr(c, -26f, -62f, 26f, -48f, 0f, 0xFF795548.toInt())
                rr(c, -20f, -70f, -14f, -66f, 0f, 0xFF388E3C.toInt()); rr(c, 10f, -69f, 18f, -65f, 0f, 0xFF388E3C.toInt())
                rr(c, -18f, -58f, -12f, -52f, 0f, 0xFF5D4037.toInt()); rr(c, 8f, -60f, 14f, -54f, 0f, 0xFF5D4037.toInt())
                rr(c, -4f, -54f, 2f, -49f, 0f, 0xFF6D4C41.toInt())
            }
            "mc_diamondhelm" -> {
                rr(c, -32f, -68f, 32f, -46f, 0f, 0xFF4DD0E1.toInt())
                rr(c, -32f, -68f, 32f, -64f, 0f, 0xFF80DEEA.toInt())
                rr(c, -26f, -56f, 26f, -50f, 0f, 0xFF006064.toInt())
                rr(c, -28f, -62f, -20f, -58f, 0f, Color.WHITE)
                rr(c, -32f, -50f, -26f, -46f, 0f, 0xFF00ACC1.toInt()); rr(c, 26f, -50f, 32f, -46f, 0f, 0xFF00ACC1.toInt())
            }
            "mc_pumpkin" -> {
                rr(c, -24f, -72f, 24f, -46f, 0f, 0xFFFF9800.toInt())
                rr(c, -4f, -77f, 4f, -72f, 0f, 0xFF4CAF50.toInt())
                rr(c, -17f, -64f, -9f, -56f, 0f, 0xFF3E2723.toInt()); rr(c, 9f, -64f, 17f, -56f, 0f, 0xFF3E2723.toInt())
                rr(c, -13f, -54f, 13f, -50f, 0f, 0xFF3E2723.toInt())
            }
            "mc_creeper" -> {
                rr(c, -44f, -34f, 44f, 34f, 0f, 0xFF4CAF50.toInt())
                val d = 0xFF1B5E20.toInt()
                rr(c, -32f, -24f, -12f, -4f, 0f, d); rr(c, 12f, -24f, 32f, -4f, 0f, d)
                rr(c, -7f, -2f, 7f, 14f, 0f, d)
                rr(c, -16f, 10f, -7f, 30f, 0f, d); rr(c, 7f, 10f, 16f, 30f, 0f, d)
            }
            "mc_sword" -> {
                c.save()
                c.translate(36f, 40f); c.rotate(35f)
                rr(c, -3.5f, -26f, 3.5f, 6f, 0f, 0xFF4DD0E1.toInt())
                poly(c, 0xFF80DEEA.toInt(), -3.5f, -26f, 3.5f, -26f, 0f, -32f)
                rr(c, -9f, 6f, 9f, 10f, 0f, 0xFF8D6E63.toInt())
                rr(c, -2.4f, 10f, 2.4f, 20f, 0f, 0xFF5D4037.toInt())
                c.restore()
            }
            "mc_torch" -> {
                val fl = 1f + 0.12f * sin(ts * 20f)
                c.save()
                c.translate(-42f, 34f)
                dot(c, 0f, -8f, 15f * fl, al(0xFFFFC107.toInt(), 0.22f))
                rr(c, -3f, -2f, 3f, 22f, 0f, 0xFF6D4C41.toInt())
                poly(c, 0xFFFF9800.toInt(), 0f, -15f * fl, 6f, -2f, -6f, -2f)
                poly(c, 0xFFFFEB3B.toInt(), 0f, -9f * fl, 3.5f, -2f, -3.5f, -2f)
                c.restore()
            }
            "mc_pixelshades" -> {
                val k = 0xFF111111.toInt()
                rr(c, -44f, -30f, -2f, -8f, 0f, k); rr(c, 2f, -30f, 44f, -8f, 0f, k)
                rr(c, -2f, -30f, 2f, -24f, 0f, k)
                rr(c, -40f, -26f, -32f, -22f, 0f, al(Color.WHITE, 0.9f)); rr(c, 6f, -26f, 14f, -22f, 0f, al(Color.WHITE, 0.9f))
            }
            "mc_tnt" -> {
                rr(c, -24f, 30f, 24f, 50f, 0f, 0xFFE53935.toInt())
                rr(c, -24f, 36f, 24f, 45f, 0f, 0xFFEEEEEE.toInt())
                txt.color = 0xFF212121.toInt(); txt.textSize = 9f
                c.drawText("TNT", 0f, 43.5f, txt)
            }
            "mc_heartbar" -> {
                val pat = arrayOf("0110110", "1111111", "1111111", "0111110", "0011100", "0001000")
                for ((r, row) in pat.withIndex()) for ((i, ch) in row.withIndex()) {
                    if (ch == '1') rr(c, -14f + i * 4f, 28f + r * 4f, -10f + i * 4f, 32f + r * 4f, 0f, 0xFFE53935.toInt())
                }
                rr(c, -10f, 30f, -6f, 34f, 0f, 0xFFFF8A80.toInt())
            }
            "mc_chest" -> {
                rr(c, -25f, -70f, 25f, -47f, 3f, 0xFF8D6E63.toInt())
                rr(c, -25f, -70f, 25f, -60f, 3f, 0xFF6D4C41.toInt())
                rr(c, -4f, -64f, 4f, -55f, 1f, 0xFFFFC107.toInt())
                rr(c, -25f, -61f, 25f, -59f, 0f, 0xFF4E342E.toInt())
            }
            // ---- Roblox-стиль ----
            "rb_fedora" -> {
                ov(c, -37f, -56f, 37f, -43f, 0xFF37474F.toInt())
                rr(c, -20f, -69f, 20f, -48f, 5f, 0xFF37474F.toInt())
                rr(c, -20f, -57f, 20f, -51f, 0f, 0xFFD32F2F.toInt())
            }
            "rb_blockhair" -> {
                rr(c, -42f, -66f, 42f, -44f, 4f, 0xFF5D4037.toInt())
                rr(c, -46f, -52f, -38f, -30f, 2f, 0xFF5D4037.toInt()); rr(c, 38f, -52f, 46f, -30f, 2f, 0xFF5D4037.toInt())
                rr(c, -42f, -50f, 42f, -44f, 0f, 0xFF4E342E.toInt())
            }
            "rb_cap" -> {
                path.reset()
                path.moveTo(-30f, -47f); path.quadTo(-30f, -65f, 0f, -65f); path.quadTo(30f, -65f, 30f, -47f); path.close()
                fill.color = 0xFFE53935.toInt(); c.drawPath(path, fill)
                rr(c, 6f, -52f, 50f, -46f, 1f, 0xFFB71C1C.toInt())
                rr(c, -7f, -61f, 7f, -52f, 1f, Color.WHITE)
            }
            "rb_wings" -> for (sd in intArrayOf(-1, 1)) for (k in 0..3) {
                val x1 = 50f + k * 3.5f
                val x2 = x1 + 6f
                val l = if (sd < 0) -x2 else x1
                val r = if (sd < 0) -x1 else x2
                rr(c, l, 20f - k * 12f, r, 32f - k * 12f, 0f, if (k % 2 == 0) 0xFFF5F5F5.toInt() else 0xFFE0E0E0.toInt())
            }
            "rb_smile" -> {
                line.color = 0xFF212121.toInt(); line.strokeWidth = 4.4f
                path.reset(); path.moveTo(-22f, 14f); path.quadTo(0f, 38f, 22f, 14f); c.drawPath(path, line)
            }
            "rb_coin" -> {
                dot(c, 0f, 42f, 9f, 0xFFFFC107.toInt())
                line.color = 0xFFFFA000.toInt(); line.strokeWidth = 1.8f
                c.drawCircle(0f, 42f, 6.2f, line)
                rr(c, -2.2f, 37.5f, 2.2f, 46.5f, 0f, 0xFFFFA000.toInt())
            }
            "rb_crown" -> {
                val g = 0xFFFFC107.toInt()
                rr(c, -27f, -57f, 27f, -47f, 0f, g)
                rr(c, -27f, -69f, -15f, -57f, 0f, 0xFFFFD54F.toInt())
                rr(c, -6f, -74f, 6f, -57f, 0f, 0xFFFFD54F.toInt())
                rr(c, 15f, -69f, 27f, -57f, 0f, 0xFFFFD54F.toInt())
                rr(c, -3f, -54f, 3f, -50f, 0f, 0xFFE53935.toInt())
            }
            "rb_visor" -> {
                rr(c, -45f, -30f, 45f, -6f, 6f, 0xFF101820.toInt())
                hsv[0] = (ts * 120f) % 360f; hsv[1] = 0.8f; hsv[2] = 1f
                rr(c, -40f, -22f, 40f, -14f, 3f, Color.HSVToColor(hsv))
            }
            "rb_backpack" -> {
                rr(c, -63f, 4f, -48f, 36f, 3f, 0xFF1E88E5.toInt())
                rr(c, 48f, 4f, 63f, 36f, 3f, 0xFF1E88E5.toInt())
                ln(c, 0xFF1565C0.toInt(), 5f, -28f, 32f, -28f, 50f)
                ln(c, 0xFF1565C0.toInt(), 5f, 28f, 32f, 28f, 50f)
            }
            "rb_valk" -> {
                rr(c, -44f, -73f, -32f, -52f, 0f, 0xFFFFC107.toInt()); rr(c, 32f, -73f, 44f, -52f, 0f, 0xFFFFC107.toInt())
                rr(c, -48f, -73f, -40f, -66f, 0f, 0xFFFFD54F.toInt()); rr(c, 40f, -73f, 48f, -66f, 0f, 0xFFFFD54F.toInt())
                rr(c, -31f, -66f, 31f, -46f, 2f, 0xFF607D8B.toInt())
                rr(c, -14f, -57f, 14f, -52f, 0f, 0xFF263238.toInt())
            }
            // ---- средневековье ----
            "md_helmet" -> {
                path.reset()
                path.moveTo(0f, -68f); path.quadTo(8f, -76f, 24f, -71f); path.quadTo(14f, -70f, 6f, -66f); path.close()
                fill.color = 0xFFD32F2F.toInt(); c.drawPath(path, fill)
                rr(c, -33f, -69f, 33f, -46f, 11f, 0xFF90A4AE.toInt())
                rr(c, -24f, -57f, 24f, -51f, 1f, 0xFF37474F.toInt())
                ln(c, 0xFF78909C.toInt(), 2f, 0f, -69f, 0f, -57f)
            }
            "md_hood" -> {
                path.reset()
                path.moveTo(-36f, -46f); path.quadTo(-36f, -71f, 0f, -71f); path.quadTo(36f, -71f, 36f, -46f)
                path.lineTo(28f, -46f); path.quadTo(24f, -59f, 0f, -59f); path.quadTo(-24f, -59f, -28f, -46f); path.close()
                fill.color = 0xFF2E7D32.toInt(); c.drawPath(path, fill)
                ln(c, 0xFFE53935.toInt(), 3f, 22f, -61f, 35f, -74f)
            }
            "md_circlet" -> {
                rr(c, -33f, -53f, 33f, -47f, 2f, 0xFFCFD8DC.toInt())
                for (x in floatArrayOf(-22f, 0f, 22f)) poly(c, 0xFFCFD8DC.toInt(), x - 5f, -52f, x, -62f, x + 5f, -52f)
                dot(c, 0f, -50f, 3.6f, 0xFF2979FF.toInt())
            }
            "md_jester" -> {
                poly(c, 0xFFE53935.toInt(), -32f, -47f, -50f, -70f, -8f, -50f)
                poly(c, 0xFF1E88E5.toInt(), 32f, -47f, 50f, -70f, 8f, -50f)
                rr(c, -32f, -52f, 32f, -46f, 2f, 0xFFFFC107.toInt())
                dot(c, -50f, -70f, 3.6f, 0xFFFFC107.toInt()); dot(c, 50f, -70f, 3.6f, 0xFFFFC107.toInt())
            }
            "md_beard" -> {
                path.reset()
                path.moveTo(-34f, 10f); path.quadTo(-38f, 46f, 0f, 52f); path.quadTo(38f, 46f, 34f, 10f)
                path.quadTo(0f, 24f, -34f, 10f); path.close()
                fill.color = 0xFFBDBDBD.toInt(); c.drawPath(path, fill)
                ln(c, 0xFF9E9E9E.toInt(), 1.6f, -14f, 28f, -12f, 44f)
                ln(c, 0xFF9E9E9E.toInt(), 1.6f, 0f, 30f, 0f, 48f)
                ln(c, 0xFF9E9E9E.toInt(), 1.6f, 14f, 28f, 12f, 44f)
            }
            "md_shield" -> {
                path.reset()
                path.moveTo(-54f, 24f); path.lineTo(-22f, 24f); path.lineTo(-22f, 40f)
                path.quadTo(-22f, 53f, -38f, 60f); path.quadTo(-54f, 53f, -54f, 40f); path.close()
                fill.color = 0xFF1565C0.toInt(); c.drawPath(path, fill)
                line.color = 0xFFFFC107.toInt(); line.strokeWidth = 2f; c.drawPath(path, line)
                rr(c, -40f, 28f, -36f, 54f, 0f, Color.WHITE)
                rr(c, -49f, 36f, -27f, 40f, 0f, Color.WHITE)
            }
            "md_tunic" -> {
                rr(c, -50f, 33f, 50f, 50f, 8f, 0xFF43A047.toInt())
                rr(c, -50f, 40f, 50f, 44f, 0f, 0xFF5D4037.toInt())
                rr(c, -5f, 38.5f, 5f, 45.5f, 1f, 0xFFFFC107.toInt())
            }
            "md_cloak" -> {
                for (sd in intArrayOf(-1, 1)) poly(c, 0xFFB71C1C.toInt(), sd * 52f, 34f, sd * 61f, 64f, sd * 44f, 50f)
                rr(c, -52f, 32f, 52f, 47f, 6f, 0xFFB71C1C.toInt())
                var x = -48f
                while (x <= 48f) { dot(c, x, 33f, 5f, 0xFFF5F5F5.toInt()); x += 8f }
            }
            "md_chainmail" -> {
                rr(c, -48f, 30f, 48f, 50f, 8f, 0xFF9E9E9E.toInt())
                var yy = 35f
                var odd = false
                while (yy <= 47f) {
                    var x = if (odd) -36f else -40f
                    while (x <= 40f) { dot(c, x, yy, 2.2f, 0xFF757575.toInt()); x += 8f }
                    yy += 6f; odd = !odd
                }
            }
            "md_amulet" -> {
                line.color = 0xFFFFC107.toInt(); line.strokeWidth = 2.4f
                path.reset(); path.moveTo(-26f, 31f); path.quadTo(0f, 54f, 26f, 31f); c.drawPath(path, line)
                dot(c, 0f, 47f, 6.4f, 0xFFFFC107.toInt())
                dot(c, 0f, 47f, 3.8f, 0xFFD32F2F.toInt())
            }
        }
    }

    // ---------- новогодние предметы (только из подарка) ----------

    private fun drawGift(c: Canvas, id: String, body: Int, eye: Int) {
        if (!id.startsWith("ny_")) return
        val ts = System.currentTimeMillis() % 100000L / 1000f
        when (id) {
            "ny_goldsanta" -> {
                path.reset()
                path.moveTo(-32f, -47f); path.quadTo(-26f, -66f, 12f, -63f); path.quadTo(30f, -61f, 31f, -52f)
                path.lineTo(33f, -47f); path.close()
                fill.color = 0xFFFFC107.toInt(); c.drawPath(path, fill)
                rr(c, -36f, -50f, 36f, -43f, 3.5f, 0xFFFFF8E1.toInt())
                dot(c, 31f, -54f, 5f, 0xFFFFF8E1.toInt())
                val tw = 0.6f + 0.4f * sin(ts * 5f)
                star4(c, -8f, -58f, 5f * tw, 0xFFFFFFFF.toInt())
                star4(c, 14f, -55f, 3.5f * (1.1f - tw * 0.5f), 0xFFFFFFFF.toInt())
            }
            "ny_snowflake" -> {
                val rot = ts * 0.5f
                for (k in 0 until 3) {
                    val a = rot + k * 1.0472f
                    val dx = cos(a) * 15f
                    val dy = sin(a) * 15f
                    ln(c, 0xFFB3E5FC.toInt(), 2.4f, -dx, -64f - dy, dx, -64f + dy)
                    for (sgn in intArrayOf(-1, 1)) {
                        val ex = sgn * dx
                        val ey = -64f + sgn * dy
                        dot(c, ex, ey, 2.2f, 0xFFE1F5FE.toInt())
                        val bx = sgn * dx * 0.62f
                        val by = -64f + sgn * dy * 0.62f
                        ln(c, 0xFFB3E5FC.toInt(), 1.6f, bx, by, bx + cos(a + 0.9f) * 5f, by + sin(a + 0.9f) * 5f)
                        ln(c, 0xFFB3E5FC.toInt(), 1.6f, bx, by, bx + cos(a - 0.9f) * 5f, by + sin(a - 0.9f) * 5f)
                    }
                }
                dot(c, 0f, -64f, 3f, Color.WHITE)
            }
            "ny_fireworks" -> {
                val cols = intArrayOf(0xFFFF5252.toInt(), 0xFFFFD740.toInt(), 0xFF40C4FF.toInt(), 0xFF69F0AE.toInt())
                val ph = (ts * 1.4f) % 1f
                val col = cols[((ts * 1.4f).toInt()) % 4]
                for (k in 0 until 10) {
                    val a = k * 0.6283f
                    val r0 = 6f + ph * 16f
                    val r1 = r0 + 6f * (1f - ph)
                    ln(c, al(col, 1f - ph * 0.7f), 2.4f, cos(a) * r0, -66f + sin(a) * r0, cos(a) * r1, -66f + sin(a) * r1)
                }
                dot(c, 0f, -66f, 3f * (1f - ph) + 1f, Color.WHITE)
            }
            "ny_tree" -> {
                poly(c, 0xFF2E7D32.toInt(), -24f, -48f, 0f, -70f, 24f, -48f)
                poly(c, 0xFF388E3C.toInt(), -18f, -58f, 0f, -78f, 18f, -58f)
                star4(c, 0f, -80f, 5f, 0xFFFFD740.toInt())
                val on = ((ts * 3f).toInt() % 2) == 0
                dot(c, -9f, -53f, 2.2f, if (on) 0xFFFF5252.toInt() else 0xFFFFD740.toInt())
                dot(c, 8f, -56f, 2.2f, if (on) 0xFF40C4FF.toInt() else 0xFFFF5252.toInt())
                dot(c, 0f, -65f, 2.2f, if (on) 0xFFFFD740.toInt() else 0xFF40C4FF.toInt())
                dot(c, -3f, -47f, 2.2f, 0xFFFF5252.toInt())
            }
            "ny_glasses" -> {
                for (sx in intArrayOf(-1, 1)) {
                    val x = sx * 22f
                    rr(c, x - 17f, -22f, x + 17f, 3f, 6f, 0xFFFFC107.toInt())
                    rr(c, x - 14.5f, -19.5f, x + 14.5f, 0.5f, 4.5f, al(0xFF1A237E.toInt(), 0.55f))
                }
                ln(c, 0xFFFFC107.toInt(), 2.4f, -5f, -12f, 5f, -12f)
                txt.textSize = 14f
                txt.color = Color.WHITE
                c.drawText("20", -22f, -4.5f, txt)
                c.drawText("27", 22f, -4.5f, txt)
            }
            "ny_carrot" -> {
                poly(c, 0xFFFF7043.toInt(), -6f, 6f, 6f, 6f, 0f, 28f)
                ln(c, 0xFFE64A19.toInt(), 1.4f, -3f, 12f, 3f, 12f)
                ln(c, 0xFFE64A19.toInt(), 1.4f, -2f, 18f, 2f, 18f)
                poly(c, 0xFF43A047.toInt(), -2f, 6f, 2f, 6f, 0f, 1f)
            }
            "ny_sweater" -> {
                rr(c, -50f, 31f, 50f, 50f, 9f, 0xFFC62828.toInt())
                rr(c, -15f, 31f, 15f, 36f, 2f, 0xFFFFF8E1.toInt())
                var x = -40f
                var odd = false
                while (x <= 40f) {
                    star4(c, x, if (odd) 45f else 39f, 3.4f, 0xFFFFF8E1.toInt())
                    x += 13f
                    odd = !odd
                }
                rr(c, -50f, 47f, 50f, 50f, 1f, 0xFF2E7D32.toInt())
            }
            "ny_garland" -> {
                line.color = 0xFF2E7D32.toInt(); line.strokeWidth = 2.4f
                path.reset(); path.moveTo(-48f, 26f); path.quadTo(0f, 52f, 48f, 26f)
                c.drawPath(path, line)
                val cols = intArrayOf(0xFFFF5252.toInt(), 0xFFFFD740.toInt(), 0xFF40C4FF.toInt(), 0xFF69F0AE.toInt())
                for (k in 0 until 7) {
                    val t = (k + 0.5f) / 7f
                    val x = (1 - t) * (1 - t) * -48f + 2 * (1 - t) * t * 0f + t * t * 48f
                    val y = (1 - t) * (1 - t) * 26f + 2 * (1 - t) * t * 52f + t * t * 26f
                    val on = (((ts * 2.5f).toInt() + k) % 2) == 0
                    dot(c, x, y + 3f, if (on) 3.6f else 2.6f, al(cols[(k + (ts * 2.5f).toInt()) % 4], if (on) 1f else 0.55f))
                }
            }
        }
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
