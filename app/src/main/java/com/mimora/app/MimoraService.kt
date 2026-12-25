package com.mimora.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Живое сердце виджетов: пока экран включён, перерисовывает их ~7 раз в секунду,
 * слушает акселерометр (тряска), датчик света, геолокацию (туман войны, места, навигация),
 * заряд и музыку.
 */
class MimoraService : Service(), SensorEventListener, LocationListener {
    private val handler = Handler(Looper.getMainLooper())
    private var alive = true
    private var screenOn = true
    private var sensorOn = false
    private var lastLoc: Location? = null
    private var winStart = 0L
    private var hits = 0
    private var lastHit = 0L
    private var ticks = 0
    private var fastMode = false
    private var locStarted = false
    private var lastExploreSay = 0L
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val tick = object : Runnable {
        override fun run() {
            if (!alive) return
            step()
            if (alive && screenOn) handler.postDelayed(this, Engine.frameMs())
        }
    }

    private val navListener: () -> Unit = { applyLocationMode() }

    private val screenRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) {
                screenOn = false
                handler.removeCallbacks(tick)
                unregisterSensor()
            } else if (i.action == Intent.ACTION_SCREEN_ON) {
                screenOn = true
                registerSensor()
                handler.removeCallbacks(tick)
                handler.post(tick)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        screenOn = getSystemService(PowerManager::class.java).isInteractive
        ContextCompat.registerReceiver(
            this, screenRx,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        Engine.syncWorld(this)
        initTts()
        Engine.sayHook = { text, prio -> onSay(text, prio) }
        Nav.listeners.add(navListener)
        applyLocationMode()
        if (screenOn) {
            registerSensor()
            handler.post(tick)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startFg("Твои Mimora живут на рабочем столе")
        Engine.readBattery(this)
        applyLocationMode()
        return START_STICKY
    }

    // ---------- уведомление и голос ----------

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, "mimora")
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Mimora")
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun startFg(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("mimora", "Mimora", NotificationManager.IMPORTANCE_LOW)
        )
        val n = buildNotification(text)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    private fun initTts() {
        try {
            tts = TextToSpeech(this) { st ->
                if (st == TextToSpeech.SUCCESS) {
                    Voices.apply(this, tts)
                    ttsReady = true
                }
            }
        } catch (_: Exception) {
        }
    }

    /** Реплика Mimora: дублируем в уведомление (экран выключен) и, если включено, голосом. */
    private fun onSay(text: String, prio: Int) {
        if (prio < 2) return
        val clean = text.replace(" Тапни — поведу!", "")
        try {
            getSystemService(NotificationManager::class.java).notify(1, buildNotification(clean))
        } catch (_: Exception) {
        }
        if (ttsReady && Store.voice(this)) {
            try {
                Voices.apply(this, tts)
                tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "mimora")
            } catch (_: Exception) {
            }
        }
    }

    // ---------- кадр ----------

    private fun step() {
        Engine.readBattery(this)
        Engine.env.music = try {
            getSystemService(AudioManager::class.java).isMusicActive
        } catch (_: Exception) {
            false
        }
        Engine.env.far = computeFar()
        ticks++
        if (ticks % 40 == 0 && Engine.widgetCount(this) == 0 && !Engine.appVisible && !Nav.active) {
            alive = false
            stopSelf()
            return
        }
        Engine.tick(this)
    }

    private fun computeFar(): Boolean {
        val home = Store.home(this) ?: return false
        val l = lastLoc ?: return false
        val res = FloatArray(1)
        Location.distanceBetween(l.latitude, l.longitude, home.first, home.second, res)
        Engine.env.distance = res[0]
        return if (Engine.env.far) res[0] > Store.HOME_RADIUS_M * 0.8f else res[0] > Store.HOME_RADIUS_M
    }

    // ---------- сенсоры ----------

    private fun registerSensor() {
        if (sensorOn) return
        val sm = getSystemService(SensorManager::class.java)
        sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
            sensorOn = true
        }
        sm.getDefaultSensor(Sensor.TYPE_LIGHT)?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            sensorOn = true
        }
    }

    private fun unregisterSensor() {
        if (!sensorOn) return
        getSystemService(SensorManager::class.java).unregisterListener(this)
        sensorOn = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_LIGHT) {
            Engine.env.lux = e.values[0]
            return
        }
        val x = e.values[0]
        val y = e.values[1]
        val z = e.values[2]
        val mag = sqrt(x * x + y * y + z * z)
        if (abs(mag - SensorManager.GRAVITY_EARTH) > 11f) {
            val now = System.currentTimeMillis()
            if (now - lastHit < 120) return
            lastHit = now
            if (now - winStart > 1500) {
                winStart = now
                hits = 0
            }
            hits++
            if (hits >= 3) {
                Engine.env.sickUntil = now + 8000
                hits = 0
                winStart = 0
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // ---------- геолокация ----------

    private fun hasLocation(): Boolean =
        checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * Обычный режим — экономный (сеть + чужие GPS-фиксы).
     * При открытой карте или активном маршруте включаем GPS каждые пару секунд.
     */
    private fun applyLocationMode() {
        if (!hasLocation()) return
        val fast = Locator.wantFast()
        if (locStarted && fast == fastMode) return
        val lm = getSystemService(LocationManager::class.java)
        try {
            lm.removeUpdates(this)
        } catch (_: Exception) {
        }
        fastMode = fast
        locStarted = true
        if (lastLoc == null) {
            try {
                for (p in lm.getProviders(true)) {
                    val l = lm.getLastKnownLocation(p)
                    if (l != null && (lastLoc == null || l.time > lastLoc!!.time)) {
                        if (System.currentTimeMillis() - l.time < 10 * 60_000L) handleFix(l)
                    }
                }
            } catch (_: Exception) {
            }
        }
        val all = lm.allProviders
        fun req(p: String, t: Long, d: Float) {
            try {
                if (all.contains(p)) lm.requestLocationUpdates(p, t, d, this, Looper.getMainLooper())
            } catch (_: Exception) {
            }
        }
        if (fast) {
            req(LocationManager.GPS_PROVIDER, 2000L, 3f)
            req(LocationManager.NETWORK_PROVIDER, 5000L, 10f)
        } else {
            req(LocationManager.NETWORK_PROVIDER, 40_000L, 25f)
            req(LocationManager.PASSIVE_PROVIDER, 0L, 0f)
        }
    }

    override fun onLocationChanged(location: Location) {
        handleFix(location)
    }

    private fun handleFix(l: Location) {
        if (System.currentTimeMillis() - l.time > 10 * 60_000L) return
        Locator.update(l)
        lastLoc = l
        if (l.accuracy <= 80f) {
            val before = Fog.count
            val starsBefore = Fog.stars
            val n = Fog.reveal(this, l.latitude, l.longitude)
            Engine.env.cells = Fog.count
            Engine.env.stars = Fog.stars
            if (n > 0) onExplored(n, before, starsBefore)
        }
        try {
            PlaceBrain.onFix(this, l)
            Nav.onFix(this, l)
        } catch (_: Exception) {
        }
    }

    private fun onExplored(n: Int, before: Int, starsBefore: Int) {
        val now = System.currentTimeMillis()
        val total = Fog.count
        val marks = intArrayOf(40, 250, 1000, 3000)
        val texts = arrayOf(
            "Пройдено 40 клеток карты! У меня выросла антенна!",
            "250 клеток! Теперь у меня кепка!",
            "1000 клеток! Я король исследователей — корона!",
            "3000 клеток! Ты легенда прогулок!"
        )
        for (i in marks.indices) {
            if (before < marks[i] && total >= marks[i]) {
                Engine.say(texts[i], 8000L, 3)
                Engine.env.happyUntil = now + 6000L
                Engine.env.loveUntil = now + 3000L
                lastExploreSay = now
                return
            }
        }
        if (Fog.stars > starsBefore) {
            Engine.say("Ура, нашёл звёздочку! Звёзд: ${Shop.balance(this)}", 6000L, 2)
            Engine.env.happyUntil = now + 3500L
            lastExploreSay = now
            return
        }
        if (n >= 8 && now - lastExploreSay > 120_000L) {
            lastExploreSay = now
            Engine.say("Ого, новый район! Пройдено ${"%.1f".format(Fog.areaKm2()).replace('.', ',')} км²", 5000L, 2)
        }
    }

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        alive = false
        handler.removeCallbacksAndMessages(null)
        unregisterSensor()
        Nav.listeners.remove(navListener)
        Engine.sayHook = null
        try {
            getSystemService(LocationManager::class.java).removeUpdates(this)
        } catch (_: Exception) {
        }
        try {
            unregisterReceiver(screenRx)
        } catch (_: Exception) {
        }
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    companion object {
        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, MimoraService::class.java))
            } catch (_: Exception) {
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, MimoraService::class.java))
        }
    }
}
