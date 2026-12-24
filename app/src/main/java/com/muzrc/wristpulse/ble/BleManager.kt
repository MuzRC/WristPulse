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
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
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

class BleManager(private val context: Context) {

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var bluetoothGatt: BluetoothGatt? = null
    private var rssiJob: Job? = null
    private var scanTimeoutJob: Job? = null

    private val operationQueue = ArrayDeque<() -> Unit>()
    private var isOperationInProgress = false
    private val queueLock = Any()

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _batteryLevel = MutableStateFlow<Int?>(null)
    val batteryLevel: StateFlow<Int?> = _batteryLevel.asStateFlow()

    private val _rssi = MutableStateFlow<Int?>(null)
    val rssi: StateFlow<Int?> = _rssi.asStateFlow()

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
            _connectionState.value = ConnectionState.CONNECTING
            _discoveredServices.value = emptyList()
            _batteryLevel.value = null
            _rssi.value = null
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
                stopRssiPolling()
                clearQueue()
                _connectionState.value = ConnectionState.DISCONNECTED
                _batteryLevel.value = null
                _rssi.value = null
                closeGattInternal()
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
                    stopRssiPolling()
                    clearQueue()
                    _connectionState.value = ConnectionState.DISCONNECTED
                    _batteryLevel.value = null
                    _rssi.value = null
                    closeGattInternal()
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

            // Read & Subscribe Battery Service (0x180F -> 0x2A19)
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

            // Verify GloryFit channel presence (ready for Phase 2)
            val gfService = gatt.getService(BleConstants.GLORYFIT_SERVICE_UUID)
            if (gfService != null) {
                appendLog("GLORY", "GloryFit Service 0x55FF detected (TX=0x33F1, RX=0x33F2).")
            }

            startRssiPolling()
        }

        // API 33+
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            handleCharacteristicRead(characteristic, value, status)
        }

        // API < 33 fallback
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

        // API 33+
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleCharacteristicChanged(characteristic, value)
        }

        // API < 33 fallback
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
            if (status == BluetoothGatt.GATT_SUCCESS) {
                appendLog("DESC", "Notifications enabled on ${descriptor.characteristic.uuid.toString().substring(4, 8).uppercase()}.")
            } else {
                appendLog("DESC", "Descriptor write failed (status=$status).", isError = true)
            }
            finishOperation()
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                _rssi.value = rssi
            }
        }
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
                appendLog("READ", "${characteristic.uuid}: ${value.toHexString()}")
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
        if (characteristic.uuid == BleConstants.BATTERY_LEVEL_CHAR_UUID) {
            val level = value[0].toInt() and 0xFF
            _batteryLevel.value = level
            appendLog("BAT", "Battery Notify: $level%")
        } else {
            appendLog("RX", "${characteristic.uuid.toString().substring(4, 8).uppercase()}: ${value.toHexString()}")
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
            (listOf(entry) + current).take(120)
        }
    }

    private fun ByteArray.toHexString(): String =
        joinToString("-") { "%02X".format(it) }
}
