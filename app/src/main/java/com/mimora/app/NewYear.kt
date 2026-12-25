package com.mimora.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Новогодний подарок: с декабря идёт обратный отсчёт, 1 января в 00:00 подарок можно открыть
 * (и в любой день после — он ждёт до конца марта). В подарке 3–5 эксклюзивных аксессуаров и 8–15 звёзд.
 */
object NewYear {
    class Reward(val items: List<Acc>, val stars: Int)

    private fun prefs(c: Context) = c.getSharedPreferences("mimora", Context.MODE_PRIVATE)

    /** Год подарка: декабрь — следующий год, январь–март — текущий, иначе 0 (подарка нет). */
    fun giftYear(): Int {
        val now = Calendar.getInstance()
        val m = now.get(Calendar.MONTH)
        val y = now.get(Calendar.YEAR)
        return when {
            m == Calendar.DECEMBER -> y + 1
            m <= Calendar.MARCH -> y
            else -> 0
        }
    }

    fun openAt(year: Int): Long {
        val c = Calendar.getInstance()
        c.clear()
        c.set(year, Calendar.JANUARY, 1, 0, 0, 0)
        return c.timeInMillis
    }

    fun claimed(ctx: Context, year: Int): Boolean = prefs(ctx).getBoolean("gift_$year", false)

    /** Год ещё не открытого подарка или 0. */
    fun pending(ctx: Context): Int {
        val y = giftYear()
        return if (y == 0 || claimed(ctx, y)) 0 else y
    }

    fun unlocked(year: Int): Boolean = System.currentTimeMillis() >= openAt(year)

    fun left(year: Int): Long = (openAt(year) - System.currentTimeMillis()).coerceAtLeast(0L)

    fun fmtLeft(ms: Long): String {
        val s = ms / 1000
        val d = s / 86400
        val h = (s % 86400) / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return "%d д %02d ч %02d мин %02d с".format(d, h, m, sec)
    }

    /** Выдаёт подарок: предметы и звёзды зачисляются сразу, подарок помечается открытым. */
    fun claim(ctx: Context, year: Int): Reward {
        val want = (3..5).random()
        val items = Shop.giftPool.filter { !Shop.owns(ctx, it.id) }.shuffled().take(want)
        // если все предметы уже собраны, недостающее возмещается звёздами
        val stars = (8..15).random() + (want - items.size) * 3
        for (a in items) Shop.grant(ctx, a.id)
        Shop.addStars(ctx, stars)
        prefs(ctx).edit().putBoolean("gift_$year", true).apply()
        return Reward(items, stars)
    }

    /** Пример подарка для предпросмотра анимации. Ничего не выдаёт. */
    fun sample(): Reward = Reward(Shop.giftPool.shuffled().take(4), 12)

    /** Полноэкранная анимация открытия и список наград. */
    fun show(act: Activity, reward: Reward, preview: Boolean, onClose: () -> Unit) {
        val dlg = Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dlg.setCancelable(false)
        val root = FrameLayout(act)
        val scroll = ScrollView(act).apply {
            visibility = View.GONE
            alpha = 0f
            isVerticalScrollBarEnabled = false
        }
        val gold = 0xFFFFC107.toInt()
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(act.dp(20), act.dp(48), act.dp(20), act.dp(32))
        }
        box.addView(TextView(act).apply {
            text = "С Новым годом!"
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(gold)
            gravity = Gravity.CENTER
        })
        box.addView(TextView(act).apply {
            text = if (preview) "Предпросмотр: подарок не выдан" else "Твой подарок"
            textSize = 14f
            setTextColor(0xCCFFFFFF.toInt())
            gravity = Gravity.CENTER
            setPadding(0, act.dp(4), 0, act.dp(16))
        })
        val base = Store.pets(act).firstOrNull() ?: Pet("x", "", 0xFF111111.toInt(), 0xFF00E5FF.toInt())
        val grid = GridLayout(act).apply { columnCount = 3 }
        val cardW = (act.resources.displayMetrics.widthPixels - act.dp(40)) / 3
        val cards = ArrayList<View>()
        for (a in reward.items) {
            val cell = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = act.round(0x22FFFFFF, 16)
                setPadding(act.dp(4), act.dp(6), act.dp(4), act.dp(8))
            }
            cell.addView(PetView(act, Pet("gift", "", base.bodyColor, base.eyeColor, listOf(a.id))), LinearLayout.LayoutParams(act.dp(92), act.dp(92)))
            cell.addView(TextView(act).apply {
                text = a.name
                textSize = 12f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
            })
            cell.alpha = 0f
            grid.addView(cell, GridLayout.LayoutParams().apply {
                width = cardW - act.dp(8)
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                setMargins(act.dp(4), act.dp(4), act.dp(4), act.dp(4))
            })
            cards.add(cell)
        }
        box.addView(grid)
        if (reward.items.isEmpty()) {
            box.addView(TextView(act).apply {
                text = "Все новогодние предметы уже у тебя, поэтому вместо них — бонус звёздами."
                textSize = 13f
                setTextColor(0xCCFFFFFF.toInt())
                gravity = Gravity.CENTER
            })
        }
        val starChip = act.chip("+${reward.stars} звёзд", gold, Ic.STAR)
        starChip.alpha = 0f
        box.addView(starChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = act.dp(16) })
        val ok = act.uiFill("Класс!", 0xFFE69100.toInt(), Ic.GIFT) { dlg.dismiss() }
        ok.alpha = 0f
        box.addView(ok, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = act.dp(20) })
        scroll.addView(box)

        val gv = GiftView(act) {
            scroll.visibility = View.VISIBLE
            scroll.animate().alpha(1f).setDuration(350).start()
            for ((i, v) in cards.withIndex()) {
                v.translationY = act.dp(30).toFloat()
                v.animate().alpha(1f).translationY(0f).setStartDelay(250L + i * 220L).setDuration(380).start()
            }
            val t0 = 250L + cards.size * 220L
            starChip.animate().alpha(1f).setStartDelay(t0).setDuration(350).start()
            ok.animate().alpha(1f).setStartDelay(t0 + 250L).setDuration(350).start()
            dlg.setCancelable(true)
        }
        root.addView(gv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        dlg.setContentView(root)
        dlg.setOnDismissListener { onClose() }
        dlg.show()
    }
}

