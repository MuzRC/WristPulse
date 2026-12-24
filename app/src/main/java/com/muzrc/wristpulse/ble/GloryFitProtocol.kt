package com.muzrc.wristpulse.ble

import java.util.Calendar
import java.util.Locale

data class DatedStepFrame(
    val dateKey: String,
    val hour: Int,
    val steps: Int
)

data class DatedHeartRateFrame(
    val dateKey: String,
    val samples: List<Int>
)

data class DatedSpo2Frame(
    val dateKey: String,
    val spo2: Int
)

data class DatedSleepFrame(
    val dateKey: String,
    val minutes: Int
)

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

    // Isolated notification push opcode (to be verified against GloryFit HCI log)
    const val CMD_PUSH_ALERT_PLACEHOLDER: Byte = 0xC2.toByte()

    private const val SUB_REQUEST_FA: Byte = 0xFA.toByte()
    private const val SUB_END_FD: Byte = 0xFD.toByte()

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

    fun buildGetBatteryPacket(): ByteArray = byteArrayOf(CMD_GET_BATTERY)

    fun buildGetFirmwarePacket(): ByteArray = byteArrayOf(CMD_GET_FIRMWARE)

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

    fun buildSyncStepsPacket(): ByteArray = byteArrayOf(CMD_STEPS, SUB_REQUEST_FA)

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

    fun buildSyncSpo2Packet(): ByteArray = byteArrayOf(CMD_SPO2, SUB_REQUEST_FA)

    fun buildSyncSleepPacket(): ByteArray = byteArrayOf(CMD_SLEEP, 0x01.toByte())

    fun buildFindWatchPacket(): ByteArray {
        val packet = ByteArray(20)
        packet[0] = 0x08.toByte()
        packet[1] = 0x01.toByte()
        packet[2] = 0x01.toByte()
        packet[19] = computeChecksum(packet)
        return packet
    }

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

    fun parseBatteryResponse(bytes: ByteArray): Int? {
        if (bytes.size < 2 || bytes[0] != CMD_GET_BATTERY) return null
        val level = bytes[1].toInt() and 0xFF
        return if (level in 0..100) level else null
    }

    fun parseFirmwareResponse(bytes: ByteArray): String? {
        if (bytes.size < 2 || bytes[0] != CMD_GET_FIRMWARE) return null
        return bytes.copyOfRange(1, bytes.size)
            .toString(Charsets.US_ASCII)
            .trim('\u0000', ' ')
            .takeIf { it.isNotEmpty() }
    }

    fun isStepsEndPacket(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == CMD_STEPS && bytes[1] == SUB_END_FD

    fun extractStepsFrameDateKey(bytes: ByteArray): String? {
        if (bytes.size < 5 || bytes[0] != CMD_STEPS) return null
        return parseDateKeyAt(bytes, 1)
    }

    /**
     * Confirmed RH281LKQMV008721 B2 hourly frame:
     * B2 [YY YY MM DD] [HH] [steps_hi steps_lo] ...
     * e.g. B2-07-EA-0C-13-06-01-07-... -> 2026-12-19, hour 06, 263 steps.
     */
    fun parseDatedStepsFrame(bytes: ByteArray): DatedStepFrame? {
        if (bytes.size < 8 || bytes[0] != CMD_STEPS) return null
        if (bytes[1] == SUB_END_FD || bytes[1] == SUB_REQUEST_FA) return null
        val dateKey = parseDateKeyAt(bytes, 1) ?: return null
        val hour = bytes[5].toInt() and 0xFF
        val steps = ((bytes[6].toInt() and 0xFF) shl 8) or (bytes[7].toInt() and 0xFF)
        if (hour !in 0..23 || steps !in 0..100_000) return null
        return DatedStepFrame(dateKey = dateKey, hour = hour, steps = steps)
    }

    fun parseStepsFrame(
        bytes: ByteArray,
        filterTodayOnly: Boolean = true,
        today: Calendar = Calendar.getInstance()
    ): Int? {
        val dated = parseDatedStepsFrame(bytes)
        if (dated != null) {
            if (filterTodayOnly) {
                val todayKey = String.format(
                    Locale.US,
                    "%04d-%02d-%02d",
                    today.get(Calendar.YEAR),
                    today.get(Calendar.MONTH) + 1,
                    today.get(Calendar.DAY_OF_MONTH)
                )
                if (dated.dateKey != todayKey) return null
            }
            return dated.steps
        }
        return null
    }

    fun isHeartRateEndPacket(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == CMD_HEART_RATE_24H && bytes[1] == SUB_END_FD

    /**
     * Confirmed RH281LKQMV008721 F7 24h HR frame:
     * F7 [YY YY MM DD] [HH] [12 BPM bytes, FF = empty]
     */
    fun parseDatedHeartRateFrame(bytes: ByteArray): DatedHeartRateFrame? {
        if (bytes.size < 7 || bytes[0] != CMD_HEART_RATE_24H) return null
        if (bytes[1] == SUB_END_FD || bytes[1] == SUB_REQUEST_FA) return null
        val dateKey = parseDateKeyAt(bytes, 1) ?: return null
        val samples = mutableListOf<Int>()
        for (i in 6 until bytes.size) {
            val bpm = bytes[i].toInt() and 0xFF
            if (bpm in 35..220) {
                samples.add(bpm)
            }
        }
        return DatedHeartRateFrame(dateKey = dateKey, samples = samples)
    }

    fun parseHeartRateSamples(bytes: ByteArray): List<Int> {
        parseDatedHeartRateFrame(bytes)?.let { return it.samples }
        if (bytes.size < 3 || bytes[0] != CMD_HEART_RATE_24H) return emptyList()
        if (bytes[1] == SUB_END_FD || bytes[1] == SUB_REQUEST_FA) return emptyList()
        val samples = mutableListOf<Int>()
        for (i in 2 until bytes.size) {
            val bpm = bytes[i].toInt() and 0xFF
            if (bpm in 35..220) samples.add(bpm)
        }
        return samples
    }

    fun isSpo2EndPacket(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == CMD_SPO2 && bytes[1] == SUB_END_FD

    /**
     * Confirmed RH281LKQMV008721 34-FA SpO2 frame:
     * 34 FA [YY YY MM DD] [HH] [00] [SpO2 bytes, FF = empty]
     */
    fun parseDatedSpo2Frame(bytes: ByteArray): DatedSpo2Frame? {
        if (bytes.size < 9 || bytes[0] != CMD_SPO2) return null
        if (bytes[1] == SUB_END_FD) return null
        val dateKey = parseDateKeyAt(bytes, 2) ?: return null
        var latestValid: Int? = null
        for (i in 8 until bytes.size) {
            val v = bytes[i].toInt() and 0xFF
            if (v in 70..100) {
                latestValid = v
            }
        }
        return latestValid?.let { DatedSpo2Frame(dateKey = dateKey, spo2 = it) }
    }

    fun parseSpo2Response(bytes: ByteArray): Int? {
        parseDatedSpo2Frame(bytes)?.let { return it.spo2 }
        if (bytes.size < 3 || bytes[0] != CMD_SPO2) return null
        if (bytes[1] == SUB_END_FD) return null
        var latestValid: Int? = null
        for (i in 2 until bytes.size) {
            val value = bytes[i].toInt() and 0xFF
            if (value in 70..100) latestValid = value
        }
        return latestValid
    }

    fun isSleepEndPacket(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == CMD_SLEEP && bytes[1] == 0x02.toByte()

    fun parseDatedSleepFrame(bytes: ByteArray): DatedSleepFrame? {
        if (bytes.size < 8 || bytes[0] != CMD_SLEEP) return null
        if (bytes[1] == 0x02.toByte()) return null
        val dateKey = parseDateKeyAt(bytes, 2) ?: return null
        val mins16 = ((bytes[6].toInt() and 0xFF) shl 8) or (bytes[7].toInt() and 0xFF)
        if (mins16 !in 1..960) return null
        return DatedSleepFrame(dateKey = dateKey, minutes = mins16)
    }

    fun parseSleepFrameMinutes(bytes: ByteArray): Int? =
        parseDatedSleepFrame(bytes)?.minutes

    private fun parseDateKeyAt(bytes: ByteArray, offset: Int): String? {
        if (bytes.size < offset + 4) return null
        val year = ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
        val month = bytes[offset + 2].toInt() and 0xFF
        val day = bytes[offset + 3].toInt() and 0xFF
        if (year in 2020..2099 && month in 1..12 && day in 1..31) {
            return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
        }
        return null
    }

    private fun computeChecksum(frame: ByteArray): Byte {
        var sum = 0
        for (i in 0 until frame.size - 1) {
            sum += (frame[i].toInt() and 0xFF)
        }
        return (sum and 0xFF).toByte()
    }
}
