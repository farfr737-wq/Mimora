package com.mimora.app

import android.Manifest
import android.app.Activity
import android.content.res.ColorStateList
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged

/**
 * Главное меню: нижняя панель вкладок с нарисованными иконками.
 * Мои · Создать · Магазин · Карта · Доступ · Ещё.
 */
class MainActivity : Activity() {
    private lateinit var P: Pal
    private val bg get() = P.bg
    private val cardBg get() = P.card
    private val accent get() = P.accent
    private val textMain get() = P.text
    private val textMuted get() = P.muted
    private val good get() = P.good
    private val warn get() = P.warn
    private val line get() = P.line
    private val gold = 0xFFFFC107.toInt()
    private var giftTime: TextView? = null
    private val tickH = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            val y = NewYear.pending(this@MainActivity)
            val t = giftTime
            if (y != 0 && t != null) {
                val l = NewYear.left(y)
                if (l <= 0L) {
                    if (current == 0) fillMine()
                    return
                }
                t.text = NewYear.fmtLeft(l)
            }
            tickH.postDelayed(this, 1000)
        }
    }

    private fun giftCard(col: LinearLayout) {
        val y = NewYear.pending(this)
        if (y == 0) return
        val open = NewYear.unlocked(y)
        val c = card()
        c.background = round(cardBg, 18, gold)
        c.addView(cardHead(Ic.GIFT, if (open) "С Новым годом!" else "Подарок на Новый год", gold))
        if (open) {
            c.addView(uiLbl("Твой подарок готов: 3–5 эксклюзивных аксессуаров и 8–15 звёзд.", 13f, textMuted).apply { setPadding(0, dp(8), 0, dp(10)) })
            c.addView(uiFill("Открыть подарок", 0xFFE69100.toInt(), Ic.GIFT) { openGift(y) })
        } else {
            val t = uiLbl(NewYear.fmtLeft(NewYear.left(y)), 24f, gold, true).apply { setPadding(0, dp(8), 0, 0) }
            giftTime = t
            c.addView(t)
            c.addView(uiLbl("Откроется 1 января в 00:00. Внутри: 3–5 эксклюзивных аксессуаров и 8–15 звёзд.", 13f, textMuted).apply { setPadding(0, dp(4), 0, 0) })
            c.setOnLongClickListener {
                NewYear.show(this, NewYear.sample(), true) {}
                true
            }
        }
        col.addView(c, cardLp())
    }

    private fun openGift(y: Int) {
        if (NewYear.claimed(this, y)) return
        val r = NewYear.claim(this, y)
        NewYear.show(this, r, false) {
            refreshHeadPet()
            refreshStars()
            fill(current)
        }
    }
    private val red = 0xFFE5484D.toInt()

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private val tabIcons = arrayOf(Ic.BOT, Ic.SPARK, Ic.BAG, Ic.MAP, Ic.SHIELD, Ic.SLIDERS)
    private val names = arrayOf("Мои", "Создать", "Магазин", "Карта", "Доступ", "Ещё")
    private val subtitles = arrayOf(
        "Твои питомцы", "Новый Mimora", "Аксессуары и темы", "Карта и места", "Разрешения", "Голос, тема и копия"
    )
    private val N = 6
    private val tabPills = arrayOfNulls<FrameLayout>(6)
    private val tabIconViews = arrayOfNulls<IconView>(6)
    private val tabLabels = arrayOfNulls<TextView>(6)
    private val tabDots = arrayOfNulls<View>(6)
    private val cols = arrayOfNulls<LinearLayout>(6)
    private val pages = arrayOfNulls<ScrollView>(6)
    private var current = 0
    private lateinit var subtitle: TextView
    private lateinit var headPet: FrameLayout
    private lateinit var starHolder: FrameLayout

    private val bodies = intArrayOf(
        0xFF000000.toInt(), 0xFF1B2A41.toInt(), 0xFF3A1F4A.toInt(), 0xFF0B3D2E.toInt(),
        0xFFF2F2F2.toInt(), 0xFFFFC2D4.toInt(), 0xFF5A1A1A.toInt(), 0xFF0E4D55.toInt()
    )
    private val eyes = intArrayOf(
        0xFF00AAFF.toInt(), 0xFF30D158.toInt(), 0xFFFF9F0A.toInt(), 0xFFFF375F.toInt(),
        0xFFBF5AF2.toInt(), 0xFFFFD60A.toInt(), 0xFFFFFFFF.toInt(), 0xFF7CFFCB.toInt()
    )
    private var selBody = bodies[0]
    private var selEye = eyes[0]
    private var draftName = ""
    private var draftView: PetView? = null
    private var homeStatus: TextView? = null

    // апгрейдер
    private var shopMode = 0 // 0 — магазин, 1 — апгрейдер
    private var shopCat = "everyday" // категория магазина или "themes"
    private var catScroll = 0
    private var lastShopKey = ""
    private var upStake: String? = null
    private var upTarget: String? = null
    private var upSpinning = false
    private var upResult: Pair<Boolean, String>? = null

    private var tts: TextToSpeech? = null
    private var ttsOk = false

    // ---------- каркас ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        P = pal()
        window.statusBarColor = P.bg
        window.navigationBarColor = P.bar
        var flags = 0
        if (P.light) {
            flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (Build.VERSION.SDK_INT >= 26) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        window.decorView.systemUiVisibility = flags

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(10))
        }
        headPet = FrameLayout(this)
        head.addView(headPet, LinearLayout.LayoutParams(dp(46), dp(46)))
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        titles.addView(uiLbl("Mimora", 22f, textMain, true))
        subtitle = uiLbl("", 13f, textMuted)
        titles.addView(subtitle)
        head.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))
        starHolder = FrameLayout(this)
        head.addView(starHolder)
        root.addView(head)

        val content = FrameLayout(this)
        for (i in 0 until N) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(6), dp(16), dp(24))
            }
            cols[i] = col
            val sv = ScrollView(this).apply {
                addView(col)
                visibility = View.GONE
                isVerticalScrollBarEnabled = false
            }
            pages[i] = sv
            content.addView(sv, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        root.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(buildTabBar())
        setContentView(root)

        refreshHeadPet()
        selectTab(0)
    }

    override fun onResume() {
        super.onResume()
        Engine.appVisible = true
        Engine.readBattery(this)
        Engine.syncWorld(this)
        MimoraService.start(this)
        try {
            Bond.visit(this)
        } catch (_: Exception) {
        }
        refreshHeadPet()
        fill(current)
        paintTabs()
        tickH.removeCallbacks(ticker)
        tickH.post(ticker)
    }

    override fun onPause() {
        Engine.appVisible = false
        tickH.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onDestroy() {
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun refreshHeadPet() {
        headPet.removeAllViews()
        headPet.addView(PetView(this, Store.pets(this)[0]))
    }

    private fun refreshStars() {
        starHolder.removeAllViews()
        val c = chip("${Shop.balance(this)}", gold, Ic.STAR)
        c.setOnClickListener { selectTab(2) }
        starHolder.addView(c)
    }

    private fun buildTabBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(P.bar)
            setPadding(0, dp(6), 0, dp(6))
            elevation = dp(8).toFloat()
        }
        for (i in 0 until N) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener { selectTab(i) }
            }
            val pill = FrameLayout(this)
            val iv = IconView(this, tabIcons[i], textMuted, 0.8f)
            pill.addView(iv, FrameLayout.LayoutParams(dp(50), dp(30), Gravity.CENTER))
            val dot = View(this).apply {
                background = round(warn, 4)
                visibility = View.GONE
            }
            pill.addView(dot, FrameLayout.LayoutParams(dp(8), dp(8), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(1)
                rightMargin = dp(10)
            })
            cell.addView(pill, LinearLayout.LayoutParams(dp(54), dp(30)))
            val lb = TextView(this).apply {
                text = names[i]
                textSize = 10.5f
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, 0)
            }
            cell.addView(lb)
            tabPills[i] = pill
            tabIconViews[i] = iv
            tabLabels[i] = lb
            tabDots[i] = dot
            bar.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        return bar
    }

    private fun paintTabs() {
        val miss = missingCount()
        for (i in 0 until N) {
            val sel = i == current
            val col = if (sel) accent else textMuted
            tabPills[i]?.background = if (sel) round(withAlpha(accent, 0.18f), 15) else null
            tabIconViews[i]?.set(tabIcons[i], col)
            tabLabels[i]?.setTextColor(col)
            tabLabels[i]?.typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            tabDots[i]?.visibility = if (i == 4 && miss > 0) View.VISIBLE else View.GONE
        }
        subtitle.text = subtitles[current]
        refreshStars()
    }

    private fun selectTab(i: Int) {
        current = i
        for (j in 0 until N) pages[j]?.visibility = if (j == i) View.VISIBLE else View.GONE
        fill(i)
        paintTabs()
    }

    private fun fill(i: Int) {
        when (i) {
            0 -> fillMine()
            1 -> fillCreate()
            2 -> fillShop()
            3 -> fillMap()
            4 -> fillAccess()
            else -> fillMore()
        }
    }

    // ---------- строительные блоки ----------

    private fun card(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(cardBg, 18)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

    private fun cardLp(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(12) }

    private fun lpTop(top: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(top) }

    private fun sectionTitle(t: String): TextView =
        uiLbl(t, 13f, textMuted, true).apply { setPadding(dp(4), dp(10), 0, dp(6)) }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    /** Заголовок карточки: плитка с иконкой + название. */
    private fun cardHead(ic: Ic, title: String, tint: Int = accent, right: View? = null): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        r.addView(iconTile(ic, tint, 36))
        r.addView(uiLbl(title, 16f, textMain, true).apply { setPadding(dp(12), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (right != null) r.addView(right)
        return r
    }

    /** Ряд кнопок одинаковой ширины. */
    private fun hrow(vararg bs: View): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        for ((i, b) in bs.withIndex()) {
            r.addView(b, LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (i > 0) leftMargin = dp(8) })
        }
        return r
    }

    private fun placeRow(ic: Ic, title: String, sub: String, onClick: (() -> Unit)?): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(7))
            addView(iconTile(ic, accent, 38))
            val t = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            t.addView(uiLbl(title, 15f, textMain, true))
            if (sub.isNotEmpty()) t.addView(uiLbl(sub, 12f, textMuted))
            addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
            if (onClick != null) setOnClickListener { onClick() }
        }

    // ---------- вкладка 1: мои Mimora ----------

    private fun fillMine() {
        val col = cols[0] ?: return
        col.removeAllViews()
        giftTime = null
        giftCard(col)
        val pets = Store.pets(this)

        val hint = card()
        hint.addView(cardHead(Ic.BOT, "Как добавить виджет"))
        hint.addView(
            uiLbl(
                "Удерживай пустое место на рабочем столе → Виджеты → Mimora. " +
                    "Размеры: 1×1, 2×2, 3×3 и 2×4 (двое сразу).", 13f, textMuted
            ).apply { setPadding(0, dp(8), 0, 0) }
        )
        col.addView(hint, cardLp())

        val bond = card()
        bond.addView(cardHead(Ic.STAR, "Доверие", gold, chip(Bond.statusName(this), if (Bond.used(this)) good else textMuted, null)))
        val bbar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = (Bond.fraction(this@MainActivity) * 100).toInt()
            progressTintList = ColorStateList.valueOf(if (Bond.used(this@MainActivity)) good else accent)
            progressBackgroundTintList = ColorStateList.valueOf(line)
        }
        bond.addView(bbar, LinearLayout.LayoutParams(MATCH, dp(10)).apply { topMargin = dp(10) })
        bond.addView(
            uiLbl(
                if (Bond.used(this)) "Mimora привык к тебе: тапни по нему — он обрадуется, проведи пальцем — приятно погладишь."
                else "Mimora ещё присматривается и на тычки сердится. Гладь его (води пальцем по нему) и не тыкай слишком часто — " +
                    "так он привыкнет за 1–3 дня.", 13f, textMuted
            ).apply { setPadding(0, dp(8), 0, 0) }
        )
        col.addView(bond, cardLp())

        col.addView(sectionTitle("МОИ MIMORA · ${pets.size}"))
        for (p in pets) {
            val c = card()
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(PetView(this, p), LinearLayout.LayoutParams(dp(84), dp(84)))
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(uiLbl(p.name, 18f, textMain, true))
            val wear = p.acc.mapNotNull { Shop.find(it)?.name }
            info.addView(uiLbl(if (wear.isEmpty()) "без аксессуаров" else wear.joinToString(", "), 12f, textMuted))
            info.addView(uiLbl("нажми на него — разозлится", 12f, textMuted))
            top.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(14) })
            c.addView(top)
            c.addView(hrow(
                uiOutline("Цвета", accent, Ic.PALETTE) { editColors(p) },
                uiOutline("Одежда", accent, Ic.HANGER) { wardrobe(p) }
            ))
            c.addView(hrow(
                uiOutline("Имя", textMuted, Ic.EDIT) { rename(p) },
                if (pets.size > 1) uiOutline("Удалить", red, Ic.TRASH) {
                    Store.removePet(this, p.id)
                    refreshHeadPet()
                    fillMine()
                } else View(this)
            ))
            col.addView(c, cardLp())
        }
        col.addView(uiFill("Создать нового", accent, Ic.PLUS) { selectTab(1) }, lpTop(4))
    }

    private fun rename(p: Pet) {
        sheet { box, close ->
            box.addView(uiLbl("Новое имя", 20f, textMain, true))
            val et = uiInput("Имя", p.name)
            box.addView(et, lpTop(10))
            box.addView(hrow(uiOutline("Отмена", textMuted) { close() }, uiFill("Сохранить") {
                Store.updatePet(this, p.id, name = et.text.toString().trim())
                refreshHeadPet()
                fillMine()
                close()
            }))
        }.show()
    }

    private fun editColors(p: Pet) {
        var b = p.bodyColor
        var e = p.eyeColor
        sheet { box, close ->
            box.addView(uiLbl("Цвета: ${p.name}", 20f, textMain, true))
            val pv = PetView(this, p)
            box.addView(pv, LinearLayout.LayoutParams(dp(130), dp(130)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            box.addView(colorEditor({ b }, { e }, { b = it }, { e = it }) {
                pv.pet = Pet(p.id, p.name, b, e, p.acc)
            })
            box.addView(hrow(uiOutline("Отмена", textMuted) { close() }, uiFill("Сохранить") {
                Store.updatePet(this, p.id, body = b, eye = e)
                refreshHeadPet()
                fillMine()
                close()
            }))
        }.show()
    }

    private fun wardrobe(p0: Pet) {
        var cur = Store.pets(this).firstOrNull { it.id == p0.id } ?: p0
        sheet { box, close ->
            box.addView(uiLbl("Одежда: ${cur.name}", 20f, textMain, true))
            val pv = PetView(this, cur)
            box.addView(pv, LinearLayout.LayoutParams(dp(130), dp(130)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            box.addView(list)
            fun build() {
                list.removeAllViews()
                val owned = Shop.accs.filter { Shop.owns(this, it.id) }
                if (owned.isEmpty()) {
                    list.addView(uiLbl("Пока ничего нет. В магазине аксессуары стоят от 1 звезды.", 13f, textMuted))
                    list.addView(uiFill("В магазин", accent, Ic.BAG) {
                        close()
                        selectTab(2)
                    }, lpTop(10))
                    return
                }
                for (a in owned) {
                    val on = cur.acc.contains(a.id)
                    val r = placeRow(Ic.HANGER, a.name, if (on) "надето" else a.desc) {
                        val next = cur.acc.filter { Shop.find(it)?.slot != a.slot && it != a.id }.toMutableList()
                        if (!on) next.add(a.id)
                        Store.updatePet(this, cur.id, acc = next)
                        cur = Pet(cur.id, cur.name, cur.bodyColor, cur.eyeColor, next)
                        pv.pet = cur
                        build()
                    }
                    if (on) r.addView(chip("Надето", good, Ic.CHECK))
                    list.addView(r)
                }
            }
            build()
            box.addView(uiOutline("Готово", textMuted) {
                close()
                fillMine()
            }, lpTop(12))
        }.show()
    }

    // ---------- палитра цветов ----------

    private fun dotsRow(colors: IntArray, onPick: (Int) -> Unit): HorizontalScrollView {
        val sv = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(2))
        }
        for (c in colors) {
            val v = View(this)
            v.background = round(c, 18, line)
            v.setOnClickListener { onPick(c) }
            r.addView(v, LinearLayout.LayoutParams(dp(36), dp(36)).apply { rightMargin = dp(8) })
        }
        sv.addView(r)
        return sv
    }

    /** Выбор цвета тела и глаз: свободная палитра + быстрые заготовки. */
    private fun colorEditor(
        getB: () -> Int, getE: () -> Int, setB: (Int) -> Unit, setE: (Int) -> Unit, onChange: () -> Unit
    ): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        var target = 0
        val seg = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val segViews = ArrayList<TextView>()
        val presets = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var picker: ColorPickerView

        fun buildPresets() {
            presets.removeAllViews()
            presets.addView(dotsRow(if (target == 0) bodies else eyes) { c ->
                picker.setColor(c)
                if (target == 0) setB(c) else setE(c)
                onChange()
            })
        }

        fun paintSeg() {
            for ((i, t) in segViews.withIndex()) {
                val on = i == target
                t.background = round(if (on) withAlpha(accent, 0.2f) else withAlpha(textMuted, 0.1f), 12, if (on) accent else 0)
                t.setTextColor(if (on) accent else textMuted)
            }
        }

        picker = ColorPickerView(this, getB()) { c ->
            if (target == 0) setB(c) else setE(c)
            onChange()
        }
        for ((i, name) in listOf("Цвет тела", "Цвет глаз").withIndex()) {
            val t = TextView(this).apply {
                text = name
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener {
                    target = i
                    picker.setColor(if (i == 0) getB() else getE())
                    paintSeg()
                    buildPresets()
                }
            }
            segViews.add(t)
            seg.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (i > 0) leftMargin = dp(8) })
        }
        box.addView(seg)
        box.addView(picker, lpTop(10))
        box.addView(presets)
        paintSeg()
        buildPresets()
        return box
    }

    // ---------- вкладка 2: создать ----------

    private fun draftPet() = Pet("draft", "", selBody, selEye)

    private fun fillCreate() {
        val col = cols[1] ?: return
        col.removeAllViews()

        val top = card()
        val pv = PetView(this, draftPet())
        draftView = pv
        top.addView(pv, LinearLayout.LayoutParams(dp(150), dp(150)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        top.addView(uiLbl("Так он будет выглядеть в виджете. Нажми на него!", 12f, textMuted).apply {
            gravity = Gravity.CENTER
        })
        col.addView(top, cardLp())

        val nameCard = card()
        nameCard.addView(uiLbl("Имя", 14f, textMain, true))
        val et = uiInput("Например, Мимо", draftName)
        et.doAfterTextChanged { draftName = it?.toString() ?: "" }
        nameCard.addView(et, lpTop(6))
        col.addView(nameCard, cardLp())

        val colors = card()
        colors.addView(cardHead(Ic.PALETTE, "Цвета"))
        colors.addView(colorEditor({ selBody }, { selEye }, { selBody = it }, { selEye = it }) {
            draftView?.pet = draftPet()
        })
        col.addView(colors, cardLp())

        col.addView(uiOutline("Случайные цвета", accent, Ic.SPARK) {
            val h = FloatArray(3)
            h[0] = (Math.random() * 360).toFloat(); h[1] = 0.4f + Math.random().toFloat() * 0.6f; h[2] = 0.25f + Math.random().toFloat() * 0.75f
            selBody = Color.HSVToColor(h)
            h[0] = (h[0] + 120f + Math.random().toFloat() * 120f) % 360f; h[1] = 0.6f + Math.random().toFloat() * 0.4f; h[2] = 0.85f + Math.random().toFloat() * 0.15f
            selEye = Color.HSVToColor(h)
            fillCreate()
        }, lpTop(0))
        col.addView(uiFill("Создать Mimora", accent, Ic.PLUS) {
            val nm = draftName.trim().ifEmpty { "Mimo" }
            Store.addPet(this, nm, selBody, selEye)
            Engine.celebrate()
            draftName = ""
            toast("Новый Mimora создан!")
            selectTab(0)
        }, lpTop(10))
    }

    // ---------- вкладка 3: магазин ----------

    private fun starPrice(n: Int): LinearLayout = chip("$n", gold, Ic.STAR)

    private fun buyItem(id: String, price: Int, title: String, after: () -> Unit) {
        if (Shop.buy(this, id, price)) {
            Engine.celebrate()
            toast("Куплено: $title")
            after()
        } else {
            toast("Не хватает звёзд: нужно $price, у тебя ${Shop.balance(this)}")
        }
    }

    private fun choosePet(then: (Pet) -> Unit) {
        val pets = Store.pets(this)
        if (pets.size == 1) {
            then(pets[0])
            return
        }
        sheet { box, close ->
            box.addView(uiLbl("На кого надеть?", 20f, textMain, true))
            for (p in pets) {
                box.addView(placeRow(Ic.BOT, p.name, "") {
                    close()
                    then(p)
                })
            }
        }.show()
    }

    private fun swatch(t: Pal): FrameLayout {
        val f = FrameLayout(this)
        f.background = round(t.bg, 12, t.line)
        val bar = View(this).apply { background = round(t.card, 6) }
        f.addView(bar, FrameLayout.LayoutParams(dp(44), dp(16), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = dp(8) })
        val dot = View(this).apply { background = round(t.accent, 8) }
        f.addView(dot, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.START or Gravity.BOTTOM).apply {
            leftMargin = dp(10)
            bottomMargin = dp(7)
        })
        val dot2 = View(this).apply { background = round(withAlpha(t.text, 0.7f), 4) }
        f.addView(dot2, FrameLayout.LayoutParams(dp(24), dp(7), Gravity.END or Gravity.BOTTOM).apply {
            rightMargin = dp(10)
            bottomMargin = dp(12)
        })
        return f
    }

    private fun fillShop() {
        val col = cols[2] ?: return
        if (shopMode == 1 && upSpinning) return // колесо крутится — не трогаем экран
        // после покупки остаёмся на том же месте списка
        val sv = pages[2]
        val key = "$shopMode/$shopCat"
        val keep = key == lastShopKey
        val keepY = sv?.scrollY ?: 0
        lastShopKey = key
        if (keep && sv != null) {
            sv.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    sv.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    sv.scrollTo(0, keepY)
                }
            })
        }
        col.removeAllViews()
        val pets = Store.pets(this)
        val base = pets[0]

        col.addView(shopSwitch(), cardLp())
        if (shopMode == 1) {
            fillUpgrader(col, base)
            return
        }

        val bal = card()
        val bh = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bh.addView(iconTile(Ic.STAR, gold, 46))
        val bt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        bt.addView(uiLbl("${Shop.balance(this)} звёзд на счету", 20f, textMain, true))
        bt.addView(uiLbl("Найдено ${Fog.stars + Shop.bonus(this)} · потрачено ${Shop.spent(this)}", 12f, textMuted))
        bh.addView(bt)
        bal.addView(bh)
        bal.addView(
            uiLbl(
                "Звёзды появляются на карте рядом с тобой. Гуляй, подходи к ним и собирай.",
                13f, textMuted
            ).apply { setPadding(0, dp(10), 0, 0) }
        )
        col.addView(bal, cardLp())

        col.addView(catTabs(), cardLp())
        if (shopCat == "themes") shopThemes(col) else shopCategory(col, base, shopCat)
    }

    /** Полоса вкладок категорий: Повседневные · Милые · Смешные · Minecraft · Roblox · Средневековье · Темы. */
    private fun catTabs(): HorizontalScrollView {
        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val all = Shop.cats + ("themes" to "Темы")
        for ((id, title) in all) {
            val on = shopCat == id
            val b = uiLbl(title, 14f, if (on) Color.WHITE else textMuted, true).apply {
                setPadding(dp(14), dp(9), dp(14), dp(9))
                background = if (on) round(accent, 14) else round(cardBg, 14)
                setOnClickListener {
                    if (shopCat != id) {
                        catScroll = hs.scrollX
                        shopCat = id
                        fillShop()
                    }
                }
            }
            row.addView(b, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = dp(8) })
        }
        hs.addView(row)
        hs.post { hs.scrollTo(catScroll, 0) }
        return hs
    }

    private fun accCard(a: Acc, base: Pet): LinearLayout {
        val owned = Shop.owns(this, a.id)
        val c = card()
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        r.addView(PetView(this, Pet("shop", "", base.bodyColor, base.eyeColor, listOf(a.id))), LinearLayout.LayoutParams(dp(84), dp(84)))
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(uiLbl(a.name, 16f, textMain, true))
        info.addView(uiLbl(a.desc, 12f, textMuted))
        info.addView(if (owned) chip("Куплено", good, Ic.CHECK) else starPrice(a.price), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
        r.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(12) })
        c.addView(r)
        if (owned) {
            c.addView(uiOutline("Надеть", accent, Ic.HANGER) {
                choosePet { p ->
                    val next = p.acc.filter { Shop.find(it)?.slot != a.slot && it != a.id } + a.id
                    Store.updatePet(this, p.id, acc = next)
                    refreshHeadPet()
                    toast("${p.name}: надето — ${a.name}")
                }
            }, lpTop(10))
        } else {
            c.addView(uiFill("Купить за ${a.price}", accent, Ic.STAR) {
                buyItem(a.id, a.price, a.name) { fillShop(); refreshStars() }
            }, lpTop(10))
        }
        return c
    }

    private fun shopCategory(col: LinearLayout, base: Pet, cat: String) {
        val title = Shop.cats.firstOrNull { it.first == cat }?.second ?: ""
        val items = Shop.inCat(cat)
        col.addView(sectionTitle("${title.uppercase()} · ${items.size}"))
        for (a in items) col.addView(accCard(a, base), cardLp())
        col.addView(packCard(base, cat, title), cardLp())
    }

    /** Пак в конце категории: всё, что ещё не куплено, со скидкой 25%. */
    private fun packCard(base: Pet, cat: String, title: String): LinearLayout {
        val left = Shop.packLeft(this, cat)
        val c = card()
        c.addView(
            cardHead(Ic.BAG, "Пак «$title»", gold, chip("−${Shop.PACK_DISCOUNT}%", good, null))
        )
        if (left.isEmpty()) {
            c.addView(uiLbl("Все предметы этой категории уже у тебя.", 13f, textMuted).apply { setPadding(0, dp(8), 0, 0) })
            c.addView(chip("Весь пак собран", good, Ic.CHECK), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
            return c
        }
        c.addView(
            uiLbl(
                if (left.size == Shop.inCat(cat).size) "Все ${left.size} предметов категории разом, со скидкой."
                else "Всё, что осталось в категории (${left.size} шт.), со скидкой.", 13f, textMuted
            ).apply { setPadding(0, dp(8), 0, 0) }
        )
        val pv = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        for (a in left.take(5)) {
            pv.addView(PetView(this, Pet("shop", "", base.bodyColor, base.eyeColor, listOf(a.id))), LinearLayout.LayoutParams(0, dp(58), 1f))
        }
        c.addView(pv)
        val full = Shop.packFull(this, cat)
        val price = Shop.packPrice(this, cat)
        val pr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        pr.addView(starPrice(price))
        pr.addView(uiLbl("$full", 14f, textMuted).apply {
            paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
            setPadding(dp(10), 0, 0, 0)
        })
        c.addView(pr)
        c.addView(uiFill("Купить пак за $price", accent, Ic.STAR) {
            if (Shop.buyPack(this, cat)) {
                Engine.celebrate()
                toast("Куплен пак «$title»")
                fillShop(); refreshStars()
            } else {
                toast("Не хватает звёзд: нужно $price, у тебя ${Shop.balance(this)}")
            }
        }, lpTop(10))
        return c
    }

    private fun shopThemes(col: LinearLayout) {
        col.addView(sectionTitle("ТЕМЫ ОФОРМЛЕНИЯ"))
        val curId = P.id
        for (t in Themes.all) {
            val owned = t.price == 0 || Shop.owns(this, t.id)
            val c = card()
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            r.addView(swatch(t), LinearLayout.LayoutParams(dp(72), dp(52)))
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(uiLbl(t.name, 16f, textMain, true))
            info.addView(
                when {
                    t.id == curId -> chip("Выбрана", good, Ic.CHECK)
                    owned -> chip(if (t.price == 0) "Бесплатно" else "Куплено", textMuted, null)
                    else -> starPrice(t.price)
                },
                LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) }
            )
            r.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(14) })
            if (t.id != curId) {
                if (owned) {
                    r.addView(uiOutline("Применить", accent) {
                        Themes.set(this, t.id)
                        recreate()
                    })
                } else {
                    r.addView(uiFill("Купить", accent, Ic.STAR) {
                        buyItem(t.id, t.price, "тема «${t.name}»") {
                            Themes.set(this, t.id)
                            recreate()
                        }
                    })
                }
            }
            c.addView(r)
            col.addView(c, cardLp())
        }
    }

    // ---------- апгрейдер ----------

    /** Переключатель внутри магазина: Магазин | Апгрейдер. */
    private fun shopSwitch(): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = round(cardBg, 16)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        fun seg(title: String, mode: Int, ic: Ic) {
            val on = shopMode == mode
            val v = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = if (on) round(accent, 12) else round(Color.TRANSPARENT, 12)
                setOnClickListener {
                    if (shopMode != mode && !upSpinning) {
                        shopMode = mode
                        fillShop()
                    }
                }
            }
            val fg = if (on) Color.WHITE else textMuted
            v.addView(IconView(this, ic, fg, 1f), LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(7) })
            v.addView(uiLbl(title, 14f, fg, true))
            r.addView(v, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        seg("Магазин", 0, Ic.BAG)
        seg("Апгрейдер", 1, Ic.ROCKET)
        return r
    }

    private fun pickerRow(a: Acc, base: Pet, sub: String, enabled: Boolean, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(5))
            alpha = if (enabled) 1f else 0.38f
            addView(PetView(this@MainActivity, Pet("shop", "", base.bodyColor, base.eyeColor, listOf(a.id))), LinearLayout.LayoutParams(dp(62), dp(62)))
            val t = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            t.addView(uiLbl(a.name, 15f, textMain, true))
            t.addView(uiLbl(sub, 12f, textMuted))
            addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
            if (enabled) setOnClickListener { onClick() }
        }

    private fun pickStake(base: Pet) {
        val owned = Shop.accs.filter { Shop.owns(this, it.id) }.sortedBy { it.value }
        sheet { box, close ->
            box.addView(uiLbl("Что ставим?", 20f, textMain, true))
            if (owned.isEmpty()) {
                box.addView(uiLbl("У тебя пока нет аксессуаров. Купи что-нибудь в магазине.", 13f, textMuted))
            }
            for (a in owned) {
                val has = Upgrader.targets(this, a).isNotEmpty()
                box.addView(pickerRow(a, base, if (has) a.desc else "Не с чем апгрейдить", has) {
                    close()
                    upStake = a.id
                    val t = upTarget?.let { Shop.find(it) }
                    if (t == null || !Upgrader.targetOk(a, t) || Shop.owns(this, t.id)) upTarget = null
                    upResult = null
                    fillShop()
                })
            }
            box.addView(uiOutline("Отмена", textMuted) { close() }, lpTop(10))
        }.show()
    }

    private fun pickTarget(stake: Acc, base: Pet) {
        val list = Shop.accs.filter { !Shop.owns(this, it.id) }.sortedBy { it.value }
        sheet { box, close ->
            box.addView(uiLbl("Что хотим получить?", 20f, textMain, true))
            for (a in list) {
                val ok = Upgrader.targetOk(stake, a)
                val sub = if (ok) "Шанс: ${fmtChance(Upgrader.chance(stake, a))}" else "Не подходит для этой ставки"
                box.addView(pickerRow(a, base, sub, ok) {
                    close()
                    upTarget = a.id
                    upResult = null
                    fillShop()
                })
            }
            box.addView(uiOutline("Отмена", textMuted) { close() }, lpTop(10))
        }.show()
    }

    private fun fmtChance(c: Double): String =
        (if (c >= 10) "%.0f%%".format(c) else "%.1f%%".format(c)).replace('.', ',')

    private fun fillUpgrader(col: LinearLayout, base: Pet) {
        // уже не актуальные выборы сбрасываем
        if (upStake != null && (Shop.find(upStake!!) == null || !Shop.owns(this, upStake!!))) upStake = null
        if (upTarget != null && (Shop.find(upTarget!!) == null || Shop.owns(this, upTarget!!))) upTarget = null
        val stake = upStake?.let { Shop.find(it) }
        var target = upTarget?.let { Shop.find(it) }
        if (stake != null && target != null && !Upgrader.targetOk(stake, target)) {
            upTarget = null
            target = null
        }

        val intro = card()
        intro.addView(cardHead(Ic.ROCKET, "Апгрейдер"))
        intro.addView(
            uiLbl(
                "Поставь свой аксессуар и выбери, что хочешь получить. Повезёт — получишь новый предмет, а ставка останется у тебя. " +
                    "Не повезёт — ставка сгорит. Цель должна быть заметно ценнее ставки.", 13f, textMuted
            ).apply { setPadding(0, dp(8), 0, 0) }
        )
        col.addView(intro, cardLp())

        // ставка
        val sc = card()
        sc.addView(uiLbl("СТАВКА", 12f, textMuted, true))
        val sr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (stake != null) {
            sr.addView(PetView(this, Pet("shop", "", base.bodyColor, base.eyeColor, listOf(stake.id))), LinearLayout.LayoutParams(dp(70), dp(70)))
            val t = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            t.addView(uiLbl(stake.name, 16f, textMain, true))
            t.addView(uiLbl(stake.desc, 12f, textMuted))
            sr.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        } else {
            sr.addView(uiLbl("Ничего не выбрано", 14f, textMuted), LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        sc.addView(sr)
        sc.addView(uiOutline(if (stake == null) "Выбрать аксессуар" else "Сменить", accent, Ic.HANGER) { pickStake(base) }, lpTop(10))
        // быстрые проценты
        sc.addView(uiLbl("Подобрать цель по шансу", 12f, textMuted).apply { setPadding(0, dp(12), 0, dp(2)) })
        val pr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((i, pc) in intArrayOf(10, 25, 75).withIndex()) {
            val b = uiFill("$pc%", if (stake != null) accent else line) {
                val st = upStake?.let { Shop.find(it) }
                if (st == null) {
                    toast("Сначала выбери, что ставим")
                } else {
                    val pick = Upgrader.pickByPercent(this, st, pc)
                    if (pick == null) {
                        toast("Для «${st.name}» не нашлось подходящей цели")
                    } else {
                        upTarget = pick.id
                        upResult = null
                        fillShop()
                    }
                }
            }
            pr.addView(b, LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (i > 0) leftMargin = dp(8) })
        }
        sc.addView(pr)
        col.addView(sc, cardLp())

        // цель
        val tc = card()
        tc.addView(uiLbl("ХОЧУ ПОЛУЧИТЬ", 12f, textMuted, true))
        val tr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (target != null) {
            tr.addView(PetView(this, Pet("shop", "", base.bodyColor, base.eyeColor, listOf(target.id))), LinearLayout.LayoutParams(dp(70), dp(70)))
            val t = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            t.addView(uiLbl(target.name, 16f, textMain, true))
            t.addView(uiLbl(target.desc, 12f, textMuted))
            tr.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        } else {
            tr.addView(uiLbl("Ничего не выбрано", 14f, textMuted), LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        tc.addView(tr)
        tc.addView(uiOutline(if (target == null) "Выбрать цель" else "Сменить", accent, Ic.TARGET) {
            val st = upStake?.let { Shop.find(it) }
            if (st == null) toast("Сначала выбери, что ставим") else pickTarget(st, base)
        }, lpTop(10))
        col.addView(tc, cardLp())

        // колесо
        val wc = card()
        wc.gravity = Gravity.CENTER_HORIZONTAL
        val ready = stake != null && target != null
        val chance = if (ready) Upgrader.chance(stake!!, target!!) else 0.0
        val wheel = WheelView(this, good, red, if (P.light) 0xFF16202A.toInt() else 0xFF0B0F14.toInt(), Color.WHITE)
        wheel.setChance(if (ready) chance else 50.0)
        if (!ready) wheel.alpha = 0.45f
        wc.addView(wheel, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
        wc.addView(
            uiLbl(if (ready) "Шанс на успех: ${fmtChance(chance)}" else "Выбери ставку и цель", 15f, textMain, true)
                .apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP)
        )
        val res = upResult
        if (res != null) {
            wc.addView(
                chip(res.second, if (res.first) good else red, if (res.first) Ic.CHECK else Ic.CLOSE),
                LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8); gravity = Gravity.CENTER_HORIZONTAL }
            )
        }
        wc.addView(uiFill("Крутить колесо", if (ready) accent else line, Ic.ROCKET) {
            val st = upStake?.let { Shop.find(it) }
            val tg = upTarget?.let { Shop.find(it) }
            when {
                upSpinning -> {}
                st == null || tg == null -> toast("Выбери, что ставим и что хотим получить")
                !Shop.owns(this, st.id) || Shop.owns(this, tg.id) || !Upgrader.targetOk(st, tg) -> {
                    toast("Эта пара больше не подходит")
                    fillShop()
                }
                else -> {
                    val win = Upgrader.roll(Upgrader.chance(st, tg))
                    // итог сохраняем сразу, до анимации — выйти из приложения и «передумать» не получится
                    if (win) Shop.grant(this, tg.id) else Shop.take(this, st.id)
                    upSpinning = true
                    upResult = null
                    wheel.spin(win) {
                        upSpinning = false
                        if (win) {
                            upResult = true to "Победа! Получено: ${tg.name}"
                            upTarget = null
                            Engine.celebrate()
                        } else {
                            upResult = false to "Не повезло: ${st.name} потерян(а)"
                            upStake = null
                            upTarget = null
                        }
                        if (!isFinishing) {
                            refreshHeadPet()
                            fillShop()
                        }
                    }
                }
            }
        }, lpTop(12))
        col.addView(wc, cardLp())
    }

    // ---------- вкладка 4: карта ----------

    private fun homeText(): String {
        val h = Store.home(this)
        return if (h == null) "Дом не задан" else "Дом задан: %.5f, %.5f".format(h.first, h.second)
    }

    private fun fillMap() {
        val col = cols[3] ?: return
        col.removeAllViews()
        val places = Places.all(this)
        val cells = Fog.count

        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun stat(title: String, value: String) {
            val c = card()
            c.gravity = Gravity.CENTER_HORIZONTAL
            c.addView(uiLbl(value, 20f, accent, true).apply { gravity = Gravity.CENTER })
            c.addView(uiLbl(title, 11f, textMuted).apply { gravity = Gravity.CENTER })
            stats.addView(c, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(8) })
        }
        stat("ПРОЙДЕНО", "%.1f км²".format(Fog.areaKm2()).replace('.', ','))
        stat("ЗВЁЗД", "${Shop.balance(this)}")
        stat("МЕСТ", "${places.size}")
        col.addView(stats, cardLp())

        val marks = intArrayOf(40, 250, 1000, 3000)
        val levelNames = arrayOf("Новичок", "Следопыт · антенна", "Путешественник · кепка", "Король прогулок · корона", "Легенда")
        val passed = marks.count { cells >= it }
        val lv = card()
        lv.addView(uiLbl("Уровень исследователя", 14f, textMuted, true))
        lv.addView(uiLbl(levelNames[passed], 18f, textMain, true))
        val next = marks.firstOrNull { it > cells }
        val prev = marks.lastOrNull { it <= cells } ?: 0
        val pct = if (next == null) 100 else ((cells - prev) * 100 / (next - prev)).coerceIn(0, 100)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = pct
            progressTintList = ColorStateList.valueOf(accent)
            progressBackgroundTintList = ColorStateList.valueOf(line)
        }
        lv.addView(bar, LinearLayout.LayoutParams(MATCH, dp(10)).apply { topMargin = dp(8) })
        lv.addView(
            uiLbl(
                if (next == null) "Пройдено клеток: $cells — максимум!" else "Клеток: $cells из $next до следующего уровня",
                12f, textMuted
            ).apply { setPadding(0, dp(6), 0, 0) }
        )
        col.addView(lv, cardLp())

        col.addView(uiFill("Открыть карту", accent, Ic.MAP) {
            startActivity(Intent(this, MapActivity::class.java))
        }, lpTop(0))

        col.addView(sectionTitle("ДОМ"))
        val home = card()
        home.addView(cardHead(Ic.HOME, "Дом"))
        homeStatus = uiLbl(homeText(), 14f, textMain).apply { setPadding(0, dp(8), 0, 0) }
        home.addView(homeStatus)
        home.addView(
            uiLbl("Уйдёшь дальше ${Store.HOME_RADIUS_M.toInt()} м — Mimora достанут карту.", 12f, textMuted)
        )
        home.addView(uiFill("Задать дом здесь", accent, Ic.PIN) { setHomeHere() }, lpTop(10))
        home.addView(uiOutline("Забыть дом", textMuted) {
            Store.clearHome(this)
            Engine.env.far = false
            homeStatus?.text = homeText()
        }, lpTop(8))
        col.addView(home, cardLp())

        col.addView(sectionTitle("МОИ МЕСТА"))
        val pl = card()
        if (places.isEmpty()) {
            pl.addView(uiLbl("Пока пусто. На карте долгий тап по открытой области — сохранить школу, магазин, ТЦ…", 13f, textMuted))
        } else {
            for (p in places) pl.addView(placeRow(p.type.ic, p.title(), "визитов: ${p.visits}", null))
        }
        col.addView(pl, cardLp())
    }

    // ---------- вкладка 5: доступ ----------

    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private fun notifOk() = Build.VERSION.SDK_INT < 33 || has("android.permission.POST_NOTIFICATIONS")
    private fun fineOk() = has(Manifest.permission.ACCESS_FINE_LOCATION)
    private fun bgOk() = Build.VERSION.SDK_INT < 29 || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    private fun battOk() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
    private fun missingCount() = listOf(notifOk(), fineOk(), bgOk(), battOk()).count { !it }

    private fun openAppSettings() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
        }
    }

    private fun permCard(ic: Ic, title: String, desc: String, ok: Boolean, action: String, onClick: () -> Unit): LinearLayout {
        val c = card()
        c.addView(
            cardHead(ic, title, if (ok) good else warn, if (ok) chip("Включено", good, Ic.CHECK) else chip("Выключено", warn, Ic.WARN))
        )
        c.addView(uiLbl(desc, 13f, textMuted).apply { setPadding(0, dp(8), 0, 0) })
        if (!ok) c.addView(uiFill(action, warn, null, onClick), lpTop(10))
        return c
    }

    private fun fillAccess() {
        val col = cols[4] ?: return
        col.removeAllViews()
        val miss = missingCount()

        val sum = card()
        sum.addView(cardHead(if (miss == 0) Ic.CHECK else Ic.WARN, if (miss == 0) "Всё включено" else "Нужно включить: $miss", if (miss == 0) good else warn))
        sum.addView(
            uiLbl(
                if (miss == 0) "Mimora работают на полную: реагируют на дом, места и карту, не засыпают в фоне."
                else "Без этих разрешений часть реакций, карта и маршруты работают хуже.", 13f, textMuted
            ).apply { setPadding(0, dp(8), 0, 0) }
        )
        col.addView(sum, cardLp())

        col.addView(
            permCard(
                Ic.BELL, "Уведомления", "Нужны, чтобы сервис Mimora жил в фоне и показывал подсказки маршрута, когда экран выключен.",
                notifOk(), "Разрешить"
            ) {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 3)
                else openAppSettings()
            }, cardLp()
        )
        col.addView(
            permCard(
                Ic.PIN, "Точная геолокация", "Дом, места, звёзды рядом, поиск и маршруты. Без неё Mimora не знают, где ты.",
                fineOk(), "Разрешить"
            ) {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1)
            }, cardLp()
        )
        col.addView(
            permCard(
                Ic.GLOBE, "Геолокация «Всегда»", "Чтобы карта открывалась и Mimora реагировали на дорогу, даже когда приложение закрыто. " +
                    "В настройках выбери: Разрешения → Геопозиция → Всегда.",
                bgOk(), if (Build.VERSION.SDK_INT >= 30) "Открыть настройки" else "Разрешить"
            ) {
                if (!fineOk()) {
                    toast("Сначала разреши точную геолокацию")
                } else if (Build.VERSION.SDK_INT >= 30) {
                    openAppSettings()
                } else if (Build.VERSION.SDK_INT == 29) {
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
                }
            }, cardLp()
        )
        col.addView(
            permCard(
                Ic.BATTERY, "Не усыплять в фоне", "Иначе телефон может остановить Mimora в фоне, и анимации застынут.",
                battOk(), "Разрешить"
            ) {
                try {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                } catch (_: Exception) {
                    try {
                        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    } catch (_: Exception) {
                    }
                }
            }, cardLp()
        )

        val more = card()
        more.addView(cardHead(Ic.ROCKET, "Автозапуск (Xiaomi, Huawei, Samsung)"))
        more.addView(
            uiLbl(
                "Эти оболочки сами убивают фоновые приложения. В настройках приложения включи автозапуск " +
                    "и поставь батарею «Без ограничений».", 13f, textMuted
            ).apply { setPadding(0, dp(8), 0, 0) }
        )
        more.addView(uiOutline("Открыть настройки приложения", accent) { openAppSettings() }, lpTop(10))
        col.addView(more, cardLp())
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        MimoraService.start(this)
        Nav.notifyChange()
        fill(current)
        paintTabs()
    }

    // ---------- вкладка 6: ещё ----------

    private fun withTts(run: (TextToSpeech) -> Unit) {
        val t = tts
        if (t != null) {
            if (ttsOk) run(t)
            return
        }
        try {
            tts = TextToSpeech(this) { st ->
                if (st == TextToSpeech.SUCCESS) {
                    ttsOk = true
                    tts?.let { run(it) }
                } else {
                    toast("Голосовой движок телефона недоступен")
                }
            }
        } catch (_: Exception) {
            toast("Голосовой движок телефона недоступен")
        }
    }

    private fun sampleVoice() {
        withTts { t ->
            Voices.apply(this, t)
            t.speak("Привет! Я ${Store.pets(this)[0].name}. Идём гулять?", TextToSpeech.QUEUE_FLUSH, null, "sample")
        }
    }

    private fun pickSystemVoice() {
        withTts { t ->
            val list = try {
                t.voices?.filter { it.locale.language == "ru" }?.sortedBy { it.name } ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            if (list.isEmpty()) {
                toast("Русские голоса не найдены. Добавь их в настройках голосового ввода телефона.")
                return@withTts
            }
            sheet { box, close ->
                box.addView(uiLbl("Голос телефона", 20f, textMain, true))
                box.addView(uiLbl("Высота и скорость берутся из выбранного характера.", 13f, textMuted))
                box.addView(placeRow(Ic.MIC, "По умолчанию", "голос, выбранный в системе") {
                    Voices.setSys(this, "")
                    close()
                    fillMore()
                })
                for ((i, v) in list.withIndex()) {
                    box.addView(placeRow(Ic.MIC, "Голос ${i + 1}", v.name) {
                        Voices.setSys(this, v.name)
                        close()
                        fillMore()
                        sampleVoice()
                    })
                }
            }.show()
        }
    }

    private fun fillMore() {
        val col = cols[5] ?: return
        col.removeAllViews()

        // голос
        val voice = card()
        val sw = Switch(this).apply {
            isChecked = Store.voice(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Store.setVoice(this@MainActivity, v) }
        }
        voice.addView(cardHead(Ic.SOUND, "Голос Mimora", accent, sw))
        voice.addView(uiLbl("Озвучивает повороты на маршруте и реплики. Выбери характер голоса:", 13f, textMuted).apply {
            setPadding(0, dp(8), 0, dp(4))
        })
        val cur = Voices.cur(this)
        val chips = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val cr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (v in Voices.all) {
            val on = v.id == cur.id
            cr.addView(TextView(this).apply {
                text = v.name
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (on) Color.WHITE else textMain)
                background = round(if (on) accent else withAlpha(textMuted, 0.14f), 20)
                setPadding(dp(16), dp(9), dp(16), dp(9))
                setOnClickListener {
                    Voices.setProfile(this@MainActivity, v.id)
                    fillMore()
                    sampleVoice()
                }
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = dp(8) })
        }
        chips.addView(cr)
        voice.addView(chips)
        voice.addView(hrow(
            uiOutline("Послушать", accent, Ic.SOUND) { sampleVoice() },
            uiOutline("Голос телефона", accent, Ic.MIC) { pickSystemVoice() }
        ))
        col.addView(voice, cardLp())

        // тема
        val th = card()
        th.addView(cardHead(Ic.PALETTE, "Тема"))
        val tr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        for (t in Themes.all) {
            if (!(t.price == 0 || Shop.owns(this, t.id))) continue
            val on = t.id == P.id
            val sv = swatch(t)
            sv.setOnClickListener {
                Themes.set(this, t.id)
                recreate()
            }
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            cell.addView(sv, LinearLayout.LayoutParams(dp(64), dp(46)))
            cell.addView(uiLbl(t.name, 11f, if (on) accent else textMuted, on))
            tr.addView(cell, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = dp(12) })
        }
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        hs.addView(tr)
        th.addView(hs)
        th.addView(uiOutline("Ещё темы в магазине", accent, Ic.BAG) { selectTab(2) }, lpTop(8))
        col.addView(th, cardLp())

        // копия
        val backup = card()
        backup.addView(cardHead(Ic.DOWNLOAD, "Резервная копия"))
        backup.addView(
            uiLbl(
                "Сохрани Mimora, места, дом, звёзды, покупки и открытую карту в файл — и восстанови после переустановки.", 13f, textMuted
            ).apply { setPadding(0, dp(8), 0, 0) }
        )
        backup.addView(uiFill("Сохранить копию в файл", accent, Ic.DOWNLOAD) {
            startActivityForResult(
                Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                    putExtra(Intent.EXTRA_TITLE, "mimora-backup.json")
                },
                21
            )
        }, lpTop(10))
        backup.addView(uiOutline("Восстановить из файла", accent, Ic.UPLOAD) {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                },
                22
            )
        }, lpTop(8))
        col.addView(backup, cardLp())

        val help = card()
        help.addView(cardHead(Ic.BOOK, "Справка"))
        help.addView(
            uiLbl(
                "Нажатия на виджет:\n" +
                    "• 1 тап — Mimora злится\n" +
                    "• 3 быстрых — хихикает\n" +
                    "• 7 быстрых — танцует\n" +
                    "• 12 быстрых — радужный режим\n\n" +
                    "Реакции: заряд, зарядка, ночь, тряска, жара, свет, музыка, ходьба, дом и места, маршрут.\n\n" +
                    "Звёзды прячутся на карте в каждой ~50-й клетке. Трать их в магазине: аксессуары — 1–2 звезды, темы — 3.",
                13f, textMuted
            ).apply { setPadding(0, dp(8), 0, 0) }
        )
        col.addView(help, cardLp())

        val ver = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (_: Exception) {
            ""
        }
        col.addView(uiLbl("Mimora $ver", 12f, textMuted).apply { gravity = Gravity.CENTER })
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            if (requestCode == 21) {
                contentResolver.openOutputStream(uri)?.use { it.write(Backup.export(this).toByteArray()) }
                toast("Копия сохранена")
            } else if (requestCode == 22) {
                val txt = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                if (Backup.restore(this, txt)) {
                    refreshHeadPet()
                    toast("Восстановлено!")
                    recreate()
                } else {
                    toast("Это не копия Mimora")
                }
            }
        } catch (_: Exception) {
            toast("Не получилось прочитать или записать файл")
        }
    }

    // ---------- точка дома ----------

    private fun saveHome(loc: Location) {
        Store.setHome(this, loc.latitude, loc.longitude)
        Engine.env.far = false
        homeStatus?.text = homeText()
        toast("Дом задан!")
    }

    private fun setHomeHere() {
        if (!fineOk()) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1)
            toast("Разреши геолокацию и нажми ещё раз")
            return
        }
        val lm = getSystemService(LocationManager::class.java)
        var best: Location? = null
        for (p in lm.getProviders(true)) {
            try {
                val l = lm.getLastKnownLocation(p)
                if (l != null && System.currentTimeMillis() - l.time < 5 * 60_000L &&
                    (best == null || l.accuracy < best.accuracy)
                ) best = l
            } catch (_: SecurityException) {
            }
        }
        if (best != null) {
            saveHome(best)
            return
        }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                lm.removeUpdates(this)
                saveHome(location)
            }

            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        var started = false
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (lm.isProviderEnabled(p)) {
                    lm.requestLocationUpdates(p, 0L, 0f, listener, mainLooper)
                    started = true
                }
            } catch (_: Exception) {
            }
        }
        toast(if (started) "Ищу позицию…" else "Включи геолокацию на телефоне")
    }
}
