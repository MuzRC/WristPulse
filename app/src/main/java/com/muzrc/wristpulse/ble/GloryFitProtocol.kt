package com.muzrc.wristpulse.ble

import java.util.Calendar

object GloryFitProtocol {

    const val ACTION_WATCH_RX_EVENT = "com.muzrc.wristpulse.WATCH_RX_EVENT"
    const val EXTRA_HEX_PAYLOAD = "hex"
    const val EXTRA_WATCH_MAC = "mac"

    const val ACTION_SMART_ALERT_EVENT = "com.muzrc.wristpulse.SMART_ALERT_EVENT"
    const val EXTRA_ALERT_SOURCE = "source"
    const val EXTRA_ALERT_TITLE = "title"
    const val EXTRA_ALERT_BODY = "body"

    // Confirmed UTE / GloryFit opcodes from com.yc.gloryfit log (RH281LKQMV008721)
    const val CMD_GET_FIRMWARE: Byte = 0xA1.toByte()
    const val CMD_GET_BATTERY: Byte = 0xA2.toByte()
    const val CMD_SYNC_TIME: Byte = 0xA3.toByte()
    const val CMD_STEPS: Byte = 0xB2.toByte()
    const val CMD_HEART_RATE_24H: Byte = 0xF7.toByte()
    const val CMD_SPO2: Byte = 0x34.toByte()
    const val CMD_SLEEP: Byte = 0x31.toByte()

    // Isolated notification push opcode (to be verified against GloryFit log in Phase 4C.2)
    const val CMD_PUSH_ALERT_PLACEHOLDER: Byte = 0xC2.toByte()

    private const val SUB_REQUEST_FA: Byte = 0xFA.toByte()
    private const val SUB_END_FD: Byte = 0xFD.toByte()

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
     * Confirmed Steps Sync request on 0x33F1: B2-FA.
     * Watch streams B2 ... frames ending with B2-FD-14.
     */
    fun buildSyncStepsPacket(): ByteArray = byteArrayOf(CMD_STEPS, SUB_REQUEST_FA)

    /**
     * Confirmed 24h Heart Rate Sync request on 0x33F1: F7-FA YY(hi) YY(lo) MM DD HH mm.
     * Watch streams F7 ... frames ending with F7-FD-F3.
     */
    fun buildSyncHeartRate24hPacket(calendar: Calendar = Calendar.getInstance()): ByteArray {
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val minute = calendar.get(Calendar.MINUTE)

        return byteArrayOf(
            CMD_HEART_RATE_24H,
            SUB_REQUEST_FA,
            ((year shr 8) and 0xFF).toByte(),
            (year and 0xFF).toByte(),
            month.toByte(),
            day.toByte(),
            hour.toByte(),
            minute.toByte()
        )
    }

    /**
     * Confirmed SpO2 Sync request on 0x33F1: 34-FA.
     * Watch responds with 34-FA ... frames.
     */
    fun buildSyncSpo2Packet(): ByteArray = byteArrayOf(CMD_SPO2, SUB_REQUEST_FA)

