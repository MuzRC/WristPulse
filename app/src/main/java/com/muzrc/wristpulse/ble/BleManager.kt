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
import com.muzrc.wristpulse.model.BleLogEntry
import com.muzrc.wristpulse.model.ConnectionState
import com.muzrc.wristpulse.model.GattServiceInfo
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var bluetoothGatt: BluetoothGatt? = null
    private var rssiJob: Job? = null
    private var scanTimeoutJob: Job? = null
    private var currentConnectedMac: String? = null

    private val operationQueue = ArrayDeque<() -> Unit>()
    private var isOperationInProgress = false
    private val queueLock = Any()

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

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scannedDevices = MutableStateFlow<List<ScannedDevice>>(emptyList())
    val scannedDevices: StateFlow<List<ScannedDevice>> = _scannedDevices.asStateFlow()

    private val _discoveredServices = MutableStateFlow<List<GattServiceInfo>>(emptyList())
    val discoveredServices: StateFlow<List<GattServiceInfo>> = _discoveredServices.asStateFlow()

    private val _logs = MutableStateFlow<List<BleLogEntry>>(emptyList())
    val logs: StateFlow<List<BleLogEntry>> = _logs.asStateFlow()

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

        val batteryService = gatt.getService(BleConstants.BATTERY_SERVICE_UUID)
        val batteryChar = batteryService?.getCharacteristic(BleConstants.BATTERY_LEVEL_CHAR_UUID)
        if (batteryChar != null) {
            enqueueOperation {
                val ok = gatt.readCharacteristic(batteryChar)
                if (!ok) {
                    appendLog("BAT", "Failed to initiate battery read.", isError = true)
                    finishOperation()
                }
            }
        }
        gatt.readRemoteRssi()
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

            // 1. Read & Subscribe Battery Service (0x180F -> 0x2A19)
            val batteryService = gatt.getService(BleConstants.BATTERY_SERVICE_UUID)
            val batteryChar = batteryService?.getCharacteristic(BleConstants.BATTERY_LEVEL_CHAR_UUID)
            if (batteryChar != null) {
                enqueueOperation {
                    appendLog("BAT", "Reading Battery Level (0x2A19)...")
                    val ok = gatt.readCharacteristic(batteryChar)
                    if (!ok) {
                        appendLog("BAT", "Battery read call returned false.", isError = true)
                        finishOperation()
                    }
                }
                enqueueOperation {
                    enableNotificationInternal(gatt, batteryChar, "Battery 0x2A19")
                }
            } else {
                appendLog("BAT", "Battery Service 0x180F not found.", isError = true)
            }

            // 2. Enable GloryFit RX Notifications (0x55FF -> 0x33F2)
            val gfService = gatt.getService(BleConstants.GLORYFIT_SERVICE_UUID)
            val txChar = gfService?.getCharacteristic(BleConstants.GLORYFIT_TX_WRITE_UUID)
            val rxChar = gfService?.getCharacteristic(BleConstants.GLORYFIT_RX_NOTIFY_UUID)
            if (txChar != null && rxChar != null) {
                enqueueOperation {
                    enableNotificationInternal(gatt, rxChar, "GloryFit RX 0x33F2")
                }
                _gloryChannelReady.value = true
                appendLog("GLORY", "GloryFit TX (0x33F1) & RX (0x33F2) ready.")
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
            val shortUuid = descriptor.characteristic.uuid.toString().substring(4, 8).uppercase()
            if (status == BluetoothGatt.GATT_SUCCESS) {
                appendLog("DESC", "Notifications enabled on 0x$shortUuid.")
            } else {
                appendLog("DESC", "Descriptor write failed on 0x$shortUuid (status=$status).", isError = true)
            }
            finishOperation()
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                _rssi.value = rssi
            }
        }
    }

    private fun handleDisconnectedState() {
        stopRssiPolling()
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
                val level = value[0].toInt() and 0xFF
                _batteryLevel.value = level
                appendLog("BAT", "Battery Level: $level%")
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
                val level = value[0].toInt() and 0xFF
                _batteryLevel.value = level
                appendLog("BAT", "Battery Notify: $level%")
            }

            BleConstants.GLORYFIT_RX_NOTIFY_UUID -> {
                val hex = GloryFitProtocol.toHexString(value)
                _lastRxHex.value = hex
                appendLog("RX 33F2", hex)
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
