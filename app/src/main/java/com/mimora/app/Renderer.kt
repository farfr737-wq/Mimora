package com.mimora.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Рисует Mimora. Все координаты в «юнитах»: тело — квадрат от -50 до 50 с центром в (0,0).
 * Пропорции глаз взяты с референса: два прямоугольника 22×41 в верхней половине тела.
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

    private fun mix(a: Int, b: Int, t: Float): Int {
        val r = (Color.red(a) * (1 - t) + Color.red(b) * t).toInt()
        val g = (Color.green(a) * (1 - t) + Color.green(b) * t).toInt()
        val bl = (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt()
        return Color.rgb(r, g, bl)
    }

    fun draw(
        c: Canvas, cx: Float, cy: Float, size: Float,
        pet: Pet, rt: PetRt, mood: Mood, env: Env, step: Int, now: Long
    ) {
        val s = size / 100f
        var dx = 0f
        var dy = 0f
        var rot = 0f
        var sy = 1f
        when (mood) {
            Mood.ENERGETIC -> dy = if (step % 2 == 0) 0f else -5f
            Mood.HAPPY -> dy = if (step % 2 == 0) -2f else -9f
            Mood.ANGRY -> dx = if (step % 2 == 0) -1.5f else 1.5f
            Mood.SICK -> rot = if (step % 2 == 0) -7f else 7f
            Mood.MUSIC -> {
                rot = floatArrayOf(-6f, 0f, 6f, 0f)[step % 4]
                dy = if (step % 2 == 0) 0f else -3f
            }
            Mood.TIRED -> sy = if (step % 4 < 2) 1f else 0.97f
            Mood.SLEEP -> sy = if (step % 4 < 2) 1f else 1.03f
            Mood.STARTLED -> dy = -4f
            else -> {}
        }
        if (now < rt.poseUntil) {
            dy -= 4f
            rot += rt.poseDir * 7f
        }

        var body = pet.bodyColor
        var eye = pet.eyeColor
        if (mood == Mood.ANGRY) {
            body = mix(body, 0xFFB3261E.toInt(), 0.55f)
            eye = 0xFFFF3B30.toInt()
        } else if (mood == Mood.SICK) {
            body = mix(body, 0xFF3F8F3F.toInt(), 0.5f)
            eye = 0xFFD7F5A8.toInt()
        }

        c.save()
        c.translate(cx + dx * s, cy + dy * s)
        c.rotate(rot)
        c.scale(s, s * sy)

        // тело
        fill.color = body
        rect.set(-50f, -50f, 50f, 50f)
        c.drawRoundRect(rect, 13f, 13f, fill)
        line.color = mix(body, Color.WHITE, 0.18f)
        line.strokeWidth = 1.2f
        rect.set(-49.4f, -49.4f, 49.4f, 49.4f)
        c.drawRoundRect(rect, 12.4f, 12.4f, line)

        // щёки
        if (mood == Mood.ANGRY) {
            fill.color = 0xB0FF2D2D.toInt()
            rect.set(-36f, 10f, -24f, 18f); c.drawOval(rect, fill)
            rect.set(24f, 10f, 36f, 18f); c.drawOval(rect, fill)
        } else if (mood == Mood.HAPPY) {
            fill.color = 0xA0FF7A9C.toInt()
            rect.set(-35f, 11f, -25f, 17f); c.drawOval(rect, fill)
            rect.set(25f, 11f, 35f, 17f); c.drawOval(rect, fill)
        }

        drawEyes(c, rt, mood, env, step, now, eye)
        drawMouth(c, mood, step, eye)
        drawExtras(c, mood, step, eye)
        drawStatus(c, env)

        c.restore()
    }

    private fun drawEyes(c: Canvas, rt: PetRt, mood: Mood, env: Env, step: Int, now: Long, eye: Int) {
        val lx = rt.lookX * 4f
        val ly = rt.lookY * 3f
        val since = now - rt.blinkStart
        val blinking = since >= 0 && since < rt.blinkMs
        for (side in intArrayOf(-1, 1)) {
            val ex = side * 22f + lx
            when (mood) {
                Mood.HAPPY -> {
                    line.color = eye
                    line.strokeWidth = 5f
                    path.reset()
                    path.moveTo(ex - 10f, -2f)
                    path.quadTo(ex, -24f, ex + 10f, -2f)
                    c.drawPath(path, line)
                }
                Mood.SICK -> {
                    path.reset()
                    val ph = step * 1.3f
                    for (i in 0..56) {
                        val th = i * 0.38f
                        val r = 0.46f * th
                        val x = ex + r * cos(th + ph)
                        val y = -9.5f + r * sin(th + ph)
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    line.color = eye
                    line.strokeWidth = 2.6f
                    c.drawPath(path, line)
                }
                Mood.ANGRY -> {
                    val top = -27f
                    val bot = 11f
                    path.reset()
                    if (side < 0) {
                        path.moveTo(ex - 11f, top)
                        path.lineTo(ex + 11f, top + 11f)
                    } else {
                        path.moveTo(ex - 11f, top + 11f)
                        path.lineTo(ex + 11f, top)
                    }
                    path.lineTo(ex + 11f, bot)
                    path.lineTo(ex - 11f, bot)
                    path.close()
                    fill.color = eye
                    c.drawPath(path, fill)
                }
                else -> {
                    var open = when (mood) {
                        Mood.TIRED -> if (env.battery <= 15) 0.32f else 0.55f
                        Mood.SLEEP -> 0.06f
                        Mood.STARTLED -> 1.12f
                        Mood.ENERGETIC -> 1.1f
                        Mood.MAP -> 0.8f
                        else -> 1f
                    }
                    if (blinking && mood != Mood.SLEEP) open = 0.07f
                    val hh = maxOf(1.1f, 20.5f * open)
                    val cyE = (if (mood == Mood.TIRED) 11f - hh else -9.5f) + ly
                    fill.color = eye
                    rect.set(ex - 11f, cyE - hh, ex + 11f, cyE + hh)
                    c.drawRoundRect(rect, 2f, 2f, fill)
                    if (mood == Mood.ENERGETIC && open > 0.5f) {
                        fill.color = 0xCCFFFFFF.toInt()
                        rect.set(ex - 8f, cyE - hh + 3f, ex - 3.5f, cyE - hh + 8f)
                        c.drawRoundRect(rect, 1f, 1f, fill)
                    }
                }
            }
        }
    }

    private fun drawMouth(c: Canvas, mood: Mood, step: Int, eye: Int) {
        line.color = eye
        line.strokeWidth = 3f
        path.reset()
        when (mood) {
            Mood.HAPPY -> {
                path.moveTo(-9f, 26f); path.quadTo(0f, 38f, 9f, 26f)
                c.drawPath(path, line)
            }
            Mood.MUSIC -> {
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
                if (step % 10 < 2) {
                    fill.color = eye
                    rect.set(-5f, 26f, 5f, 38f)
                    c.drawOval(rect, fill)
                } else {
                    c.drawLine(-5f, 31f, 5f, 31f, line)
                }
            }
            Mood.SLEEP -> {
                val r = if (step % 4 < 2) 2.2f else 3.2f
                line.strokeWidth = 2f
                c.drawCircle(0f, 31f, r, line)
            }
            Mood.STARTLED -> {
                line.strokeWidth = 2.6f
                rect.set(-5f, 26f, 5f, 38f)
                c.drawOval(rect, line)
            }
            Mood.MAP -> {
                // рот прячется за картой
            }
            else -> {}
        }
    }

    private fun drawExtras(c: Canvas, mood: Mood, step: Int, eye: Int) {
        when (mood) {
            Mood.SLEEP -> {
                fill.color = eye
                fill.typeface = Typeface.DEFAULT_BOLD
                val k = (step % 3) * 1.5f
                fill.textSize = 14f
                c.drawText("Z", 35f, -33f - k, fill)
                fill.textSize = 10f
                c.drawText("z", 43f, -41f - k, fill)
            }
            Mood.MAP -> {
                c.save()
                c.rotate(-4f, 0f, 30f)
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
                fill.color = 0xFFD9534F.toInt()
                c.drawCircle(20f, 22f, 3f, fill)
                fill.color = Color.WHITE
                c.drawCircle(20f, 22f, 1.1f, fill)
                c.restore()
                if (step % 2 == 0) {
                    fill.color = eye
                    fill.typeface = Typeface.DEFAULT_BOLD
                    fill.textSize = 16f
                    c.drawText("?", 36f, -34f, fill)
                }
            }
            Mood.MUSIC -> {
                note(c, 45f, -26f - (step % 4) * 4f, eye)
                note(c, -44f, -34f - ((step + 2) % 4) * 4f, eye)
            }
            Mood.HAPPY -> {
                val a = step % 2 == 0
                val col = 0xFFFFE066.toInt()
                spark(c, if (a) -42f else -45f, if (a) -38f else -30f, 4f, col)
                spark(c, if (a) 44f else 41f, if (a) -36f else -42f, 4f, col)
                spark(c, if (a) -40f else -43f, 22f, 3f, col)
            }
            Mood.ANGRY -> {
                val k = if (step % 2 == 0) 1f else 1.3f
                line.color = 0xFFFF3B30.toInt()
                line.strokeWidth = 2.2f
                for (i in 0..3) {
                    val ang = (45.0 + 90.0 * i) * PI / 180.0
                    val ca = cos(ang).toFloat()
                    val sa = sin(ang).toFloat()
                    c.drawLine(34f + ca * 3f * k, -40f + sa * 3f * k, 34f + ca * 8f * k, -40f + sa * 8f * k, line)
                }
            }
            Mood.STARTLED -> {
                fill.color = eye
                fill.typeface = Typeface.DEFAULT_BOLD
                fill.textSize = 20f
                c.drawText("!", 36f, -32f, fill)
            }
            else -> {}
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

    private fun drawStatus(c: Canvas, env: Env) {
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
            fill.color = 0xFFFFD60A.toInt()
            c.drawPath(path, fill)
        } else if (env.battery <= 15) {
            val red = 0xFFFF453A.toInt()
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
