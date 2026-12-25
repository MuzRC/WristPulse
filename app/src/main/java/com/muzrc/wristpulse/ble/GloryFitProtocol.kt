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

class AlertTransferStep(
    val payload: ByteArray,
    val expectedAckCmd: Byte,
    val expectedAckSub: Byte,
    val label: String
)

object GloryFitProtocol {

    const val ACTION_WATCH_RX_EVENT = "com.muzrc.wristpulse.WATCH_RX_EVENT"
    const val EXTRA_HEX_PAYLOAD = "hex"
    const val EXTRA_WATCH_MAC = "mac"

    const val ACTION_SMART_ALERT_EVENT = "com.muzrc.wristpulse.SMART_ALERT_EVENT"
    const val EXTRA_ALERT_SOURCE = "source"
    const val EXTRA_ALERT_TITLE = "title"
    const val EXTRA_ALERT_BODY = "body"

    // Confirmed UTE / GloryFit opcodes from com.yc.gloryfit logs (RH281LKQMV008721)
    const val CMD_GET_FIRMWARE: Byte = 0xA1.toByte()
    const val CMD_GET_BATTERY: Byte = 0xA2.toByte()
    const val CMD_SYNC_TIME: Byte = 0xA3.toByte()
    const val CMD_ALERT_TRIGGER: Byte = 0xAB.toByte()
    const val CMD_STEPS_REALTIME: Byte = 0xB1.toByte()
    const val CMD_STEPS: Byte = 0xB2.toByte()
    const val CMD_ALERT_TEXT: Byte = 0xC5.toByte()
    const val CMD_HEART_RATE_24H: Byte = 0xF7.toByte()
    const val CMD_SPO2: Byte = 0x34.toByte()
    const val CMD_SLEEP: Byte = 0x31.toByte()

    private const val SUB_REQUEST_FA: Byte = 0xFA.toByte()
    private const val SUB_END_FD: Byte = 0xFD.toByte()
    private const val SUB_HR_REALTIME: Byte = 0x03.toByte()
    private const val SUB_SPO2_START: Byte = 0x11.toByte()
    private const val SUB_SPO2_RESULT: Byte = 0x00.toByte()

    // Confirmed MessageType=7 (WhatsApp / general alert display on RH281LKQMV008721)
    private const val MSG_TYPE_WHATSAPP_CONFIRMED: Byte = 0x07.toByte()
    private const val ALERT_CHUNK_DATA_SIZE = 18
    private const val ALERT_MAX_CHARS = 62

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

    /**
     * Confirmed Find Watch / Vibrate command from GloryFit v4.0.16 log (commandType=33):
     * TX: AB00000001020701 -> RX: AB00
     */
    fun buildFindWatchPacket(): ByteArray = byteArrayOf(
        CMD_ALERT_TRIGGER,
        0x00.toByte(),
        0x00.toByte(),
        0x00.toByte(),
        0x01.toByte(),
        0x02.toByte(),
        0x07.toByte(),
        0x01.toByte()
    )

    /**
     * Confirmed Display & Vibrate trigger after C5-FD (commandType=58):
     * TX: AB00000001010000 -> RX: AB00
     */
    fun buildAlertTriggerPacket(): ByteArray = byteArrayOf(
        CMD_ALERT_TRIGGER,
        0x00.toByte(),
        0x00.toByte(),
        0x00.toByte(),
        0x01.toByte(),
        0x01.toByte(),
        0x00.toByte(),
        0x00.toByte()
    )

    /**
     * Confirmed GloryFit v4.0.16 sequential notification push (commandType=36 + 58):
     * 1. Strip emojis / non-BMP chars, encode "Title:Body" as UTF-16BE.
     * 2. Prefix with [0x07, utf16beByteLength] and chunk every 18 bytes as [C5, seq, ...].
     * 3. Terminate with [C5, FD] (watch replies C5FD07[LEN]).
     * 4. Trigger watch screen & vibration with [AB, 00, 00, 00, 01, 01, 00, 00] (watch replies AB00).
     */
    fun buildSmartAlertSteps(
        sourceTag: String,
        title: String,
        body: String
    ): List<AlertTransferStep> {
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        val rawCombined = when {
            cleanTitle.isNotEmpty() && cleanBody.isNotEmpty() -> "$cleanTitle:$cleanBody"
            cleanTitle.isNotEmpty() -> cleanTitle
            cleanBody.isNotEmpty() -> cleanBody
            else -> sourceTag.trim().ifEmpty { "WristPulse" }
        }

        val sanitized = sanitizeForWatchUtf16(rawCombined)
            .ifEmpty { sanitizeForWatchUtf16(sourceTag).ifEmpty { "WristPulse" } }
            .take(ALERT_MAX_CHARS)

        val utf16BeBytes = sanitized.toByteArray(Charsets.UTF_16BE)
        val combined = ByteArray(2 + utf16BeBytes.size)
        combined[0] = MSG_TYPE_WHATSAPP_CONFIRMED
        combined[1] = (utf16BeBytes.size and 0xFF).toByte()
        System.arraycopy(utf16BeBytes, 0, combined, 2, utf16BeBytes.size)

        val steps = mutableListOf<AlertTransferStep>()
        var offset = 0
        var seq = 0
        while (offset < combined.size) {
            val chunkLen = (combined.size - offset).coerceAtMost(ALERT_CHUNK_DATA_SIZE)
            val frame = ByteArray(2 + chunkLen)
            frame[0] = CMD_ALERT_TEXT
            frame[1] = (seq and 0xFF).toByte()
            System.arraycopy(combined, offset, frame, 2, chunkLen)

            steps.add(
                AlertTransferStep(
                    payload = frame,
                    expectedAckCmd = CMD_ALERT_TEXT,
                    expectedAckSub = (seq and 0xFF).toByte(),
                    label = "TX C5-%02X".format(seq)
                )
            )
            offset += chunkLen
            seq++
        }

        steps.add(
            AlertTransferStep(
                payload = byteArrayOf(CMD_ALERT_TEXT, SUB_END_FD),
                expectedAckCmd = CMD_ALERT_TEXT,
                expectedAckSub = SUB_END_FD,
                label = "TX C5-FD"
            )
        )

        steps.add(
            AlertTransferStep(
                payload = buildAlertTriggerPacket(),
                expectedAckCmd = CMD_ALERT_TRIGGER,
                expectedAckSub = 0x00.toByte(),
                label = "TX AB TRIG"
            )
        )

        return steps
    }

