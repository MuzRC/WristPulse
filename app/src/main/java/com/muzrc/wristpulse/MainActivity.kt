package com.muzrc.wristpulse

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muzrc.wristpulse.i18n.StringsProvider
import com.muzrc.wristpulse.model.BottomTab
import com.muzrc.wristpulse.model.ConnectionState
import com.muzrc.wristpulse.service.WatchNotificationListenerService
import com.muzrc.wristpulse.ui.screens.BleLabScreen
import com.muzrc.wristpulse.ui.screens.ControlScreen
import com.muzrc.wristpulse.ui.screens.DashboardScreen
import com.muzrc.wristpulse.ui.screens.SettingsScreen
import com.muzrc.wristpulse.ui.theme.EmeraldPrimary
import com.muzrc.wristpulse.ui.theme.ErrorRed
import com.muzrc.wristpulse.ui.theme.WarningAmber
import com.muzrc.wristpulse.ui.theme.WristPulseTheme
import com.muzrc.wristpulse.updater.ApkInstaller
import com.muzrc.wristpulse.updater.UpdateState
import com.muzrc.wristpulse.viewmodel.WristPulseViewModel
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val viewModel: WristPulseViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WristPulseApp(
                viewModel = viewModel,
                onOpenInstallSettings = { ApkInstaller.openInstallPermissionSettings(this) },
                onOpenNotifAccessSettings = { WatchNotificationListenerService.openAccessSettings(this) },
                onOpenBatteryOptSettings = { openBatteryOptimizationSettings() }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemStatus()
    }

    @SuppressLint("BatteryLife")
    private fun openBatteryOptimizationSettings() {
        try {
            val directIntent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")
            )
            startActivity(directIntent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WristPulseApp(
    viewModel: WristPulseViewModel,
    onOpenInstallSettings: () -> Unit,
    onOpenNotifAccessSettings: () -> Unit,
    onOpenBatteryOptSettings: () -> Unit
) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val language by viewModel.language.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val dailyStepGoal by viewModel.dailyStepGoal.collectAsStateWithLifecycle()
    val targetName by viewModel.targetName.collectAsStateWithLifecycle()
    val targetMac by viewModel.targetMac.collectAsStateWithLifecycle()
    val keepAliveEnabled by viewModel.keepAliveEnabled.collectAsStateWithLifecycle()
    val autoReconnectEnabled by viewModel.autoReconnectEnabled.collectAsStateWithLifecycle()
    val autoSyncIntervalMinutes by viewModel.autoSyncIntervalMinutes.collectAsStateWithLifecycle()
    val autoSyncTimeDailyEnabled by viewModel.autoSyncTimeDailyEnabled.collectAsStateWithLifecycle()
    val remoteBroadcastEnabled by viewModel.remoteBroadcastEnabled.collectAsStateWithLifecycle()
    val smartNotifEnabled by viewModel.smartNotifEnabled.collectAsStateWithLifecycle()
    val whatsappKeywords by viewModel.whatsappKeywords.collectAsStateWithLifecycle()
    val phoneAlertsEnabled by viewModel.phoneAlertsEnabled.collectAsStateWithLifecycle()
    val lowBatteryThreshold by viewModel.lowBatteryThreshold.collectAsStateWithLifecycle()
    val highTempThresholdC by viewModel.highTempThresholdC.collectAsStateWithLifecycle()
    val notificationListenerGranted by viewModel.notificationListenerGranted.collectAsStateWithLifecycle()
    val permissionStatus by viewModel.permissionStatus.collectAsStateWithLifecycle()
    val isBluetoothEnabled by viewModel.isBluetoothEnabled.collectAsStateWithLifecycle()

    val connectionState by viewModel.bleManager.connectionState.collectAsStateWithLifecycle()
    val batteryLevel by viewModel.bleManager.batteryLevel.collectAsStateWithLifecycle()
    val rssi by viewModel.bleManager.rssi.collectAsStateWithLifecycle()
    val gloryChannelReady by viewModel.bleManager.gloryChannelReady.collectAsStateWithLifecycle()
    val lastRxHex by viewModel.bleManager.lastRxHex.collectAsStateWithLifecycle()
    val lastSmartAlert by viewModel.bleManager.lastSmartAlert.collectAsStateWithLifecycle()
    val isScanning by viewModel.bleManager.isScanning.collectAsStateWithLifecycle()
    val scannedDevices by viewModel.bleManager.scannedDevices.collectAsStateWithLifecycle()
    val discoveredServices by viewModel.bleManager.discoveredServices.collectAsStateWithLifecycle()
    val logs by viewModel.bleManager.logs.collectAsStateWithLifecycle()
    val healthSnapshot by viewModel.bleManager.healthSnapshot.collectAsStateWithLifecycle()
    val healthHistory by viewModel.bleManager.healthHistory.collectAsStateWithLifecycle()
    val isSyncingHealth by viewModel.bleManager.isSyncingHealth.collectAsStateWithLifecycle()

    val updateState by viewModel.updateManager.updateState.collectAsStateWithLifecycle()
    val cachedApkPath by viewModel.updateManager.cachedApkPath.collectAsStateWithLifecycle()

    val strings = StringsProvider.forLanguage(language)

    // Safe one-shot auto-install when download finishes (or when user returns after screen-off download)
    LaunchedEffect(updateState) {
        val ready = updateState as? UpdateState.ReadyToInstall ?: return@LaunchedEffect
        delay(350L)
        viewModel.tryAutoInstallApk(ready.apkPath)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshSystemStatus()
    }

    fun requestRequiredPermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    WristPulseTheme(themeMode = themeMode) {
        Scaffold(
            topBar = {
                val (badgeLabel, badgeColor) = when (connectionState) {
                    ConnectionState.CONNECTED -> {
                        val bat = batteryLevel?.let { " • $it%" } ?: ""
                        "${strings.connected}$bat" to EmeraldPrimary
                    }
                    ConnectionState.CONNECTING -> strings.connecting to WarningAmber
                    ConnectionState.DISCONNECTING -> strings.disconnecting to WarningAmber
                    ConnectionState.DISCONNECTED -> strings.disconnected to ErrorRed
                }

                TopAppBar(
                    title = {
                        Text(
                            text = strings.appTitle,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    actions = {
                        Row(
                            modifier = Modifier
                                .padding(end = 14.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(badgeColor.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(badgeColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            },
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    NavigationBarItem(
                        selected = selectedTab == BottomTab.DASHBOARD,
                        onClick = { viewModel.selectTab(BottomTab.DASHBOARD) },
                        icon = { Icon(Icons.Default.Dashboard, contentDescription = strings.tabDashboard) },
                        label = { Text(strings.tabDashboard, maxLines = 1) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == BottomTab.CONTROL,
                        onClick = { viewModel.selectTab(BottomTab.CONTROL) },
                        icon = { Icon(Icons.Default.Tune, contentDescription = strings.tabControl) },
                        label = { Text(strings.tabControl, maxLines = 1) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == BottomTab.LAB,
                        onClick = { viewModel.selectTab(BottomTab.LAB) },
                        icon = { Icon(Icons.Default.Terminal, contentDescription = strings.tabLab) },
                        label = { Text(strings.tabLab, maxLines = 1) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == BottomTab.SETTINGS,
                        onClick = { viewModel.selectTab(BottomTab.SETTINGS) },
                        icon = { Icon(Icons.Default.Settings, contentDescription = strings.tabSettings) },
                        label = { Text(strings.tabSettings, maxLines = 1) }
                    )
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding)) {
                when (selectedTab) {
                    BottomTab.DASHBOARD -> DashboardScreen(
                        strings = strings,
                        watchName = targetName,
                        watchMac = targetMac,
                        connectionState = connectionState,
                        gloryChannelReady = gloryChannelReady,
                        batteryLevel = batteryLevel,
                        rssi = rssi,
                        healthSnapshot = healthSnapshot,
                        healthHistory = healthHistory,
                        dailyStepGoal = dailyStepGoal,
                        isSyncingHealth = isSyncingHealth,
                        isBluetoothEnabled = isBluetoothEnabled,
                        blePermissionGranted = permissionStatus.bleGranted,
                        onConnectClick = { viewModel.connectTargetWatch() },
                        onDisconnectClick = { viewModel.disconnectWatch() },
                        onRefreshClick = { viewModel.refreshReadings() },
                        onSyncHealthClick = { viewModel.syncHealthData() },
                        onGetAllHealthHistory = { viewModel.getAllHealthHistoryForExport() },
                        onRequestPermissions = { requestRequiredPermissions() }
                    )

                    BottomTab.CONTROL -> ControlScreen(
                        strings = strings,
                        isChannelReady = gloryChannelReady,
                        keepAliveEnabled = keepAliveEnabled,
                        autoReconnectEnabled = autoReconnectEnabled,
                        autoSyncIntervalMinutes = autoSyncIntervalMinutes,
                        autoSyncTimeDailyEnabled = autoSyncTimeDailyEnabled,
                        remoteBroadcastEnabled = remoteBroadcastEnabled,
                        lastRxHex = lastRxHex,
                        notificationListenerGranted = notificationListenerGranted,
                        smartNotifEnabled = smartNotifEnabled,
                        whatsappKeywords = whatsappKeywords,
                        phoneAlertsEnabled = phoneAlertsEnabled,
                        lowBatteryThreshold = lowBatteryThreshold,
                        highTempThresholdC = highTempThresholdC,
                        lastSmartAlert = lastSmartAlert,
                        onFindWatchClick = { viewModel.sendFindWatchCommand() },
                        onSyncTimeClick = { viewModel.sendSyncTimeCommand() },
                        onKeepAliveToggle = { viewModel.setKeepAliveEnabled(it) },
                        onAutoReconnectToggle = { viewModel.setAutoReconnectEnabled(it) },
                        onAutoSyncIntervalChange = { viewModel.setAutoSyncIntervalMinutes(it) },
                        onAutoSyncTimeDailyToggle = { viewModel.setAutoSyncTimeDailyEnabled(it) },
                        onRemoteBroadcastToggle = { viewModel.setRemoteBroadcastEnabled(it) },
                        onOpenNotifAccessSettings = onOpenNotifAccessSettings,
                        onSmartNotifToggle = { viewModel.setSmartNotifEnabled(it) },
                        onWhatsappKeywordsChange = { viewModel.setWhatsappKeywords(it) },
                        onPhoneAlertsToggle = { viewModel.setPhoneAlertsEnabled(it) },
                        onLowBatteryThresholdChange = { viewModel.setLowBatteryThreshold(it) },
                        onHighTempThresholdChange = { viewModel.setHighTempThresholdC(it) },
                        onTestSmartAlertClick = { viewModel.sendTestSmartAlert() }
                    )

                    BottomTab.LAB -> BleLabScreen(
                        strings = strings,
                        isScanning = isScanning,
                        isChannelReady = gloryChannelReady,
                        scannedDevices = scannedDevices,
                        logs = logs,
                        onToggleScan = { viewModel.toggleScan() },
                        onSelectDevice = { viewModel.selectScannedDevice(it) },
                        onSendHex = { viewModel.sendRawHexCommand(it) },
                        onClearLogs = { viewModel.bleManager.clearLogs() }
                    )

                    BottomTab.SETTINGS -> SettingsScreen(
                        strings = strings,
                        watchName = targetName,
                        watchMac = targetMac,
                        discoveredServices = discoveredServices,
                        language = language,
                        themeMode = themeMode,
                        dailyStepGoal = dailyStepGoal,
                        permissionStatus = permissionStatus,
                        updateState = updateState,
                        cachedApkPath = cachedApkPath,
                        onLanguageChange = { viewModel.setLanguage(it) },
                        onThemeModeChange = { viewModel.setThemeMode(it) },
                        onDailyStepGoalChange = { viewModel.setDailyStepGoal(it) },
                        onRequestPermissions = { requestRequiredPermissions() },
                        onOpenInstallSettings = onOpenInstallSettings,
                        onOpenBatteryOptSettings = onOpenBatteryOptSettings,
                        onCheckUpdate = { viewModel.checkForUpdates() },
                        onStartDownload = { viewModel.startApkDownload(it) },
                        onCancelDownload = { viewModel.cancelApkDownload() },
                        onInstallApk = { viewModel.installApk(it) }
                    )
                }
            }
        }
    }
}
