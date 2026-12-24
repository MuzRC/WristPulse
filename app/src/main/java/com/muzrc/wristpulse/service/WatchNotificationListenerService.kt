package com.muzrc.wristpulse.service

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.muzrc.wristpulse.WristPulseApplication

class WatchNotificationListenerService : NotificationListenerService() {

    private var lastAlertSignature: String = ""
    private var lastAlertTimeMs: Long = 0L

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg !in SUPPORTED_WHATSAPP_PACKAGES) return

        val app = application as? WristPulseApplication ?: return
        val prefs = app.appPreferences
        if (!prefs.isSmartNotifEnabled()) return

        val notification = sbn.notification ?: return
        val flags = notification.flags
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val body = if (bigText.isNotBlank()) bigText else normalText

        if (title.isBlank() && body.isBlank()) return

        // Keyword filter: if user entered keywords, require at least one match (case-insensitive)
        val rawKeywords = prefs.getWhatsappKeywords()
        if (rawKeywords.isNotBlank()) {
            val keywords = rawKeywords
                .split(",", "\n", ";")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (keywords.isNotEmpty()) {
                val combined = "$title $body".lowercase()
                val matched = keywords.any { kw -> combined.contains(kw.lowercase()) }
                if (!matched) return
            }
        }

        // Deduplicate rapid duplicate WhatsApp summary/update posts within 4 seconds
        val now = System.currentTimeMillis()
        val signature = "$pkg|$title|$body"
        if (signature == lastAlertSignature && (now - lastAlertTimeMs) < 4_000L) {
            return
        }
        lastAlertSignature = signature
        lastAlertTimeMs = now

        app.bleManager.dispatchSmartAlert(
            source = "WhatsApp",
            title = title.ifBlank { "WhatsApp" },
            body = body
        )
    }

    companion object {
        private val SUPPORTED_WHATSAPP_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b"
        )

        fun isAccessGranted(context: Context): Boolean {
            val enabledListeners = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            return enabledListeners.contains(context.packageName)
        }

        fun openAccessSettings(context: Context) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
