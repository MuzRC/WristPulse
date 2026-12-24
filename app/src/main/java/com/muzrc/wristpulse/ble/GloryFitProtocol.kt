package com.muzrc.wristpulse.ble

import java.util.Calendar

object GloryFitProtocol {

    const val ACTION_WATCH_RX_EVENT = "com.muzrc.wristpulse.WATCH_RX_EVENT"
    const val EXTRA_HEX_PAYLOAD = "hex"
    const val EXTRA_WATCH_MAC = "mac"

    /**
     * Parses a user-entered hex string (accepts spaces, dashes, colons, or 0x prefixes).
     * Returns null if invalid or empty.
     */
    fun parseHexString(input: String): ByteArray? {
        val cleaned = input
            .replace("0x", "", ignoreCase = true)
            .replace(Regex("[\\s\\-:,]+"), "")
            .trim()
        if (cleaned.isEmpty() || cleaned.length % 2 != 0) return null
        if (!cleaned.matches(Regex("^[0-9A-Fa-f]+$"))) return null

        return ByteArray(cleaned.length / 2) { index ->
            cleaned.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    fun toHexString(bytes: ByteArray): String =
        bytes.joinToString("-") { "%02X".format(it) }

    /**
     * Standard GloryFit Find Watch / Vibrate command template (20-byte frame).
     */
    fun buildFindWatchPacket(): ByteArray {
        val packet = ByteArray(20)
        packet[0] = 0x08.toByte()
        packet[1] = 0x01.toByte()
        packet[2] = 0x01.toByte()
        packet[19] = computeChecksum(packet)
        return packet
    }

    /**
     * Standard GloryFit Sync Time command template using current phone clock (20-byte frame).
     */
    fun buildSyncTimePacket(calendar: Calendar = Calendar.getInstance()): ByteArray {
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val minute = calendar.get(Calendar.MINUTE)
        val second = calendar.get(Calendar.SECOND)

        val packet = ByteArray(20)
        packet[0] = 0x01.toByte()
        packet[1] = ((year shr 8) and 0xFF).toByte()
        packet[2] = (year and 0xFF).toByte()
        packet[3] = month.toByte()
        packet[4] = day.toByte()
        packet[5] = hour.toByte()
        packet[6] = minute.toByte()
        packet[7] = second.toByte()
        packet[19] = computeChecksum(packet)
        return packet
    }

    private fun computeChecksum(frame: ByteArray): Byte {
        var sum = 0
        for (i in 0 until frame.size - 1) {
            sum += (frame[i].toInt() and 0xFF)
        }
        return (sum and 0xFF).toByte()
    }
}
