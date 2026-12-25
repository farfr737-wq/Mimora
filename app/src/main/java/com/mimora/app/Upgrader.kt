package com.mimora.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.min

/**
 * Апгрейдер: ставишь свой аксессуар и крутишь колесо.
 * Шанс = ценность ставки / ценность цели. Выиграл — получаешь цель и ставка остаётся у тебя,
 * проиграл — ставка пропадает. Ценность (Acc.value) пользователю не показывается.
 */
object Upgrader {
    /** Цель должна быть дороже ставки минимум на 20%. */
    fun targetOk(stake: Acc, target: Acc): Boolean = target.value * 100 >= stake.value * 120

    /** Шанс выигрыша в процентах (0..100). */
    fun chance(stake: Acc, target: Acc): Double = stake.value * 100.0 / target.value

    /** Подходящие цели для ставки: ещё не у игрока и дороже минимум на 20%. */
    fun targets(c: Context, stake: Acc): List<Acc> =
        Shop.accs.filter { it.cat != "newyear" && !Shop.owns(c, it.id) && targetOk(stake, it) }.sortedBy { it.value }

    /** Цель, шанс на которую ближе всего к желаемому проценту. */
    fun pickByPercent(c: Context, stake: Acc, percent: Int): Acc? =
        targets(c, stake).minByOrNull { abs(chance(stake, it) - percent) }

    /** Бросок: true — выиграл. */
    fun roll(chance: Double): Boolean = Math.random() * 100.0 < chance
}

/** Колесо: зелёный сектор — выигрыш, красный — проигрыш. Стрелка сверху. */
class WheelView(ctx: Context, private val win: Int, private val lose: Int, private val rim: Int, private val textCol: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val tri = Path()
    private var chance = 50.0
    private var rot = 0f
    private var anim: ValueAnimator? = null
    var spinning = false
        private set

    fun setChance(c: Double) {
        if (spinning) return
        chance = c.coerceIn(0.0, 100.0)
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val s = min(MeasureSpec.getSize(w), (260 * resources.displayMetrics.density).toInt())
        setMeasuredDimension(s, s)
    }

    /** Крутит колесо и останавливает стрелку в нужном секторе. */
    fun spin(wins: Boolean, onEnd: () -> Unit) {
        if (spinning) return
        spinning = true
        val sweep = (chance * 3.6).toFloat()
        // точка под стрелкой в системе колеса (градусы от начала зелёного сектора по часовой)
        val margin = min(6f, (if (wins) sweep else 360f - sweep) * 0.2f)
        val a = if (wins) margin + Math.random().toFloat() * (sweep - 2 * margin)
        else sweep + margin + Math.random().toFloat() * (360f - sweep - 2 * margin)
        val target = 360f * 6 - a
        val from = rot % 360f
        anim?.cancel()
        anim = ValueAnimator.ofFloat(from, target).apply {
            duration = 4800
            interpolator = DecelerateInterpolator(2.2f)
            addUpdateListener {
                rot = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    spinning = false
                    onEnd()
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f + 6f * d
        val r = min(width, height) / 2f - 14f * d
        box.set(cx - r, cy - r, cx + r, cy + r)
        c.save()
        c.rotate(rot, cx, cy)
        p.style = Paint.Style.FILL
        val sweep = (chance * 3.6).toFloat()
        p.color = lose
        c.drawArc(box, -90f, 360f, true, p)
        if (sweep > 0.1f) {
            p.color = win
            c.drawArc(box, -90f, sweep, true, p)
        }
        // риски
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f * d
        p.color = 0x55FFFFFF
        for (i in 0 until 24) {
            val ang = Math.toRadians(i * 15.0 - 90.0)
            val x1 = cx + (r - 9f * d) * Math.cos(ang).toFloat()
            val y1 = cy + (r - 9f * d) * Math.sin(ang).toFloat()
            val x2 = cx + r * Math.cos(ang).toFloat()
            val y2 = cy + r * Math.sin(ang).toFloat()
            c.drawLine(x1, y1, x2, y2, p)
        }
        c.restore()
        // обод и центр
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f * d
        p.color = rim
        c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.FILL
        p.color = rim
        c.drawCircle(cx, cy, r * 0.36f, p)
        p.color = textCol
        p.textAlign = Paint.Align.CENTER
        p.textSize = r * 0.2f
        p.isFakeBoldText = true
        val label = if (chance >= 10) "%.0f%%".format(chance) else "%.1f%%".format(chance)
        c.drawText(label, cx, cy + p.textSize * 0.35f, p)
        p.isFakeBoldText = false
        // стрелка
        tri.reset()
        tri.moveTo(cx, cy - r + 14f * d)
        tri.lineTo(cx - 11f * d, cy - r - 8f * d)
        tri.lineTo(cx + 11f * d, cy - r - 8f * d)
        tri.close()
        p.color = Color.WHITE
        c.drawPath(tri, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f * d
        p.color = 0xFF222222.toInt()
        c.drawPath(tri, p)
    }
}
