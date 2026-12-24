package com.muzrc.wristpulse

import android.app.Application
import com.muzrc.wristpulse.ble.BleManager
import com.muzrc.wristpulse.data.AppPreferences

class WristPulseApplication : Application() {

    lateinit var appPreferences: AppPreferences
        private set

    lateinit var bleManager: BleManager
        private set

    override fun onCreate() {
        super.onCreate()
        appPreferences = AppPreferences(this)
        bleManager = BleManager(this, appPreferences)
    }
}
