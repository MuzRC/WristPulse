package com.muzrc.wristpulse.viewmodel

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import com.muzrc.wristpulse.WristPulseApplication
import com.muzrc.wristpulse.ble.BleManager
import com.muzrc.wristpulse.ble.GloryFitProtocol
import com.muzrc.wristpulse.model.AppLanguage
import com.muzrc.wristpulse.model.AppThemeMode
import com.muzrc.wristpulse.model.BottomTab
import com.muzrc.wristpulse.model.HealthSnapshot
import com.muzrc.wristpulse.model.PermissionStatus
import com.muzrc.wristpulse.model.ScannedDevice
import com.muzrc.wristpulse.service.BleForegroundService
import com.muzrc.wristpulse.service.WatchNotificationListenerService
import com.muzrc.wristpulse.updater.ApkInstaller
import com.muzrc.wristpulse.updater.UpdateInfo
import com.muzrc.wristpulse.updater.UpdateManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class WristPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as WristPulseApplication
    private val prefs = app.appPreferences
    val bleManager: BleManager = app.bleManager
    val updateManager: UpdateManager = app.updateManager

    private val _selectedTab = MutableStateFlow(BottomTab.DASHBOARD)
    val selectedTab: StateFlow<BottomTab> = _selectedTab.asStateFlow()

    private val _language = MutableStateFlow(prefs.getLanguage())
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _themeMode = MutableStateFlow(prefs.getThemeMode())
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _dailyStepGoal = MutableStateFlow(prefs.getDailyStepGoal())
    val dailyStepGoal: StateFlow<Int> = _dailyStepGoal.asStateFlow()

    private val _targetMac = MutableStateFlow(prefs.getTargetMac())
    val targetMac: StateFlow<String> = _targetMac.asStateFlow()

    private val _targetName = MutableStateFlow(prefs.getTargetName())
    val targetName: StateFlow<String> = _targetName.asStateFlow()

    private val _keepAliveEnabled = MutableStateFlow(prefs.isKeepAliveEnabled())
    val keepAliveEnabled: StateFlow<Boolean> = _keepAliveEnabled.asStateFlow()

    private val _autoReconnectEnabled = MutableStateFlow(prefs.isAutoReconnectEnabled())
    val autoReconnectEnabled: StateFlow<Boolean> = _autoReconnectEnabled.asStateFlow()

    private val _autoSyncIntervalMinutes = MutableStateFlow(prefs.getAutoSyncIntervalMinutes())
    val autoSyncIntervalMinutes: StateFlow<Int> = _autoSyncIntervalMinutes.asStateFlow()

    private val _autoSyncTimeDailyEnabled = MutableStateFlow(prefs.isAutoSyncTimeDailyEnabled())
    val autoSyncTimeDailyEnabled: StateFlow<Boolean> = _autoSyncTimeDailyEnabled.asStateFlow()

    private val _remoteBroadcastEnabled = MutableStateFlow(prefs.isRemoteBroadcastEnabled())
    val remoteBroadcastEnabled: StateFlow<Boolean> = _remoteBroadcastEnabled.asStateFlow()

    private val _smartNotifEnabled = MutableStateFlow(prefs.isSmartNotifEnabled())
    val smartNotifEnabled: StateFlow<Boolean> = _smartNotifEnabled.asStateFlow()

    private val _whatsappKeywords = MutableStateFlow(prefs.getWhatsappKeywords())
    val whatsappKeywords: StateFlow<String> = _whatsappKeywords.asStateFlow()

    private val _phoneAlertsEnabled = MutableStateFlow(prefs.isPhoneAlertsEnabled())
    val phoneAlertsEnabled: StateFlow<Boolean> = _phoneAlertsEnabled.asStateFlow()

    private val _lowBatteryThreshold = MutableStateFlow(prefs.getLowBatteryThreshold())
    val lowBatteryThreshold: StateFlow<Int> = _lowBatteryThreshold.asStateFlow()

    private val _highTempThresholdC = MutableStateFlow(prefs.getHighTempThresholdC())
    val highTempThresholdC: StateFlow<Int> = _highTempThresholdC.asStateFlow()

    private val _notificationListenerGranted =
        MutableStateFlow(WatchNotificationListenerService.isAccessGranted(app))
    val notificationListenerGranted: StateFlow<Boolean> = _notificationListenerGranted.asStateFlow()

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

    fun setDailyStepGoal(goal: Int) {
        prefs.setDailyStepGoal(goal)
        _dailyStepGoal.value = prefs.getDailyStepGoal()
    }

    fun setKeepAliveEnabled(enabled: Boolean) {
        prefs.setKeepAliveEnabled(enabled)
        _keepAliveEnabled.value = enabled
        if (enabled) {
            if (bleManager.hasBlePermissions()) {
                BleForegroundService.start(app)
            }
        } else {
            bleManager.cancelPendingReconnect()
            BleForegroundService.stop(app)
        }
    }

    fun setAutoReconnectEnabled(enabled: Boolean) {
        prefs.setAutoReconnectEnabled(enabled)
        _autoReconnectEnabled.value = enabled
        if (!enabled) {
            bleManager.cancelPendingReconnect()
        }
    }

    fun setAutoSyncIntervalMinutes(minutes: Int) {
        prefs.setAutoSyncIntervalMinutes(minutes)
        _autoSyncIntervalMinutes.value = prefs.getAutoSyncIntervalMinutes()
        bleManager.refreshAutoSyncSchedule()
    }

    fun setAutoSyncTimeDailyEnabled(enabled: Boolean) {
        prefs.setAutoSyncTimeDailyEnabled(enabled)
        _autoSyncTimeDailyEnabled.value = enabled
    }

    fun setRemoteBroadcastEnabled(enabled: Boolean) {
        prefs.setRemoteBroadcastEnabled(enabled)
        _remoteBroadcastEnabled.value = enabled
    }

    fun setSmartNotifEnabled(enabled: Boolean) {
        prefs.setSmartNotifEnabled(enabled)
        _smartNotifEnabled.value = enabled
    }

    fun setWhatsappKeywords(keywords: String) {
        prefs.setWhatsappKeywords(keywords)
        _whatsappKeywords.value = keywords
    }

    fun setPhoneAlertsEnabled(enabled: Boolean) {
        prefs.setPhoneAlertsEnabled(enabled)
        _phoneAlertsEnabled.value = enabled
        if (enabled && bleManager.hasBlePermissions()) {
            BleForegroundService.start(app)
        }
    }

    fun setLowBatteryThreshold(percent: Int) {
        prefs.setLowBatteryThreshold(percent)
        _lowBatteryThreshold.value = prefs.getLowBatteryThreshold()
    }

    fun setHighTempThresholdC(tempC: Int) {
        prefs.setHighTempThresholdC(tempC)
        _highTempThresholdC.value = prefs.getHighTempThresholdC()
    }

    fun sendTestSmartAlert() {
        bleManager.dispatchSmartAlert(
            source = "WhatsApp",
            title = "WristPulse Ujian",
            body = "Notifikasi pintar aktif"
        )
    }

    fun getAllHealthHistoryForExport(): List<HealthSnapshot> {
        return bleManager.getAllHealthHistory()
    }

    fun selectScannedDevice(device: ScannedDevice) {
        prefs.setTargetMac(device.address)
        prefs.setTargetName(device.name)
        _targetMac.value = device.address
        _targetName.value = device.name
        bleManager.stopScan()
        connectTargetWatch()
    }

    fun connectTargetWatch() {
        refreshSystemStatus()
        if ((_keepAliveEnabled.value || _phoneAlertsEnabled.value) && bleManager.hasBlePermissions()) {
            BleForegroundService.start(app)
        }
        bleManager.connect(_targetMac.value)
    }

    fun disconnectWatch() {
        bleManager.disconnect()
        if (!_keepAliveEnabled.value && !_phoneAlertsEnabled.value) {
            BleForegroundService.stop(app)
        }
    }

    fun refreshReadings() {
        refreshSystemStatus()
        bleManager.refreshBatteryAndRssi()
    }

    fun syncHealthData() {
        refreshSystemStatus()
        bleManager.syncHealthData()
    }

    fun toggleScan() {
        refreshSystemStatus()
        if (bleManager.isScanning.value) {
            bleManager.stopScan()
        } else {
            bleManager.startScan()
        }
    }

    fun sendFindWatchCommand() {
        val packet = GloryFitProtocol.buildFindWatchPacket()
        bleManager.writeGloryFitCommand(packet, "TX FIND")
    }

    fun sendSyncTimeCommand() {
        val packet = GloryFitProtocol.buildSyncTimePacket()
        bleManager.writeGloryFitCommand(packet, "TX TIME")
    }

    fun sendRawHexCommand(hexInput: String): Boolean {
        val bytes = GloryFitProtocol.parseHexString(hexInput) ?: return false
        return bleManager.writeGloryFitCommand(bytes, "TX HEX")
    }

    fun checkForUpdates() {
        updateManager.checkForUpdates()
    }

    fun startApkDownload(info: UpdateInfo) {
        updateManager.startDownload(info)
    }

    fun cancelApkDownload() {
        updateManager.cancelDownload()
    }

    fun installApk(apkPath: String) {
        ApkInstaller.installApk(app, apkPath)
    }

    fun tryAutoInstallApk(apkPath: String) {
        ApkInstaller.tryAutoInstall(app, apkPath)
    }

    fun refreshSystemStatus() {
        _permissionStatus.value = checkPermissionsNow()
        _notificationListenerGranted.value = WatchNotificationListenerService.isAccessGranted(app)
        _isBluetoothEnabled.value = bleManager.isBluetoothEnabled()
        updateManager.refreshCachedApk()
    }

    private fun checkPermissionsNow(): PermissionStatus {
        val bleOk = bleManager.hasBlePermissions()
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val installOk = ApkInstaller.canInstallPackages(app)
        val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryExempt = pm?.isIgnoringBatteryOptimizations(app.packageName) == true

        return PermissionStatus(
            bleGranted = bleOk,
            notificationsGranted = notifOk,
            installPackagesGranted = installOk,
            batteryOptimizationIgnored = batteryExempt
        )
    }
}
