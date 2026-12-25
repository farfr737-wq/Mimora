package com.mimora.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Экран карты: открытая карта, звёзды рядом, поиск мест, сохранённые места, маршрут «откуда → куда».
 * Во время маршрута камера сама следует за тобой; потянул карту — слежение встаёт на паузу,
 * можно спокойно смотреть другие места, а кнопка «ко мне» (или 15 секунд тишины) вернёт камеру.
 */
class MapActivity : Activity() {
    private lateinit var map: MapView
    private lateinit var topText: TextView
    private lateinit var card: LinearLayout
    private lateinit var banner: LinearLayout
    private lateinit var bannerIcon: IconView
    private lateinit var bannerTitle: TextView
    private lateinit var bannerSub: TextView
    private lateinit var followFab: FrameLayout
    private lateinit var followIcon: IconView
    private lateinit var voiceIcon: IconView
    private lateinit var returnPill: LinearLayout
    private lateinit var hint: LinearLayout
    private lateinit var resBar: LinearLayout
    private var curHit: Hit? = null
    private var lastCat: SCat? = null
    private lateinit var P: Pal
    private val handler = Handler(Looper.getMainLooper())
    private var fromPlace: Place? = null
    private var lastLocTime = 0L
    private var lastFogVer = -1
    private var centered = false

