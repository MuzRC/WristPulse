package com.muzrc.wristpulse.updater

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.muzrc.wristpulse.MainActivity
import com.muzrc.wristpulse.R
import com.muzrc.wristpulse.WristPulseApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

class ApkDownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as WristPulseApplication
        val updateManager = app.updateManager

        when (intent?.action) {
            ACTION_CANCEL -> {
                downloadJob?.cancel()
                updateManager.updateProgressState(UpdateState.Idle)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_DOWNLOAD -> {
                val url = intent.getStringExtra(EXTRA_URL).orEmpty()
                val versionName = intent.getStringExtra(EXTRA_VERSION).orEmpty()
                if (url.isBlank() || versionName.isBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                val initialNotif = buildProgressNotification(
                    versionName = versionName,
                    progress = 0,
                    indeterminate = true
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        initialNotif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(NOTIFICATION_ID, initialNotif)
                }

                startDownloadTask(updateManager, url, versionName)
            }
        }
        return START_NOT_STICKY
    }

    private fun startDownloadTask(
        updateManager: UpdateManager,
        downloadUrl: String,
        versionName: String
    ) {
        downloadJob?.cancel()
        downloadJob = serviceScope.launch {
            acquireWakeLock()
            val updatesDir = updateManager.getUpdatesDir()
            val tempFile = File(updatesDir, "WristPulse-v$versionName.apk.tmp")
            val finalFile = File(updatesDir, "WristPulse-v$versionName.apk")

            try {
                // Clean old APKs before downloading new version
                updatesDir.listFiles()?.forEach { old ->
                    if (old.isFile && old.name != finalFile.name) {
                        old.delete()
                    }
                }
                ApkInstaller.resetAutoInstallGuard(finalFile.absolutePath)

                updateManager.updateProgressState(
                    UpdateState.Downloading(
                        versionName = versionName,
                        progressPercent = 0,
                        downloadedBytes = 0L,
                        totalBytes = -1L
                    )
                )

                val conn = openConnectionFollowingRedirects(downloadUrl)
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        throw IllegalStateException("Muat turun gagal (HTTP $code)")
                    }

                    val totalBytes = conn.contentLengthLong
                    var downloadedBytes = 0L
                    var lastNotifiedPercent = -1
                    var lastUpdateMs = 0L

                    conn.inputStream.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (isActive) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloadedBytes += read

                                val now = System.currentTimeMillis()
                                val percent = if (totalBytes > 0L) {
                                    ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                } else {
                                    0
                                }

                                if (percent != lastNotifiedPercent && (now - lastUpdateMs >= 250L || percent == 100)) {
                                    lastNotifiedPercent = percent
                                    lastUpdateMs = now
                                    updateManager.updateProgressState(
                                        UpdateState.Downloading(
                                            versionName = versionName,
                                            progressPercent = percent,
                                            downloadedBytes = downloadedBytes,
                                            totalBytes = totalBytes
                                        )
                                    )
                                    notifyProgress(
                                        buildProgressNotification(
                                            versionName = versionName,
                                            progress = percent,
                                            indeterminate = totalBytes <= 0L
                                        )
                                    )
                                }
                            }
                            output.flush()
                        }
                    }

                    if (!isActive) {
                        tempFile.delete()
                        return@launch
                    }

                    if (finalFile.exists()) finalFile.delete()
                    if (!tempFile.renameTo(finalFile)) {
                        tempFile.copyTo(finalFile, overwrite = true)
                        tempFile.delete()
                    }

                    updateManager.updateProgressState(
                        UpdateState.ReadyToInstall(
                            versionName = versionName,
                            apkPath = finalFile.absolutePath
                        )
                    )

                    stopForeground(STOP_FOREGROUND_REMOVE)
                    notifyProgress(buildCompletedNotification(versionName, finalFile))

                    // Trigger safe one-shot auto-install immediately if screen is ON;
                    // if screen is OFF, MainActivity triggers it once user returns.
                    ApkInstaller.tryAutoInstall(applicationContext, finalFile.absolutePath)

                    stopSelf()
                } finally {
                    conn.disconnect()
                }
            } catch (_: CancellationException) {
                tempFile.delete()
                updateManager.updateProgressState(UpdateState.Idle)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            } catch (e: Exception) {
                tempFile.delete()
                updateManager.updateProgressState(
                    UpdateState.Error(e.message ?: "Muat turun APK gagal.")
                )
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            } finally {
                releaseWakeLock()
            }
        }
    }

    private fun openConnectionFollowingRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = startUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "WristPulse-Updater")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect URL kosong.")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Terlalu banyak redirect muat turun.")
    }

    private fun acquireWakeLock() {
        releaseWakeLock()
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "WristPulse::ApkDownloadWakeLock"
        ).apply {
            setReferenceCounted(false)
            acquire(30 * 60 * 1000L) // Safety timeout 30 min
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun buildProgressNotification(
        versionName: String,
        progress: Int,
        indeterminate: Boolean
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, ApkDownloadService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            11,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val text = if (indeterminate) {
            "Memulakan muat turun..."
        } else {
            "Muat turun $progress% (Kekal jalan walau skrin padam)"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("WristPulse v$versionName")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progress, indeterminate)
            .setContentIntent(contentIntent)
            .addAction(0, "Batal", cancelPendingIntent)
            .build()
    }

    private fun buildCompletedNotification(versionName: String, apkFile: File): Notification {
        val installIntent = try {
            val uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                apkFile
            )
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } catch (_: Exception) {
            Intent(this, MainActivity::class.java)
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            12,
            installIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("WristPulse v$versionName Sedia Dipasang")
            .setContentText("Tekan di sini atau buka WristPulse untuk pasang APK.")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun notifyProgress(notification: Notification) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "WristPulse App Updater",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Status muat turun kemaskini APK WristPulse."
        }
        manager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        downloadJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "wristpulse_updater_channel"
        const val NOTIFICATION_ID = 2002
        const val ACTION_DOWNLOAD = "com.muzrc.wristpulse.action.DOWNLOAD_APK"
        const val ACTION_CANCEL = "com.muzrc.wristpulse.action.CANCEL_APK"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_VERSION = "extra_version"

        fun startDownload(context: Context, downloadUrl: String, versionName: String) {
            val intent = Intent(context, ApkDownloadService::class.java).apply {
                action = ACTION_DOWNLOAD
                putExtra(EXTRA_URL, downloadUrl)
                putExtra(EXTRA_VERSION, versionName)
            }
            context.startForegroundService(intent)
        }

        fun cancelDownload(context: Context) {
            val intent = Intent(context, ApkDownloadService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }
}
