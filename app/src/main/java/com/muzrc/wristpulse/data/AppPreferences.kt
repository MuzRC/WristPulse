package com.muzrc.wristpulse.data

import android.content.Context
import com.muzrc.wristpulse.ble.BleConstants
import com.muzrc.wristpulse.model.AppLanguage
import com.muzrc.wristpulse.model.AppThemeMode

class AppPreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLanguage(): AppLanguage {
        val code = prefs.getString(KEY_LANGUAGE, AppLanguage.BM.code)
        return AppLanguage.entries.firstOrNull { it.code == code } ?: AppLanguage.BM
    }

    fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
    }

    fun getThemeMode(): AppThemeMode {
        val code = prefs.getString(KEY_THEME, AppThemeMode.DARK.code)
        return AppThemeMode.entries.firstOrNull { it.code == code } ?: AppThemeMode.DARK
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.code).apply()
    }

    fun getTargetMac(): String {
        return prefs.getString(KEY_TARGET_MAC, BleConstants.DEFAULT_WATCH_MAC)
            ?: BleConstants.DEFAULT_WATCH_MAC
    }

    fun setTargetMac(mac: String) {
        prefs.edit().putString(KEY_TARGET_MAC, mac.uppercase().trim()).apply()
    }

    fun getTargetName(): String {
        return prefs.getString(KEY_TARGET_NAME, BleConstants.DEFAULT_WATCH_NAME)
            ?: BleConstants.DEFAULT_WATCH_NAME
    }

    fun setTargetName(name: String) {
        prefs.edit().putString(KEY_TARGET_NAME, name.trim()).apply()
    }

    fun isKeepAliveEnabled(): Boolean {
        return prefs.getBoolean(KEY_KEEP_ALIVE, true)
    }

    fun setKeepAliveEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_ALIVE, enabled).apply()
    }

    fun isRemoteBroadcastEnabled(): Boolean {
        return prefs.getBoolean(KEY_REMOTE_BROADCAST, false)
    }

    fun setRemoteBroadcastEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REMOTE_BROADCAST, enabled).apply()
    }

    // Phase 4B: Smart Notifications & Phone Alerts
    fun isSmartNotifEnabled(): Boolean {
        return prefs.getBoolean(KEY_SMART_NOTIF_ENABLED, false)
    }

    fun setSmartNotifEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SMART_NOTIF_ENABLED, enabled).apply()
    }

    fun getWhatsappKeywords(): String {
        return prefs.getString(KEY_WHATSAPP_KEYWORDS, "") ?: ""
    }

    fun setWhatsappKeywords(keywords: String) {
        prefs.edit().putString(KEY_WHATSAPP_KEYWORDS, keywords.trim()).apply()
    }

    fun isPhoneAlertsEnabled(): Boolean {
        return prefs.getBoolean(KEY_PHONE_ALERTS_ENABLED, false)
    }

    fun setPhoneAlertsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PHONE_ALERTS_ENABLED, enabled).apply()
    }

    fun getLowBatteryThreshold(): Int {
        return prefs.getInt(KEY_LOW_BATTERY_THRESHOLD, 20).coerceIn(5, 50)
    }

    fun setLowBatteryThreshold(percent: Int) {
        prefs.edit().putInt(KEY_LOW_BATTERY_THRESHOLD, percent.coerceIn(5, 50)).apply()
    }

    fun getHighTempThresholdC(): Int {
        return prefs.getInt(KEY_HIGH_TEMP_THRESHOLD_C, 42).coerceIn(35, 55)
    }

    fun setHighTempThresholdC(tempC: Int) {
        prefs.edit().putInt(KEY_HIGH_TEMP_THRESHOLD_C, tempC.coerceIn(35, 55)).apply()
    }

    // Phase 5: Daily Automation (Auto-Reconnect, Periodic Auto-Sync, Daily Auto-Time)
    fun isAutoReconnectEnabled(): Boolean {
        return prefs.getBoolean(KEY_AUTO_RECONNECT, true)
    }

    fun setAutoReconnectEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_RECONNECT, enabled).apply()
    }

    fun getAutoSyncIntervalMinutes(): Int {
        val value = prefs.getInt(KEY_AUTO_SYNC_INTERVAL_MIN, 60)
        return if (value in listOf(0, 30, 60, 120)) value else 60
    }

    fun setAutoSyncIntervalMinutes(minutes: Int) {
        val valid = if (minutes in listOf(0, 30, 60, 120)) minutes else 0
        prefs.edit().putInt(KEY_AUTO_SYNC_INTERVAL_MIN, valid).apply()
    }

    fun isAutoSyncTimeDailyEnabled(): Boolean {
        return prefs.getBoolean(KEY_AUTO_SYNC_TIME_DAILY, true)
    }

    fun setAutoSyncTimeDailyEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SYNC_TIME_DAILY, enabled).apply()
    }

    fun getLastAutoTimeSyncDate(): String {
        return prefs.getString(KEY_LAST_AUTO_TIME_SYNC_DATE, "") ?: ""
    }

    fun setLastAutoTimeSyncDate(dateKey: String) {
        prefs.edit().putString(KEY_LAST_AUTO_TIME_SYNC_DATE, dateKey).apply()
    }

    // Phase 6: Daily Step Goal
    fun getDailyStepGoal(): Int {
        return prefs.getInt(KEY_DAILY_STEP_GOAL, 8_000).coerceIn(1_000, 50_000)
    }

    fun setDailyStepGoal(goal: Int) {
        prefs.edit().putInt(KEY_DAILY_STEP_GOAL, goal.coerceIn(1_000, 50_000)).apply()
    }

    companion object {
        private const val PREFS_NAME = "wristpulse_prefs"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_TARGET_MAC = "target_mac"
        private const val KEY_TARGET_NAME = "target_name"
        private const val KEY_KEEP_ALIVE = "keep_alive_service"
        private const val KEY_REMOTE_BROADCAST = "remote_broadcast_enabled"
        private const val KEY_SMART_NOTIF_ENABLED = "smart_notif_enabled"
        private const val KEY_WHATSAPP_KEYWORDS = "whatsapp_keywords"
        private const val KEY_PHONE_ALERTS_ENABLED = "phone_alerts_enabled"
        private const val KEY_LOW_BATTERY_THRESHOLD = "low_battery_threshold"
        private const val KEY_HIGH_TEMP_THRESHOLD_C = "high_temp_threshold_c"
        private const val KEY_AUTO_RECONNECT = "auto_reconnect_enabled"
        private const val KEY_AUTO_SYNC_INTERVAL_MIN = "auto_sync_interval_min"
        private const val KEY_AUTO_SYNC_TIME_DAILY = "auto_sync_time_daily"
        private const val KEY_LAST_AUTO_TIME_SYNC_DATE = "last_auto_time_sync_date"
        private const val KEY_DAILY_STEP_GOAL = "daily_step_goal"
    }
}
