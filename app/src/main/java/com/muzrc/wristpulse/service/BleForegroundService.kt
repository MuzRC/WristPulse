package com.muzrc.wristpulse.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.muzrc.wristpulse.MainActivity
import com.muzrc.wristpulse.R
import com.muzrc.wristpulse.WristPulseApplication
import com.muzrc.wristpulse.model.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale

class BleForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    private var batteryReceiverRegistered = false
    private var lastLowBatAlertMs = 0L
    private var lastHighTempAlertMs = 0L

    private val phoneBatteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            val app = application as? WristPulseApplication ?: return
            val prefs = app.appPreferences
            if (!prefs.isPhoneAlertsEnabled()) return

            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)

            val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            val now = System.currentTimeMillis()

            if (level >= 0 && scale > 0) {
                val pct = (level * 100) / scale
                val lowLimit = prefs.getLowBatteryThreshold()
                if (!isCharging && pct <= lowLimit) {
                    if (now - lastLowBatAlertMs >= ALERT_COOLDOWN_MS) {
                        lastLowBatAlertMs = now
                        app.bleManager.dispatchSmartAlert(
                            source = "Phone",
                            title = "Bateri Telefon Rendah",
                            body = "Baki $pct% (had <= $lowLimit%)"
                        )
                    }
                } else if (pct >= lowLimit + 5) {
                    lastLowBatAlertMs = 0L
                }
            }

            if (tempTenths > 0) {
                val tempC = tempTenths / 10f
                val tempLimit = prefs.getHighTempThresholdC()
                if (tempC >= tempLimit) {
                    if (now - lastHighTempAlertMs >= ALERT_COOLDOWN_MS) {
                        lastHighTempAlertMs = now
                        val formattedTemp = String.format(Locale.US, "%.1f°C", tempC)
                        app.bleManager.dispatchSmartAlert(
                            source = "Phone",
                            title = "Suhu Telefon Tinggi",
                            body = "$formattedTemp (had >= ${tempLimit}°C)"
                        )
                    }
                } else if (tempC <= tempLimit - 2f) {
                    lastHighTempAlertMs = 0L
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        registerPhoneBatteryMonitor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val app = application as WristPulseApplication
        if (!app.bleManager.hasBlePermissions()) {
            stopSelf()
            return START_NOT_STICKY
        }

        val initialNotif = buildNotification(
            watchName = app.appPreferences.getTargetName(),
            state = app.bleManager.connectionState.value,
            battery = app.bleManager.batteryLevel.value
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    initialNotif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(NOTIFICATION_ID, initialNotif)
            }
        } catch (_: SecurityException) {
            stopSelf()
            return START_NOT_STICKY
        }

        startObservingWatchState(app)
        return START_STICKY
    }

    private fun registerPhoneBatteryMonitor() {
        if (batteryReceiverRegistered) return
        try {
            registerReceiver(phoneBatteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            batteryReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterPhoneBatteryMonitor() {
        if (!batteryReceiverRegistered) return
        try {
            unregisterReceiver(phoneBatteryReceiver)
        } catch (_: Exception) {
        }
        batteryReceiverRegistered = false
    }

    private fun startObservingWatchState(app: WristPulseApplication) {
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            combine(
                app.bleManager.connectionState,
                app.bleManager.batteryLevel
            ) { state, battery ->
                state to battery
            }.collect { (state, battery) ->
                val notif = buildNotification(
                    watchName = app.appPreferences.getTargetName(),
                    state = state,
                    battery = battery
                )
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.notify(NOTIFICATION_ID, notif)
            }
        }
    }

    private fun buildNotification(
        watchName: String,
        state: ConnectionState,
        battery: Int?
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, BleForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusText = when (state) {
            ConnectionState.CONNECTED -> {
                val batPart = battery?.let { " • Bateri $it%" } ?: ""
                "Bersambung$batPart"
            }
            ConnectionState.CONNECTING -> "Menyambung..."
            ConnectionState.DISCONNECTING -> "Memutuskan..."
            ConnectionState.DISCONNECTED -> "Sedia (Terputus)"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("WristPulse • $watchName")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "Henti Servis", stopPendingIntent)
            .build()
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "WristPulse BLE Connection",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Mengekalkan sambungan BLE jam di latar belakang."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        unregisterPhoneBatteryMonitor()
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "wristpulse_ble_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.muzrc.wristpulse.action.START_BLE_SERVICE"
        const val ACTION_STOP = "com.muzrc.wristpulse.action.STOP_BLE_SERVICE"
        private const val ALERT_COOLDOWN_MS = 15 * 60 * 1000L

        fun start(context: Context) {
            val intent = Intent(context, BleForegroundService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, BleForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
