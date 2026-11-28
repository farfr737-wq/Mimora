package com.mimora.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Рисует Mimora. Все координаты в «юнитах»: тело — квадрат от -50 до 50 с центром в (0,0).
 * Все выражения (глаза, рот, цвет) — непрерывные параметры из PetRt, поэтому переходы плавные.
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
    private val corner = CornerPathEffect(2.5f)

    private val ghostNames = arrayOf("призрак", "ghost", "привид")
    private val kingNames = arrayOf("король", "корол", "king", "queen", "царь")
    private val catNames = arrayOf("кот", "кош", "cat", "kitty", "neko")

    private fun has(name: String, keys: Array<String>): Boolean {
        val n = name.lowercase()
        for (k in keys) if (n.contains(k)) return true
        return false
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun mix(a: Int, b: Int, t: Float): Int {
        val r = (Color.red(a) * (1 - t) + Color.red(b) * t).toInt()
        val g = (Color.green(a) * (1 - t) + Color.green(b) * t).toInt()
        val bl = (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt()
        return Color.rgb(r, g, bl)
    }

    private fun rgb(v: FloatArray) =
        Color.rgb(v[0].toInt().coerceIn(0, 255), v[1].toInt().coerceIn(0, 255), v[2].toInt().coerceIn(0, 255))

    private fun al(col: Int, a: Float): Int =
        Color.argb((Color.alpha(col) * a.coerceIn(0f, 1f)).toInt(), Color.red(col), Color.green(col), Color.blue(col))

    private fun easeOutBack(x: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val u = x.coerceIn(0f, 1f) - 1f
        return 1f + c3 * u * u * u + c1 * u * u
    }

    fun draw(
        c: Canvas, cx: Float, cy: Float, size: Float,
        pet: Pet, rt: PetRt, mood: Mood, env: Env, now: Long
    ) {
        val s = size / 100f
        val t = now / 1000f + rt.phase
        var body = pet.bodyColor
        var eye = pet.eyeColor
        if (rt.tintAmt > 0.01f) body = mix(body, rgb(rt.tint), rt.tintAmt)
        if (rt.eyeAmt > 0.01f) eye = mix(eye, rgb(rt.eyeCol), rt.eyeAmt)
        val ghost = has(pet.name, ghostNames)
        val pop = easeOutBack((now - rt.moodSince) / 380f)

        // тень на земле: сжимается, когда прыгает
        val sh = (1f + rt.dy * 0.03f).coerceIn(0.55f, 1.1f)
        c.save()
        c.translate(cx, cy)
        c.scale(s, s)
        fill.color = Color.argb((46 * sh).toInt(), 0, 0, 0)
        rect.set(-34f * sh, 52f, 34f * sh, 60f)
        c.drawOval(rect, fill)
        c.restore()

        c.save()
        if (ghost) c.saveLayerAlpha(null, 150)
        val gy = if (ghost) 3f * sin(t * 1.6f) - 3f else 0f
        c.translate(cx + rt.dx * s, cy + (rt.dy + gy) * s)
        c.rotate(rt.rot)
        c.scale(s * rt.sx, s * rt.sy)

        if (has(pet.name, catNames)) drawEars(c, body)

        // тело
        fill.color = body
        rect.set(-50f, -50f, 50f, 50f)
        c.drawRoundRect(rect, 13f, 13f, fill)
        line.color = mix(body, Color.WHITE, 0.18f)
        line.strokeWidth = 1.2f
        rect.set(-49.4f, -49.4f, 49.4f, 49.4f)
        c.drawRoundRect(rect, 12.4f, 12.4f, line)

        // щёки
        if (rt.blush > 0.02f) {
            fill.color = al(mix(0xFFFF7A9C.toInt(), 0xFFFF2D2D.toInt(), rt.anger), 0.65f * rt.blush)
            rect.set(-36f, 10f, -24f, 18f); c.drawOval(rect, fill)
            rect.set(24f, 10f, 36f, 18f); c.drawOval(rect, fill)
        }

        drawEyes(c, rt, mood, now, eye, t)
        drawMouth(c, rt, eye)
        drawShades(c, rt)
        drawExtras(c, rt, mood, env, eye, t, now, pop)
        drawAccessories(c, pet, rt, mood, env, t)
        drawStatus(c, env, t)
        if (ghost) c.restore()
        c.restore()

        // частицы — в неповёрнутых координатах
        c.save()
        c.translate(cx, cy)
        c.scale(s, s)
        drawParticles(c, rt, eye)
        c.restore()
    }

    // ───────────────────────── глаза ─────────────────────────

    private fun heartPath(cx: Float, cy: Float, r: Float) {
        path.reset()
        path.moveTo(cx, cy + r * 0.9f)
        path.cubicTo(cx - r * 1.5f, cy - r * 0.1f, cx - r * 0.9f, cy - r * 1.1f, cx, cy - r * 0.4f)
        path.cubicTo(cx + r * 0.9f, cy - r * 1.1f, cx + r * 1.5f, cy - r * 0.1f, cx, cy + r * 0.9f)
        path.close()
    }

    private fun drawEyes(c: Canvas, rt: PetRt, mood: Mood, now: Long, eye: Int, t: Float) {
        val lx = rt.lookX * 4f
        val ly = rt.lookY * 3f
        val pb = (now - rt.blinkStart).toFloat() / rt.blinkMs
        val blinkMul = if (pb in 0f..1f && mood != Mood.SLEEP) 1f - 0.93f * sin(PIF * pb) else 1f
        val rectW = (1f - maxOf(rt.arc, rt.spiral, rt.heart)).coerceIn(0f, 1f)
        val wp = if (rt.quirk == Quirk.WINK) ((now - rt.quirkStart) / Quirk.WINK.ms.toFloat()).coerceIn(0f, 1f) else 0f
        val bright = mood == Mood.ENERGETIC || mood == Mood.PARTY || mood == Mood.FULL

        for (i in 0..1) {
            val side = if (i == 0) -1 else 1
            val ex = side * 22f + lx
            var wink = 1f
            if (rt.quirk == Quirk.WINK && side == rt.winkSide) wink = 1f - 0.92f * sin(PIF * wp)

            if (rt.glow > 0.02f) {
                for (g in 3 downTo 1) {
                    fill.color = al(eye, rt.glow * 0.10f * (4 - g))
                    c.drawCircle(ex, -9.5f + ly, 14f + g * 6f, fill)
                }
            }
            if (rectW > 0.02f) {
                val o = (rt.open * rt.eyeMul * blinkMul * wink).coerceAtLeast(0.05f)
                val hh = maxOf(1.1f, 20.5f * o)
                val droop = ((1f - rt.open) / 0.5f).coerceIn(0f, 1f)
                val cyE = lerp(-9.5f, 11f - hh, droop) + ly
                val top = cyE - hh
                val bot = cyE + hh
                val tilt = rt.anger * 11f
                val tl = if (side < 0) top else top + tilt
                val tr = if (side < 0) top + tilt else top
                path.reset()
                path.moveTo(ex - 11f, tl)
                path.lineTo(ex + 11f, tr)
                path.lineTo(ex + 11f, maxOf(bot, maxOf(tl, tr) + 1f))
                path.lineTo(ex - 11f, maxOf(bot, maxOf(tl, tr) + 1f))
                path.close()
                fill.color = al(eye, rectW)
                fill.pathEffect = corner
                c.drawPath(path, fill)
                fill.pathEffect = null
                if (bright && o > 0.5f) {
                    fill.color = al(0xCCFFFFFF.toInt(), rectW)
                    rect.set(ex - 8f, top + 3f, ex - 3.5f, top + 8f)
                    c.drawRoundRect(rect, 1f, 1f, fill)
                }
            }
            if (rt.arc > 0.02f) {
                line.color = al(eye, rt.arc)
                line.strokeWidth = 5f
                path.reset()
                path.moveTo(ex - 10f, -2f)
                path.quadTo(ex, -24f + ly * 0.5f, ex + 10f, -2f)
                c.drawPath(path, line)
            }
            if (rt.spiral > 0.02f) {
                path.reset()
                val ph = t * 9f
                for (k in 0..56) {
                    val th = k * 0.38f
                    val r = 0.46f * th
                    val x = ex + r * cos(th + ph)
                    val y = -9.5f + r * sin(th + ph)
                    if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                line.color = al(eye, rt.spiral)
                line.strokeWidth = 2.6f
                c.drawPath(path, line)
            }
            if (rt.heart > 0.02f) {
                val beat = 1f + 0.14f * maxOf(0f, sin(t * 7f))
                heartPath(ex, -7f, 12f * beat * (0.6f + 0.4f * rt.heart))
                fill.color = al(0xFFFF4D7D.toInt(), rt.heart)
                c.drawPath(path, fill)
            }
        }
    }

    private fun drawShades(c: Canvas, rt: PetRt) {
        val a = rt.shades
        if (a < 0.02f) return
        val dy = -(1f - a) * 30f
        val lx = rt.lookX * 1.5f
        fill.color = al(0xFF0B0B0F.toInt(), a)
        for (side in intArrayOf(-1, 1)) {
            val ex = side * 22f + lx
            rect.set(ex - 15f, -27f + dy, ex + 15f, 6f + dy)
            c.drawRoundRect(rect, 8f, 8f, fill)
        }
        line.color = al(0xFF0B0B0F.toInt(), a)
        line.strokeWidth = 3f
        c.drawLine(-7f + lx, -15f + dy, 7f + lx, -15f + dy, line)
        c.drawLine(-37f + lx, -16f + dy, -50f, -20f + dy, line)
        c.drawLine(37f + lx, -16f + dy, 50f, -20f + dy, line)
        line.color = al(0x66FFFFFF, a)
        line.strokeWidth = 2f
        c.drawLine(-30f + lx, -22f + dy, -24f + lx, -14f + dy, line)
        c.drawLine(14f + lx, -22f + dy, 20f + lx, -14f + dy, line)
    }

    // ───────────────────────── рот ─────────────────────────

    private fun drawMouth(c: Canvas, rt: PetRt, eye: Int) {
        val vis = rt.mouthVis
        if (vis < 0.02f) return
        val open = (rt.mouthOpen + rt.mouthAdd).coerceIn(0f, 1f)
        if (open > 0.05f) {
            fill.color = al(eye, vis * minOf(1f, open * 2f))
            rect.set(-5f - open * 1.5f, 27f, 5f + open * 1.5f, 27f + 4f + 11f * open)
            c.drawOval(rect, fill)
        }
        val a = vis * (1f - minOf(1f, open * 1.6f))
        if (a < 0.02f) return
        line.strokeWidth = 3f
        val cv = rt.curve
        if (rt.wave < 0.98f) {
            line.color = al(eye, a * (1f - rt.wave))
            path.reset()
            path.moveTo(-8f, 30f - 4f * cv)
            path.quadTo(0f, 30f + 9f * cv, 8f, 30f - 4f * cv)
            c.drawPath(path, line)
        }
        if (rt.wave > 0.02f) {
            line.color = al(eye, a * rt.wave)
            path.reset()
            path.moveTo(-10f, 31f); path.quadTo(-5f, 25f, 0f, 31f); path.quadTo(5f, 37f, 10f, 31f)
            c.drawPath(path, line)
        }
    }

    // ───────────────────────── детали настроения ─────────────────────────

    private fun drawExtras(c: Canvas, rt: PetRt, mood: Mood, env: Env, eye: Int, t: Float, now: Long, pop: Float) {
        fill.typeface = Typeface.DEFAULT_BOLD
        fill.textAlign = Paint.Align.CENTER
        when (mood) {
            Mood.MAP -> {
                c.save()
                c.translate(0f, (1f - pop.coerceIn(0f, 1f)) * 36f)
                c.rotate(-4f + 1.5f * sin(t * 1.4f), 0f, 30f)
                fill.color = 0xFFF3E5C3.toInt()
                rect.set(-30f, 14f, 30f, 47f)
                c.drawRoundRect(rect, 3f, 3f, fill)
                line.color = 0xFF9C7A3C.toInt()
                line.strokeWidth = 1.2f
                c.drawRoundRect(rect, 3f, 3f, line)
                c.drawLine(-10f, 14f, -10f, 47f, line)
                c.drawLine(10f, 14f, 10f, 47f, line)
                line.color = 0xFFD9534F.toInt()
                line.strokeWidth = 1.6f
                path.reset()
                path.moveTo(-22f, 40f); path.lineTo(-6f, 30f); path.lineTo(4f, 38f); path.lineTo(20f, 22f)
                c.drawPath(path, line)
                val pulse = 1f + 0.25f * sin(t * 5f)
                fill.color = 0xFFD9534F.toInt()
                c.drawCircle(20f, 22f, 3f * pulse, fill)
                fill.color = Color.WHITE
                c.drawCircle(20f, 22f, 1.1f, fill)
                c.restore()
                val q = (0.5f + 0.5f * sin(t * 3.5f))
                fill.color = al(eye, 0.4f + 0.6f * q)
                fill.textSize = 16f * pop.coerceIn(0f, 1.2f)
                c.drawText("?", 38f, -30f - 2f * q, fill)
            }
            Mood.STARTLED -> {
                fill.color = eye
                fill.textSize = 22f * pop.coerceIn(0f, 1.3f)
                c.drawText("!", 38f, -30f, fill)
            }
            Mood.DIZZY -> {
                for (k in 0..2) {
                    val a = t * 4f + k * 2.094f
                    val x = 34f * cos(a)
                    val y = -57f + 7f * sin(a)
                    star(c, x, y, 4f, 0xFFFFE066.toInt(), 1f)
                }
            }
            Mood.BORED -> {
                fill.color = al(eye, 0.8f)
                for (k in 0..2) {
                    val ph = (t * 1.6f - k * 0.4f)
                    val a = (0.5f + 0.5f * sin(ph * 3f)).coerceIn(0.15f, 1f)
                    fill.color = al(eye, a)
                    c.drawCircle(26f + k * 7f, -38f - k * 3f, 2.1f, fill)
                }
            }
            Mood.SULK -> {
                fill.color = al(0xFFAAB4C0.toInt(), 0.9f)
                for (k in 0..2) {
                    val a = (0.4f + 0.6f * maxOf(0f, sin(t * 2.5f - k * 0.8f)))
                    fill.color = al(0xFFAAB4C0.toInt(), a)
                    c.drawCircle(-16f + k * 8f, -58f, 2.4f, fill)
                }
            }
            Mood.LONELY -> {
                // тучка над головой и дождик
                val cx = 26f
                val cy = -57f + 1.5f * sin(t * 1.2f)
                fill.color = 0xFF8794A6.toInt()
                c.drawCircle(cx - 7f, cy, 5.5f, fill)
                c.drawCircle(cx + 1f, cy - 3f, 7f, fill)
                c.drawCircle(cx + 9f, cy, 5.5f, fill)
                rect.set(cx - 12f, cy - 1f, cx + 14f, cy + 5.5f)
                c.drawRoundRect(rect, 3f, 3f, fill)
                line.color = 0xFF7DB7FF.toInt()
                line.strokeWidth = 1.6f
                for (k in 0..2) {
                    val f = ((t * 1.8f + k * 0.33f) % 1f)
                    val x = cx - 6f + k * 7f
                    val y = cy + 8f + f * 9f
                    line.color = al(0xFF7DB7FF.toInt(), 1f - f)
                    c.drawLine(x, y, x - 1f, y + 3.5f, line)
                }
            }
            Mood.HUNGRY -> {
                // урчание в животе: волнистые «линии» по бокам
                val a = maxOf(0f, sin(t * 3f))
                line.color = al(eye, 0.7f * a)
                line.strokeWidth = 1.8f
                for (k in 0..1) {
                    val y = 38f + k * 6f
                    c.drawLine(-44f, y, -38f, y - 2f, line)
                    c.drawLine(44f, y, 38f, y - 2f, line)
                }
            }
            else -> {}
        }
        fill.textAlign = Paint.Align.LEFT
    }

    private fun drawEars(c: Canvas, body: Int) {
        fill.color = body
        for (side in intArrayOf(-1, 1)) {
            path.reset()
            path.moveTo(side * 44f, -40f)
            path.lineTo(side * 24f, -48f)
            path.lineTo(side * 38f, -68f)
            path.close()
            fill.pathEffect = corner
            c.drawPath(path, fill)
            fill.color = 0xFFFFA5BD.toInt()
            path.reset()
            path.moveTo(side * 39f, -48f)
            path.lineTo(side * 30f, -51f)
            path.lineTo(side * 37f, -62f)
            path.close()
            c.drawPath(path, fill)
            fill.pathEffect = null
            fill.color = body
        }
    }

    private fun drawAccessories(c: Canvas, pet: Pet, rt: PetRt, mood: Mood, env: Env, t: Float) {
        // наушники, когда подключена гарнитура
        if (env.headset) {
            line.color = 0xFF2B2F36.toInt()
            line.strokeWidth = 3.4f
            path.reset()
            path.moveTo(-53f, -4f)
            path.cubicTo(-53f, -70f, 53f, -70f, 53f, -4f)
            c.drawPath(path, line)
            fill.color = 0xFF3A404A.toInt()
            rect.set(-59f, -12f, -49f, 10f); c.drawRoundRect(rect, 4f, 4f, fill)
            rect.set(49f, -12f, 59f, 10f); c.drawRoundRect(rect, 4f, 4f, fill)
            fill.color = pet.eyeColor
            rect.set(-57f, -6f, -51f, 4f); c.drawRoundRect(rect, 2f, 2f, fill)
            rect.set(51f, -6f, 57f, 4f); c.drawRoundRect(rect, 2f, 2f, fill)
        }
        val king = has(pet.name, kingNames)
        when {
            king -> {
                fill.color = 0xFFFFC83D.toInt()
                path.reset()
                path.moveTo(-15f, -50f); path.lineTo(-15f, -64f); path.lineTo(-7.5f, -56f)
                path.lineTo(0f, -67f); path.lineTo(7.5f, -56f); path.lineTo(15f, -64f); path.lineTo(15f, -50f)
                path.close()
                c.drawPath(path, fill)
                fill.color = 0xFFFF375F.toInt(); c.drawCircle(0f, -55f, 2.2f, fill)
                fill.color = 0xFF0A84FF.toInt(); c.drawCircle(-9f, -53f, 1.6f, fill); c.drawCircle(9f, -53f, 1.6f, fill)
            }
            Clock.santaSeason() -> {
                fill.color = 0xFFE5322D.toInt()
                path.reset()
                path.moveTo(-17f, -50f); path.lineTo(17f, -50f)
                path.quadTo(14f, -66f, 11f + 2f * sin(t * 2f), -68f)
                path.quadTo(-8f, -64f, -17f, -50f)
                path.close()
                c.drawPath(path, fill)
                fill.color = Color.WHITE
                rect.set(-19f, -54f, 19f, -47f); c.drawRoundRect(rect, 3.5f, 3.5f, fill)
                c.drawCircle(11f + 2f * sin(t * 2f), -68f, 3.6f, fill)
            }
            mood == Mood.PARTY -> {
                fill.color = 0xFFFF6BA8.toInt()
                path.reset()
                path.moveTo(-12f, -50f); path.lineTo(12f, -50f); path.lineTo(2f, -67f); path.close()
                c.drawPath(path, fill)
                fill.color = 0xFFFFE066.toInt()
                path.reset()
                path.moveTo(-6f, -57f); path.lineTo(6f, -54f); path.lineTo(5f, -50f); path.lineTo(-8f, -50f)
                path.close()
                c.drawPath(path, fill)
                fill.color = 0xFFFFFFFF.toInt()
                c.drawCircle(2f, -67f, 2.6f, fill)
            }
        }
    }

    private fun drawStatus(c: Canvas, env: Env, t: Float) {
        if (env.charging && env.battery >= 100) {
            fill.color = 0xFF30D158.toInt()
            c.drawCircle(38f, 39f, 7.5f, fill)
            line.color = Color.WHITE
            line.strokeWidth = 2.2f
            path.reset()
            path.moveTo(34.5f, 39.5f); path.lineTo(37.3f, 42.3f); path.lineTo(42.2f, 36.3f)
            c.drawPath(path, line)
        } else if (env.charging) {
            val k = 1f + 0.12f * sin(t * 6f)
            c.save()
            c.translate(38f, 39f)
            c.scale(k, k)
            path.reset()
            path.moveTo(2f, -7f); path.lineTo(-4f, 1.5f); path.lineTo(0f, 1.5f)
            path.lineTo(-2f, 8f); path.lineTo(4f, -1.5f); path.lineTo(0f, -1.5f)
            path.close()
            fill.color = 0xFFFFD60A.toInt()
            c.drawPath(path, fill)
            c.restore()
        } else if (env.battery <= 15) {
            val blink = 0.55f + 0.45f * sin(t * 5f)
            val red = al(0xFFFF453A.toInt(), blink)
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

    // ───────────────────────── частицы ─────────────────────────

    private fun star(c: Canvas, x: Float, y: Float, r: Float, col: Int, a: Float) {
        fill.color = al(col, a)
        path.reset()
        path.moveTo(x, y - r); path.lineTo(x + r * 0.32f, y - r * 0.32f)
        path.lineTo(x + r, y); path.lineTo(x + r * 0.32f, y + r * 0.32f)
        path.lineTo(x, y + r); path.lineTo(x - r * 0.32f, y + r * 0.32f)
        path.lineTo(x - r, y); path.lineTo(x - r * 0.32f, y - r * 0.32f)
        path.close()
        c.drawPath(path, fill)
    }

    private fun note(c: Canvas, x: Float, y: Float, col: Int, a: Float) {
        fill.color = al(col, a)
        rect.set(x - 3f, y - 2.2f, x + 3f, y + 2.2f)
        c.drawOval(rect, fill)
        line.color = al(col, a)
        line.strokeWidth = 1.6f
        c.drawLine(x + 2.6f, y, x + 2.6f, y - 11f, line)
        c.drawLine(x + 2.6f, y - 11f, x + 8f, y - 8f, line)
    }

    private fun drawParticles(c: Canvas, rt: PetRt, eye: Int) {
        fill.typeface = Typeface.DEFAULT_BOLD
        fill.textAlign = Paint.Align.CENTER
        for (p in rt.parts) {
            val frac = (p.life / p.maxLife).coerceIn(0f, 1f)
            val a = minOf(1f, frac * 2.5f)
            val col = if (p.color == 0) eye else p.color
            when (p.type) {
                Brain.P_HEART -> {
                    heartPath(p.x, p.y, p.size * (0.7f + 0.3f * (1f - frac)))
                    fill.color = al(col, a)
                    c.drawPath(path, fill)
                }
                Brain.P_NOTE -> note(c, p.x, p.y, col, a)
                Brain.P_SPARK -> {
                    val r = p.size * (0.5f + 0.5f * frac)
                    line.color = al(col, a)
                    line.strokeWidth = 1.6f
                    c.drawLine(p.x - r, p.y, p.x + r, p.y, line)
                    c.drawLine(p.x, p.y - r, p.x, p.y + r, line)
                }
                Brain.P_STAR -> star(c, p.x, p.y, p.size * (0.5f + 0.5f * frac), col, a)
                Brain.P_Z -> {
                    fill.color = al(col, a)
                    fill.textSize = p.size * (0.7f + 0.6f * (1f - frac))
                    c.drawText("Z", p.x, p.y, fill)
                }
                Brain.P_DROP -> {
                    fill.color = al(col, a)
                    rect.set(p.x - p.size * 0.6f, p.y - p.size, p.x + p.size * 0.6f, p.y + p.size * 0.7f)
                    c.drawOval(rect, fill)
                }
                Brain.P_CONF -> {
                    c.save()
                    c.translate(p.x, p.y)
                    c.rotate(p.life * 420f)
                    fill.color = al(col, a)
                    rect.set(-p.size, -p.size * 0.5f, p.size, p.size * 0.5f)
                    c.drawRect(rect, fill)
                    c.restore()
                }
                Brain.P_PUFF -> {
                    fill.color = al(col, frac * 0.8f)
                    c.drawCircle(p.x, p.y, p.size * (1f + (1f - frac) * 1.1f), fill)
                }
                Brain.P_BUB -> {
                    line.color = al(col, a)
                    line.strokeWidth = 1.2f
                    c.drawCircle(p.x, p.y, p.size * (0.7f + 0.5f * (1f - frac)), line)
                }
            }
        }
        fill.textAlign = Paint.Align.LEFT
    }

    // ───────────────────────── самолётик ─────────────────────────

    fun trailDot(c: Canvas, x: Float, y: Float, r: Float, a: Float) {
        fill.color = al(0xFFFFFFFF.toInt(), a)
        c.drawCircle(x, y, maxOf(1f, r), fill)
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
