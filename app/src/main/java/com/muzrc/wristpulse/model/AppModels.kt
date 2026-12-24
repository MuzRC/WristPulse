package com.muzrc.wristpulse.model

enum class AppLanguage(val code: String) {
    BM("bm"),
    EN("en")
}

enum class AppThemeMode(val code: String) {
    DARK("dark"),
    LIGHT("light"),
    SYSTEM("system")
}

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING
}

enum class BottomTab {
    DASHBOARD,
    CONTROL,
    LAB,
    SETTINGS
}

data class ScannedDevice(
    val name: String,
    val address: String,
    val rssi: Int
)

data class GattServiceInfo(
    val uuid: String,
    val label: String,
    val characteristicCount: Int
)

data class BleLogEntry(
    val timestamp: String,
    val tag: String,
    val message: String,
    val isError: Boolean = false
)

data class PermissionStatus(
    val bleGranted: Boolean,
    val notificationsGranted: Boolean,
    val installPackagesGranted: Boolean,
    val batteryOptimizationIgnored: Boolean = false
)

data class HealthSnapshot(
    val dateKey: String = "",
    val steps: Int? = null,
    val heartRateBpm: Int? = null,
    val spo2Percent: Int? = null,
    val sleepMinutes: Int? = null,
    val firmwareVersion: String? = null,
    val updatedAtMs: Long = 0L
)
