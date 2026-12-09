package com.example.protocol

import com.example.ble.sanitizeBleDeviceName
import com.example.model.BmsProtocolType
import com.example.model.BmsTelemetry
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Driver para BMS GreenOE / Zhonghui (ESP32 BLE).
 *
 * Enmarcado binario:
 *   [0x7F, 0x01, lenHi, lenLo, ...JSON_UTF8..., crc32_BE]
 *   totalLen = 2 + 2 + jsonUtf8.size + 4
 *   CRC-32/MPEG-2 (polinomio 0x04C11DB7, init 0xFFFFFFFF, MSB-first, sin reflexión, sin XOR final)
 *   calculado sobre bytes [0 .. totalLen - 5].
 */
class GreenOeBmsDriver : BmsProtocolDriver {

    companion object {
        const val SERVICE_UUID = "d337a612-f3c1-1de8-461e-352dae66914b"
        const val TX_CHAR_UUID = "b7f1f81d-2221-ef6e-ec59-8855e13c5cc8"
        const val RX_CHAR_UUID = "7ada24c7-3a37-0805-c6c9-2ee780aee6c7"

        const val HEADER_BYTE_0: Byte = 0x7F
        const val HEADER_BYTE_1: Byte = 0x01
        const val INITIAL_DELAY_MS = 350L
        const val POLL_INTERVAL_MS = 2000L
        const val INTER_COMMAND_DELAY_MS = 300L

        private const val MIN_FRAME_LEN = 10 // 4 header/len + 2 "{}" + 4 crc
        private const val MAX_FRAME_LEN = 4096
        private const val MAX_BUFFER_SIZE = 8192

        /**
         * Calcula CRC-32/MPEG-2 (polinomio 0x04C11DB7, init 0xFFFFFFFF, MSB-first, sin reflexión ni XOR final).
         */
        fun calculateCrc32Mpeg2(
            data: ByteArray,
            offset: Int = 0,
            length: Int = data.size - offset
        ): Int {
            var crc = 0xFFFFFFFF.toInt()
            val end = offset + length
            for (i in offset until end) {
                crc = crc xor ((data[i].toInt() and 0xFF) shl 24)
                repeat(8) {
                    crc = if ((crc and 0x80000000.toInt()) != 0) {
                        (crc shl 1) xor 0x04C11DB7
                    } else {
                        crc shl 1
                    }
                }
            }
            return crc
        }

        /**
         * Empaqueta una cadena JSON UTF-8 en la trama binaria GreenOE con CRC-32/MPEG-2 Big-Endian.
         */
        fun encodeFrame(json: String): ByteArray {
            val jsonBytes = json.toByteArray(Charsets.UTF_8)
            val totalLen = 2 + 2 + jsonBytes.size + 4
            val frame = ByteArray(totalLen)
            frame[0] = HEADER_BYTE_0
            frame[1] = HEADER_BYTE_1
            frame[2] = ((totalLen shr 8) and 0xFF).toByte()
            frame[3] = (totalLen and 0xFF).toByte()
            jsonBytes.copyInto(frame, destinationOffset = 4)

            val crc = calculateCrc32Mpeg2(frame, offset = 0, length = totalLen - 4)
            frame[totalLen - 4] = ((crc ushr 24) and 0xFF).toByte()
            frame[totalLen - 3] = ((crc ushr 16) and 0xFF).toByte()
            frame[totalLen - 2] = ((crc ushr 8) and 0xFF).toByte()
            frame[totalLen - 1] = (crc and 0xFF).toByte()
            return frame
        }

        /**
         * Valida cabecera [0x7F, 0x01], longitud total y CRC-32/MPEG-2 de una trama completa.
         */
        fun validateFrame(frame: ByteArray): Boolean {
            if (frame.size < MIN_FRAME_LEN || frame.size > MAX_FRAME_LEN) return false
            if (frame[0] != HEADER_BYTE_0 || frame[1] != HEADER_BYTE_1) return false
            val declaredLen = ((frame[2].toInt() and 0xFF) shl 8) or (frame[3].toInt() and 0xFF)
            if (declaredLen != frame.size) return false

            val expectedCrc = calculateCrc32Mpeg2(frame, offset = 0, length = frame.size - 4)
            val receivedCrc =
                ((frame[frame.size - 4].toInt() and 0xFF) shl 24) or
                    ((frame[frame.size - 3].toInt() and 0xFF) shl 16) or
                    ((frame[frame.size - 2].toInt() and 0xFF) shl 8) or
                    (frame[frame.size - 1].toInt() and 0xFF)
            return expectedCrc == receivedCrc
        }

        /**
         * Extrae el JSON UTF-8 de una trama validada.
         */
        fun extractJson(frame: ByteArray): String? {
            if (!validateFrame(frame)) return null
            return String(frame, 4, frame.size - 8, Charsets.UTF_8)
        }

        fun buildCommandJson(
            cmd: String,
            deviceName: String,
            timestampMs: Long,
            extraKey: String? = null,
            extraValue: String? = null
        ): String {
            val cleanId = sanitizeBleDeviceName(deviceName) ?: ""
            val mesId = "$timestampMs|$cmd"
            return buildString {
                append("{\"mesId\":\"")
                append(escapeJson(mesId))
                append("\",\"cmd\":\"")
                append(escapeJson(cmd))
                append("\",\"id\":\"")
                append(escapeJson(cleanId))
                append("\"")
                if (extraKey != null && extraValue != null) {
                    append(",\"")
                    append(escapeJson(extraKey))
                    append("\":\"")
                    append(escapeJson(extraValue))
                    append("\"")
                }
                append("}")
            }
        }

        private fun escapeJson(value: String): String = buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    else -> append(ch)
                }
            }
        }
    }

    override val protocolType: BmsProtocolType = BmsProtocolType.GREEN_OE
    override val initialDelayMs: Long = INITIAL_DELAY_MS
    override val pollIntervalMs: Long = POLL_INTERVAL_MS
    override val interCommandDelayMs: Long = INTER_COMMAND_DELAY_MS

    private val buffer = ArrayList<Byte>(256)

    @Synchronized
    override fun reset() {
        buffer.clear()
    }

    override fun buildPollingCommands(deviceName: String, timestampMs: Long): List<ByteArray> {
        val basicInfo = encodeFrame(
            buildCommandJson(
                cmd = "get_BasicInfo",
                deviceName = deviceName,
                timestampMs = timestampMs
            )
        )
        val ctrlInfo = encodeFrame(
            buildCommandJson(
                cmd = "get_CtrlInfo",
                deviceName = deviceName,
                timestampMs = timestampMs + 1
            )
        )
        return listOf(basicInfo, ctrlInfo)
    }

    override fun buildChargeSwitchCommand(
        enable: Boolean,
        current: BmsTelemetry,
        deviceName: String,
        timestampMs: Long
    ): ByteArray {
        val json = buildCommandJson(
            cmd = "set_data",
            deviceName = deviceName,
            timestampMs = timestampMs,
            extraKey = "charge_mos",
            extraValue = if (enable) "on" else "off"
        )
        return encodeFrame(json)
    }

    override fun buildDischargeSwitchCommand(
        enable: Boolean,
        current: BmsTelemetry,
        deviceName: String,
        timestampMs: Long
    ): ByteArray {
        val json = buildCommandJson(
            cmd = "set_data",
            deviceName = deviceName,
            timestampMs = timestampMs,
            extraKey = "discharge_mos",
            extraValue = if (enable) "on" else "off"
        )
        return encodeFrame(json)
    }

    override fun buildSwitchRefreshCommand(deviceName: String, timestampMs: Long): ByteArray {
        return encodeFrame(
            buildCommandJson(
                cmd = "get_CtrlInfo",
                deviceName = deviceName,
                timestampMs = timestampMs
            )
        )
    }

    override fun onRawBytesReceived(
        chunk: ByteArray,
        current: BmsTelemetry,
        nowMillis: Long
    ): BmsTelemetry? {
        val jsonPayloads = extractCompleteJsonPayloads(chunk)
        if (jsonPayloads.isEmpty()) return null

        var updated = current
        var anyApplied = false
        for (jsonStr in jsonPayloads) {
            val next = applyJsonPayload(jsonStr, updated, nowMillis)
            if (next != null) {
                updated = next
                anyApplied = true
            }
        }
        return if (anyApplied) updated else null
    }

    @Synchronized
    private fun extractCompleteJsonPayloads(chunk: ByteArray): List<String> {
        for (b in chunk) {
            buffer.add(b)
        }

        val payloads = mutableListOf<String>()
        var offset = 0

        while (buffer.size - offset >= 4) {
            if (buffer[offset] == HEADER_BYTE_0 && buffer[offset + 1] == HEADER_BYTE_1) {
                val totalLen = ((buffer[offset + 2].toInt() and 0xFF) shl 8) or
                    (buffer[offset + 3].toInt() and 0xFF)

                if (totalLen < MIN_FRAME_LEN || totalLen > MAX_FRAME_LEN) {
                    offset++
                    continue
                }

                if (buffer.size - offset < totalLen) {
                    // Trama incompleta: esperar siguientes fragmentos BLE
                    break
                }

                val candidate = ByteArray(totalLen) { i -> buffer[offset + i] }
                val json = extractJson(candidate)
                if (json != null) {
                    payloads.add(json)
                    offset += totalLen
                    continue
                }
            }
            offset++
        }

        if (offset > 0) {
            val remaining = buffer.subList(offset, buffer.size).toList()
            buffer.clear()
            buffer.addAll(remaining)
        }

        if (buffer.size > MAX_BUFFER_SIZE) {
            val tail = buffer.takeLast(512)
            buffer.clear()
            buffer.addAll(tail)
        }

        return payloads
    }

    private fun applyJsonPayload(
        jsonStr: String,
        current: BmsTelemetry,
        nowMillis: Long
    ): BmsTelemetry? {
        val root = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null
        val nestedData = root.optJSONObject("data")

        fun readDouble(vararg keys: String): Double? {
            for (key in keys) {
                optDoubleFlexible(root, key)?.let { return it }
                if (nestedData != null) {
                    optDoubleFlexible(nestedData, key)?.let { return it }
                }
            }
            return null
        }

        fun readString(vararg keys: String): String? {
            for (key in keys) {
                optStringFlexible(root, key)?.let { return it }
                if (nestedData != null) {
                    optStringFlexible(nestedData, key)?.let { return it }
                }
            }
            return null
        }

        fun readSwitchState(vararg keys: String): Boolean? {
            for (key in keys) {
                optMosBoolean(root, key)?.let { return it }
                if (nestedData != null) {
                    optMosBoolean(nestedData, key)?.let { return it }
                }
            }
            return null
        }

        val soc = readDouble("soc")
        val voltage = readDouble("voltage")
        val rawCurrent = readDouble("current")
        val stateStr = readString("state")?.lowercase()
        val temp = readDouble("bms_temp", "pack_temp1", "pack_temp", "temp")
        val chargeMos = readSwitchState("charge_mos")
        val dischargeMos = readSwitchState("discharge_mos")

        var result = current.copy(
            protocolType = BmsProtocolType.GREEN_OE,
            lastUpdatedMillis = nowMillis
        )
        var changed = false

        if (soc != null || voltage != null || rawCurrent != null || temp != null) {
            val signedCurrent = when {
                rawCurrent == null -> result.currentA
                stateStr == "discharge" || stateStr == "discharging" -> -abs(rawCurrent)
                stateStr == "charging" || stateStr == "charge" -> abs(rawCurrent)
                else -> rawCurrent
            }
            result = result.copy(
                hasLiveData = true,
                socPercent = soc?.coerceIn(0.0, 100.0) ?: result.socPercent,
                totalVoltageV = voltage ?: result.totalVoltageV,
                currentA = signedCurrent,
                maxTempC = temp?.roundToInt() ?: result.maxTempC,
                hasTempData = temp != null || result.hasTempData
            )
            changed = true
        }

        if (chargeMos != null || dischargeMos != null) {
            result = result.copy(
                hasLiveData = true,
                chargeMosfetActive = chargeMos ?: result.chargeMosfetActive,
                dischargeMosfetActive = dischargeMos ?: result.dischargeMosfetActive,
                hasSwitchState = true
            )
            changed = true
        }

        // Aunque sea un ACK de set_data sin campos nuevos, confirma que la trama GreenOE fue válida
        return if (changed || root.has("cmd") || root.has("mesId")) result else null
    }

    private fun optDoubleFlexible(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val raw = obj.opt(key) ?: return null
        return when (raw) {
            is Number -> raw.toDouble().takeIf { !it.isNaN() && !it.isInfinite() }
            is String -> raw.trim().toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
            else -> null
        }
    }

    private fun optStringFlexible(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.optString(key).takeIf { it.isNotBlank() }
    }

    private fun optMosBoolean(obj: JSONObject, key: String): Boolean? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val raw = obj.opt(key) ?: return null
        return when (raw) {
            is Boolean -> raw
            is Number -> raw.toInt() != 0
            is String -> when (raw.trim().lowercase()) {
                "on", "true", "1", "open", "enable", "enabled" -> true
                "off", "false", "0", "close", "closed", "disable", "disabled" -> false
                else -> null
            }
            else -> null
        }
    }
}
