package com.muzrc.wristpulse.viewmodel

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import com.muzrc.wristpulse.ble.BleManager
import com.muzrc.wristpulse.data.AppPreferences
import com.muzrc.wristpulse.model.AppLanguage
import com.muzrc.wristpulse.model.AppThemeMode
import com.muzrc.wristpulse.model.BottomTab
import com.muzrc.wristpulse.model.PermissionStatus
import com.muzrc.wristpulse.model.ScannedDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class WristPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = AppPreferences(application)
    val bleManager = BleManager(application)

    private val _selectedTab = MutableStateFlow(BottomTab.DASHBOARD)
    val selectedTab: StateFlow<BottomTab> = _selectedTab.asStateFlow()

    private val _language = MutableStateFlow(prefs.getLanguage())
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _themeMode = MutableStateFlow(prefs.getThemeMode())
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _targetMac = MutableStateFlow(prefs.getTargetMac())
    val targetMac: StateFlow<String> = _targetMac.asStateFlow()

    private val _targetName = MutableStateFlow(prefs.getTargetName())
    val targetName: StateFlow<String> = _targetName.asStateFlow()

    private val _permissionStatus = MutableStateFlow(checkPermissionsNow())
    val permissionStatus: StateFlow<PermissionStatus> = _permissionStatus.asStateFlow()

    private val _isBluetoothEnabled = MutableStateFlow(bleManager.isBluetoothEnabled())
    val isBluetoothEnabled: StateFlow<Boolean> = _isBluetoothEnabled.asStateFlow()

    fun selectTab(tab: BottomTab) {
        _selectedTab.value = tab
    }

    fun setLanguage(language: AppLanguage) {
        prefs.setLanguage(language)
        _language.value = language
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.setThemeMode(mode)
        _themeMode.value = mode
    }

    fun selectScannedDevice(device: ScannedDevice) {
        prefs.setTargetMac(device.address)
        prefs.setTargetName(device.name)
        _targetMac.value = device.address
        _targetName.value = device.name
        bleManager.stopScan()
        bleManager.connect(device.address)
    }

    fun connectTargetWatch() {
        refreshSystemStatus()
        bleManager.connect(_targetMac.value)
    }

    fun disconnectWatch() {
        bleManager.disconnect()
    }

    fun refreshReadings() {
        refreshSystemStatus()
        bleManager.refreshBatteryAndRssi()
    }

    fun toggleScan() {
        refreshSystemStatus()
        if (bleManager.isScanning.value) {
            bleManager.stopScan()
        } else {
            bleManager.startScan()
        }
    }

    fun refreshSystemStatus() {
        _permissionStatus.value = checkPermissionsNow()
        _isBluetoothEnabled.value = bleManager.isBluetoothEnabled()
    }

    private fun checkPermissionsNow(): PermissionStatus {
        val ctx = getApplication<Application>()
        val bleOk = bleManager.hasBlePermissions()
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val installOk = ctx.packageManager.canRequestPackageInstalls()
        return PermissionStatus(
            bleGranted = bleOk,
            notificationsGranted = notifOk,
            installPackagesGranted = installOk
        )
    }

    override fun onCleared() {
        super.onCleared()
        bleManager.release()
    }
}
