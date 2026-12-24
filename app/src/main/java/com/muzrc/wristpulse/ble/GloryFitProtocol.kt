package com.muzrc.wristpulse.ble

import java.util.Calendar

object GloryFitProtocol {

    const val ACTION_WATCH_RX_EVENT = "com.muzrc.wristpulse.WATCH_RX_EVENT"
    const val EXTRA_HEX_PAYLOAD = "hex"
    const val EXTRA_WATCH_MAC = "mac"

    // Confirmed UTE / GloryFit opcodes from com.yc.gloryfit log (RH281LKQMV008721)
    const val CMD_GET_FIRMWARE: Byte = 0xA1.toByte()
    const val CMD_GET_BATTERY: Byte = 0xA2.toByte()
    const val CMD_SYNC_TIME: Byte = 0xA3.toByte()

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
     * Confirmed Battery Level request on 0x33F1 (1 byte: A2).
     * Watch responds on 0x33F2 with 2 bytes: A2 <percent> (e.g. A2-3C = 60%).
     */
    fun buildGetBatteryPacket(): ByteArray = byteArrayOf(CMD_GET_BATTERY)

    /**
     * Confirmed Firmware Version request on 0x33F1 (1 byte: A1).
     * Watch responds on 0x33F2 with A1 followed by ASCII version string.
     */
    fun buildGetFirmwarePacket(): ByteArray = byteArrayOf(CMD_GET_FIRMWARE)

    /**
     * Confirmed Sync Time command on 0x33F1 (8 bytes, no checksum).
     * Format: A3 YY(hi) YY(lo) MM DD HH mm ss (e.g. A3-07-EA-0C-18-0E-2C-2F).
     */
    fun buildSyncTimePacket(calendar: Calendar = Calendar.getInstance()): ByteArray {
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val minute = calendar.get(Calendar.MINUTE)
        val second = calendar.get(Calendar.SECOND)

        return byteArrayOf(
            CMD_SYNC_TIME,
            ((year shr 8) and 0xFF).toByte(),
            (year and 0xFF).toByte(),
            month.toByte(),
            day.toByte(),
            hour.toByte(),
            minute.toByte(),
            second.toByte()
        )
    }

    /**
     * Unverified Find Watch / Vibrate placeholder frame (kept until captured from GloryFit log).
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
     * Parses watch battery response from 0x33F2: A2 <percent 0..100>.
     */
    fun parseBatteryResponse(bytes: ByteArray): Int? {
        if (bytes.size < 2 || bytes[0] != CMD_GET_BATTERY) return null
        val level = bytes[1].toInt() and 0xFF
        return if (level in 0..100) level else null
    }

    /**
     * Parses firmware version response from 0x33F2: A1 <ASCII version>.
     */
    fun parseFirmwareResponse(bytes: ByteArray): String? {
        if (bytes.size < 2 || bytes[0] != CMD_GET_FIRMWARE) return null
        return bytes.copyOfRange(1, bytes.size)
            .toString(Charsets.US_ASCII)
            .trim('\u0000', ' ')
            .takeIf { it.isNotEmpty() }
    }

    private fun computeChecksum(frame: ByteArray): Byte {
        var sum = 0
        for (i in 0 until frame.size - 1) {
            sum += (frame[i].toInt() and 0xFF)
        }
        return (sum and 0xFF).toByte()
    }
}
