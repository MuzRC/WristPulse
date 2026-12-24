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

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val healthDb = HealthDatabaseHelper(context)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var bluetoothGatt: BluetoothGatt? = null
    private var rssiJob: Job? = null
    private var scanTimeoutJob: Job? = null
    private var healthSyncTimeoutJob: Job? = null
    private var currentConnectedMac: String? = null

    private val operationQueue = ArrayDeque<() -> Unit>()
    private var isOperationInProgress = false
    private val queueLock = Any()

    // Multi-frame accumulators for active health sync
    private var stepFrameSum = 0
    private var hasStepFrames = false
    private var sleepFrameSum = 0
    private var hasSleepFrames = false
    private var latestHrInSync: Int? = null
    private var latestSpo2InSync: Int? = null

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

    @SuppressLint("MissingPermission")
    fun connect(macAddress: String) {
        if (!hasBlePermissions()) {
            appendLog("PERM", "BLE permissions missing.", isError = true)
            return
        }
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            appendLog("BT", "Bluetooth adapter unavailable or turned off.", isError = true)
            return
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
            appendLog("GATT", "Connecting to $normalizedMac ...")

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

    fun syncHealthData() {
        if (_connectionState.value != ConnectionState.CONNECTED || !_gloryChannelReady.value) {
            appendLog("SYNC", "Watch channel 0x55FF not ready for health sync.", isError = true)
            return
        }
        if (_isSyncingHealth.value) return

        _isSyncingHealth.value = true
        stepFrameSum = 0
        hasStepFrames = false
        sleepFrameSum = 0
        hasSleepFrames = false
        latestHrInSync = null
        latestSpo2InSync = null

        appendLog("SYNC", "Starting health sync (FW, BAT, B2FA, F7FA, 34FA, 3101)...")

        if (_healthSnapshot.value.firmwareVersion.isNullOrBlank()) {
            writeGloryFitCommand(GloryFitProtocol.buildGetFirmwarePacket(), "TX FW")
        }
        writeGloryFitCommand(GloryFitProtocol.buildGetBatteryPacket(), "TX BAT")
        writeGloryFitCommand(GloryFitProtocol.buildSyncStepsPacket(), "TX STEP")
        writeGloryFitCommand(GloryFitProtocol.buildSyncHeartRate24hPacket(), "TX HR")
        writeGloryFitCommand(GloryFitProtocol.buildSyncSpo2Packet(), "TX SPO2")
        writeGloryFitCommand(GloryFitProtocol.buildSyncSleepPacket(), "TX SLEEP")

        healthSyncTimeoutJob?.cancel()
        healthSyncTimeoutJob = scope.launch {
            delay(7_000L)
            finalizeHealthSync("Sync window completed.")
        }
    }

    /**
     * Phase 4B: Dispatches a smart notification or phone alert to logs, MacroDroid broadcast,
     * and the connected watch channel (0x33F1).
     */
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
            val packet = GloryFitProtocol.buildSmartAlertPacket(source, cleanTitle, cleanBody)
            writeGloryFitCommand(packet, "TX ALERT")
        } else {
            appendLog("ALERT", "Watch not connected; alert logged & broadcast only.")
        }
    }

    private fun finalizeHealthSync(reason: String) {
        if (!_isSyncingHealth.value) return
        healthSyncTimeoutJob?.cancel()
        healthSyncTimeoutJob = null
        _isSyncingHealth.value = false

        val stepsToSave = if (hasStepFrames) stepFrameSum else null
        val sleepToSave = if (hasSleepFrames) sleepFrameSum else null
        if (stepsToSave != null || latestHrInSync != null || latestSpo2InSync != null || sleepToSave != null) {
            persistHealthUpdate(
                steps = stepsToSave,
                heartRateBpm = latestHrInSync,
                spo2Percent = latestSpo2InSync,
                sleepMinutes = sleepToSave
            )
        }
        appendLog("SYNC", reason)
    }

    private fun persistHealthUpdate(
        steps: Int? = null,
        heartRateBpm: Int? = null,
        spo2Percent: Int? = null,
        sleepMinutes: Int? = null,
        firmwareVersion: String? = null
    ) {
        scope.launch {
            try {
                val updated = healthDb.upsertToday(
                    steps = steps,
                    heartRateBpm = heartRateBpm,
                    spo2Percent = spo2Percent,
                    sleepMinutes = sleepMinutes,
                    firmwareVersion = firmwareVersion
                )
                _healthSnapshot.value = updated
                _healthHistory.value = healthDb.getRecentHistory(7)
            } catch (e: Exception) {
                appendLog("DB", "SQLite save error: ${e.message}", isError = true)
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
        stopScan()
        stopRssiPolling()
        healthSyncTimeoutJob?.cancel()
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
                scope.launch {
                    delay(250L)
                    if (_connectionState.value == ConnectionState.CONNECTED && _gloryChannelReady.value) {
                        writeGloryFitCommand(GloryFitProtocol.buildGetBatteryPacket(), "TX BAT")
                        if (_healthSnapshot.value.firmwareVersion.isNullOrBlank()) {
                            writeGloryFitCommand(GloryFitProtocol.buildGetFirmwarePacket(), "TX FW")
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
        healthSyncTimeoutJob?.cancel()
        _isSyncingHealth.value = false
        clearQueue()
        _connectionState.value = ConnectionState.DISCONNECTED
        _batteryLevel.value = null
        _rssi.value = null
        _gloryChannelReady.value = false
        closeGattInternal()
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
        GloryFitProtocol.parseBatteryResponse(value)?.let { level ->
            _batteryLevel.value = level
            appendLog("BAT", "Battery (GloryFit A2): $level%")
            return
        }

        GloryFitProtocol.parseFirmwareResponse(value)?.let { fw ->
            appendLog("FW", "Firmware: $fw")
            persistHealthUpdate(firmwareVersion = fw)
            return
        }

        if (value[0] == GloryFitProtocol.CMD_STEPS) {
            if (GloryFitProtocol.isStepsEndPacket(value)) {
                if (hasStepFrames) {
                    appendLog("STEP", "Steps sync finished (today): $stepFrameSum")
                    persistHealthUpdate(steps = stepFrameSum)
                } else {
                    appendLog("STEP", "Steps end marker received (0 today frames).")
                }
            } else {
                val parsed = GloryFitProtocol.parseStepsFrame(value, filterTodayOnly = true)
                if (parsed != null) {
                    stepFrameSum += parsed
                    hasStepFrames = true
                    appendLog("STEP", "Today frame +$parsed (total: $stepFrameSum)")
                } else {
                    val frameDate = GloryFitProtocol.extractStepsFrameDateKey(value)
                    if (frameDate != null) {
                        appendLog("STEP", "Skipped past-day frame ($frameDate)")
                    }
                }
            }
            return
        }

        if (value[0] == GloryFitProtocol.CMD_HEART_RATE_24H) {
            if (GloryFitProtocol.isHeartRateEndPacket(value)) {
                latestHrInSync?.let { hr ->
                    appendLog("HR", "Heart rate sync finished: $hr BPM")
                    persistHealthUpdate(heartRateBpm = hr)
                } ?: appendLog("HR", "Heart rate end marker received.")
            } else {
                val samples = GloryFitProtocol.parseHeartRateSamples(value)
                if (samples.isNotEmpty()) {
                    val lastBpm = samples.last()
                    latestHrInSync = lastBpm
                    appendLog("HR", "Samples (${samples.size}), latest: $lastBpm BPM")
                    persistHealthUpdate(heartRateBpm = lastBpm)
                }
            }
            return
        }

        if (value[0] == GloryFitProtocol.CMD_SPO2) {
            GloryFitProtocol.parseSpo2Response(value)?.let { spo2 ->
                latestSpo2InSync = spo2
                appendLog("SPO2", "SpO2: $spo2%")
                persistHealthUpdate(spo2Percent = spo2)
            }
            return
        }

        if (value[0] == GloryFitProtocol.CMD_SLEEP) {
            if (GloryFitProtocol.isSleepEndPacket(value)) {
                if (hasSleepFrames) {
                    appendLog("SLEEP", "Sleep sync finished: $sleepFrameSum min")
                    persistHealthUpdate(sleepMinutes = sleepFrameSum)
                } else {
                    appendLog("SLEEP", "Sleep end marker received (31-02).")
                }
                finalizeHealthSync("All health packets synchronized.")
            } else {
                GloryFitProtocol.parseSleepFrameMinutes(value)?.let { mins ->
                    sleepFrameSum += mins
                    hasSleepFrames = true
                    appendLog("SLEEP", "Frame +$mins min (total: $sleepFrameSum min)")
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
            (listOf(entry) + current).take(150)
        }
    }
}
