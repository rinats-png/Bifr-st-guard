package de.security.sentinelguard

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.service.quicksettings.TileService
import kotlin.math.sqrt

class GuardService : Service(), SensorEventListener {
    private lateinit var guard: Guard
    private lateinit var sensors: SensorManager
    private val handler = Handler(Looper.getMainLooper())
    private var detector = Motion()
    private var gyro = 0f
    private var gyroTime = -1L
    private var lastLock: Long? = null
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) VaultSession.closeAll()
            if (guard.usbMode == UsbMode.LOCKED) guard.applyUsb(intent.action == Intent.ACTION_SCREEN_OFF)
        }
    }
    private val tick = object : Runnable {
        override fun run() {
            if (guard.usbMode == UsbMode.LOCKED) guard.applyUsb()
            handler.postDelayed(this, 1000)
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onCreate() {
        super.onCreate()
        guard = Guard(this)
        sensors = getSystemService(SensorManager::class.java)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_USER_UNLOCKED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(screen, filter)
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        foreground()
        if (!guard.motionWanted && guard.usbMode != UsbMode.LOCKED) {
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        sensors.unregisterListener(this)
        detector = Motion(guard.thresholds, guard.snatch, guard.fall)
        acceleration = null
        rotation = null
        gyro = 0f
        gyroTime = -1L
        motionStatus = "Aus"
        if (guard.motionWanted) {
            val accelerometer = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            motionStatus = when {
                !guard.admin || !guard.secure -> "Administrator oder sichere Displaysperre fehlt"
                accelerometer == null || !sensors.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME) ->
                    "Beschleunigungssensor fehlt oder konnte nicht gestartet werden"
                else -> {
                    sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let {
                        sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
                    }
                    "Warte auf Messwerte"
                }
            }
        }
        guard.applyUsb()
        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = event.values
        val magnitude = sqrt(x * x + y * y + z * z)
        if (!magnitude.isFinite()) return
        val time = event.timestamp / 1_000_000L
        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            gyro = magnitude
            gyroTime = time
            rotation = magnitude
            return
        }
        if (!guard.motionWanted) return
        acceleration = magnitude
        motionStatus = "Empfängt Messwerte"
        val incident = detector.sample(magnitude, time, gyro, gyroTime) ?: return
        val now = SystemClock.elapsedRealtime()
        if (lastLock?.let { now - it < 3000 } == true || guard.locked) return
        lastLock = now
        runCatching { guard.lock(if (incident == Incident.FALL) "Sturz erkannt" else "Entreißen erkannt") }
            .onFailure { motionStatus = "Sperre fehlgeschlagen"; guard.log("Bewegungssperre fehlgeschlagen") }
    }

    private fun foreground() {
        val channel = "sentinel_guard"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "Bifröst Guard Schutzdienst", NotificationManager.IMPORTANCE_LOW)
        )
        val pending = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, channel).setContentTitle("Bifröst Guard")
            .setContentText("Schutzdienst läuft. Status in der App prüfen.")
            .setSmallIcon(R.drawable.shield).setOngoing(true).setContentIntent(pending).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (guard.usbMode == UsbMode.LOCKED) guard.applyUsb(forceBlock = true)
        sensors.unregisterListener(this)
        unregisterReceiver(screen)
        running = false
        acceleration = null
        rotation = null
        motionStatus = "Dienst beendet"
        super.onDestroy()
    }
    override fun onBind(intent: Intent): IBinder? = null
    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    companion object {
        @Volatile var running = false
            private set
        @Volatile var motionStatus = "Aus"
            private set
        @Volatile var acceleration: Float? = null
            private set
        @Volatile var rotation: Float? = null
            private set

        fun sync(context: Context) {
            val guard = Guard(context)
            val intent = Intent(context, GuardService::class.java)
            if (!guard.motionWanted && guard.usbMode != UsbMode.LOCKED) {
                context.stopService(intent)
                return
            }
            runCatching { context.startForegroundService(intent) }.onFailure {
                motionStatus = "Start fehlgeschlagen. App öffnen und erneut starten."
                guard.log("Schutzdienst: ${it.javaClass.simpleName}")
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) return
        Guard(context).applyUsb()
        GuardService.sync(context)
    }
}

class SentinelDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) = Guard(context).log("Geräteadministrator aktiviert")

    override fun onDisabled(context: Context, intent: Intent) {
        val guard = Guard(context)
        guard.prefs.edit().putString("usbStatus", "Android-Verwaltung entfernt. USB-Zustand am Gerät prüfen.")
            .putString("usb", UsbMode.OFF.name).putBoolean("motion", false).apply()
        guard.log("Geräteadministrator entfernt")
        GuardService.sync(context)
    }

    override fun onPasswordFailed(context: Context, intent: Intent, user: UserHandle) {
        if (user != Process.myUserHandle()) return
        val guard = Guard(context)
        val attempts = guard.failed ?: return
        guard.log("Android meldet $attempts fehlgeschlagene Anmeldeversuche")
        if (attempts >= 3 && guard.pinLock) runCatching { guard.lock("PIN-Fehlversuche") }
            .onFailure { guard.log("PIN-Sperre fehlgeschlagen") }
    }
}

class LockTile : TileService() {
    override fun onClick() {
        val guard = Guard(this)
        runCatching { guard.lock("Schnelleinstellungen") }
            .onFailure { guard.log("Sofortsperre über Kachel nicht verfügbar") }
    }
}
