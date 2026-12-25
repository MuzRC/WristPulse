package com.muzrc.wristpulse.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.muzrc.wristpulse.data.AppPreferences
import com.muzrc.wristpulse.data.HealthDatabaseHelper
import com.muzrc.wristpulse.model.BleLogEntry
import com.muzrc.wristpulse.model.ConnectionState
import com.muzrc.wristpulse.model.GattServiceInfo
import com.muzrc.wristpulse.model.HealthSnapshot
import com.muzrc.wristpulse.model.ScannedDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

class BleManager(
    private val context: Context,
    private val prefs: AppPreferences
) {

    private enum class HealthSyncStage {
        IDLE,
        STEPS,
        HEART_RATE,
        SPO2,
        SLEEP
    }

    private class ActiveAlertTransfer(
        val source: String,
        val steps: List<AlertTransferStep>,
        var stepIndex: Int = 0
    )

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val healthDb = HealthDatabaseHelper(context)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var bluetoothGatt: BluetoothGatt? = null
    private var rssiJob: Job? = null
    private var scanTimeoutJob: Job? = null
    private var stageWatchdogJob: Job? = null
    private var alertWatchdogJob: Job? = null
    private var reconnectJob: Job? = null
    private var periodicSyncJob: Job? = null
    private var currentConnectedMac: String? = null

    @Volatile
    private var manualDisconnectRequested = false
    private var reconnectAttempt = 0

    private val operationQueue = ArrayDeque<() -> Unit>()
    private var isOperationInProgress = false
    private val queueLock = Any()

    // Sequential multi-day sync state & accumulators
    private val syncLock = Any()
    private var syncStage = HealthSyncStage.IDLE
    private val stepsByDateHour = mutableMapOf<String, MutableMap<Int, Int>>()
    private val hrByDate = mutableMapOf<String, Int>()
    private val spo2ByDate = mutableMapOf<String, Int>()
    private val sleepByDate = mutableMapOf<String, Int>()

    // Sequential C5 + AB smart alert queue & state machine
    private val alertLock = Any()
    private val pendingAlerts = ArrayDeque<ActiveAlertTransfer>()
    private var activeAlert: ActiveAlertTransfer? = null

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _batteryLevel = MutableStateFlow<Int?>(null)
    val batteryLevel: StateFlow<Int?> = _batteryLevel.asStateFlow()

    private val _rssi = MutableStateFlow<Int?>(null)
    val rssi: StateFlow<Int?> = _rssi.asStateFlow()

    private val _gloryChannelReady = MutableStateFlow(false)
    val gloryChannelReady: StateFlow<Boolean> = _gloryChannelReady.asStateFlow()

    private val _lastRxHex = MutableStateFlow<String?>(null)
    val lastRxHex: StateFlow<String?> = _lastRxHex.asStateFlow()

    private val _lastSmartAlert = MutableStateFlow<String?>(null)
    val lastSmartAlert: StateFlow<String?> = _lastSmartAlert.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scannedDevices = MutableStateFlow<List<ScannedDevice>>(emptyList())
    val scannedDevices: StateFlow<List<ScannedDevice>> = _scannedDevices.asStateFlow()

    private val _discoveredServices = MutableStateFlow<List<GattServiceInfo>>(emptyList())
    val discoveredServices: StateFlow<List<GattServiceInfo>> = _discoveredServices.asStateFlow()

    private val _logs = MutableStateFlow<List<BleLogEntry>>(emptyList())
    val logs: StateFlow<List<BleLogEntry>> = _logs.asStateFlow()

    private val _healthSnapshot = MutableStateFlow(healthDb.getLatestSnapshot() ?: HealthSnapshot())
    val healthSnapshot: StateFlow<HealthSnapshot> = _healthSnapshot.asStateFlow()

    private val _healthHistory = MutableStateFlow(healthDb.getRecentHistory(7))
    val healthHistory: StateFlow<List<HealthSnapshot>> = _healthHistory.asStateFlow()

    private val _isSyncingHealth = MutableStateFlow(false)
    val isSyncingHealth: StateFlow<Boolean> = _isSyncingHealth.asStateFlow()

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun getAllHealthHistory(): List<HealthSnapshot> = healthDb.getAllHistory()

    fun refreshAutoSyncSchedule() {
        if (_connectionState.value == ConnectionState.CONNECTED && _gloryChannelReady.value) {
            startPeriodicAutoSync()
        } else {
            stopPeriodicAutoSync()
        }
    }

    fun cancelPendingReconnect() {
        reconnectJob?.cancel()
        reconnectJob = null
        reconnectAttempt = 0
    }

    @SuppressLint("MissingPermission")
    fun connect(macAddress: String, isAutoRetry: Boolean = false) {
        if (!hasBlePermissions()) {
            appendLog("PERM", "BLE permissions missing.", isError = true)
            return
        }
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            appendLog("BT", "Bluetooth adapter unavailable or turned off.", isError = true)
            return
        }

        if (!isAutoRetry) {
            manualDisconnectRequested = false
            cancelPendingReconnect()
        }

        stopScan()
        closeGattInternal()

        val normalizedMac = macAddress.uppercase().trim()
        if (!BluetoothAdapter.checkBluetoothAddress(normalizedMac)) {
            appendLog("MAC", "Invalid MAC address: $normalizedMac", isError = true)
            return
        }

        try {
            val device = adapter.getRemoteDevice(normalizedMac)
            currentConnectedMac = normalizedMac
            _connectionState.value = ConnectionState.CONNECTING
            _discoveredServices.value = emptyList()
            _batteryLevel.value = null
            _rssi.value = null
            _gloryChannelReady.value = false
            appendLog("GATT", if (isAutoRetry) "Auto-reconnecting to $normalizedMac ..." else "Connecting to $normalizedMac ...")

            bluetoothGatt = device.connectGatt(
                context,
                false,
                gattCallback,
                BluetoothDevice.TRANSPORT_LE
            )
        } catch (e: Exception) {
            _connectionState.value = ConnectionState.DISCONNECTED
            appendLog("ERR", "Connect failed: ${e.message}", isError = true)
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        manualDisconnectRequested = true
        cancelPendingReconnect()
        stopPeriodicAutoSync()
        clearAlertTransfers()
        if (!hasBlePermissions()) return
        stopRssiPolling()
        val gatt = bluetoothGatt
        if (gatt != null) {
            _connectionState.value = ConnectionState.DISCONNECTING
            appendLog("GATT", "Disconnecting...")
            gatt.disconnect()
        } else {
            _connectionState.value = ConnectionState.DISCONNECTED
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshBatteryAndRssi() {
        if (!hasBlePermissions()) return
        val gatt = bluetoothGatt ?: return
        if (_connectionState.value != ConnectionState.CONNECTED) return

        if (_gloryChannelReady.value) {
            writeGloryFitCommand(GloryFitProtocol.buildGetBatteryPacket(), "TX BAT")
        } else {
            appendLog("BAT", "GloryFit channel 0x55FF not ready yet.", isError = true)
        }
        gatt.readRemoteRssi()
    }

    /**
     * Sequential health sync:
     * Sends B2FA -> waits for B2FD -> F7FA -> waits for F7FD -> 34FA -> waits for idle/34FD -> 3101 -> waits for 3102.
     */
    fun syncHealthData() {
        if (_connectionState.value != ConnectionState.CONNECTED || !_gloryChannelReady.value) {
            appendLog("SYNC", "Watch channel 0x55FF not ready for health sync.", isError = true)
            return
        }
        if (_isSyncingHealth.value) return

        synchronized(syncLock) {
            stepsByDateHour.clear()
            hrByDate.clear()
            spo2ByDate.clear()
            sleepByDate.clear()
            syncStage = HealthSyncStage.IDLE
        }
        _isSyncingHealth.value = true
        appendLog("SYNC", "Starting sequential health sync (B2FA -> F7FA -> 34FA -> 3101)...")

        scope.launch {
            // Wait briefly if a C5+AB alert transfer is currently in-flight
            var waitCount = 0
            while (waitCount < 20 && synchronized(alertLock) { activeAlert != null }) {
                delay(100L)
                waitCount++
            }
            if (!_isSyncingHealth.value || _connectionState.value != ConnectionState.CONNECTED) return@launch

            if (_healthSnapshot.value.firmwareVersion.isNullOrBlank()) {
                writeGloryFitCommand(GloryFitProtocol.buildGetFirmwarePacket(), "TX FW")
            }
            writeGloryFitCommand(GloryFitProtocol.buildGetBatteryPacket(), "TX BAT")

            delay(350L)
            if (_isSyncingHealth.value && _connectionState.value == ConnectionState.CONNECTED) {
                enterSyncStage(HealthSyncStage.STEPS)
            }
        }
    }

    private fun startPeriodicAutoSync() {
        stopPeriodicAutoSync()
        val intervalMin = prefs.getAutoSyncIntervalMinutes()
        if (intervalMin <= 0) return

        appendLog("AUTO", "Periodic auto-sync active (every ${intervalMin}m).")
        periodicSyncJob = scope.launch {
            while (isActive && _connectionState.value == ConnectionState.CONNECTED && _gloryChannelReady.value) {
                delay(intervalMin * 60_000L)
                if (_connectionState.value == ConnectionState.CONNECTED &&
                    _gloryChannelReady.value &&
                    !_isSyncingHealth.value
                ) {
                    appendLog("AUTO", "Running scheduled health sync (${intervalMin}m)...")
                    syncHealthData()
                }
            }
        }
    }

    private fun stopPeriodicAutoSync() {
        periodicSyncJob?.cancel()
        periodicSyncJob = null
    }

    private fun scheduleAutoReconnectIfEligible() {
        if (manualDisconnectRequested) return
        if (!prefs.isAutoReconnectEnabled() || !prefs.isKeepAliveEnabled()) return
        if (!hasBlePermissions() || !isBluetoothEnabled()) return

        val mac = currentConnectedMac ?: prefs.getTargetMac()
        if (!BluetoothAdapter.checkBluetoothAddress(mac)) return

        if (reconnectAttempt >= MAX_RECONNECT_ATTEMPTS) {
            appendLog("AUTO", "Auto-reconnect paused after $MAX_RECONNECT_ATTEMPTS attempts.")
            return
        }

        val backoffSec = RECONNECT_BACKOFF_SECONDS[reconnectAttempt.coerceAtMost(RECONNECT_BACKOFF_SECONDS.lastIndex)]
        reconnectAttempt++

        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            appendLog("AUTO", "Auto-reconnect in ${backoffSec}s (attempt $reconnectAttempt/$MAX_RECONNECT_ATTEMPTS)...")
            delay(backoffSec * 1_000L)
            if (!manualDisconnectRequested &&
                _connectionState.value == ConnectionState.DISCONNECTED &&
                prefs.isAutoReconnectEnabled() &&
                isBluetoothEnabled() &&
                hasBlePermissions()
            ) {
                connect(mac, isAutoRetry = true)
            }
        }
    }

    private fun enterSyncStage(stage: HealthSyncStage) {
        if (!_isSyncingHealth.value || _connectionState.value != ConnectionState.CONNECTED) return
        synchronized(syncLock) {
            syncStage = stage
        }
        when (stage) {
            HealthSyncStage.STEPS -> {
                writeGloryFitCommand(GloryFitProtocol.buildSyncStepsPacket(), "TX STEP")
                armStageWatchdog(stage, 2_500L)
            }

            HealthSyncStage.HEART_RATE -> {
                writeGloryFitCommand(GloryFitProtocol.buildSyncHeartRate24hPacket(), "TX HR")
                armStageWatchdog(stage, 2_500L)
            }

            HealthSyncStage.SPO2 -> {
                writeGloryFitCommand(GloryFitProtocol.buildSyncSpo2Packet(), "TX SPO2")
                armStageWatchdog(stage, 2_200L)
            }

            HealthSyncStage.SLEEP -> {
                writeGloryFitCommand(GloryFitProtocol.buildSyncSleepPacket(), "TX SLEEP")
                armStageWatchdog(stage, 2_500L)
            }

            HealthSyncStage.IDLE -> Unit
        }
    }

    private fun armStageWatchdog(expectedStage: HealthSyncStage, timeoutMs: Long) {
        stageWatchdogJob?.cancel()
        stageWatchdogJob = scope.launch {
            delay(timeoutMs)
            val currentStage = synchronized(syncLock) { syncStage }
            if (!_isSyncingHealth.value || currentStage != expectedStage) return@launch
            onStageComplete(expectedStage, timedOut = true)
        }
    }

    private fun onStageComplete(completedStage: HealthSyncStage, timedOut: Boolean) {
        val shouldProceed = synchronized(syncLock) {
            if (syncStage != completedStage) return
            stageWatchdogJob?.cancel()
            stageWatchdogJob = null
            true
        }
        if (!shouldProceed) return

        when (completedStage) {
            HealthSyncStage.STEPS -> {
                flushStepsToDb()
                if (timedOut) appendLog("STEP", "Steps stage idle timeout; moving to HR.")
                enterSyncStage(HealthSyncStage.HEART_RATE)
            }

            HealthSyncStage.HEART_RATE -> {
                flushHeartRateToDb()
                if (timedOut) appendLog("HR", "HR stage idle timeout; moving to SpO2.")
                enterSyncStage(HealthSyncStage.SPO2)
            }

            HealthSyncStage.SPO2 -> {
                flushSpo2ToDb()
                if (timedOut) appendLog("SPO2", "SpO2 stage completed; moving to Sleep.")
                enterSyncStage(HealthSyncStage.SLEEP)
            }

            HealthSyncStage.SLEEP -> {
                flushSleepToDb()
                finalizeHealthSync(
                    if (timedOut) "Sequential health sync completed (sleep timeout)."
                    else "Sequential health sync completed."
                )
            }

            HealthSyncStage.IDLE -> Unit
        }
    }

    private fun flushStepsToDb() {
        val snapshotMap: Map<String, Int> = synchronized(syncLock) {
            stepsByDateHour.mapValues { (_, hourMap) -> hourMap.values.sum() }
        }
        if (snapshotMap.isEmpty()) return

        val todayKey = healthDb.todayDateKey()
        snapshotMap.toSortedMap().forEach { (dateKey, totalSteps) ->
            appendLog("STEP", "$dateKey total: $totalSteps steps")
        }
        val todaySteps = snapshotMap[todayKey]
        if (todaySteps != null) {
            appendLog("STEP", "Today ($todayKey) verified total: $todaySteps steps")
        }

        scope.launch {
            try {
                snapshotMap.toSortedMap().forEach { (dateKey, totalSteps) ->
                    healthDb.upsertForDate(dateKey = dateKey, steps = totalSteps)
                }
                refreshHealthFlows()
            } catch (e: Exception) {
                appendLog("DB", "Steps SQLite save error: ${e.message}", isError = true)
            }
        }
    }

    private fun flushHeartRateToDb() {
        val snapshotMap: Map<String, Int> = synchronized(syncLock) { hrByDate.toMap() }
        if (snapshotMap.isEmpty()) return

        scope.launch {
            try {
                snapshotMap.toSortedMap().forEach { (dateKey, bpm) ->
                    healthDb.upsertForDate(dateKey = dateKey, heartRateBpm = bpm)
                }
                refreshHealthFlows()
            } catch (e: Exception) {
                appendLog("DB", "HR SQLite save error: ${e.message}", isError = true)
            }
        }
    }

    private fun flushSpo2ToDb() {
        val snapshotMap: Map<String, Int> = synchronized(syncLock) { spo2ByDate.toMap() }
        if (snapshotMap.isEmpty()) return

        scope.launch {
            try {
                snapshotMap.toSortedMap().forEach { (dateKey, spo2) ->
                    healthDb.upsertForDate(dateKey = dateKey, spo2Percent = spo2)
                }
                refreshHealthFlows()
            } catch (e: Exception) {
                appendLog("DB", "SpO2 SQLite save error: ${e.message}", isError = true)
            }
        }
    }

    private fun flushSleepToDb() {
        val snapshotMap: Map<String, Int> = synchronized(syncLock) { sleepByDate.toMap() }
        if (snapshotMap.isEmpty()) return

        scope.launch {
            try {
                snapshotMap.toSortedMap().forEach { (dateKey, mins) ->
                    healthDb.upsertForDate(dateKey = dateKey, sleepMinutes = mins)
                }
                refreshHealthFlows()
            } catch (e: Exception) {
                appendLog("DB", "Sleep SQLite save error: ${e.message}", isError = true)
            }
        }
    }

    private fun refreshHealthFlows() {
        val todayKey = healthDb.todayDateKey()
        val latest = healthDb.getByDate(todayKey) ?: healthDb.getLatestSnapshot() ?: HealthSnapshot()
        _healthSnapshot.value = latest
        _healthHistory.value = healthDb.getRecentHistory(7)
    }

    private fun finalizeHealthSync(reason: String) {
        synchronized(syncLock) {
            syncStage = HealthSyncStage.IDLE
        }
        stageWatchdogJob?.cancel()
        stageWatchdogJob = null
        if (!_isSyncingHealth.value) return
        _isSyncingHealth.value = false
        appendLog("SYNC", reason)
        scope.launch {
            refreshHealthFlows()
            delay(150L)
            startNextAlertIfIdle()
        }
    }

    fun dispatchSmartAlert(source: String, title: String, body: String) {
        val cleanTitle = title.trim().ifBlank { source }
        val cleanBody = body.trim()
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val summary = "[$time][$source] $cleanTitle: $cleanBody".take(120)
        _lastSmartAlert.value = summary
        appendLog("ALERT", "[$source] $cleanTitle — $cleanBody".take(140))

        try {
            val intent = Intent(GloryFitProtocol.ACTION_SMART_ALERT_EVENT).apply {
                putExtra(GloryFitProtocol.EXTRA_ALERT_SOURCE, source)
                putExtra(GloryFitProtocol.EXTRA_ALERT_TITLE, cleanTitle)
                putExtra(GloryFitProtocol.EXTRA_ALERT_BODY, cleanBody)
                putExtra(GloryFitProtocol.EXTRA_WATCH_MAC, currentConnectedMac ?: prefs.getTargetMac())
            }
            context.sendBroadcast(intent)
        } catch (e: Exception) {
            appendLog("ALERT", "Alert broadcast error: ${e.message}", isError = true)
        }

        if (_connectionState.value == ConnectionState.CONNECTED && _gloryChannelReady.value) {
            val steps = GloryFitProtocol.buildSmartAlertSteps(source, cleanTitle, cleanBody)
            synchronized(alertLock) {
                while (pendingAlerts.size >= MAX_PENDING_ALERTS) {
                    pendingAlerts.pollFirst()
                }
                pendingAlerts.addLast(ActiveAlertTransfer(source = source, steps = steps))
            }
            startNextAlertIfIdle()
        } else {
            appendLog("ALERT", "Watch not connected; alert logged & broadcast only.")
        }
    }

    private fun startNextAlertIfIdle() {
        if (_connectionState.value != ConnectionState.CONNECTED || !_gloryChannelReady.value) return
        if (_isSyncingHealth.value) {
            val hasQueued = synchronized(alertLock) { pendingAlerts.isNotEmpty() && activeAlert == null }
            if (hasQueued) {
                appendLog("ALERT", "Alert queued until health sync finishes.")
            }
            return
        }

        val next = synchronized(alertLock) {
            if (activeAlert != null) return
            val polled = pendingAlerts.pollFirst() ?: return
            polled.stepIndex = 0
            activeAlert = polled
            polled
        }

        appendLog("ALERT", "Starting C5+AB push [${next.source}] (${next.steps.size} packets)...")
        sendCurrentAlertStep()
    }

    private fun sendCurrentAlertStep() {
        val stepPair: Pair<ActiveAlertTransfer, Int>? = synchronized(alertLock) {
            val current = activeAlert ?: return
            if (current.stepIndex >= current.steps.size) return
            current to current.stepIndex
        }
        if (stepPair == null) return

        val (transfer, idx) = stepPair
        val step = transfer.steps[idx]
        val queued = writeGloryFitCommand(step.payload, step.label)
        if (!queued) {
            appendLog("ALERT", "Failed to queue ${step.label}; aborting alert push.", isError = true)
            synchronized(alertLock) {
                if (activeAlert === transfer) activeAlert = null
            }
            alertWatchdogJob?.cancel()
            alertWatchdogJob = null
            return
        }

        alertWatchdogJob?.cancel()
        alertWatchdogJob = scope.launch {
            delay(ALERT_STEP_TIMEOUT_MS)
            val timedOut = synchronized(alertLock) {
                if (activeAlert === transfer && transfer.stepIndex == idx) {
                    activeAlert = null
                    true
                } else {
                    false
                }
            }
            if (timedOut) {
                appendLog("ALERT", "ACK timeout on ${step.label}; advancing alert queue.", isError = true)
                delay(150L)
                startNextAlertIfIdle()
            }
        }
    }

    private fun clearAlertTransfers() {
        alertWatchdogJob?.cancel()
        alertWatchdogJob = null
        synchronized(alertLock) {
            activeAlert = null
            pendingAlerts.clear()
        }
    }

    private fun persistFirmwareUpdate(firmwareVersion: String) {
        scope.launch {
            try {
                healthDb.upsertToday(firmwareVersion = firmwareVersion)
                refreshHealthFlows()
            } catch (e: Exception) {
                appendLog("DB", "Firmware SQLite save error: ${e.message}", isError = true)
            }
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun writeGloryFitCommand(payload: ByteArray, label: String = "TX 33F1"): Boolean {
        if (!hasBlePermissions()) {
            appendLog("PERM", "BLE permission missing for write.", isError = true)
            return false
        }
        val gatt = bluetoothGatt
        if (gatt == null || _connectionState.value != ConnectionState.CONNECTED) {
            appendLog("TX", "Watch is not connected.", isError = true)
            return false
        }
        val gfService = gatt.getService(BleConstants.GLORYFIT_SERVICE_UUID)
        val txChar = gfService?.getCharacteristic(BleConstants.GLORYFIT_TX_WRITE_UUID)
        if (txChar == null) {
            appendLog("TX", "GloryFit TX 0x33F1 not available.", isError = true)
            return false
        }

        val hexText = GloryFitProtocol.toHexString(payload)
        enqueueOperation {
            appendLog(label, hexText)
            val initiated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(
                    txChar,
                    payload,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                ) == BluetoothGatt.GATT_SUCCESS
            } else {
                txChar.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                txChar.value = payload
                gatt.writeCharacteristic(txChar)
            }
            if (!initiated) {
                appendLog("TX", "Write initiation failed on 0x33F1.", isError = true)
                finishOperation()
            }
        }
        return true
    }

    @SuppressLint("MissingPermission")
    fun startScan(durationMs: Long = 12_000L) {
        if (!hasBlePermissions()) {
            appendLog("PERM", "BLE scan permission missing.", isError = true)
            return
        }
        val scanner = bluetoothAdapter?.bluetoothLeScanner
        if (scanner == null || !isBluetoothEnabled()) {
            appendLog("SCAN", "Bluetooth is OFF or BLE Scanner unavailable.", isError = true)
            return
        }

        if (_isScanning.value) return

        _scannedDevices.value = emptyList()
        _isScanning.value = true
        appendLog("SCAN", "Scanning for BLE devices (${durationMs / 1000}s)...")

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            scanner.startScan(null, settings, scanCallback)
            scanTimeoutJob?.cancel()
            scanTimeoutJob = scope.launch {
                delay(durationMs)
                stopScan()
            }
        } catch (e: Exception) {
            _isScanning.value = false
            appendLog("SCAN", "Scan error: ${e.message}", isError = true)
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        scanTimeoutJob?.cancel()
        scanTimeoutJob = null
        if (!_isScanning.value) return
        _isScanning.value = false
        if (hasBlePermissions()) {
            try {
                bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
            } catch (_: Exception) {
            }
        }
        appendLog("SCAN", "Scan stopped.")
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun release() {
        manualDisconnectRequested = true
        cancelPendingReconnect()
        stopPeriodicAutoSync()
        clearAlertTransfers()
        stopScan()
        stopRssiPolling()
        stageWatchdogJob?.cancel()
        closeGattInternal()
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val address = device.address ?: return
            val name = device.name ?: result.scanRecord?.deviceName ?: "Unnamed BLE"
            val rssiVal = result.rssi

            _scannedDevices.update { current ->
                val map = current.associateBy { it.address }.toMutableMap()
                map[address] = ScannedDevice(name = name, address = address, rssi = rssiVal)
                map.values.sortedByDescending { it.rssi }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            _isScanning.value = false
            appendLog("SCAN", "Scan failed with code: $errorCode", isError = true)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                appendLog("GATT", "Connection error (status=$status). Cleaning up.", isError = true)
                handleDisconnectedState()
                return
            }

            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    cancelPendingReconnect()
                    _connectionState.value = ConnectionState.CONNECTED
                    appendLog("GATT", "Connected! Discovering services...")
                    gatt.discoverServices()
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    appendLog("GATT", "Disconnected from watch.")
                    handleDisconnectedState()
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                appendLog("GATT", "Service discovery failed (status=$status).", isError = true)
                return
            }

            val services = gatt.services.map { svc ->
                GattServiceInfo(
                    uuid = svc.uuid.toString(),
                    label = BleConstants.friendlyServiceName(svc.uuid),
                    characteristicCount = svc.characteristics.size
                )
            }
            _discoveredServices.value = services
            appendLog("GATT", "Discovered ${services.size} services.")

            appendLog("BAT", "Skipping static 0x2A19; battery will be queried via A2 on 0x33F1/0x33F2.")

            val gfService = gatt.getService(BleConstants.GLORYFIT_SERVICE_UUID)
            val txChar = gfService?.getCharacteristic(BleConstants.GLORYFIT_TX_WRITE_UUID)
            val rxChar = gfService?.getCharacteristic(BleConstants.GLORYFIT_RX_NOTIFY_UUID)
            if (txChar != null && rxChar != null) {
                enqueueOperation {
                    enableNotificationInternal(gatt, rxChar, "GloryFit RX 0x33F2")
                }
            } else {
                _gloryChannelReady.value = false
                appendLog("GLORY", "GloryFit 0x55FF channel not found.", isError = true)
            }

            startRssiPolling()
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            handleCharacteristicRead(characteristic, value, status)
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                handleCharacteristicRead(characteristic, characteristic.value ?: ByteArray(0), status)
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            val shortUuid = characteristic.uuid.toString().substring(4, 8).uppercase()
            if (status == BluetoothGatt.GATT_SUCCESS) {
                appendLog("TX OK", "Write confirmed on 0x$shortUuid")
            } else {
                appendLog("TX ERR", "Write failed on 0x$shortUuid (status=$status)", isError = true)
            }
            finishOperation()
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleCharacteristicChanged(characteristic, value)
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                handleCharacteristicChanged(characteristic, characteristic.value ?: ByteArray(0))
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            val charUuid = descriptor.characteristic.uuid
            val shortUuid = charUuid.toString().substring(4, 8).uppercase()
            if (status == BluetoothGatt.GATT_SUCCESS) {
                appendLog("DESC", "Notifications enabled on 0x$shortUuid.")
            } else {
                appendLog("DESC", "Descriptor write failed on 0x$shortUuid (status=$status).", isError = true)
            }
            finishOperation()

            if (charUuid == BleConstants.GLORYFIT_RX_NOTIFY_UUID && status == BluetoothGatt.GATT_SUCCESS) {
                _gloryChannelReady.value = true
                appendLog("GLORY", "GloryFit TX (0x33F1) & RX (0x33F2) ready.")
                startPeriodicAutoSync()

                scope.launch {
                    delay(250L)
                    if (_connectionState.value == ConnectionState.CONNECTED && _gloryChannelReady.value) {
                        writeGloryFitCommand(GloryFitProtocol.buildGetBatteryPacket(), "TX BAT")
                        if (_healthSnapshot.value.firmwareVersion.isNullOrBlank()) {
                            writeGloryFitCommand(GloryFitProtocol.buildGetFirmwarePacket(), "TX FW")
                        }
                        if (prefs.isAutoSyncTimeDailyEnabled()) {
                            val todayKey = healthDb.todayDateKey()
                            if (prefs.getLastAutoTimeSyncDate() != todayKey) {
                                delay(350L)
                                if (_connectionState.value == ConnectionState.CONNECTED && _gloryChannelReady.value) {
                                    writeGloryFitCommand(GloryFitProtocol.buildSyncTimePacket(), "TX TIME AUTO")
                                    prefs.setLastAutoTimeSyncDate(todayKey)
                                }
                            }
                        }
                    }
                }
            }
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                _rssi.value = rssi
            }
        }
    }

    private fun handleDisconnectedState() {
        stopRssiPolling()
        stopPeriodicAutoSync()
        clearAlertTransfers()
        synchronized(syncLock) {
            syncStage = HealthSyncStage.IDLE
        }
        stageWatchdogJob?.cancel()
        stageWatchdogJob = null
        _isSyncingHealth.value = false
        clearQueue()
        _connectionState.value = ConnectionState.DISCONNECTED
        _batteryLevel.value = null
        _rssi.value = null
        _gloryChannelReady.value = false
        closeGattInternal()

        scheduleAutoReconnectIfEligible()
    }

    private fun handleCharacteristicRead(
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        status: Int
    ) {
        if (status == BluetoothGatt.GATT_SUCCESS && value.isNotEmpty()) {
            if (characteristic.uuid == BleConstants.BATTERY_LEVEL_CHAR_UUID) {
                val dummyLevel = value[0].toInt() and 0xFF
                appendLog("BAT", "Ignored static 0x2A19 read: $dummyLevel%")
            } else {
                appendLog("READ", "${characteristic.uuid}: ${GloryFitProtocol.toHexString(value)}")
            }
        } else {
            appendLog("READ", "Read failed (status=$status)", isError = true)
        }
        finishOperation()
    }

    private fun handleCharacteristicChanged(
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray
    ) {
        if (value.isEmpty()) return
        when (characteristic.uuid) {
            BleConstants.BATTERY_LEVEL_CHAR_UUID -> {
                val dummyLevel = value[0].toInt() and 0xFF
                appendLog("BAT", "Ignored static 0x2A19 notify: $dummyLevel%")
            }

            BleConstants.GLORYFIT_RX_NOTIFY_UUID -> {
                val hex = GloryFitProtocol.toHexString(value)
                _lastRxHex.value = hex
                appendLog("RX 33F2", hex)

                handleGloryFitRxPacket(value)

                if (prefs.isRemoteBroadcastEnabled()) {
                    sendAutomationBroadcast(hex)
                }
            }

            else -> {
                val shortUuid = characteristic.uuid.toString().substring(4, 8).uppercase()
                appendLog("RX $shortUuid", GloryFitProtocol.toHexString(value))
            }
        }
    }

    private fun handleGloryFitRxPacket(value: ByteArray) {
        // 1. Check sequential C5 + AB smart alert ACK state machine first
        val alertAckResult = synchronized(alertLock) {
            val current = activeAlert
            val expected = current?.steps?.getOrNull(current.stepIndex)
            if (current != null && expected != null &&
                GloryFitProtocol.isAckMatching(value, expected.expectedAckCmd, expected.expectedAckSub)
            ) {
                alertWatchdogJob?.cancel()
                alertWatchdogJob = null
                current.stepIndex++
                if (current.stepIndex < current.steps.size) {
                    1 // advance to next packet
                } else {
                    activeAlert = null
                    2 // alert sequence fully delivered
                }
            } else {
                0
            }
        }

        if (alertAckResult == 1) {
            scope.launch {
                delay(20L)
                sendCurrentAlertStep()
            }
            return
        } else if (alertAckResult == 2) {
            appendLog("ALERT", "Watch confirmed alert delivery (C5 + AB00).")
            scope.launch {
                delay(180L)
                startNextAlertIfIdle()
            }
            return
        }

        if (GloryFitProtocol.isAbAckPacket(value)) {
            appendLog("ACK", "Watch confirmed AB command (Find/Alert).")
            return
        }

        // 2. Battery & Firmware
        GloryFitProtocol.parseBatteryResponse(value)?.let { level ->
            _batteryLevel.value = level
            appendLog("BAT", "Battery (GloryFit A2): $level%")
            return
        }

        GloryFitProtocol.parseFirmwareResponse(value)?.let { fw ->
            appendLog("FW", "Firmware: $fw")
            persistFirmwareUpdate(fw)
            return
        }

        // 3. Realtime hourly steps push (B1)
        if (value[0] == GloryFitProtocol.CMD_STEPS_REALTIME) {
            GloryFitProtocol.parseRealtimeHourlyStepsFrame(value)?.let { frame ->
                val hourStr = String.format(Locale.US, "%02d:00", frame.hour)
                appendLog("STEP LIVE", "${frame.dateKey} $hourStr -> ${frame.steps} steps (hourly)")
                val recomputedTotal: Int? = synchronized(syncLock) {
                    val dayMap = stepsByDateHour[frame.dateKey]
                    if (dayMap != null) {
                        dayMap[frame.hour] = frame.steps
                        dayMap.values.sum()
                    } else {
                        null
                    }
                }
                if (recomputedTotal != null) {
                    scope.launch {
                        try {
                            val currentDbSteps = healthDb.getByDate(frame.dateKey)?.steps ?: 0
                            if (recomputedTotal >= currentDbSteps) {
                                healthDb.upsertForDate(dateKey = frame.dateKey, steps = recomputedTotal)
                                refreshHealthFlows()
                            }
                        } catch (e: Exception) {
                            appendLog("DB", "Realtime steps SQLite error: ${e.message}", isError = true)
                        }
                    }
                }
            }
            return
        }

        // 4. Steps batch sync (B2)
        if (value[0] == GloryFitProtocol.CMD_STEPS) {
            if (GloryFitProtocol.isStepsEndPacket(value)) {
                appendLog("STEP", "Steps end marker received (B2-FD).")
                onStageComplete(HealthSyncStage.STEPS, timedOut = false)
            } else {
                GloryFitProtocol.parseDatedStepsFrame(value)?.let { frame ->
                    synchronized(syncLock) {
                        val dayMap = stepsByDateHour.getOrPut(frame.dateKey) { mutableMapOf() }
                        dayMap[frame.hour] = frame.steps
                    }
                    if (_isSyncingHealth.value && synchronized(syncLock) { syncStage == HealthSyncStage.STEPS }) {
                        armStageWatchdog(HealthSyncStage.STEPS, 1_800L)
                    }
                }
            }
            return
        }

        // 5. Heart rate realtime (F7-03) & batch sync (F7)
        if (value[0] == GloryFitProtocol.CMD_HEART_RATE_24H) {
            if (GloryFitProtocol.isHeartRateEndPacket(value)) {
                appendLog("HR", "Heart rate end marker received (F7-FD).")
                onStageComplete(HealthSyncStage.HEART_RATE, timedOut = false)
            } else {
                val liveFrame = GloryFitProtocol.parseRealtimeHeartRateFrame(value)
                if (liveFrame != null && liveFrame.samples.isNotEmpty()) {
                    val bpm = liveFrame.samples.last()
                    appendLog("HR LIVE", "${liveFrame.dateKey}: $bpm BPM (auto)")
                    scope.launch {
                        try {
                            healthDb.upsertForDate(dateKey = liveFrame.dateKey, heartRateBpm = bpm)
                            refreshHealthFlows()
                        } catch (e: Exception) {
                            appendLog("DB", "Live HR SQLite error: ${e.message}", isError = true)
                        }
                    }
                    return
                }

                GloryFitProtocol.parseDatedHeartRateFrame(value)?.let { frame ->
                    if (frame.samples.isNotEmpty()) {
                        val lastBpm = frame.samples.last()
                        synchronized(syncLock) {
                            hrByDate[frame.dateKey] = lastBpm
                        }
                    }
                    if (_isSyncingHealth.value && synchronized(syncLock) { syncStage == HealthSyncStage.HEART_RATE }) {
                        armStageWatchdog(HealthSyncStage.HEART_RATE, 1_800L)
                    }
                }
            }
            return
        }

        // 6. SpO2 live (34-11 / 34-00) & batch sync (34-FA)
        if (value[0] == GloryFitProtocol.CMD_SPO2) {
            if (GloryFitProtocol.isSpo2EndPacket(value)) {
                appendLog("SPO2", "SpO2 end marker received (34-FD).")
                onStageComplete(HealthSyncStage.SPO2, timedOut = false)
            } else if (GloryFitProtocol.isSpo2MeasuringStartPacket(value)) {
                appendLog("SPO2", "Watch started live SpO2 measurement (34-11).")
            } else {
                val liveSpo2 = GloryFitProtocol.parseRealtimeSpo2Result(value)
                if (liveSpo2 != null) {
                    appendLog("SPO2 LIVE", "SpO2 reading: $liveSpo2%")
                    scope.launch {
                        try {
                            healthDb.upsertForDate(
                                dateKey = healthDb.todayDateKey(),
                                spo2Percent = liveSpo2
                            )
                            refreshHealthFlows()
                        } catch (e: Exception) {
                            appendLog("DB", "Live SpO2 SQLite error: ${e.message}", isError = true)
                        }
                    }
                    return
                }

                GloryFitProtocol.parseDatedSpo2Frame(value)?.let { frame ->
                    synchronized(syncLock) {
                        spo2ByDate[frame.dateKey] = frame.spo2
                    }
                    appendLog("SPO2", "${frame.dateKey}: ${frame.spo2}%")
                }
                if (_isSyncingHealth.value && synchronized(syncLock) { syncStage == HealthSyncStage.SPO2 }) {
                    armStageWatchdog(HealthSyncStage.SPO2, 1_600L)
                }
            }
            return
        }

        // 7. Sleep batch sync (31)
        if (value[0] == GloryFitProtocol.CMD_SLEEP) {
            if (GloryFitProtocol.isSleepEndPacket(value)) {
                appendLog("SLEEP", "Sleep end marker received (31-02).")
                onStageComplete(HealthSyncStage.SLEEP, timedOut = false)
            } else {
                GloryFitProtocol.parseDatedSleepFrame(value)?.let { frame ->
                    synchronized(syncLock) {
                        sleepByDate[frame.dateKey] = (sleepByDate[frame.dateKey] ?: 0) + frame.minutes
                    }
                }
                if (_isSyncingHealth.value && synchronized(syncLock) { syncStage == HealthSyncStage.SLEEP }) {
                    armStageWatchdog(HealthSyncStage.SLEEP, 1_800L)
                }
            }
        }
    }

    private fun sendAutomationBroadcast(hexPayload: String) {
        try {
            val intent = Intent(GloryFitProtocol.ACTION_WATCH_RX_EVENT).apply {
                putExtra(GloryFitProtocol.EXTRA_HEX_PAYLOAD, hexPayload)
                putExtra(GloryFitProtocol.EXTRA_WATCH_MAC, currentConnectedMac ?: prefs.getTargetMac())
            }
            context.sendBroadcast(intent)
        } catch (e: Exception) {
            appendLog("AUTO", "Broadcast error: ${e.message}", isError = true)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun enableNotificationInternal(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        label: String
    ) {
        val localSet = gatt.setCharacteristicNotification(characteristic, true)
        val cccd = characteristic.getDescriptor(BleConstants.CCCD_UUID)
        if (!localSet || cccd == null) {
            appendLog("DESC", "CCCD unavailable for $label", isError = true)
            finishOperation()
            return
        }

        val initiated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                BluetoothGatt.GATT_SUCCESS
        } else {
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            gatt.writeDescriptor(cccd)
        }

        if (!initiated) {
            appendLog("DESC", "Failed to write CCCD for $label", isError = true)
            finishOperation()
        }
    }

    private fun enqueueOperation(action: () -> Unit) {
        synchronized(queueLock) {
            operationQueue.addLast(action)
            if (!isOperationInProgress) {
                runNextOperationLocked()
            }
        }
    }

    private fun finishOperation() {
        synchronized(queueLock) {
            isOperationInProgress = false
            runNextOperationLocked()
        }
    }

    private fun runNextOperationLocked() {
        val next = operationQueue.pollFirst() ?: return
        isOperationInProgress = true
        next.invoke()
    }

    private fun clearQueue() {
        synchronized(queueLock) {
            operationQueue.clear()
            isOperationInProgress = false
        }
    }

    @SuppressLint("MissingPermission")
    private fun startRssiPolling() {
        stopRssiPolling()
        rssiJob = scope.launch {
            while (isActive && _connectionState.value == ConnectionState.CONNECTED) {
                if (hasBlePermissions()) {
                    bluetoothGatt?.readRemoteRssi()
                }
                delay(4_000L)
            }
        }
    }

    private fun stopRssiPolling() {
        rssiJob?.cancel()
        rssiJob = null
    }

    @SuppressLint("MissingPermission")
    private fun closeGattInternal() {
        try {
            bluetoothGatt?.close()
        } catch (_: Exception) {
        }
        bluetoothGatt = null
    }

    private fun appendLog(tag: String, message: String, isError: Boolean = false) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val entry = BleLogEntry(timestamp = time, tag = tag, message = message, isError = isError)
        _logs.update { current ->
            (listOf(entry) + current).take(400)
        }
    }

    companion object {
        private const val MAX_RECONNECT_ATTEMPTS = 8
        private const val MAX_PENDING_ALERTS = 5
        private const val ALERT_STEP_TIMEOUT_MS = 1_800L
        private val RECONNECT_BACKOFF_SECONDS = listOf(5L, 10L, 20L, 30L, 45L, 60L)
    }
}
