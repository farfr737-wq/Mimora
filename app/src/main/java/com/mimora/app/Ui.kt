package com.mimora.app

import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.widget.Button
import android.widget.TextView
import kotlin.math.min

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.tv(text: String, sp: Float = 15f, bold: Boolean = false, color: Int = 0xFFE6EDF3.toInt()): TextView =
    TextView(this).apply {
        this.text = text
        textSize = sp
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(4), 0, dp(4))
    }

fun Context.btn(text: String, onClick: () -> Unit): Button =
    Button(this).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener { onClick() }
    }

/** Живой предпросмотр Mimora внутри приложения. Нажми — разозлится. */
class PetView(ctx: Context, private val pet: Pet) : View(ctx) {
    private val rt = PetRt(160L)

    init {
        setOnClickListener { rt.angryUntil = System.currentTimeMillis() + 2500 }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = System.currentTimeMillis()
        val mood = Brain.mood(rt, Engine.env, now)
        Brain.animate(rt, mood, now)
        Renderer.draw(
            canvas, width / 2f, height / 2f, min(width, height) * 0.84f,
            pet, rt, mood, Engine.env, (now / 160).toInt(), now
        )
        postInvalidateDelayed(80)
    }
}
