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

    companion object {
        private const val PREFS_NAME = "wristpulse_prefs"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_TARGET_MAC = "target_mac"
        private const val KEY_TARGET_NAME = "target_name"
    }
}
