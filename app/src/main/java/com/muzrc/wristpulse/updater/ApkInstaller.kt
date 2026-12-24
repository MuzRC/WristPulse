package com.muzrc.wristpulse.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.util.Collections

object ApkInstaller {

    private val autoTriggeredPaths: MutableSet<String> =
        Collections.synchronizedSet(mutableSetOf())

    @Volatile
    private var lastInstallLaunchMs: Long = 0L

    fun canInstallPackages(context: Context): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun isScreenInteractive(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isInteractive
    }

    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /**
     * One-shot auto-install trigger that avoids install loops and UI freezes.
     * Only launches when screen is ON and Unknown Apps permission is already granted.
     */
    fun tryAutoInstall(context: Context, apkPath: String): Boolean {
        val file = File(apkPath)
        if (!file.exists() || file.length() <= 0L) return false
        if (!canInstallPackages(context)) return false
        if (!isScreenInteractive(context)) return false
        if (!autoTriggeredPaths.add(apkPath)) return false

        val launched = installApk(context, apkPath)
        if (!launched) {
            autoTriggeredPaths.remove(apkPath)
        }
        return launched
    }

    fun resetAutoInstallGuard(apkPath: String) {
        autoTriggeredPaths.remove(apkPath)
    }

    fun installApk(context: Context, apkPath: String): Boolean {
        val file = File(apkPath)
        if (!file.exists() || file.length() <= 0L) return false

        if (!canInstallPackages(context)) {
            openInstallPermissionSettings(context)
            return false
        }

        val now = System.currentTimeMillis()
        if (now - lastInstallLaunchMs < 1_500L) {
            return true
        }
        lastInstallLaunchMs = now

        return try {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                context.startActivity(intent)
            } else {
                Handler(Looper.getMainLooper()).post {
                    try {
                        context.startActivity(intent)
                    } catch (_: Exception) {
                    }
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