/** Анимация: коробка трясётся, вспышка, крышка улетает, лучи, конфетти и салют. */
class GiftView(ctx: Context, private val onReveal: () -> Unit) : View(ctx) {
    private class Conf(val x: Float, val y: Float, val vx: Float, val vy: Float, val rot: Float, val vr: Float, val col: Int, val sz: Float)
    private class Fw(val t0: Float, val x: Float, val y: Float, val col: Int, val n: Int, val sp: Float)

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val rnd = java.util.Random()
    private val conf = ArrayList<Conf>()
    private val fws = ArrayList<Fw>()
    private val twinkle = FloatArray(70 * 3)
    private val palette = intArrayOf(
        0xFFFF5252.toInt(), 0xFFFFD740.toInt(), 0xFF40C4FF.toInt(), 0xFF69F0AE.toInt(),
        0xFFE040FB.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF9100.toInt()
    )
    private var t0 = 0L
    private var burst = false
    private var revealed = false
    private var nextFw = 2.5f

    init {
        for (i in 0 until 70) {
            twinkle[i * 3] = rnd.nextFloat()
            twinkle[i * 3 + 1] = rnd.nextFloat()
            twinkle[i * 3 + 2] = rnd.nextFloat() * 6.28f
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        t0 = System.nanoTime()
        postInvalidateOnAnimation()
    }

    private fun ease(x: Float): Float = 1f - (1f - x.coerceIn(0f, 1f)).let { it * it * it }

    private fun body(c: Canvas, cx: Float, cy: Float, s: Float) {
        p.style = Paint.Style.FILL
        p.color = 0xFFE53935.toInt()
        rect.set(cx - s / 2, cy, cx + s / 2, cy + s * 0.75f)
        c.drawRoundRect(rect, s * 0.06f, s * 0.06f, p)
        p.color = 0xFFFFC107.toInt()
        rect.set(cx - s * 0.09f, cy, cx + s * 0.09f, cy + s * 0.75f)
        c.drawRect(rect, p)
    }

    private fun lid(c: Canvas, cx: Float, cy: Float, s: Float) {
        p.style = Paint.Style.FILL
        p.color = 0xFFC62828.toInt()
        rect.set(cx - s * 0.56f, cy - s * 0.22f, cx + s * 0.56f, cy + s * 0.02f)
        c.drawRoundRect(rect, s * 0.05f, s * 0.05f, p)
        p.color = 0xFFFFC107.toInt()
        rect.set(cx - s * 0.09f, cy - s * 0.22f, cx + s * 0.09f, cy + s * 0.02f)
        c.drawRect(rect, p)
        rect.set(cx - s * 0.30f, cy - s * 0.40f, cx - s * 0.02f, cy - s * 0.18f)
        c.drawOval(rect, p)
        rect.set(cx + s * 0.02f, cy - s * 0.40f, cx + s * 0.30f, cy - s * 0.18f)
        c.drawOval(rect, p)
        p.color = 0xFFFFA000.toInt()
        c.drawCircle(cx, cy - s * 0.22f, s * 0.07f, p)
    }

    private fun spawn(cx: Float, cy: Float, s: Float) {
        for (i in 0 until 150) {
            val a = (-PI.toFloat() * (0.15f + 0.7f * rnd.nextFloat()))
            val sp = (350f + rnd.nextFloat() * 900f) * d
            conf.add(
                Conf(
                    cx + (rnd.nextFloat() - 0.5f) * s * 0.6f, cy,
                    cos(a) * sp * 0.8f, sin(a) * sp,
                    rnd.nextFloat() * 6.28f, (rnd.nextFloat() - 0.5f) * 14f,
                    palette[rnd.nextInt(palette.size)], (5f + rnd.nextFloat() * 6f) * d
                )
            )
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val t = (System.nanoTime() - t0) / 1e9f
        // фон и мерцающие звёзды
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(w / 2, h * 0.42f, max(w, h) * 0.85f, 0xFF35206F.toInt(), 0xFF080514.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
        for (i in 0 until 70) {
            val a = 0.25f + 0.75f * abs(sin(t * 1.8f + twinkle[i * 3 + 2]))
            p.color = Color.argb((a * 200).toInt(), 255, 255, 255)
            c.drawCircle(twinkle[i * 3] * w, twinkle[i * 3 + 1] * h, 1.6f * d, p)
        }
        val cx = w / 2f
        val cy = h * 0.36f
        val s = min(w * 0.5f, h * 0.3f)
        val tb = t - 2.4f

        if (tb < 0f) {
            // тряска коробки, нарастающее свечение
            val k = (t / 2.4f)
            val amp = k * k * 9f
            val glow = 0.15f + 0.6f * k * k
            p.shader = RadialGradient(cx, cy + s * 0.3f, s * (1.2f + k), Color.argb((glow * 255).toInt(), 255, 214, 64), 0x00FFD740, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy + s * 0.3f, s * (1.2f + k), p)
            p.shader = null
            c.save()
            c.rotate(sin(t * 28f) * amp, cx, cy + s * 0.75f)
            val sc = 1f + 0.03f * sin(t * 14f) * k
            c.scale(sc, sc, cx, cy + s * 0.4f)
            body(c, cx, cy, s)
            lid(c, cx, cy, s)
            c.restore()
        } else {
            if (!burst) {
                burst = true
                spawn(cx, cy, s)
            }
            // вращающиеся лучи
            val rays = 14
            val ra = (0.42f - tb * 0.05f).coerceAtLeast(0.16f)
            p.color = Color.argb((ra * 255).toInt(), 255, 224, 130)
            for (i in 0 until rays) {
                val a0 = (i * 2f * PI.toFloat() / rays) + t * 0.35f
                val a1 = a0 + 0.11f
                val rr = max(w, h) * 1.2f
                path.reset()
                path.moveTo(cx, cy)
                path.lineTo(cx + cos(a0) * rr, cy + sin(a0) * rr)
                path.lineTo(cx + cos(a1) * rr, cy + sin(a1) * rr)
                path.close()
                c.drawPath(path, p)
            }
            // свет из коробки
            p.shader = RadialGradient(cx, cy, s * 1.5f, 0xCCFFF3B0.toInt(), 0x00FFD740, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, s * 1.5f, p)
            p.shader = null
            body(c, cx, cy, s)
            // крышка улетает
            val lift = ease(tb * 1.4f) * s * 1.7f
            val lalpha = (1f - ((tb - 0.9f) / 0.6f).coerceIn(0f, 1f))
            if (lalpha > 0f) {
                c.save()
                c.rotate(26f * ease(tb * 1.4f), cx, cy - lift)
                c.saveLayerAlpha(0f, 0f, w, h, (lalpha * 255).toInt())
                lid(c, cx + s * 0.35f * ease(tb * 1.4f), cy - lift, s)
                c.restore()
                c.restore()
            }
            // конфетти
            for (q in conf) {
                val x = q.x + q.vx * tb
                val y = q.y + q.vy * tb + 0.5f * 1100f * d * tb * tb
                if (y > h + 40f || x < -40f || x > w + 40f) continue
                p.color = q.col
                c.save()
                c.translate(x, y)
                c.rotate(Math.toDegrees((q.rot + q.vr * tb).toDouble()).toFloat())
                rect.set(-q.sz / 2, -q.sz * 0.3f, q.sz / 2, q.sz * 0.3f)
                c.drawRect(rect, p)
                c.restore()
            }
            // салют
            while (t >= nextFw) {
                fws.add(Fw(nextFw, w * (0.12f + 0.76f * rnd.nextFloat()), h * (0.1f + 0.5f * rnd.nextFloat()), palette[rnd.nextInt(palette.size)], 26 + rnd.nextInt(14), (70f + rnd.nextFloat() * 90f) * d))
                nextFw += 0.55f
            }
            val it = fws.iterator()
            while (it.hasNext()) {
                val f = it.next()
                val tau = t - f.t0
                if (tau > 1.7f) {
                    it.remove()
                    continue
                }
                val k = tau / 1.7f
                val rad = f.sp * (1f - (1f - k) * (1f - k))
                p.color = Color.argb(((1f - k) * 255).toInt(), Color.red(f.col), Color.green(f.col), Color.blue(f.col))
                for (j in 0 until f.n) {
                    val a = j * 2f * PI.toFloat() / f.n
                    c.drawCircle(f.x + cos(a) * rad, f.y + sin(a) * rad + 40f * d * k * k, (3.2f - 2f * k) * d, p)
                }
            }
            // вспышка
            val fa = (1f - tb * 3f).coerceIn(0f, 1f)
            if (fa > 0f) {
                p.color = Color.argb((fa * 255).toInt(), 255, 255, 255)
                c.drawRect(0f, 0f, w, h, p)
            }
            if (tb > 1.6f && !revealed) {
                revealed = true
                onReveal()
            }
        }
        postInvalidateOnAnimation()
    }
}
