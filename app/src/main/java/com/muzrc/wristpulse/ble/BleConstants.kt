package com.muzrc.wristpulse.ble

import java.util.UUID

object BleConstants {
    const val DEFAULT_WATCH_NAME = "AOLON GTR ULTRA"
    const val DEFAULT_WATCH_MAC = "78:02:B7:58:7E:F2"

    // Standard Bluetooth Battery Service
    val BATTERY_SERVICE_UUID: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    val BATTERY_LEVEL_CHAR_UUID: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")

    // GloryFit Primary Command Service (Phase 2 active)
    val GLORYFIT_SERVICE_UUID: UUID = UUID.fromString("000055ff-0000-1000-8000-00805f9b34fb")
    val GLORYFIT_TX_WRITE_UUID: UUID = UUID.fromString("000033f1-0000-1000-8000-00805f9b34fb")
    val GLORYFIT_RX_NOTIFY_UUID: UUID = UUID.fromString("000033f2-0000-1000-8000-00805f9b34fb")

    // Client Characteristic Configuration Descriptor (CCCD)
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    fun friendlyServiceName(uuid: UUID): String {
        val short = uuid.toString().lowercase()
        return when {
            short.startsWith("00001800-") -> "Generic Access (0x1800)"
            short.startsWith("00001801-") -> "Generic Attribute (0x1801)"
            short.startsWith("0000180f-") -> "Battery Service (0x180F)"
            short.startsWith("000055ff-") -> "GloryFit Main Command (0x55FF)"
            short.startsWith("000056ff-") -> "GloryFit Bulk Channel (0x56FF)"
            short.startsWith("000060ff-") -> "OEM Aux Service (0x60FF)"
            short.startsWith("000061ff-") -> "OEM Aux Service (0x61FF)"
            short.endsWith("3c17-d293-8e48-14fe2e4da212") -> "Realtek OTA/System (DO NOT TOUCH)"
            else -> "Unknown Service"
        }
    }
}
