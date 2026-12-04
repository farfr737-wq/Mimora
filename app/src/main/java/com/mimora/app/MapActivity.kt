package com.mimora.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/**
 * Экран карты: туман войны, сохранённые места, маршрут «откуда → куда».
 * Пока он открыт, сервис включает точный GPS, а Mimora подсказывает повороты.
 */
class MapActivity : Activity() {
    private lateinit var map: MapView
    private lateinit var topText: TextView
    private lateinit var card: LinearLayout
    private lateinit var voiceFab: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var fromPlace: Place? = null
    private var lastLocTime = 0L
    private var lastFogVer = -1
    private var centered = false

    private val gray = 0xFFA9B6C3.toInt()
    private val blue = 0xFF6EA8FF.toInt()

    private val poll = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, 350L)
        }
    }

    private val navListener: () -> Unit = {
        map.invalidate()
        renderCard()
    }

    private fun round(color: Int, r: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(r).toFloat()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Fog.load(this)
        Engine.syncWorld(this)

        val root = FrameLayout(this)
        map = MapView(this)
        root.addView(map, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // верхняя плашка: Mimora + реплика/статистика
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = round(0xE6141A22.toInt(), 16)
            setPadding(dp(10), dp(8), dp(14), dp(8))
        }
        top.addView(PetView(this, Store.pets(this)[0]), LinearLayout.LayoutParams(dp(52), dp(52)))
        topText = tv("", 14f).apply { setPadding(dp(10), 0, 0, 0) }
        top.addView(topText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(
            top,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP
                setMargins(dp(12), dp(12), dp(12), 0)
            }
        )

        // правая колонка кнопок
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun fab(label: String, onClick: () -> Unit): TextView {
            val t = TextView(this).apply {
                text = label
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(0xFFFFFFFF.toInt())
                background = round(0xE61F6FEB.toInt(), 26)
                setOnClickListener { onClick() }
            }
            col.addView(t, LinearLayout.LayoutParams(dp(52), dp(52)).apply { bottomMargin = dp(10) })
            return t
        }
        fab("◎") { centerOnMe() }
        fab("＋") { addHere() }
        fab("☰") { showPlaces() }
        voiceFab = fab(if (Store.voice(this)) "🔊" else "🔇") {
            val on = !Store.voice(this)
            Store.setVoice(this, on)
            voiceFab.text = if (on) "🔊" else "🔇"
            Toast.makeText(this, if (on) "Голосовые подсказки включены" else "Голос выключен", Toast.LENGTH_SHORT).show()
        }
        root.addView(
            col,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                rightMargin = dp(12)
            }
        )

        // нижняя карточка
        card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(0xF2141A22.toInt(), 18)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            visibility = View.GONE
        }
        root.addView(
            card,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM
                setMargins(dp(12), 0, dp(12), dp(16))
            }
        )
        setContentView(root)

        map.onPick = { _, _, _ -> renderCard() }
        map.onLongPick = { lat, lon, p ->
            renderCard()
            if (p == null && Fog.isRevealed(this, lat, lon)) addPlaceDialog(lat, lon)
        }

        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 11
            )
        }
        initialCenter()
    }

    private fun initialCenter() {
        val l = Locator.last
        val h = Store.home(this)
        val first = Places.all(this).firstOrNull()
        when {
            l != null -> {
                map.centerOn(l.latitude, l.longitude, 16.5)
                centered = true
            }
            h != null -> map.centerOn(h.first, h.second, 16.0)
            first != null -> map.centerOn(first.lat, first.lon, 16.0)
        }
    }

    override fun onResume() {
        super.onResume()
        Engine.appVisible = true
        Locator.mapVisible = true
        Nav.listeners.add(navListener)
        MimoraService.start(this)
        Nav.notifyChange()
        handler.post(poll)
        renderCard()
    }

    override fun onPause() {
        handler.removeCallbacks(poll)
        Nav.listeners.remove(navListener)
        Locator.mapVisible = false
        Engine.appVisible = false
        Nav.notifyChange()
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        Nav.notifyChange()
    }

    // ---------- периодическое обновление ----------

    private fun tick() {
        val now = System.currentTimeMillis()
        val l = Locator.last
        var redraw = Nav.active
        if (l != null && l.time != lastLocTime) {
            lastLocTime = l.time
            redraw = true
            if (!centered) {
                centered = true
                map.centerOn(l.latitude, l.longitude, 16.5)
            }
        }
        if (Fog.version != lastFogVer) {
            lastFogVer = Fog.version
            redraw = true
        }
        if (redraw) map.invalidate()

        val sp = Engine.env.speech
        topText.text = if (sp != null && now < Engine.env.speechUntil) {
            sp.replace(" Тапни — поведу!", "")
        } else if (l == null) {
            "Жду GPS… выйди на улицу или включи геолокацию"
        } else {
            val area = "%.1f".format(Fog.areaKm2()).replace('.', ',')
            "Открыто $area км² · ⭐ ${Fog.stars} · мест: ${Places.all(this).size}"
        }
        if (Nav.active) renderCard()
    }

    // ---------- карточка снизу ----------

    private fun row(vararg bs: Button): LinearLayout {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (b in bs) r.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return r
    }

    private fun renderCard() {
        card.removeAllViews()
        val hasSel = !map.selLat.isNaN()
        val route = Nav.route
        if (hasSel) {
            val lat = map.selLat
            val lon = map.selLon
            val sp = map.selPlace
            val open = sp != null || Fog.isRevealed(this, lat, lon)
            if (!open) {
                card.addView(tv("🌫 Здесь ещё туман", 17f, true))
                card.addView(tv("Прогуляйся рядом — область откроется. Маршруты строятся только в открытые места.", 13f, false, gray))
                card.addView(row(btn("Закрыть") { clearSel() }))
            } else {
                card.addView(tv(if (sp != null) "${sp.type.emoji} ${sp.title()}" else "📍 Точка на карте", 17f, true))
                val l = Locator.last
                val sub = StringBuilder()
                if (l != null) sub.append("От тебя: ${Geo.fmtDist(Geo.dist(l.latitude, l.longitude, lat, lon))}")
                if (sp != null) sub.append(" · визитов: ${sp.visits}")
                card.addView(tv(sub.toString(), 13f, false, gray))
                card.addView(
                    tv("Откуда: ${fromPlace?.title() ?: "я здесь"} (сменить)", 13f, false, blue).apply {
                        setOnClickListener { pickFrom() }
                    }
                )
                val dest = sp ?: Place("tmp", "", PType.OTHER, lat, lon, 40f)
                val go = btn("Маршрут сюда") { goTo(dest) }
                val close = btn("✕") { clearSel() }
                when {
                    sp == null -> card.addView(row(go, btn("Сохранить") { addPlaceDialog(lat, lon) }, close))
                    sp.id != "home" -> card.addView(row(go, btn("Удалить") { confirmDelete(sp) }, close))
                    else -> card.addView(row(go, close))
                }
            }
            card.visibility = View.VISIBLE
        } else if (route != null) {
            card.addView(tv("🧭 Идём ${route.dest.goPhrase()}", 17f, true))
            val extra = if (route.straight) " · по прямой, без интернета" else ""
            card.addView(tv("Осталось: ${Geo.fmtDist(Nav.remainingM)}$extra", 13f, false, gray))
            card.addView(row(btn("Стоп") { Nav.stop(true) }))
            card.visibility = View.VISIBLE
        } else {
            card.visibility = View.GONE
        }
    }

    private fun clearSel() {
        map.clearSelection()
        renderCard()
    }

    // ---------- действия ----------

    private fun centerOnMe() {
        val l = Locator.last
        if (l == null) {
            Toast.makeText(this, "Жду GPS…", Toast.LENGTH_SHORT).show()
            return
        }
        map.centerOn(l.latitude, l.longitude, 16.5)
    }

    private fun addHere() {
        val sl = map.selLat
        val so = map.selLon
        if (!sl.isNaN() && map.selPlace == null) {
            if (Fog.isRevealed(this, sl, so)) addPlaceDialog(sl, so)
            else Toast.makeText(this, "Эта область ещё в тумане", Toast.LENGTH_SHORT).show()
            return
        }
        val l = Locator.last
        if (l == null) {
            Toast.makeText(this, "Жду GPS… или выбери точку на карте", Toast.LENGTH_SHORT).show()
            return
        }
        addPlaceDialog(l.latitude, l.longitude)
    }

    private fun addPlaceDialog(lat: Double, lon: Double) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val types = PType.values().filter { it != PType.HOME }
        val sp = Spinner(this)
        sp.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, types.map { it.emoji + " " + it.label }
        )
        val name = EditText(this).apply {
            hint = "Название (например, Школа №5)"
            setSingleLine()
        }
        box.addView(sp)
        box.addView(name)
        AlertDialog.Builder(this)
            .setTitle("Новое место")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val t = types[sp.selectedItemPosition]
                val p = Places.add(this, name.text.toString().trim().ifEmpty { t.label }, t, lat, lon)
                map.select(p.lat, p.lon, p)
                Engine.celebrate()
                Engine.say("Запомнил: ${p.title()}!", 4500L, 2)
                renderCard()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun confirmDelete(p: Place) {
        AlertDialog.Builder(this)
            .setTitle("Удалить «${p.title()}»?")
            .setPositiveButton("Удалить") { _, _ ->
                Places.remove(this, p.id)
                if (fromPlace?.id == p.id) fromPlace = null
                clearSel()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showPlaces() {
        val all = Places.all(this)
        if (all.isEmpty()) {
            Toast.makeText(this, "Мест пока нет. Долгий тап по карте — добавить.", Toast.LENGTH_LONG).show()
            return
        }
        val items = all.map { "${it.type.emoji} ${it.title()} · визитов ${it.visits}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Мои места")
            .setItems(items) { _, i ->
                val p = all[i]
                map.centerOn(p.lat, p.lon, 16.5)
                map.select(p.lat, p.lon, p)
                renderCard()
            }
            .show()
    }

    private fun pickFrom() {
        val all = Places.all(this)
        val items = (listOf("📍 Я здесь") + all.map { "${it.type.emoji} ${it.title()}" }).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Откуда строим маршрут?")
            .setItems(items) { _, i ->
                fromPlace = if (i == 0) null else all[i - 1]
                renderCard()
            }
            .show()
    }

    private fun goTo(dest: Place) {
        val from = fromPlace
        val la: Double
        val lo: Double
        if (from != null) {
            la = from.lat
            lo = from.lon
        } else {
            val l = Locator.last
            if (l == null) {
                Toast.makeText(this, "Жду GPS… или выбери стартовое место", Toast.LENGTH_LONG).show()
                return
            }
            la = l.latitude
            lo = l.longitude
        }
        Toast.makeText(this, "Строю маршрут…", Toast.LENGTH_SHORT).show()
        map.clearSelection()
        Nav.startTo(this, dest, la, lo, from == null) { ok ->
            if (!ok) Toast.makeText(this, "Нет интернета для маршрута — поведу по стрелке", Toast.LENGTH_LONG).show()
            Nav.route?.let { map.fitRoute(it) }
            renderCard()
        }
    }
}