    fun isAckMatching(rxBytes: ByteArray, expectedCmd: Byte, expectedSub: Byte): Boolean =
        rxBytes.size >= 2 && rxBytes[0] == expectedCmd && rxBytes[1] == expectedSub

    fun isAbAckPacket(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == CMD_ALERT_TRIGGER && bytes[1] == 0x00.toByte()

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

    /**
     * Confirmed RH281LKQMV008721 B1 realtime hourly step push:
     * B1 [YY YY MM DD] [HH] [hour_steps_hi hour_steps_lo] ...
     * e.g. B107EA0C1914000A... -> 2026-12-25, hour 20, 10 steps in that hour.
     */
    fun parseRealtimeHourlyStepsFrame(bytes: ByteArray): DatedStepFrame? {
        if (bytes.size < 8 || bytes[0] != CMD_STEPS_REALTIME) return null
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
     * Confirmed RH281LKQMV008721 F7-03 auto/realtime HR push:
     * F7 03 [YY YY MM DD] [HH] [slot] [BPM]
     * e.g. F70307EA0C19140454 -> 2026-12-25, 20:xx, 84 BPM.
     */
    fun parseRealtimeHeartRateFrame(bytes: ByteArray): DatedHeartRateFrame? {
        if (bytes.size < 9 || bytes[0] != CMD_HEART_RATE_24H || bytes[1] != SUB_HR_REALTIME) {
            return null
        }
        val dateKey = parseDateKeyAt(bytes, 2) ?: return null
        val bpm = bytes[8].toInt() and 0xFF
        if (bpm !in 35..220) return null
        return DatedHeartRateFrame(dateKey = dateKey, samples = listOf(bpm))
    }

    /**
     * Confirmed RH281LKQMV008721 F7 24h HR batch frame:
     * F7 [YY YY MM DD] [HH] [12 BPM bytes, FF = empty]
     */
    fun parseDatedHeartRateFrame(bytes: ByteArray): DatedHeartRateFrame? {
        if (bytes.size < 7 || bytes[0] != CMD_HEART_RATE_24H) return null
        if (bytes[1] == SUB_END_FD || bytes[1] == SUB_REQUEST_FA || bytes[1] == SUB_HR_REALTIME) {
            return null
        }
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
        parseRealtimeHeartRateFrame(bytes)?.let { return it.samples }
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

    fun isSpo2MeasuringStartPacket(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == CMD_SPO2 && bytes[1] == SUB_SPO2_START

    /**
     * Confirmed RH281LKQMV008721 34-00 live SpO2 measurement result:
     * 34 00 00 [SpO2] -> e.g. 34000063 -> 99%.
     */
    fun parseRealtimeSpo2Result(bytes: ByteArray): Int? {
        if (bytes.size < 4 || bytes[0] != CMD_SPO2) return null
        if (bytes[1] != SUB_SPO2_RESULT || bytes[2] != 0x00.toByte()) return null
        val spo2 = bytes[3].toInt() and 0xFF
        return if (spo2 in 70..100) spo2 else null
    }

    /**
     * Confirmed RH281LKQMV008721 34-FA SpO2 batch frame:
     * 34 FA [YY YY MM DD] [HH] [00] [SpO2 bytes, FF = empty]
     */
    fun parseDatedSpo2Frame(bytes: ByteArray): DatedSpo2Frame? {
        if (bytes.size < 9 || bytes[0] != CMD_SPO2) return null
        if (bytes[1] == SUB_END_FD || bytes[1] == SUB_SPO2_START || bytes[1] == SUB_SPO2_RESULT) {
            return null
        }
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
        parseRealtimeSpo2Result(bytes)?.let { return it }
        parseDatedSpo2Frame(bytes)?.let { return it.spo2 }
        if (bytes.size < 3 || bytes[0] != CMD_SPO2) return null
        if (bytes[1] == SUB_END_FD || bytes[1] == SUB_SPO2_START) return null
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

    private fun sanitizeForWatchUtf16(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val code = ch.code
            if (ch.isSurrogate()) continue
            if (code in 0xFE00..0xFE0F || code == 0x200D) continue
            if (code in 0x2600..0x27BF) continue
            if (ch == '\r' || ch == '\n' || ch == '\t') {
                sb.append(' ')
            } else {
                sb.append(ch)
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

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
}
