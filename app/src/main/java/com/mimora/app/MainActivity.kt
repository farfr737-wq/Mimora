package com.mimora.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val bodies = intArrayOf(
        0xFF000000.toInt(), 0xFF1B2A41.toInt(), 0xFF3A1F4A.toInt(),
        0xFF0B3D2E.toInt(), 0xFFF2F2F2.toInt(), 0xFFFFC2D4.toInt()
    )
    private val eyes = intArrayOf(
        0xFF00AAFF.toInt(), 0xFF30D158.toInt(), 0xFFFF9F0A.toInt(), 0xFFFF375F.toInt(),
        0xFFBF5AF2.toInt(), 0xFFFFD60A.toInt(), 0xFFFFFFFF.toInt()
    )
    private var selBody = bodies[0]
    private var selEye = eyes[0]

    private lateinit var petsBox: LinearLayout
    private lateinit var homeStatus: TextView
    private lateinit var previewBox: FrameLayout
    private lateinit var nameEdit: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(28), dp(18), dp(40))
        }
        setContentView(ScrollView(this).apply { addView(root) })

        root.addView(tv("Mimora", 32f, true))
        root.addView(
            tv(
                "Маленькие боты живут на рабочем столе. Добавь виджет: долгое нажатие на рабочем столе → " +
                    "Виджеты → Mimora (1×1, 2×2, 3×3 или 2×4 на двоих).", 14f, false, 0xFFA9B6C3.toInt()
            )
        )

        root.addView(section("Мои Mimora"))
        petsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(petsBox)
        refreshPets()

        root.addView(section("Создать нового"))
        nameEdit = EditText(this).apply {
            hint = "Имя"
            setSingleLine()
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF6B7885.toInt())
        }
        root.addView(nameEdit)
        root.addView(tv("Цвет тела", 13f, false, 0xFFA9B6C3.toInt()))
        root.addView(swatchRow(bodies, { selBody }, { selBody = it }))
        root.addView(tv("Цвет глаз", 13f, false, 0xFFA9B6C3.toInt()))
        root.addView(swatchRow(eyes, { selEye }, { selEye = it }))
        previewBox = FrameLayout(this)
        root.addView(previewBox, LinearLayout.LayoutParams(dp(110), dp(110)).apply { topMargin = dp(10) })
        updatePreview()
        root.addView(btn("Создать Mimora") {
            val name = nameEdit.text.toString().trim().ifEmpty { "Mimo" }
            Store.addPet(this, name, selBody, selEye)
            Engine.celebrate()
            nameEdit.setText("")
            refreshPets()
            Toast.makeText(this, "Новый Mimora создан!", Toast.LENGTH_SHORT).show()
        })

        root.addView(section("Дом"))
        homeStatus = tv(homeText(), 14f)
        root.addView(homeStatus)
        root.addView(tv("Если уйти от дома дальше ${Store.HOME_RADIUS_M.toInt()} м, Mimora достанут карту.", 13f, false, 0xFFA9B6C3.toInt()))
        root.addView(btn("Задать дом здесь") { setHomeHere() })
        root.addView(btn("Забыть дом") {
            Store.clearHome(this)
            Engine.env.far = false
            homeStatus.text = homeText()
        })

        root.addView(section("Карта и места"))
        root.addView(
            tv(
                "Карта закрыта туманом и открывается там, где ты гуляешь. Сохраняй школу, магазин, ТЦ " +
                    "и стройте маршруты: Mimora подскажет «теперь налево».", 13f, false, 0xFFA9B6C3.toInt()
            )
        )
        root.addView(btn("Открыть карту") { startActivity(Intent(this, MapActivity::class.java)) })
        root.addView(
            android.widget.CheckBox(this).apply {
                text = "Озвучивать подсказки маршрута"
                setTextColor(0xFFE6EDF3.toInt())
                isChecked = Store.voice(this@MainActivity)
                setOnCheckedChangeListener { _, v -> Store.setVoice(this@MainActivity, v) }
            }
        )

        root.addView(section("Разрешения"))
        root.addView(btn("Геолокация") {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1)
        })
        root.addView(btn("Геолокация «Всегда» (чтобы реагировали вдали от дома)") {
            if (Build.VERSION.SDK_INT >= 29) {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
            }
        })
        root.addView(btn("Не усыплять в фоне (батарея)") {
            val pm = getSystemService(PowerManager::class.java)
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                try {
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                    )
                } catch (_: Exception) {
                }
            } else {
                Toast.makeText(this, "Уже разрешено", Toast.LENGTH_SHORT).show()
            }
        })

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 3)
        }
    }

    override fun onResume() {
        super.onResume()
        Engine.appVisible = true
        Engine.readBattery(this)
        Engine.syncWorld(this)
        MimoraService.start(this)
    }

    override fun onPause() {
        Engine.appVisible = false
        super.onPause()
    }

    private fun section(title: String): TextView =
        tv(title, 20f, true).apply { setPadding(0, dp(26), 0, dp(6)) }

    private fun homeText(): String {
        val h = Store.home(this)
        return if (h == null) "Дом не задан" else "Дом: %.5f, %.5f".format(h.first, h.second)
    }

    private fun refreshPets() {
        petsBox.removeAllViews()
        val pets = Store.pets(this)
        for (p in pets) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(PetView(this, p), LinearLayout.LayoutParams(dp(96), dp(96)))
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            col.addView(tv(p.name, 18f, true))
            col.addView(tv("нажми на него, чтобы разозлить", 12f, false, 0xFF8B98A5.toInt()))
            if (pets.size > 1) {
                col.addView(btn("Удалить") {
                    Store.removePet(this, p.id)
                    refreshPets()
                })
            }
            row.addView(col)
            petsBox.addView(row)
        }
    }

    private fun updatePreview() {
        previewBox.removeAllViews()
        previewBox.addView(PetView(this, Pet("draft", "", selBody, selEye)))
    }

    private fun swatchRow(colors: IntArray, get: () -> Int, set: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val views = ArrayList<View>()
        fun paint() {
            colors.forEachIndexed { i, col ->
                views[i].background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(col)
                    setStroke(dp(3), if (col == get()) Color.WHITE else 0xFF3A4450.toInt())
                }
            }
        }
        colors.forEach { col ->
            val v = View(this)
            v.layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { setMargins(0, 0, dp(10), 0) }
            v.setOnClickListener {
                set(col)
                paint()
                updatePreview()
            }
            views.add(v)
            row.addView(v)
        }
        paint()
        return row
    }

    // ---------- точка дома ----------
    private fun hasFine() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun saveHome(loc: Location) {
        Store.setHome(this, loc.latitude, loc.longitude)
        Engine.env.far = false
        homeStatus.text = homeText()
        Toast.makeText(this, "Дом задан!", Toast.LENGTH_SHORT).show()
    }

    private fun setHomeHere() {
        if (!hasFine()) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1)
            Toast.makeText(this, "Разреши геолокацию и нажми ещё раз", Toast.LENGTH_LONG).show()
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
        Toast.makeText(
            this,
            if (started) "Ищу позицию…" else "Включи геолокацию на телефоне",
            Toast.LENGTH_LONG
        ).show()
    }
}
