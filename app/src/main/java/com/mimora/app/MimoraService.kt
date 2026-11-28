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
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Живое сердце виджетов: пока экран включён, раз в ~0.09 с обновляет картинки,
 * слушает акселерометр (тряска), геолокацию (ушли от дома), заряд и музыку.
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

    private val tick = object : Runnable {
        override fun run() {
            if (!alive) return
            step()
            if (alive && screenOn) handler.postDelayed(this, Engine.STEP_MS)
        }
    }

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
        startLocation()
        if (screenOn) {
            registerSensor()
            handler.post(tick)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startFg()
        Engine.readBattery(this)
        return START_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("mimora", "Mimora", NotificationManager.IMPORTANCE_LOW)
        )
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n: Notification = NotificationCompat.Builder(this, "mimora")
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Mimora")
            .setContentText("Твои Mimora живут на рабочем столе")
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    private fun step() {
        // тяжёлые опросы среды — раз в секунду, а кадры анимации — каждые STEP_MS
        if (ticks % 11 == 0) {
            Engine.readBattery(this)
            Engine.env.music = try {
                getSystemService(AudioManager::class.java).isMusicActive
            } catch (_: Exception) {
                false
            }
            Engine.env.far = computeFar()
            Engine.env.online = try {
                getSystemService(ConnectivityManager::class.java).activeNetwork != null
            } catch (_: Exception) {
                true
            }
            Engine.env.headset = try {
                val am = getSystemService(AudioManager::class.java)
                am.isWiredHeadsetOn || am.isBluetoothA2dpOn
            } catch (_: Exception) {
                false
            }
        }
        ticks++
        if (ticks % 100 == 0 && Engine.widgetCount(this) == 0 && !Engine.appVisible) {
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

    // ---------- тряска ----------
    private fun registerSensor() {
        if (sensorOn) return
        val sm = getSystemService(SensorManager::class.java)
        sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        sm.getDefaultSensor(Sensor.TYPE_LIGHT)?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        sensorOn = true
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
        // наклон телефона (сглаженный) — питомцы съезжают и смотрят в сторону наклона
        Engine.env.tiltX += (x - Engine.env.tiltX) * 0.06f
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

    private fun startLocation() {
        if (!hasLocation()) return
        val lm = getSystemService(LocationManager::class.java)
        try {
            for (p in lm.getProviders(true)) {
                val l = lm.getLastKnownLocation(p)
                if (l != null && (lastLoc == null || l.time > lastLoc!!.time)) lastLoc = l
            }
        } catch (_: Exception) {
        }
        for (p in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
            try {
                if (lm.allProviders.contains(p)) {
                    lm.requestLocationUpdates(p, 60_000L, 20f, this, Looper.getMainLooper())
                }
            } catch (_: Exception) {
            }
        }
    }

    override fun onLocationChanged(location: Location) {
        lastLoc = location
    }

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        alive = false
        handler.removeCallbacksAndMessages(null)
        unregisterSensor()
        try {
            getSystemService(LocationManager::class.java).removeUpdates(this)
        } catch (_: Exception) {
        }
        try {
            unregisterReceiver(screenRx)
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