    /**
     * Confirmed Sleep Sync request on 0x33F1: 31-01.
     * Watch streams 31-01 ... frames ending with 31-02.
     */
    fun buildSyncSleepPacket(): ByteArray = byteArrayOf(CMD_SLEEP, 0x01.toByte())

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
     * Isolated Smart Alert frame builder for 0x33F1 (max 20 bytes for default BLE MTU).
     * Ready to be replaced with exact RH281LKQMV008721 WhatsApp/push bytes in Phase 4C.2.
     */
    fun buildSmartAlertPacket(sourceTag: String, title: String, body: String): ByteArray {
        val appType: Byte = when (sourceTag.lowercase()) {
            "whatsapp" -> 0x09.toByte()
            "phone" -> 0x01.toByte()
            else -> 0x00.toByte()
        }
        val compactText = "$title: $body"
            .replace(Regex("[\r\n]+"), " ")
            .trim()
        val textBytes = compactText.toByteArray(Charsets.UTF_8)
        val maxTextLen = 16
        val copyLen = textBytes.size.coerceAtMost(maxTextLen)

        val packet = ByteArray(3 + copyLen)
        packet[0] = CMD_PUSH_ALERT_PLACEHOLDER
        packet[1] = appType
        packet[2] = copyLen.toByte()
        System.arraycopy(textBytes, 0, packet, 3, copyLen)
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

    fun isStepsEndPacket(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == CMD_STEPS && bytes[1] == SUB_END_FD

    /**
     * Extracts date (YYYY-MM-DD) from a date-stamped B2 step frame if present.
     */
    fun extractStepsFrameDateKey(bytes: ByteArray): String? {
        if (bytes.size < 5 || bytes[0] != CMD_STEPS) return null
        val year = ((bytes[1].toInt() and 0xFF) shl 8) or (bytes[2].toInt() and 0xFF)
        val month = bytes[3].toInt() and 0xFF
        val day = bytes[4].toInt() and 0xFF
        if (year in 2020..2099 && month in 1..12 && day in 1..31) {
            return "%04d-%02d-%02d".format(year, month, day)
        }
        return null
    }

    /**
     * Parses a UTE/GloryFit B2 step data frame.
     * When [filterTodayOnly] is true and the frame carries a date header (YYYY MM DD),
     * frames from previous days are ignored so multi-day history is not added into today's total.
     */
    fun parseStepsFrame(
        bytes: ByteArray,
        filterTodayOnly: Boolean = true,
        today: Calendar = Calendar.getInstance()
    ): Int? {
        if (bytes.size < 4 || bytes[0] != CMD_STEPS) return null
        if (bytes[1] == SUB_END_FD || bytes[1] == SUB_REQUEST_FA) return null

        val possibleYear = ((bytes[1].toInt() and 0xFF) shl 8) or (bytes[2].toInt() and 0xFF)
        if (possibleYear in 2020..2099 && bytes.size >= 8) {
            val month = bytes[3].toInt() and 0xFF
            val day = bytes[4].toInt() and 0xFF
            if (filterTodayOnly) {
                val curYear = today.get(Calendar.YEAR)
                val curMonth = today.get(Calendar.MONTH) + 1
                val curDay = today.get(Calendar.DAY_OF_MONTH)
                if (possibleYear != curYear || month != curMonth || day != curDay) {
                    return null
                }
            }
            val steps16 = ((bytes[6].toInt() and 0xFF) shl 8) or (bytes[7].toInt() and 0xFF)
            if (steps16 in 0..100_000) return steps16
        }

        if (bytes.size >= 5) {
            val steps24 = ((bytes[2].toInt() and 0xFF) shl 16) or
                ((bytes[3].toInt() and 0xFF) shl 8) or
                (bytes[4].toInt() and 0xFF)
            if (steps24 in 0..200_000) return steps24
        }

        val steps16 = ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
        return steps16.takeIf { it in 0..100_000 }
    }

    fun isHeartRateEndPacket(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == CMD_HEART_RATE_24H && bytes[1] == SUB_END_FD

    fun parseHeartRateSamples(bytes: ByteArray): List<Int> {
        if (bytes.size < 3 || bytes[0] != CMD_HEART_RATE_24H) return emptyList()
        if (bytes[1] == SUB_END_FD || bytes[1] == SUB_REQUEST_FA) return emptyList()

        val startIdx = if (bytes.size >= 7) {
            val possibleYear = ((bytes[1].toInt() and 0xFF) shl 8) or (bytes[2].toInt() and 0xFF)
            if (possibleYear in 2020..2099) 6 else 2
        } else {
            2
        }

        val samples = mutableListOf<Int>()
        for (i in startIdx until bytes.size) {
            val bpm = bytes[i].toInt() and 0xFF
            if (bpm in 35..220) {
                samples.add(bpm)
            }
        }
        return samples
    }

    fun parseSpo2Response(bytes: ByteArray): Int? {
        if (bytes.size < 3 || bytes[0] != CMD_SPO2) return null
        if (bytes[1] == SUB_END_FD) return null

        val startIdx = if (bytes.size >= 8) {
            val yearAt2 = ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
            if (yearAt2 in 2020..2099) 7 else 2
        } else {
            2
        }

        var latestValid: Int? = null
        for (i in startIdx until bytes.size) {
            val value = bytes[i].toInt() and 0xFF
            if (value in 70..100) {
                latestValid = value
            }
        }
        return latestValid
    }

    fun isSleepEndPacket(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == CMD_SLEEP && bytes[1] == 0x02.toByte()

    fun parseSleepFrameMinutes(bytes: ByteArray): Int? {
        if (bytes.size < 4 || bytes[0] != CMD_SLEEP) return null
        if (bytes[1] == 0x02.toByte()) return null

        if (bytes.size >= 8) {
            val possibleYear = ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
            if (possibleYear in 2020..2099) {
                val mins16 = ((bytes[6].toInt() and 0xFF) shl 8) or (bytes[7].toInt() and 0xFF)
                if (mins16 in 1..960) return mins16
            }
        }

        val mins = ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
        return mins.takeIf { it in 1..960 }
    }

    private fun computeChecksum(frame: ByteArray): Byte {
        var sum = 0
        for (i in 0 until frame.size - 1) {
            sum += (frame[i].toInt() and 0xFF)
        }
        return (sum and 0xFF).toByte()
    }
}