    private val poll = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, 350L)
        }
    }

    private val navListener: () -> Unit = {
        map.autoResume = Nav.active
        map.invalidate()
        renderCard()
    }

    private val plate get() = withAlpha(P.card, 0.95f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        P = pal()
        Fog.load(this)
        Engine.syncWorld(this)
        val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

        val root = FrameLayout(this)
        map = MapView(this)
        root.addView(map, FrameLayout.LayoutParams(MATCH, MATCH))

        // ---- верх: Mimora + баннер поворота ----
        val topCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = round(plate, 18)
            elevation = dp(4).toFloat()
            setPadding(dp(8), dp(6), dp(14), dp(6))
        }
        top.addView(PetView(this, Store.pets(this)[0]), LinearLayout.LayoutParams(dp(48), dp(48)))
        topText = uiLbl("", 14f, P.text).apply { setPadding(dp(8), 0, 0, 0) }
        top.addView(topText, LinearLayout.LayoutParams(0, WRAP, 1f))
        topCol.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))

        banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = round(P.accent, 18)
            elevation = dp(6).toFloat()
            setPadding(dp(14), dp(12), dp(16), dp(12))
            visibility = View.GONE
        }
        bannerIcon = IconView(this, Ic.ARR_UP, Color.WHITE, 0.9f)
        banner.addView(bannerIcon, LinearLayout.LayoutParams(dp(46), dp(46)))
        val bt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        bannerTitle = uiLbl("", 21f, Color.WHITE, true)
        bannerSub = uiLbl("", 13f, 0xDDFFFFFF.toInt())
        bt.addView(bannerTitle)
        bt.addView(bannerSub)
        banner.addView(bt, LinearLayout.LayoutParams(0, WRAP, 1f))
        topCol.addView(banner, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })

        root.addView(topCol, FrameLayout.LayoutParams(MATCH, WRAP).apply {
            gravity = Gravity.TOP
            setMargins(dp(12), dp(12), dp(12), 0)
        })

        // ---- правая колонка кнопок ----
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun fab(ic: Ic, onClick: () -> Unit): FrameLayout {
            val f = uiFab(ic, P.accent, plate, 50, onClick)
            col.addView(f, LinearLayout.LayoutParams(dp(50), dp(50)).apply { bottomMargin = dp(10) })
            return f
        }
        followFab = fab(Ic.TARGET) { followMe() }
        followIcon = followFab.getChildAt(0) as IconView
        fab(Ic.SEARCH) { showSearch() }
        fab(Ic.PLUS) { addHere() }
        fab(Ic.LIST) { showPlaces() }
        val vf = fab(if (Store.voice(this)) Ic.SOUND else Ic.MUTE) {
            val on = !Store.voice(this)
            Store.setVoice(this, on)
            voiceIcon.set(if (on) Ic.SOUND else Ic.MUTE, P.accent)
            Toast.makeText(this, if (on) "Голосовые подсказки включены" else "Голос выключен", Toast.LENGTH_SHORT).show()
        }
        voiceIcon = vf.getChildAt(0) as IconView
        root.addView(col, FrameLayout.LayoutParams(WRAP, WRAP).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            rightMargin = dp(12)
        })

        // ---- низ: «вернуться ко мне» и карточка ----
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        returnPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = round(P.accent, 22)
            elevation = dp(6).toFloat()
            setPadding(dp(14), dp(10), dp(18), dp(10))
            visibility = View.GONE
            setOnClickListener { followMe() }
        }
        returnPill.addView(IconView(this, Ic.TARGET, Color.WHITE, 1f), LinearLayout.LayoutParams(dp(20), dp(20)))
        returnPill.addView(uiLbl("К моему положению", 14f, Color.WHITE, true).apply { setPadding(dp(8), 0, 0, 0) })
        bottom.addView(returnPill, LinearLayout.LayoutParams(WRAP, WRAP).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(10)
        })

        hint = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(plate, 18)
            elevation = dp(6).toFloat()
            setPadding(dp(16), dp(12), dp(16), dp(12))
            visibility = View.GONE
        }
        bottom.addView(hint, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })

        resBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(plate, 18)
            elevation = dp(6).toFloat()
            setPadding(dp(16), dp(12), dp(16), dp(12))
            visibility = View.GONE
        }
        bottom.addView(resBar, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })

        card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(plate, 20)
            elevation = dp(6).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(14))
            visibility = View.GONE
        }
        bottom.addView(card, LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP).apply {
            gravity = Gravity.BOTTOM
            setMargins(dp(12), 0, dp(12), dp(16))
        })
        setContentView(root)

        map.onFollowChange = { f -> paintFollow(f) }
        map.onPick = { _, _, _ ->
            curHit = null
            renderCard()
        }
        map.onHitPick = { h ->
            curHit = h
            renderCard()
        }
        map.onLongPick = { lat, lon, p ->
            curHit = null
            renderCard()
            if (p == null) addPlaceDialog(lat, lon)
        }

        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 11
            )
        }
        initialCenter()
        showFirstHint()
    }

    private fun showFirstHint() {
        val sp = getSharedPreferences("mimora", MODE_PRIVATE)
        if (sp.getBoolean("map_hint2", false)) return
        hint.removeAllViews()
        hint.addView(uiLbl("Как устроена карта", 16f, P.text, true))
        hint.addView(
            uiLbl(
                "Карта открыта целиком. Звёзды появляются рядом с тобой — подойди к ним, и они твои. " +
                    "Лупа справа — поиск магазинов, школ, ТЦ и других мест. " +
                    "Долгий тап по карте — сохранить школу, магазин или дом друга. " +
                    "Нажми «Маршрут» — камера сама поедет за тобой, а карту можно свободно листать.",
                13f, P.muted
            )
        )
        hint.addView(uiFill("Понятно") {
            sp.edit().putBoolean("map_hint2", true).apply()
            hint.visibility = View.GONE
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        hint.visibility = View.VISIBLE
    }

    private fun paintFollow(f: Boolean) {
        followFab.background = round(if (f) P.accent else plate, 25)
        followIcon.set(Ic.TARGET, if (f) Color.WHITE else P.accent)
        returnPill.visibility = if (!f && Nav.active && Locator.last != null) View.VISIBLE else View.GONE
    }

    private fun followMe() {
        if (Locator.last == null) {
            Toast.makeText(this, "Жду GPS…", Toast.LENGTH_SHORT).show()
            return
        }
        map.startFollow(17.0)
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
        map.autoResume = Nav.active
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
            "Пройдено $area км² · звёзд: ${Shop.balance(this)} · мест: ${Places.all(this).size}"
        }

        if (Nav.active) {
            banner.visibility = View.VISIBLE
            bannerIcon.set(Nav.bannerIc, Color.WHITE)
            bannerTitle.text = Nav.bannerTitle
            bannerSub.text = Nav.bannerSub
            returnPill.visibility = if (!map.following && Locator.last != null) View.VISIBLE else View.GONE
            renderCard()
        } else {
            banner.visibility = View.GONE
            returnPill.visibility = View.GONE
        }
    }

    // ---------- карточка снизу ----------

    private fun row(vararg bs: View): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        for ((i, b) in bs.withIndex()) {
            r.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) leftMargin = dp(8)
            })
        }
        return r
    }

    private fun titleRow(ic: Ic, text: String, tint: Int = P.accent): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        r.addView(iconTile(ic, tint, 34))
        r.addView(uiLbl(text, 17f, P.text, true).apply { setPadding(dp(10), 0, 0, 0) })
        return r
    }

    private fun renderCard() {
        card.removeAllViews()
        val hasSel = !map.selLat.isNaN()
        map.resumeBlocked = hasSel
        val route = Nav.route
        if (hasSel) {
            val lat = map.selLat
            val lon = map.selLon
            val sp = map.selPlace
            val hit = curHit
            run {
                card.addView(titleRow(hit?.cat?.ic ?: sp?.type?.ic ?: Ic.PIN, hit?.name ?: sp?.title() ?: "Точка на карте"))
                val l = Locator.last
                val sub = StringBuilder()
                if (l != null) sub.append("От тебя: ${Geo.fmtDist(Geo.dist(l.latitude, l.longitude, lat, lon))}")
                if (sp != null) sub.append(" · визитов: ${sp.visits}")
                if (hit != null && hit.cat != SCat.ANY) sub.append(" · ${hit.cat.label.lowercase()}")
                card.addView(uiLbl(sub.toString(), 13f, P.muted).apply { setPadding(0, dp(8), 0, 0) })
                card.addView(
                    uiLbl("Откуда: ${fromPlace?.title() ?: "я здесь"} — сменить", 13f, P.accent, true).apply {
                        setPadding(0, dp(4), 0, dp(2))
                        setOnClickListener { pickFrom() }
                    }
                )
                val dest = sp ?: Place("tmp", "", PType.OTHER, lat, lon, 40f)
                val go = uiFill("Маршрут", P.accent, Ic.ROUTE) { goTo(dest) }
                val close = uiOutline("Закрыть", P.muted) { clearSel() }
                when {
                    sp == null -> card.addView(row(go, uiOutline("Сохранить", P.accent, Ic.PLUS) { addPlaceDialog(lat, lon, hit?.cat?.ptype, hit?.name) }, close))
                    sp.id != "home" -> card.addView(row(go, uiOutline("Удалить", 0xFFFF6B6B.toInt(), Ic.TRASH) { confirmDelete(sp) }, close))
                    else -> card.addView(row(go, close))
                }
            }
            card.visibility = View.VISIBLE
        } else if (route != null) {
            card.addView(titleRow(Ic.COMPASS, "Идём ${route.dest.goPhrase()}"))
            val extra = if (route.straight) " · по прямой, без интернета" else ""
            card.addView(uiLbl("Осталось: ${Geo.fmtDist(Nav.remainingM)}$extra", 13f, P.muted).apply { setPadding(0, dp(8), 0, 0) })
            card.addView(row(uiOutline("Остановить маршрут", 0xFFFF6B6B.toInt(), Ic.CLOSE) { Nav.stop(true) }))
            card.visibility = View.VISIBLE
        } else {
            card.visibility = View.GONE
        }
    }

    private fun clearSel() {
        curHit = null
        map.clearSelection()
        renderCard()
    }

    // ---------- действия ----------

    private fun addHere() {
        val sl = map.selLat
        val so = map.selLon
        if (!sl.isNaN() && map.selPlace == null) {
            addPlaceDialog(sl, so, curHit?.cat?.ptype, curHit?.name)
            return
        }
        val l = Locator.last
        if (l == null) {
            Toast.makeText(this, "Жду GPS… или выбери точку на карте", Toast.LENGTH_SHORT).show()
            return
        }
        addPlaceDialog(l.latitude, l.longitude)
    }

    private fun addPlaceDialog(lat: Double, lon: Double, defType: PType? = null, defName: String? = null) {
        val types = PType.values().filter { it != PType.HOME }
        var chosen = if (defType != null && defType in types) defType else types[0]
        sheet { box, close ->
            box.addView(uiLbl("Новое место", 20f, P.text, true))
            box.addView(uiLbl("Выбери тип — Mimora будет говорить «идём в школу?»", 13f, P.muted))
            val grid = GridLayout(this).apply {
                columnCount = 4
                setPadding(0, dp(10), 0, dp(6))
            }
            val tiles = ArrayList<LinearLayout>()
            val icons = ArrayList<IconView>()
            fun paint() {
                for (i in types.indices) {
                    val sel = types[i] == chosen
                    tiles[i].background = round(if (sel) withAlpha(P.accent, 0.2f) else withAlpha(P.muted, 0.1f), 14, if (sel) P.accent else 0)
                    icons[i].set(types[i].ic, if (sel) P.accent else P.muted)
                }
            }
            val w = (resources.displayMetrics.widthPixels - dp(32) - dp(40)) / 4
            for (t in types) {
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, dp(6))
                }
                val iv = IconView(this, t.ic, P.muted, 1f)
                tile.addView(iv, LinearLayout.LayoutParams(dp(26), dp(26)))
                tile.addView(uiLbl(t.label, 11f, P.text).apply { gravity = Gravity.CENTER })
                tile.setOnClickListener {
                    chosen = t
                    paint()
                }
                tiles.add(tile)
                icons.add(iv)
                grid.addView(tile, GridLayout.LayoutParams().apply {
                    width = w - dp(6)
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
            paint()
            box.addView(grid)
            val name = uiInput("Название (например, Школа №5)", defName ?: "")
            box.addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            box.addView(row(uiOutline("Отмена", P.muted) { close() }, uiFill("Сохранить") {
                val p = Places.add(this, name.text.toString().trim().ifEmpty { chosen.label }, chosen, lat, lon)
                map.select(p.lat, p.lon, p)
                Engine.celebrate()
                Engine.say("Запомнил: ${p.title()}!", 4500L, 2)
                renderCard()
                close()
            }))
        }.show()
    }

    private fun confirmDelete(p: Place) {
        sheet { box, close ->
            box.addView(uiLbl("Удалить «${p.title()}»?", 19f, P.text, true))
            box.addView(row(uiOutline("Отмена", P.muted) { close() }, uiFill("Удалить", 0xFFE5484D.toInt()) {
                Places.remove(this, p.id)
                if (fromPlace?.id == p.id) fromPlace = null
                clearSel()
                close()
            }))
        }.show()
    }

    private fun placeRow(ic: Ic, title: String, sub: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(7))
            addView(iconTile(ic, P.accent, 38))
            val t = LinearLayout(this@MapActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            t.addView(uiLbl(title, 15f, P.text, true))
            if (sub.isNotEmpty()) t.addView(uiLbl(sub, 12f, P.muted))
            addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            setOnClickListener { onClick() }
        }

    private fun showPlaces() {
        val all = Places.all(this)
        if (all.isEmpty()) {
            Toast.makeText(this, "Мест пока нет. Долгий тап по карте — добавить.", Toast.LENGTH_LONG).show()
            return
        }
        sheet { box, close ->
            box.addView(uiLbl("Мои места", 20f, P.text, true))
            for (p in all) {
                box.addView(placeRow(p.type.ic, p.title(), "визитов: ${p.visits}") {
                    map.flyTo(p.lat, p.lon, 16.5)
                    map.select(p.lat, p.lon, p)
                    renderCard()
                    close()
                })
            }
        }.show()
    }

    // ---------- поиск мест ----------

    private fun showSearch() {
        sheet { box, close ->
            box.addView(uiLbl("Поиск на карте", 20f, P.text, true))
            box.addView(uiLbl("Название или категория. Нужен интернет.", 13f, P.muted))
            val input = uiInput("Например: Магнит, школа 5, аптека")
            box.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
            box.addView(uiFill("Найти", P.accent, Ic.SEARCH) {
                val q = input.text.toString().trim()
                if (q.isEmpty()) {
                    Toast.makeText(this, "Введи, что искать", Toast.LENGTH_SHORT).show()
                } else {
                    close()
                    runNameSearch(q)
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
            box.addView(uiLbl("Рядом с центром карты", 12f, P.muted).apply { setPadding(0, dp(14), 0, dp(4)) })
            val grid = GridLayout(this).apply { columnCount = 3 }
            val w = (resources.displayMetrics.widthPixels - dp(32) - dp(40)) / 3
            for (cat in SCat.values()) {
                if (cat == SCat.ANY) continue
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = round(withAlpha(P.muted, 0.1f), 14)
                    setPadding(0, dp(10), 0, dp(8))
                    setOnClickListener {
                        close()
                        runCategory(cat)
                    }
                }
                tile.addView(IconView(this, cat.ic, P.accent, 1f), LinearLayout.LayoutParams(dp(26), dp(26)))
                tile.addView(uiLbl(cat.label, 12f, P.text).apply { gravity = Gravity.CENTER })
                grid.addView(tile, GridLayout.LayoutParams().apply {
                    width = w - dp(6)
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
            box.addView(grid)
        }.show()
    }

    private fun searchBusy(txt: String) {
        resBar.removeAllViews()
        resBar.addView(uiLbl(txt, 14f, P.muted))
        resBar.visibility = View.VISIBLE
    }

    private fun runCategory(cat: SCat) {
        val lat = map.centerLat()
        val lon = map.centerLon()
        searchBusy("Ищу: ${cat.label.lowercase()}…")
        PlaceSearch.byCategory(cat, lat, lon) { res -> showResults(res, cat.label) }
    }

    private fun runNameSearch(q: String) {
        val lat = map.centerLat()
        val lon = map.centerLon()
        searchBusy("Ищу: $q…")
        PlaceSearch.byName(q, lat, lon) { res -> showResults(res, q) }
    }

    private fun showResults(res: List<Hit>?, what: String) {
        if (isFinishing) return
        if (res == null) {
            resBar.visibility = View.GONE
            Toast.makeText(this, "Не получилось: проверь интернет", Toast.LENGTH_LONG).show()
            return
        }
        if (res.isEmpty()) {
            resBar.visibility = View.GONE
            Toast.makeText(this, "Ничего не найдено. Сдвинь карту и попробуй ещё раз", Toast.LENGTH_LONG).show()
            return
        }
        curHit = null
        map.clearSelection()
        map.hits = res
        map.fitPoints(res.take(15))
        resBar.removeAllViews()
        resBar.addView(uiLbl("Найдено: ${res.size} · $what", 15f, P.text, true))
        resBar.addView(row(uiFill("Список", P.accent, Ic.LIST) { showHitList(res) }, uiOutline("Очистить", P.muted, Ic.CLOSE) { clearResults() }))
        resBar.visibility = View.VISIBLE
        renderCard()
    }

    private fun clearResults() {
        map.hits = emptyList()
        curHit = null
        map.clearSelection()
        resBar.visibility = View.GONE
        renderCard()
    }

    private fun showHitList(res: List<Hit>) {
        sheet { box, close ->
            box.addView(uiLbl("Найденные места", 20f, P.text, true))
            for (h in res) {
                box.addView(placeRow(h.cat.ic, h.name, Geo.fmtDist(h.dist)) {
                    curHit = h
                    map.selHit = h
                    map.flyTo(h.lat, h.lon, 17.0)
                    map.select(h.lat, h.lon, null)
                    renderCard()
                    close()
                })
            }
        }.show()
    }

    private fun pickFrom() {
        val all = Places.all(this)
        sheet { box, close ->
            box.addView(uiLbl("Откуда строим маршрут?", 20f, P.text, true))
            box.addView(placeRow(Ic.TARGET, "Я здесь", "по моему GPS") {
                fromPlace = null
                renderCard()
                close()
            })
            for (p in all) {
                box.addView(placeRow(p.type.ic, p.title(), "") {
                    fromPlace = p
                    renderCard()
                    close()
                })
            }
        }.show()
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
            map.autoResume = true
            if (from == null) {
                map.startFollow(17.0)
            } else {
                Nav.route?.let { map.fitRoute(it) }
            }
            renderCard()
        }
    }
}
