package com.mimora.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Набор собственных иконок Mimora: тонкие линии, скруглённые концы, сетка 24×24. */
enum class Ic {
    BOT, PLUS, SPARK, BAG, MAP, SHIELD, SLIDERS,
    HOME, SCHOOL, WORK, CART, MALL, TREE, PERSON, PIN,
    STAR, TARGET, LIST, SOUND, MUTE, BELL, GLOBE, BATTERY, ROCKET,
    DOWNLOAD, UPLOAD, BOOK, CHECK, WARN, FLAG,
    TURN_L, TURN_R, ARR_UP, UTURN, CLOSE,
    PALETTE, HANGER, MIC, SUN, MOON, CLOUD, ROUTE, LOCK, COMPASS, EDIT, TRASH,
    GIFT, SEARCH, COFFEE, MED, BUS
}

object Icons {
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fl = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val p = Path()
    private val q = Path()
    private val r = RectF()

    private fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) = c.drawLine(x1, y1, x2, y2, st)
    private fun rr(c: Canvas, l: Float, t: Float, rt: Float, b: Float, rad: Float, fill: Boolean = false) {
        r.set(l, t, rt, b)
        c.drawRoundRect(r, rad, rad, if (fill) fl else st)
    }
    private fun dot(c: Canvas, x: Float, y: Float, rad: Float) = c.drawCircle(x, y, rad, fl)
    private fun arc(c: Canvas, l: Float, t: Float, rt: Float, b: Float, a: Float, sw: Float) {
        r.set(l, t, rt, b)
        c.drawArc(r, a, sw, false, st)
    }
    private fun slider(c: Canvas, y: Float, kx: Float) {
        line(c, 4f, y, kx - 2.9f, y)
        line(c, kx + 2.9f, y, 20f, y)
        c.drawCircle(kx, y, 2.2f, st)
    }
    private fun speaker(c: Canvas) {
        p.reset()
        p.moveTo(4f, 9.5f); p.lineTo(8f, 9.5f); p.lineTo(13f, 5.5f)
        p.lineTo(13f, 18.5f); p.lineTo(8f, 14.5f); p.lineTo(4f, 14.5f); p.close()
        c.drawPath(p, st)
    }
    private fun star(c: Canvas, cx: Float, cy: Float, ro: Float, ri: Float, fill: Boolean) {
        p.reset()
        for (i in 0 until 10) {
            val a = (-PI / 2 + i * PI / 5).toFloat()
            val rad = if (i % 2 == 0) ro else ri
            val x = cx + cos(a) * rad
            val y = cy + sin(a) * rad
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        c.drawPath(p, if (fill) fl else st)
        if (fill) c.drawPath(p, st)
    }

    /** Рисует иконку по центру (cx, cy), квадрат со стороной size. */
    fun draw(c: Canvas, ic: Ic, cx: Float, cy: Float, size: Float, color: Int) {
        val k = size / 24f
        c.save()
        c.translate(cx - size / 2f, cy - size / 2f)
        c.scale(k, k)
        st.color = color
        st.strokeWidth = 2f
        fl.color = color
        when (ic) {
            Ic.BOT -> {
                rr(c, 4f, 4f, 20f, 20f, 4.5f)
                rr(c, 8.2f, 9.5f, 10.6f, 14f, 0.8f, true)
                rr(c, 13.4f, 9.5f, 15.8f, 14f, 0.8f, true)
            }
            Ic.PLUS -> {
                line(c, 12f, 5f, 12f, 19f)
                line(c, 5f, 12f, 19f, 12f)
            }
            Ic.SPARK -> {
                p.reset()
                p.moveTo(12f, 3f); p.lineTo(14.2f, 9.8f); p.lineTo(21f, 12f); p.lineTo(14.2f, 14.2f)
                p.lineTo(12f, 21f); p.lineTo(9.8f, 14.2f); p.lineTo(3f, 12f); p.lineTo(9.8f, 9.8f); p.close()
                c.drawPath(p, st)
            }
            Ic.BAG -> {
                rr(c, 5f, 8f, 19f, 20.5f, 3f)
                p.reset()
                p.moveTo(9f, 9f); p.lineTo(9f, 7f)
                r.set(9f, 3.5f, 15f, 10.5f)
                p.arcTo(r, 180f, 180f)
                p.lineTo(15f, 9f)
                c.drawPath(p, st)
            }
            Ic.MAP -> {
                p.reset()
                p.moveTo(3f, 6f); p.lineTo(9f, 4f); p.lineTo(15f, 6f); p.lineTo(21f, 4f)
                p.lineTo(21f, 18f); p.lineTo(15f, 20f); p.lineTo(9f, 18f); p.lineTo(3f, 20f); p.close()
                c.drawPath(p, st)
                line(c, 9f, 4f, 9f, 18f)
                line(c, 15f, 6f, 15f, 20f)
            }
            Ic.SHIELD -> {
                p.reset()
                p.moveTo(12f, 3f); p.lineTo(19f, 6f); p.lineTo(19f, 11f)
                p.cubicTo(19f, 16f, 16f, 19.5f, 12f, 21f)
                p.cubicTo(8f, 19.5f, 5f, 16f, 5f, 11f)
                p.lineTo(5f, 6f); p.close()
                c.drawPath(p, st)
                p.reset()
                p.moveTo(9f, 12f); p.lineTo(11.2f, 14.2f); p.lineTo(15f, 10f)
                c.drawPath(p, st)
            }
            Ic.SLIDERS -> {
                slider(c, 6.5f, 9.5f)
                slider(c, 12f, 15f)
                slider(c, 17.5f, 8f)
            }
            Ic.HOME -> {
                p.reset()
                p.moveTo(3.5f, 11f); p.lineTo(12f, 4f); p.lineTo(20.5f, 11f)
                c.drawPath(p, st)
                p.reset()
                p.moveTo(6f, 9.5f); p.lineTo(6f, 20f); p.lineTo(18f, 20f); p.lineTo(18f, 9.5f)
                c.drawPath(p, st)
                p.reset()
                p.moveTo(10f, 20f); p.lineTo(10f, 14f); p.lineTo(14f, 14f); p.lineTo(14f, 20f)
                c.drawPath(p, st)
            }
            Ic.SCHOOL -> {
                p.reset()
                p.moveTo(2f, 9f); p.lineTo(12f, 4f); p.lineTo(22f, 9f); p.lineTo(12f, 14f); p.close()
                c.drawPath(p, st)
                p.reset()
                p.moveTo(6f, 11.5f); p.lineTo(6f, 16f)
                p.cubicTo(8f, 19f, 16f, 19f, 18f, 16f)
                p.lineTo(18f, 11.5f)
                c.drawPath(p, st)
                line(c, 22f, 9f, 22f, 15f)
            }
            Ic.WORK -> {
                rr(c, 3f, 8f, 21f, 20f, 3f)
                p.reset()
                p.moveTo(9f, 8f); p.lineTo(9f, 5.5f); p.lineTo(15f, 5.5f); p.lineTo(15f, 8f)
                c.drawPath(p, st)
                line(c, 3f, 13.5f, 21f, 13.5f)
            }
            Ic.CART -> {
                p.reset()
                p.moveTo(3f, 5f); p.lineTo(5.5f, 5f); p.lineTo(7.5f, 15f); p.lineTo(18f, 15f); p.lineTo(20f, 8f); p.lineTo(6.3f, 8f)
                c.drawPath(p, st)
                dot(c, 9.5f, 19f, 1.6f)
                dot(c, 16.5f, 19f, 1.6f)
            }
            Ic.MALL -> {
                rr(c, 5f, 3.5f, 19f, 20.5f, 2f)
                rr(c, 8.5f, 7f, 10.8f, 9.3f, 0.5f, true)
                rr(c, 13.2f, 7f, 15.5f, 9.3f, 0.5f, true)
                rr(c, 8.5f, 11.6f, 10.8f, 13.9f, 0.5f, true)
                rr(c, 13.2f, 11.6f, 15.5f, 13.9f, 0.5f, true)
                p.reset()
                p.moveTo(10.2f, 20.5f); p.lineTo(10.2f, 17f); p.lineTo(13.8f, 17f); p.lineTo(13.8f, 20.5f)
                c.drawPath(p, st)
            }
            Ic.TREE -> {
                c.drawCircle(12f, 9f, 5.8f, st)
                line(c, 12f, 14.8f, 12f, 20.5f)
                line(c, 8.5f, 20.5f, 15.5f, 20.5f)
            }
            Ic.PERSON -> {
                c.drawCircle(12f, 8f, 3.6f, st)
                p.reset()
                p.moveTo(5f, 20.5f)
                p.cubicTo(5f, 16f, 8f, 13.8f, 12f, 13.8f)
                p.cubicTo(16f, 13.8f, 19f, 16f, 19f, 20.5f)
                c.drawPath(p, st)
            }
            Ic.PIN -> {
                p.reset()
                p.moveTo(12f, 21f)
                p.cubicTo(12f, 21f, 5f, 14.8f, 5f, 9.5f)
                r.set(5f, 2.5f, 19f, 16.5f)
                p.arcTo(r, 180f, 180f)
                p.cubicTo(19f, 14.8f, 12f, 21f, 12f, 21f)
                p.close()
                c.drawPath(p, st)
                c.drawCircle(12f, 9.5f, 2.5f, st)
            }
            Ic.STAR -> star(c, 12f, 12.6f, 9.6f, 4.3f, true)
            Ic.TARGET -> {
                c.drawCircle(12f, 12f, 6.5f, st)
                dot(c, 12f, 12f, 2.6f)
                line(c, 12f, 2.5f, 12f, 5.2f)
                line(c, 12f, 18.8f, 12f, 21.5f)
                line(c, 2.5f, 12f, 5.2f, 12f)
                line(c, 18.8f, 12f, 21.5f, 12f)
            }
            Ic.LIST -> {
                line(c, 9f, 7f, 20f, 7f)
                line(c, 9f, 12f, 20f, 12f)
                line(c, 9f, 17f, 20f, 17f)
                dot(c, 4.8f, 7f, 1.3f)
                dot(c, 4.8f, 12f, 1.3f)
                dot(c, 4.8f, 17f, 1.3f)
            }
            Ic.SOUND -> {
                speaker(c)
                arc(c, 10f, 8.5f, 16f, 15.5f, -60f, 120f)
                arc(c, 8f, 5.5f, 20f, 18.5f, -60f, 120f)
            }
            Ic.MUTE -> {
                speaker(c)
                line(c, 16.5f, 9.5f, 21f, 14.5f)
                line(c, 21f, 9.5f, 16.5f, 14.5f)
            }
            Ic.BELL -> {
                p.reset()
                p.moveTo(6f, 17f); p.lineTo(6f, 11f)
                r.set(6f, 5f, 18f, 17f)
                p.arcTo(r, 180f, 180f)
                p.lineTo(18f, 17f); p.lineTo(20f, 18.5f); p.lineTo(4f, 18.5f); p.close()
                c.drawPath(p, st)
                arc(c, 10f, 17.5f, 14f, 22f, 0f, 180f)
            }
            Ic.GLOBE -> {
                c.drawCircle(12f, 12f, 9f, st)
                r.set(8f, 3f, 16f, 21f)
                c.drawOval(r, st)
                line(c, 3f, 12f, 21f, 12f)
            }
            Ic.BATTERY -> {
                rr(c, 3f, 7.5f, 19f, 16.5f, 2.2f)
                line(c, 21.2f, 10.5f, 21.2f, 13.5f)
                rr(c, 5.5f, 10f, 12.5f, 14f, 0.8f, true)
            }
            Ic.ROCKET -> {
                p.reset()
                p.moveTo(12f, 3f)
                p.cubicTo(16f, 6f, 17f, 11f, 15.5f, 15f)
                p.lineTo(8.5f, 15f)
                p.cubicTo(7f, 11f, 8f, 6f, 12f, 3f)
                p.close()
                c.drawPath(p, st)
                c.drawCircle(12f, 9.5f, 1.7f, st)
                p.reset()
                p.moveTo(8.8f, 12.5f); p.lineTo(5.5f, 17f); p.lineTo(9f, 16f)
                c.drawPath(p, st)
                p.reset()
                p.moveTo(15.2f, 12.5f); p.lineTo(18.5f, 17f); p.lineTo(15f, 16f)
                c.drawPath(p, st)
                line(c, 12f, 17.5f, 12f, 21f)
            }
            Ic.DOWNLOAD -> {
                line(c, 12f, 4f, 12f, 14.5f)
                p.reset(); p.moveTo(7.8f, 10.5f); p.lineTo(12f, 14.7f); p.lineTo(16.2f, 10.5f)
                c.drawPath(p, st)
                p.reset(); p.moveTo(5f, 15.5f); p.lineTo(5f, 19.5f); p.lineTo(19f, 19.5f); p.lineTo(19f, 15.5f)
                c.drawPath(p, st)
            }
            Ic.UPLOAD -> {
                line(c, 12f, 15f, 12f, 4.5f)
                p.reset(); p.moveTo(7.8f, 8.5f); p.lineTo(12f, 4.3f); p.lineTo(16.2f, 8.5f)
                c.drawPath(p, st)
                p.reset(); p.moveTo(5f, 15.5f); p.lineTo(5f, 19.5f); p.lineTo(19f, 19.5f); p.lineTo(19f, 15.5f)
                c.drawPath(p, st)
            }
            Ic.BOOK -> {
                p.reset()
                p.moveTo(4f, 5.5f)
                p.cubicTo(7f, 4.5f, 10f, 5f, 12f, 6.8f)
                p.cubicTo(14f, 5f, 17f, 4.5f, 20f, 5.5f)
                p.lineTo(20f, 18.5f)
                p.cubicTo(17f, 17.5f, 14f, 18f, 12f, 19.8f)
                p.cubicTo(10f, 18f, 7f, 17.5f, 4f, 18.5f)
                p.close()
                c.drawPath(p, st)
                line(c, 12f, 6.8f, 12f, 19.8f)
            }
            Ic.CHECK -> {
                st.strokeWidth = 2.5f
                p.reset(); p.moveTo(5f, 12.5f); p.lineTo(10f, 17.5f); p.lineTo(19f, 7f)
                c.drawPath(p, st)
            }
            Ic.WARN -> {
                p.reset(); p.moveTo(12f, 4f); p.lineTo(21f, 19.5f); p.lineTo(3f, 19.5f); p.close()
                c.drawPath(p, st)
                line(c, 12f, 10f, 12f, 14f)
                dot(c, 12f, 16.8f, 1.2f)
            }
            Ic.FLAG -> {
                line(c, 6f, 3.5f, 6f, 21f)
                p.reset(); p.moveTo(6f, 4.5f); p.lineTo(18f, 4.5f); p.lineTo(15f, 8.8f); p.lineTo(18f, 13f); p.lineTo(6f, 13f); p.close()
                c.drawPath(p, fl)
            }
            Ic.TURN_L -> {
                p.reset()
                p.moveTo(17f, 20f); p.lineTo(17f, 12.5f)
                p.cubicTo(17f, 9f, 15.5f, 7.5f, 12.5f, 7.5f); p.lineTo(6.5f, 7.5f)
                c.drawPath(p, st)
                p.reset(); p.moveTo(10.5f, 3.5f); p.lineTo(6.2f, 7.5f); p.lineTo(10.5f, 11.5f)
                c.drawPath(p, st)
            }
            Ic.TURN_R -> {
                p.reset()
                p.moveTo(7f, 20f); p.lineTo(7f, 12.5f)
                p.cubicTo(7f, 9f, 8.5f, 7.5f, 11.5f, 7.5f); p.lineTo(17.5f, 7.5f)
                c.drawPath(p, st)
                p.reset(); p.moveTo(13.5f, 3.5f); p.lineTo(17.8f, 7.5f); p.lineTo(13.5f, 11.5f)
                c.drawPath(p, st)
            }
            Ic.ARR_UP -> {
                line(c, 12f, 20f, 12f, 5f)
                p.reset(); p.moveTo(6.5f, 10.5f); p.lineTo(12f, 5f); p.lineTo(17.5f, 10.5f)
                c.drawPath(p, st)
            }
            Ic.UTURN -> {
                p.reset()
                p.moveTo(7f, 20f); p.lineTo(7f, 9.5f)
                r.set(7f, 4f, 16f, 13f)
                p.arcTo(r, 180f, 180f)
                p.lineTo(16f, 14f)
                c.drawPath(p, st)
                p.reset(); p.moveTo(12.5f, 11f); p.lineTo(16f, 14.5f); p.lineTo(19.5f, 11f)
                c.drawPath(p, st)
            }
            Ic.CLOSE -> {
                line(c, 6f, 6f, 18f, 18f)
                line(c, 18f, 6f, 6f, 18f)
            }
            Ic.PALETTE -> {
                c.drawCircle(12f, 12f, 9f, st)
                dot(c, 8f, 10.5f, 1.5f)
                dot(c, 12f, 7.6f, 1.5f)
                dot(c, 16f, 10.5f, 1.5f)
                dot(c, 9f, 15.5f, 1.5f)
            }
            Ic.HANGER -> {
                p.reset(); p.moveTo(12f, 10f); p.lineTo(21f, 17.5f); p.lineTo(3f, 17.5f); p.close()
                c.drawPath(p, st)
                line(c, 12f, 10f, 12f, 8.3f)
                arc(c, 10f, 4.3f, 14f, 8.3f, 90f, 270f)
            }
            Ic.MIC -> {
                rr(c, 9f, 3f, 15f, 13.5f, 3f)
                arc(c, 6f, 7f, 18f, 17.5f, 0f, 180f)
                line(c, 12f, 17.5f, 12f, 20.5f)
                line(c, 8.5f, 20.5f, 15.5f, 20.5f)
            }
            Ic.SUN -> {
                c.drawCircle(12f, 12f, 4.2f, st)
                for (i in 0 until 8) {
                    val a = (i * PI / 4).toFloat()
                    line(c, 12f + cos(a) * 7f, 12f + sin(a) * 7f, 12f + cos(a) * 9.5f, 12f + sin(a) * 9.5f)
                }
            }
            Ic.MOON -> {
                p.reset(); p.addCircle(12f, 12f, 8.5f, Path.Direction.CW)
                q.reset(); q.addCircle(16.5f, 8.5f, 7f, Path.Direction.CW)
                p.op(q, Path.Op.DIFFERENCE)
                c.drawPath(p, fl)
            }
            Ic.CLOUD -> {
                p.reset()
                p.moveTo(7f, 18f); p.lineTo(17.5f, 18f)
                r.set(14f, 11f, 21f, 18f)
                p.arcTo(r, 90f, -180f)
                p.cubicTo(17f, 5.5f, 8.5f, 6f, 8f, 11.5f)
                p.cubicTo(4.5f, 11.5f, 4f, 18f, 7f, 18f)
                p.close()
                c.drawPath(p, st)
            }
            Ic.ROUTE -> {
                c.drawCircle(6f, 18f, 2.2f, st)
                c.drawCircle(18f, 6f, 2.2f, st)
                p.reset()
                p.moveTo(8.5f, 18f); p.lineTo(13f, 18f)
                p.cubicTo(17f, 18f, 17f, 12f, 12.5f, 12f)
                p.cubicTo(8f, 12f, 8f, 6f, 12f, 6f); p.lineTo(15.5f, 6f)
                c.drawPath(p, st)
            }
            Ic.LOCK -> {
                rr(c, 5f, 11f, 19f, 20.5f, 2.5f)
                p.reset()
                p.moveTo(8.5f, 11f); p.lineTo(8.5f, 8f)
                r.set(8.5f, 3.5f, 15.5f, 10.5f)
                p.arcTo(r, 180f, 180f)
                p.lineTo(15.5f, 11f)
                c.drawPath(p, st)
                dot(c, 12f, 15.7f, 1.5f)
            }
            Ic.COMPASS -> {
                c.drawCircle(12f, 12f, 9f, st)
                p.reset(); p.moveTo(15.8f, 8.2f); p.lineTo(13.6f, 13.6f); p.lineTo(8.2f, 15.8f); p.lineTo(10.4f, 10.4f); p.close()
                c.drawPath(p, st)
            }
            Ic.EDIT -> {
                p.reset(); p.moveTo(4f, 20f); p.lineTo(5f, 15.5f); p.lineTo(16f, 4.5f); p.lineTo(19.5f, 8f); p.lineTo(8.5f, 19f); p.close()
                c.drawPath(p, st)
                line(c, 14f, 6.5f, 17.5f, 10f)
            }
            Ic.GIFT -> {
                rr(c, 4f, 11f, 20f, 21f, 2.2f)
                rr(c, 3f, 7.5f, 21f, 11f, 1.8f)
                line(c, 12f, 7.5f, 12f, 21f)
                r.set(6.2f, 3f, 12f, 7.5f); c.drawOval(r, st)
                r.set(12f, 3f, 17.8f, 7.5f); c.drawOval(r, st)
            }
            Ic.SEARCH -> {
                c.drawCircle(10.5f, 10.5f, 6.2f, st)
                line(c, 15.2f, 15.2f, 20.2f, 20.2f)
            }
            Ic.COFFEE -> {
                p.reset()
                p.moveTo(4.5f, 9f); p.lineTo(4.5f, 14f)
                p.cubicTo(4.5f, 18.5f, 7.5f, 20f, 10.5f, 20f)
                p.cubicTo(13.5f, 20f, 16.5f, 18.5f, 16.5f, 14f)
                p.lineTo(16.5f, 9f); p.close()
                c.drawPath(p, st)
                arc(c, 13.5f, 9.5f, 20f, 16f, -90f, 180f)
                line(c, 8f, 3.5f, 8f, 6f)
                line(c, 12f, 3.5f, 12f, 6f)
            }
            Ic.MED -> {
                rr(c, 4f, 4f, 20f, 20f, 4f)
                line(c, 12f, 8f, 12f, 16f)
                line(c, 8f, 12f, 16f, 12f)
            }
            Ic.BUS -> {
                rr(c, 4.5f, 4f, 19.5f, 18f, 3f)
                line(c, 4.5f, 11f, 19.5f, 11f)
                dot(c, 8.5f, 14.8f, 1.2f)
                dot(c, 15.5f, 14.8f, 1.2f)
                line(c, 7.5f, 18f, 7.5f, 20.5f)
                line(c, 16.5f, 18f, 16.5f, 20.5f)
            }
            Ic.TRASH -> {
                line(c, 4.5f, 7f, 19.5f, 7f)
                p.reset(); p.moveTo(9f, 7f); p.lineTo(9f, 4.5f); p.lineTo(15f, 4.5f); p.lineTo(15f, 7f)
                c.drawPath(p, st)
                p.reset(); p.moveTo(6.5f, 7f); p.lineTo(7.5f, 20f); p.lineTo(16.5f, 20f); p.lineTo(17.5f, 7f)
                c.drawPath(p, st)
                line(c, 10f, 10.5f, 10f, 16.5f)
                line(c, 14f, 10.5f, 14f, 16.5f)
            }
        }
        c.restore()
    }
}

/** Вьюшка, рисующая иконку. Размер задаёт родитель. */
class IconView(ctx: Context, var ic: Ic, var tint: Int, private val scale: Float = 1f) : View(ctx) {
    fun set(i: Ic, color: Int) {
        ic = i
        tint = color
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val s = min(width, height) * scale
        Icons.draw(c, ic, width / 2f, height / 2f, s, tint)
    }
}
