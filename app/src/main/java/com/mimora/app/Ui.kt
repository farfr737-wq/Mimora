package com.mimora.app

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.view.ViewGroup
import android.view.Window
import android.widget.ScrollView
import android.widget.EditText
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.pal(): Pal = Themes.cur(this)

fun Context.tv(text: String, sp: Float = 15f, bold: Boolean = false, color: Int = pal().text): TextView =
    TextView(this).apply {
        this.text = text
        textSize = sp
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(4), 0, dp(4))
    }

fun Context.btn(text: String, onClick: () -> Unit): Button =
    Button(this).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener { onClick() }
    }

fun Context.round(color: Int, r: Int, stroke: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(r).toFloat()
        if (stroke != 0) setStroke(dp(2), stroke)
    }

fun withAlpha(col: Int, a: Float): Int =
    Color.argb((a * 255).toInt().coerceIn(0, 255), Color.red(col), Color.green(col), Color.blue(col))

/** Квадратная плитка с иконкой внутри — заменяет смайлики в заголовках. */
fun Context.iconTile(ic: Ic, fg: Int, boxDp: Int = 38): FrameLayout =
    FrameLayout(this).apply {
        background = round(withAlpha(fg, 0.16f), 12)
        addView(IconView(this@iconTile, ic, fg, 0.58f), FrameLayout.LayoutParams(dp(boxDp), dp(boxDp)))
        layoutParams = LinearLayout.LayoutParams(dp(boxDp), dp(boxDp))
    }

/** Статус-плашка: маленькая иконка + текст (например, «Включено»). */
fun Context.chip(text: String, color: Int, ic: Ic?): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = round(withAlpha(color, 0.16f), 10)
        setPadding(dp(8), dp(4), dp(10), dp(4))
        if (ic != null) addView(IconView(this@chip, ic, color, 1f), LinearLayout.LayoutParams(dp(14), dp(14)))
        addView(TextView(this@chip).apply {
            this.text = text
            textSize = 12f
            setTextColor(color)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(if (ic != null) dp(5) else dp(2), 0, 0, 0)
        })
    }

/**
 * Живой предпросмотр Mimora внутри приложения.
 * Провести пальцем — погладить (растёт доверие). Тап: если Mimora уже привык к хозяину — радуется, иначе сердится.
 * Превью в магазине (id «shop») не реагируют на касания — их получает родитель.
 */
class PetView(ctx: Context, var pet: Pet) : View(ctx) {
    private val rt = PetRt()
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var downT = 0L
    private var moved = false
    private var strokeAcc = 0f
    private var flinched = false
    private val tapTimes = ArrayList<Long>()

    private val real: Boolean get() = pet.id != "shop"

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val now = System.currentTimeMillis()
        val slop = 10f * resources.displayMetrics.density
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!real) return false // превью в магазине: нажатие уходит родителю (строке списка)
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                downT = now; moved = false; strokeAcc = 0f; flinched = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!moved && Math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()) > slop) {
                    moved = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (moved) {
                    strokeAcc += Math.hypot((e.x - lastX).toDouble(), (e.y - lastY).toDouble()).toFloat()
                    val unit = width * 0.9f
                    if (strokeAcc >= unit) {
                        strokeAcc -= unit
                        val joined = Bond.pet(context)
                        if (joined) {
                            rt.loveUntil = now + 3500
                            android.widget.Toast.makeText(context, "Mimora привык к тебе! Теперь он радуется, когда его трогаешь", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                    when {
                        Bond.used(context) -> rt.loveUntil = now + 1200
                        Bond.points(context) < 35f && !flinched -> {
                            flinched = true
                            rt.startledUntil = now + 700
                        }
                    }
                }
                lastX = e.x; lastY = e.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!moved && now - downT < 450L) tap(now)
                return true
            }
        }
        return true
    }

    private fun tap(now: Long) {
        Bond.visit(context)
        if (Bond.used(context)) {
            rt.angryUntil = 0L
            rt.happyUntil = now + 2200
            if (Math.random() < 0.25) rt.loveUntil = now + 2000
        } else {
            rt.angryUntil = now + 2500
            tapTimes.add(now)
            tapTimes.removeAll { now - it > 4000L }
            if (tapTimes.size >= 5) {
                tapTimes.clear()
                Bond.rough(context)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = System.currentTimeMillis()
        val mood = Brain.mood(rt, Engine.env, now)
        Brain.animate(rt, Engine.env, mood, now)
        Renderer.draw(
            canvas, width / 2f, height / 2f, min(width, height) * 0.76f,
            pet, rt, mood, Engine.env, now
        )
        postInvalidateDelayed(33)
    }
}

/** Выбор любого цвета: квадрат «насыщенность × яркость» и полоса оттенка. */
class ColorPickerView(ctx: Context, color: Int, private val onChange: (Int) -> Unit) : View(ctx) {
    private val hsv = FloatArray(3).also { Color.colorToHSV(color, it) }
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var mode = 0

    val color: Int get() = Color.HSVToColor(hsv)

    fun setColor(c: Int) {
        Color.colorToHSV(c, hsv)
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (196 * d).toInt())
    }

    private fun sqBottom() = height - 46f * d

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val sb = sqBottom()
        val rad = 12f * d
        rect.set(0f, 0f, w, sb)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, w, 0f, Color.WHITE, Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f)), Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, rad, rad, p)
        p.shader = LinearGradient(0f, 0f, 0f, sb, 0x00000000, Color.BLACK, Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, rad, rad, p)
        p.shader = null
        val kx = hsv[1] * w
        val ky = (1f - hsv[2]) * sb
        p.color = Color.HSVToColor(hsv)
        c.drawCircle(kx, ky, 10f * d, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * d
        p.color = Color.WHITE
        c.drawCircle(kx, ky, 10f * d, p)
        p.strokeWidth = 1f * d
        p.color = 0x66000000
        c.drawCircle(kx, ky, 12f * d, p)

        val top = height - 30f * d
        rect.set(0f, top, w, height.toFloat())
        val cols = IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f)) }
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, w, 0f, cols, null, Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, 15f * d, 15f * d, p)
        p.shader = null
        val hx = hsv[0] / 360f * w
        val hy = top + 15f * d
        p.color = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        c.drawCircle(hx, hy, 12f * d, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * d
        p.color = Color.WHITE
        c.drawCircle(hx, hy, 12f * d, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) mode = if (e.y > sqBottom() + 4f * d) 1 else 0
        val w = width.toFloat()
        if (mode == 0) {
            hsv[1] = (e.x / w).coerceIn(0f, 1f)
            hsv[2] = 1f - (e.y / sqBottom()).coerceIn(0f, 1f)
        } else {
            hsv[0] = (e.x / w).coerceIn(0f, 0.9999f) * 360f
        }
        invalidate()
        onChange(color)
        return true
    }
}

