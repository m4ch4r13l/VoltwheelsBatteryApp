package com.example.protocol

import com.example.model.BmsProtocolType
import com.example.model.BmsTelemetry
import kotlin.math.roundToInt

/**
 * Driver para BMS JBD / XiaoXiang / Jiabaida / Genéricas.
 *
 * Servicio BLE preferido: 0000ff00-0000-1000-8000-00805f9b34fb
 *   RX (Notify): 0000ff01-0000-1000-8000-00805f9b34fb
 *   TX (Write):  0000ff02-0000-1000-8000-00805f9b34fb
 *
 * Trama solicitud básica: DD A5 03 00 FF FD 77
 * Trama respuesta:        DD [cmd] [status] [len] [payload...] [csHi] [csLo] 77
 *   Checksum 16-bit BE = (0x10000 - suma(bytes[2 .. 3 + len])) & 0xFFFF
 * Control MOSFET (0xE1):  DD 5A E1 02 00 [lockMask] [csHi] [csLo] 77
 *   bit 0 (0x01) = bloquea carga, bit 1 (0x02) = bloquea descarga.
 */
class JbdGenericBmsDriver : BmsProtocolDriver {

    companion object {
        const val SERVICE_UUID = "0000ff00-0000-1000-8000-00805f9b34fb"
        const val RX_CHAR_UUID = "0000ff01-0000-1000-8000-00805f9b34fb"
        const val TX_CHAR_UUID = "0000ff02-0000-1000-8000-00805f9b34fb"

        const val START_BYTE: Byte = 0xDD.toByte()
        const val END_BYTE: Byte = 0x77.toByte()
        const val READ_MARKER: Byte = 0xA5.toByte()
        const val WRITE_MARKER: Byte = 0x5A.toByte()

        const val CMD_BASIC_INFO: Byte = 0x03.toByte()
        const val CMD_MOSFET_CONTROL: Byte = 0xE1.toByte()

        const val POLL_INTERVAL_MS = 1500L
        const val INTER_COMMAND_DELAY_MS = 200L
        const val PROBE_TIMEOUT_MS = 800L

        private const val MAX_PAYLOAD_LEN = 240
        private const val MAX_BUFFER_SIZE = 1024

        /** Solicitud de información básica: DD A5 03 00 FF FD 77 */
        val BASIC_INFO_REQUEST: ByteArray = byteArrayOf(
            0xDD.toByte(),
            0xA5.toByte(),
            0x03.toByte(),
            0x00.toByte(),
            0xFF.toByte(),
            0xFD.toByte(),
            0x77.toByte()
        )

        /**
         * Calcula el checksum JBD de 16 bits Big-Endian: (0x10000 - suma(bytes[start..endInclusive])) & 0xFFFF.
         */
        fun calculateChecksum(data: ByteArray, startIndex: Int, endInclusive: Int): Int {
            var sum = 0
            for (i in startIndex..endInclusive) {
                sum += data[i].toInt() and 0xFF
            }
            return (0x10000 - sum) and 0xFFFF
        }

        /**
         * Construye el comando 0xE1 de control MOSFET:
         * DD 5A E1 02 00 [lockMask] [csHi] [csLo] 77
         * Donde bit 0 (0x01) bloquea carga y bit 1 (0x02) bloquea descarga.
         */
        fun buildMosfetControlCommand(chargeEnabled: Boolean, dischargeEnabled: Boolean): ByteArray {
            val chargeLockBit = if (chargeEnabled) 0x00 else 0x01
            val dischargeLockBit = if (dischargeEnabled) 0x00 else 0x02
            val lockMask = chargeLockBit or dischargeLockBit

            val frame = ByteArray(9)
            frame[0] = START_BYTE
            frame[1] = WRITE_MARKER
            frame[2] = CMD_MOSFET_CONTROL
            frame[3] = 0x02
            frame[4] = 0x00
            frame[5] = lockMask.toByte()

            val checksum = calculateChecksum(frame, startIndex = 2, endInclusive = 5)
            frame[6] = ((checksum shr 8) and 0xFF).toByte()
            frame[7] = (checksum and 0xFF).toByte()
            frame[8] = END_BYTE
            return frame
        }

        /**
         * Valida una trama RX completa JBD: inicio 0xDD, fin 0x77, longitud payloadLen + 7 y checksum 16-bit BE.
         */
        fun validateResponseFrame(frame: ByteArray): Boolean {
            if (frame.size < 7) return false
            if (frame[0] != START_BYTE) return false
            val payloadLen = frame[3].toInt() and 0xFF
            val expectedTotalLen = payloadLen + 7
            if (frame.size != expectedTotalLen) return false
            if (frame[expectedTotalLen - 1] != END_BYTE) return false

            val expectedCs = calculateChecksum(frame, startIndex = 2, endInclusive = 3 + payloadLen)
            val receivedCs = ((frame[4 + payloadLen].toInt() and 0xFF) shl 8) or
                (frame[5 + payloadLen].toInt() and 0xFF)
            return expectedCs == receivedCs
        }

        private fun readUInt8(data: ByteArray, index: Int): Int = data[index].toInt() and 0xFF

        private fun readUInt16BE(data: ByteArray, index: Int): Int =
            ((data[index].toInt() and 0xFF) shl 8) or (data[index + 1].toInt() and 0xFF)

        private fun readInt16BE(data: ByteArray, index: Int): Int =
            readUInt16BE(data, index).toShort().toInt()
    }

