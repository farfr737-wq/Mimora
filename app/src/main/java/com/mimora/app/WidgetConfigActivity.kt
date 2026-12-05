package com.mimora.app

import android.appwidget.AppWidgetManager
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner

class WidgetConfigActivity : Activity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        widgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val mgr = AppWidgetManager.getInstance(this)
        val slots = Engine.kindOf(mgr, widgetId)?.slots ?: 1
        val pets = Store.pets(this)
        val saved = Store.widgetPetIds(this, widgetId)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(32), dp(20), dp(20))
            setBackgroundColor(pal().bg)
        }
        root.addView(tv("Выбери Mimora", 24f, true))
        if (slots > 1) {
            root.addView(tv("В этом виджете живут двое. Если выбрать разных, они будут кидаться самолётиками.", 14f))
        }
        if (pets.size == 1 && slots > 1) {
            root.addView(tv("Создай ещё одного Mimora в приложении, чтобы они были разными.", 13f, false, pal().muted))
        }

        val spinners = ArrayList<Spinner>()
        val names = pets.map { it.name }
        for (i in 0 until slots) {
            val label = if (slots == 1) "Mimora" else if (i == 0) "Слева" else "Справа"
            root.addView(tv(label, 14f, true))
            val sp = Spinner(this)
            sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
            val idx = pets.indexOfFirst { it.id == saved.getOrNull(i) }
            sp.setSelection(if (idx >= 0) idx else i % pets.size)
            spinners.add(sp)
            root.addView(sp)
        }

        val ok = btn("Готово") {
            val ids = spinners.map { pets[it.selectedItemPosition].id }
            Store.setWidgetPets(this, widgetId, ids)
            Engine.celebrate()
            Engine.render(this, mgr, widgetId, true)
            MimoraService.start(this)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
            finish()
        }
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(24)
        lp.gravity = Gravity.CENTER
        root.addView(ok, lp)

        setContentView(ScrollView(this).apply { addView(root) })
    }
}