fun Context.uiLbl(t: String, sp: Float, color: Int = pal().text, bold: Boolean = false): TextView =
    TextView(this).apply {
        text = t
        textSize = sp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(2), 0, dp(2))
    }

fun Context.uiFill(label: String, color: Int = pal().accent, ic: Ic? = null, onClick: () -> Unit): View {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(color, 14), null)
        setOnClickListener { onClick() }
    }
    if (ic != null) row.addView(IconView(this, ic, Color.WHITE, 1f), LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(8) })
    row.addView(TextView(this).apply {
        text = label
        textSize = 15f
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
    })
    return row
}

fun Context.uiOutline(label: String, color: Int = pal().accent, ic: Ic? = null, onClick: () -> Unit): View {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = RippleDrawable(ColorStateList.valueOf(0x22888888), round(Color.TRANSPARENT, 12, color), null)
        setOnClickListener { onClick() }
    }
    if (ic != null) row.addView(IconView(this, ic, color, 1f), LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(7) })
    row.addView(TextView(this).apply {
        text = label
        textSize = 14f
        setTextColor(color)
        typeface = Typeface.DEFAULT_BOLD
    })
    return row
}

/** Круглая кнопка с иконкой (для карты). */
fun Context.uiFab(ic: Ic, fg: Int, bgc: Int, sizeDp: Int = 50, onClick: () -> Unit): FrameLayout =
    FrameLayout(this).apply {
        background = round(bgc, sizeDp / 2)
        elevation = dp(4).toFloat()
        addView(IconView(this@uiFab, ic, fg, 0.5f), FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp)))
        setOnClickListener { onClick() }
    }

/** Диалог в стиле приложения: скруглённая карточка нужной темы. build наполняет её, close закрывает диалог. */
fun Context.sheet(build: (LinearLayout, () -> Unit) -> Unit): Dialog {
    val dlg = Dialog(this)
    dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = round(pal().card, 22)
        setPadding(dp(20), dp(18), dp(20), dp(16))
    }
    build(box) { dlg.dismiss() }
    val sv = ScrollView(this).apply { addView(box) }
    dlg.setContentView(sv)
    dlg.window?.setBackgroundDrawable(ColorDrawable(0))
    dlg.window?.setLayout(resources.displayMetrics.widthPixels - dp(32), ViewGroup.LayoutParams.WRAP_CONTENT)
    return dlg
}

fun Context.uiInput(hintText: String, initial: String = ""): EditText =
    EditText(this).apply {
        hint = hintText
        setText(initial)
        setSingleLine()
        setTextColor(pal().text)
        setHintTextColor(withAlpha(pal().muted, 0.8f))
        background = round(pal().bg, 12)
        setPadding(dp(14), dp(10), dp(14), dp(10))
    }