    override val protocolType: BmsProtocolType = BmsProtocolType.JBD
    override val pollIntervalMs: Long = POLL_INTERVAL_MS
    override val interCommandDelayMs: Long = INTER_COMMAND_DELAY_MS

    private val buffer = ArrayList<Byte>(128)

    @Synchronized
    override fun reset() {
        buffer.clear()
    }

    override fun buildPollingCommands(deviceName: String, timestampMs: Long): List<ByteArray> =
        listOf(BASIC_INFO_REQUEST.copyOf())

    override fun buildChargeSwitchCommand(
        enable: Boolean,
        current: BmsTelemetry,
        deviceName: String,
        timestampMs: Long
    ): ByteArray {
        val keepDischarge = if (current.hasSwitchState) current.dischargeMosfetActive else true
        return buildMosfetControlCommand(
            chargeEnabled = enable,
            dischargeEnabled = keepDischarge
        )
    }

    override fun buildDischargeSwitchCommand(
        enable: Boolean,
        current: BmsTelemetry,
        deviceName: String,
        timestampMs: Long
    ): ByteArray {
        val keepCharge = if (current.hasSwitchState) current.chargeMosfetActive else true
        return buildMosfetControlCommand(
            chargeEnabled = keepCharge,
            dischargeEnabled = enable
        )
    }

    override fun buildSwitchRefreshCommand(deviceName: String, timestampMs: Long): ByteArray =
        BASIC_INFO_REQUEST.copyOf()

    override fun onRawBytesReceived(
        chunk: ByteArray,
        current: BmsTelemetry,
        nowMillis: Long
    ): BmsTelemetry? {
        val frames = extractCompleteFrames(chunk)
        if (frames.isEmpty()) return null

        var updated = current
        var anyApplied = false
        for (frame in frames) {
            val next = applyFrame(frame, updated, nowMillis)
            if (next != null) {
                updated = next
                anyApplied = true
            }
        }
        return if (anyApplied) updated else null
    }

    @Synchronized
    private fun extractCompleteFrames(chunk: ByteArray): List<ByteArray> {
        for (b in chunk) {
            buffer.add(b)
        }

        val validFrames = mutableListOf<ByteArray>()
        var offset = 0

        while (buffer.size - offset >= 7) {
            if (buffer[offset] == START_BYTE) {
                val payloadLen = buffer[offset + 3].toInt() and 0xFF
                if (payloadLen > MAX_PAYLOAD_LEN) {
                    offset++
                    continue
                }
                val totalLen = payloadLen + 7
                if (buffer.size - offset < totalLen) {
                    // Esperar fragmentos restantes de BLE (>20 bytes)
                    break
                }
                val candidate = ByteArray(totalLen) { i -> buffer[offset + i] }
                if (validateResponseFrame(candidate)) {
                    validFrames.add(candidate)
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
            val tail = buffer.takeLast(128)
            buffer.clear()
            buffer.addAll(tail)
        }

        return validFrames
    }

    private fun applyFrame(
        frame: ByteArray,
        current: BmsTelemetry,
        nowMillis: Long
    ): BmsTelemetry? {
        val cmd = frame[1]
        val status = readUInt8(frame, 2)
        val payloadLen = readUInt8(frame, 3)

        if (cmd == CMD_BASIC_INFO && status == 0x00 && payloadLen >= 23 && frame.size >= 30) {
            val totalVoltageV = readUInt16BE(frame, 4) / 100.0
            val currentA = readInt16BE(frame, 6) / 100.0
            val socPercent = readUInt8(frame, 23).toDouble().coerceIn(0.0, 100.0)
            val mosByte = readUInt8(frame, 24)
            val chargeActive = (mosByte and 0x01) != 0
            val dischargeActive = (mosByte and 0x02) != 0

            val payloadEndExclusive = 4 + payloadLen
            var maxTempC = current.maxTempC
            var hasTemp = current.hasTempData

            if (26 < payloadEndExclusive) {
                val ntcCount = readUInt8(frame, 26)
                val temps = mutableListOf<Double>()
                for (i in 0 until ntcCount) {
                    val idx = 27 + i * 2
                    if (idx + 1 < payloadEndExclusive) {
                        val rawK = readUInt16BE(frame, idx)
                        val tempC = (rawK - 2731) / 10.0
                        if (tempC in -50.0..150.0) {
                            temps.add(tempC)
                        }
                    }
                }
                if (temps.isNotEmpty()) {
                    maxTempC = temps.max().roundToInt()
                    hasTemp = true
                }
            }

            return current.copy(
                hasLiveData = true,
                protocolType = BmsProtocolType.JBD,
                totalVoltageV = totalVoltageV,
                currentA = currentA,
                socPercent = socPercent,
                maxTempC = maxTempC,
                hasTempData = hasTemp,
                chargeMosfetActive = chargeActive,
                dischargeMosfetActive = dischargeActive,
                hasSwitchState = true,
                lastUpdatedMillis = nowMillis
            )
        }

        // Respuesta válida de escritura (ej. ACK 0xE1)
        if (status == 0x00) {
            return current.copy(
                protocolType = BmsProtocolType.JBD,
                lastUpdatedMillis = nowMillis
            )
        }

        return null
    }
}
