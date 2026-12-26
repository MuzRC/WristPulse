package com.muzrc.wristpulse

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muzrc.wristpulse.i18n.StringsProvider
import com.muzrc.wristpulse.model.BottomTab
import com.muzrc.wristpulse.model.ConnectionState
import com.muzrc.wristpulse.service.WatchNotificationListenerService
import com.muzrc.wristpulse.ui.components.PulsingStatusDot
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
    val view = LocalView.current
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

    fun selectTabWithHaptic(tab: BottomTab) {
        if (selectedTab != tab) {
            runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
            viewModel.selectTab(tab)
        }
    }

    WristPulseTheme(themeMode = themeMode) {
        Scaffold(
            topBar = {
                val (badgeLabel, targetBadgeColor) = when (connectionState) {
                    ConnectionState.CONNECTED -> {
                        val bat = batteryLevel?.let { " • $it%" } ?: ""
                        "${strings.connected}$bat" to EmeraldPrimary
                    }
                    ConnectionState.CONNECTING -> strings.connecting to WarningAmber
                    ConnectionState.DISCONNECTING -> strings.disconnecting to WarningAmber
                    ConnectionState.DISCONNECTED -> strings.disconnected to ErrorRed
                }
                val animatedBadgeColor by animateColorAsState(
                    targetValue = targetBadgeColor,
                    animationSpec = tween(durationMillis = 300),
                    label = "top_badge_color"
                )
                val shouldPulse = connectionState == ConnectionState.CONNECTED ||
                    connectionState == ConnectionState.CONNECTING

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
                                .background(animatedBadgeColor.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PulsingStatusDot(
                                color = animatedBadgeColor,
                                active = shouldPulse,
                                size = 7.dp
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            AnimatedContent(
                                targetState = badgeLabel,
                                transitionSpec = {
                                    fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                                },
                                label = "badge_label_anim"
                            ) { labelText ->
                                Text(
                                    text = labelText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = animatedBadgeColor,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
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
                        onClick = { selectTabWithHaptic(BottomTab.DASHBOARD) },
                        icon = { Icon(Icons.Default.Dashboard, contentDescription = strings.tabDashboard) },
                        label = { Text(strings.tabDashboard, maxLines = 1) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == BottomTab.CONTROL,
                        onClick = { selectTabWithHaptic(BottomTab.CONTROL) },
                        icon = { Icon(Icons.Default.Tune, contentDescription = strings.tabControl) },
                        label = { Text(strings.tabControl, maxLines = 1) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == BottomTab.LAB,
                        onClick = { selectTabWithHaptic(BottomTab.LAB) },
                        icon = { Icon(Icons.Default.Terminal, contentDescription = strings.tabLab) },
                        label = { Text(strings.tabLab, maxLines = 1) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == BottomTab.SETTINGS,
                        onClick = { selectTabWithHaptic(BottomTab.SETTINGS) },
                        icon = { Icon(Icons.Default.Settings, contentDescription = strings.tabSettings) },
                        label = { Text(strings.tabSettings, maxLines = 1) }
                    )
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding)) {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        val movingRight = targetState.ordinal > initialState.ordinal
                        val enterSlide = slideInHorizontally(
                            animationSpec = tween(220, easing = FastOutSlowInEasing),
                            initialOffsetX = { fullWidth -> if (movingRight) fullWidth / 14 else -fullWidth / 14 }
                        )
                        val exitSlide = slideOutHorizontally(
                            animationSpec = tween(160, easing = FastOutSlowInEasing),
                            targetOffsetX = { fullWidth -> if (movingRight) -fullWidth / 18 else fullWidth / 18 }
                        )
                        (enterSlide + fadeIn(tween(220))) togetherWith (exitSlide + fadeOut(tween(140)))
                    },
                    label = "bottom_tab_transition"
                ) { tab ->
                    when (tab) {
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
}
