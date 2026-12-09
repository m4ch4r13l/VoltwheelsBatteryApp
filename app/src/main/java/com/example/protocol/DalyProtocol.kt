package com.example.protocol

import java.util.Calendar
import kotlin.math.roundToInt

/**
 * Controlador del protocolo binario UART-sobre-BLE de 13 bytes para BMS Daly.
 *
 * Formato TX (13 bytes):
 *   [0xA5, 0x40, CommandID, 0x08, D0, D1, D2, D3, D4, D5, D6, D7, Checksum]
 *
 * Formato RX (13 bytes):
 *   [0xA5, 0x01, CommandID, 0x08, D0, D1, D2, D3, D4, D5, D6, D7, Checksum]
 *
 * Todos los campos multi-byte están en formato Big-Endian.
 */
object DalyProtocol {

    const val FRAME_LENGTH = 13
    const val START_FLAG: Byte = 0xA5.toByte()
    const val HOST_ADDRESS: Byte = 0x40.toByte()
    const val BMS_ADDRESS: Byte = 0x01.toByte()
    const val DATA_LENGTH: Byte = 0x08.toByte()

    // Comandos de lectura (telemetría)
    const val CMD_SOC_VOLTAGE_CURRENT: Byte = 0x90.toByte()
    const val CMD_CELL_EXTREMES: Byte = 0x91.toByte()
    const val CMD_TEMPERATURES: Byte = 0x92.toByte()
    const val CMD_MOSFET_STATUS: Byte = 0x93.toByte()
    const val CMD_PACK_CONFIG: Byte = 0x94.toByte()
    const val CMD_CELL_VOLTAGES: Byte = 0x95.toByte()

    // Comandos de escritura / configuración de la BMS Daly
    const val CMD_RESET_BMS: Byte = 0x00.toByte()
    const val CMD_WRITE_CELL_VOLTAGE_LIMITS: Byte = 0x10.toByte()
    const val CMD_WRITE_CURRENT_LIMITS: Byte = 0x12.toByte()
    const val CMD_WRITE_TEMP_LIMITS: Byte = 0x13.toByte()
    const val CMD_WRITE_PACK_CONFIG: Byte = 0x15.toByte()
    const val CMD_WRITE_BALANCE_CONFIG: Byte = 0x16.toByte()
    const val CMD_WRITE_SOC: Byte = 0x21.toByte()
    const val CMD_WRITE_DISCHARGE_MOS: Byte = 0xD9.toByte()
    const val CMD_WRITE_CHARGE_MOS: Byte = 0xDA.toByte()

    /** Secuencia de comandos consultados periódicamente cada 1500 ms (200 ms entre comandos). */
    val POLLING_COMMANDS: List<Byte> = listOf(
        CMD_SOC_VOLTAGE_CURRENT,
        CMD_CELL_EXTREMES,
        CMD_TEMPERATURES,
        CMD_MOSFET_STATUS,
        CMD_PACK_CONFIG,
        CMD_CELL_VOLTAGES
    )

    const val POLL_CYCLE_INTERVAL_MS = 1500L
    const val INTER_COMMAND_DELAY_MS = 200L
    const val DELTA_WARNING_THRESHOLD_MV = 30

    /**
     * Construye una trama de solicitud TX de exactamente 13 bytes con payload en ceros.
     */
    fun buildRequestFrame(commandId: Byte): ByteArray {
        val frame = ByteArray(FRAME_LENGTH)
        frame[0] = START_FLAG
        frame[1] = HOST_ADDRESS
        frame[2] = commandId
        frame[3] = DATA_LENGTH
        frame[12] = calculateChecksum(frame)
        return frame
    }

    /**
     * Construye una trama TX de escritura/configuración de 13 bytes con 8 bytes de datos.
     */
    fun buildWriteFrame(commandId: Byte, payload8Bytes: ByteArray): ByteArray {
        require(payload8Bytes.size == 8) { "El payload TX debe tener exactamente 8 bytes." }
        val frame = ByteArray(FRAME_LENGTH)
        frame[0] = START_FLAG
        frame[1] = HOST_ADDRESS
        frame[2] = commandId
        frame[3] = DATA_LENGTH
        payload8Bytes.copyInto(frame, destinationOffset = 4)
        frame[12] = calculateChecksum(frame)
        return frame
    }

    /** Control MOSFET de Carga (0xDA): 1 = Activar, 0 = Apagar */
    fun buildChargeMosfetCommand(enable: Boolean): ByteArray {
        val payload = ByteArray(8)
        payload[0] = if (enable) 0x01 else 0x00
        return buildWriteFrame(CMD_WRITE_CHARGE_MOS, payload)
    }

    /** Control MOSFET de Descarga (0xD9): 1 = Activar, 0 = Apagar */
    fun buildDischargeMosfetCommand(enable: Boolean): ByteArray {
        val payload = ByteArray(8)
        payload[0] = if (enable) 0x01 else 0x00
        return buildWriteFrame(CMD_WRITE_DISCHARGE_MOS, payload)
    }

    /** Calibración de SOC (0x21): bytes [4..9]=YY,MM,DD,HH,mm,ss y bytes [10..11]=SOC*10 */
    fun buildSetSocCommand(socPercent: Double): ByteArray {
        val cal = Calendar.getInstance()
        val payload = ByteArray(8)
        payload[0] = (cal.get(Calendar.YEAR) - 2000).coerceIn(0, 99).toByte()
        payload[1] = (cal.get(Calendar.MONTH) + 1).toByte()
        payload[2] = cal.get(Calendar.DAY_OF_MONTH).toByte()
        payload[3] = cal.get(Calendar.HOUR_OF_DAY).toByte()
        payload[4] = cal.get(Calendar.MINUTE).toByte()
        payload[5] = cal.get(Calendar.SECOND).toByte()
        val socRaw = (socPercent.coerceIn(0.0, 100.0) * 10.0).roundToInt()
        writeUInt16BE(payload, 6, socRaw)
        return buildWriteFrame(CMD_WRITE_SOC, payload)
    }

    /** Límites de voltaje por celda (0x10): sobrevoltaje y subvoltaje en mV (Big-Endian). */
    fun buildCellVoltageLimitsCommand(
        overVoltageMv: Int,
        underVoltageMv: Int
    ): ByteArray {
        val payload = ByteArray(8)
        val ovL1 = overVoltageMv.coerceIn(3000, 4400)
        val ovL2 = (ovL1 + 50).coerceAtMost(4450)
        val uvL1 = underVoltageMv.coerceIn(2000, 3600)
        val uvL2 = (uvL1 - 100).coerceAtLeast(1900)
        writeUInt16BE(payload, 0, ovL1)
        writeUInt16BE(payload, 2, ovL2)
        writeUInt16BE(payload, 4, uvL1)
        writeUInt16BE(payload, 6, uvL2)
        return buildWriteFrame(CMD_WRITE_CELL_VOLTAGE_LIMITS, payload)
    }

    /** Configuración del pack (0x15): celdas en serie, química (0=LiFePO4, 1=Li-Ion, 2=LTO) y capacidad Ah. */
    fun buildPackConfigCommand(
        cellCount: Int,
        chemistryCode: Int,
        ratedCapacityAh: Int
    ): ByteArray {
        val payload = ByteArray(8)
        payload[0] = cellCount.coerceIn(3, 24).toByte()
        payload[1] = chemistryCode.coerceIn(0, 2).toByte()
        val capacityMah = ratedCapacityAh.coerceIn(1, 500) * 1000
        writeUInt32BE(payload, 2, capacityMah)
        return buildWriteFrame(CMD_WRITE_PACK_CONFIG, payload)
    }

    /** Límites de sobrecorriente de carga y descarga (0x12) con offset Daly de 30000. */
    fun buildCurrentLimitsCommand(
        maxChargeCurrentA: Int,
        maxDischargeCurrentA: Int
    ): ByteArray {
        val payload = ByteArray(8)
        val chgRaw = 30000 + (maxChargeCurrentA.coerceIn(5, 300) * 10)
        val dsgRaw = 30000 - (maxDischargeCurrentA.coerceIn(5, 500) * 10)
        writeUInt16BE(payload, 0, chgRaw)
        writeUInt16BE(payload, 4, dsgRaw)
        return buildWriteFrame(CMD_WRITE_CURRENT_LIMITS, payload)
    }

    /** Límites de protección térmica (0x13) con offset +40°C. */
    fun buildTemperatureLimitsCommand(
        maxTempC: Int,
        minTempC: Int
    ): ByteArray {
        val payload = ByteArray(8)
        val maxRaw = (maxTempC.coerceIn(35, 85) + 40).toByte()
        val minRaw = (minTempC.coerceIn(-20, 20) + 40).toByte()
        payload[0] = maxRaw // Carga Máx
        payload[1] = minRaw // Carga Mín
        payload[2] = maxRaw // Descarga Máx
        payload[3] = minRaw // Descarga Mín
        return buildWriteFrame(CMD_WRITE_TEMP_LIMITS, payload)
    }

    /** Parámetros de balanceo activo/pasivo y umbral de diferencia entre celdas (0x16). */
    fun buildBalanceConfigCommand(
        balanceStartMv: Int,
        balanceDeltaMv: Int
    ): ByteArray {
        val payload = ByteArray(8)
        writeUInt16BE(payload, 0, balanceStartMv.coerceIn(3000, 4200))
        writeUInt16BE(payload, 2, balanceDeltaMv.coerceIn(10, 200))
        return buildWriteFrame(CMD_WRITE_BALANCE_CONFIG, payload)
    }

    /** Reinicio suave de la BMS Daly (0x00). */
    fun buildResetBmsCommand(): ByteArray = buildRequestFrame(CMD_RESET_BMS)

    /**
     * Construye una trama de respuesta RX válida de 13 bytes (usada por el simulador y pruebas).
     */
    fun buildResponseFrame(commandId: Byte, payload8Bytes: ByteArray): ByteArray {
        require(payload8Bytes.size == 8) { "El payload de datos Daly debe tener exactamente 8 bytes." }
        val frame = ByteArray(FRAME_LENGTH)
        frame[0] = START_FLAG
        frame[1] = BMS_ADDRESS
        frame[2] = commandId
        frame[3] = DATA_LENGTH
        payload8Bytes.copyInto(frame, destinationOffset = 4)
        frame[12] = calculateChecksum(frame)
        return frame
    }

    /**
     * Checksum: suma de los bytes [0..11] truncada a 1 byte (suma & 0xFF).
     */
    fun calculateChecksum(frame: ByteArray): Byte {
        require(frame.size >= FRAME_LENGTH - 1) { "Se requieren al menos 12 bytes para calcular checksum." }
        var sum = 0
        for (i in 0..11) {
            sum += frame[i].toInt() and 0xFF
        }
        return (sum and 0xFF).toByte()
    }

    /**
     * Valida una trama RX de 13 bytes:
     * - Longitud == 13
     * - byte[0] == 0xA5
     * - byte[1] == 0x01
     * - byte[12] coincide con el checksum calculado de los bytes [0..11]
     */
    fun validateResponseFrame(frame: ByteArray): Boolean {
        if (frame.size != FRAME_LENGTH) return false
        if (frame[0] != START_FLAG) return false
        if (frame[1] != BMS_ADDRESS) return false
        return frame[12] == calculateChecksum(frame)
    }

    /**
     * Decodifica una trama RX validada de 13 bytes en su objeto tipado correspondiente.
     */
    fun decodeResponse(frame: ByteArray): DalyParsedFrame? {
        if (!validateResponseFrame(frame)) return null

        return when (frame[2]) {
            CMD_SOC_VOLTAGE_CURRENT -> {
                val totalVoltageV = readUInt16BE(frame, 4) / 10.0
                val rawCurrent = readUInt16BE(frame, 8)
                val currentA = (rawCurrent - 30000) / 10.0
                val socPercent = (readUInt16BE(frame, 10) / 10.0).coerceIn(0.0, 100.0)
                DalyParsedFrame.MainStatus(
                    totalVoltageV = totalVoltageV,
                    currentA = currentA,
                    socPercent = socPercent
                )
            }

            CMD_CELL_EXTREMES -> {
                val maxCellVoltageV = readUInt16BE(frame, 4) / 1000.0
                val maxCellNumber = readUInt8(frame, 6)
                val minCellVoltageV = readUInt16BE(frame, 7) / 1000.0
                val minCellNumber = readUInt8(frame, 9)
                val deltaMv = ((maxCellVoltageV - minCellVoltageV) * 1000.0).roundToInt().coerceAtLeast(0)
                DalyParsedFrame.CellExtremes(
                    maxCellVoltageV = maxCellVoltageV,
                    maxCellNumber = maxCellNumber,
                    minCellVoltageV = minCellVoltageV,
                    minCellNumber = minCellNumber,
                    deltaMv = deltaMv
                )
            }

            CMD_TEMPERATURES -> {
                val maxTempC = readUInt8(frame, 4) - 40
                val maxTempSensor = readUInt8(frame, 5)
                val minTempC = readUInt8(frame, 6) - 40
                val minTempSensor = readUInt8(frame, 7)
                DalyParsedFrame.Temperatures(
                    maxTempC = maxTempC,
                    maxTempSensor = maxTempSensor,
                    minTempC = minTempC,
                    minTempSensor = minTempSensor
                )
            }

            CMD_MOSFET_STATUS -> {
                val stateCode = readUInt8(frame, 4)
                val chargeMosfetActive = readUInt8(frame, 5) == 1
                val dischargeMosfetActive = readUInt8(frame, 6) == 1
                DalyParsedFrame.MosfetStatus(
                    stateCode = stateCode,
                    chargeMosfetActive = chargeMosfetActive,
                    dischargeMosfetActive = dischargeMosfetActive
                )
            }

            CMD_PACK_CONFIG -> {
                val cellCount = readUInt8(frame, 4).coerceIn(0, 48)
                val tempSensorCount = readUInt8(frame, 5)
                DalyParsedFrame.PackConfig(
                    cellCount = cellCount,
                    tempSensorCount = tempSensorCount
                )
            }

            CMD_CELL_VOLTAGES -> {
                val frameNumber = readUInt8(frame, 4)
                val voltagesV = listOf(
                    readUInt16BE(frame, 5) / 1000.0,
                    readUInt16BE(frame, 7) / 1000.0,
                    readUInt16BE(frame, 9) / 1000.0
                )
                DalyParsedFrame.CellVoltagesFrame(
                    frameNumber = frameNumber,
                    voltagesV = voltagesV
                )
            }

            CMD_WRITE_CHARGE_MOS,
            CMD_WRITE_DISCHARGE_MOS,
            CMD_WRITE_SOC,
            CMD_WRITE_CELL_VOLTAGE_LIMITS,
            CMD_WRITE_CURRENT_LIMITS,
            CMD_WRITE_TEMP_LIMITS,
            CMD_WRITE_PACK_CONFIG,
            CMD_WRITE_BALANCE_CONFIG,
            CMD_RESET_BMS -> DalyParsedFrame.WriteAck(
                commandId = frame[2],
                accepted = readUInt8(frame, 4) == 1 || readUInt8(frame, 4) == 0
            )

            else -> DalyParsedFrame.Unknown(commandId = frame[2], rawFrame = frame.copyOf())
        }
    }

    fun commandLabel(commandId: Byte): String = when (commandId) {
        CMD_SOC_VOLTAGE_CURRENT -> "0x90 SOC/V/A"
        CMD_CELL_EXTREMES -> "0x91 Max/Min"
        CMD_TEMPERATURES -> "0x92 Temp"
        CMD_MOSFET_STATUS -> "0x93 MOSFET"
        CMD_PACK_CONFIG -> "0x94 Config"
        CMD_CELL_VOLTAGES -> "0x95 Celdas"
        CMD_WRITE_CHARGE_MOS -> "0xDA CHG MOS"
        CMD_WRITE_DISCHARGE_MOS -> "0xD9 DSG MOS"
        CMD_WRITE_SOC -> "0x21 Cal SOC"
        CMD_WRITE_CELL_VOLTAGE_LIMITS -> "0x10 Lim V"
        CMD_WRITE_CURRENT_LIMITS -> "0x12 Lim A"
        CMD_WRITE_TEMP_LIMITS -> "0x13 Lim °C"
        CMD_WRITE_PACK_CONFIG -> "0x15 Pack"
        CMD_WRITE_BALANCE_CONFIG -> "0x16 Balanc"
        CMD_RESET_BMS -> "0x00 Reset"
        else -> "0x%02X".format(commandId.toInt() and 0xFF)
    }

    fun readUInt8(data: ByteArray, index: Int): Int = data[index].toInt() and 0xFF

    fun readUInt16BE(data: ByteArray, highIndex: Int): Int {
        val high = data[highIndex].toInt() and 0xFF
        val low = data[highIndex + 1].toInt() and 0xFF
        return (high shl 8) or low
    }

    fun writeUInt16BE(target: ByteArray, highIndex: Int, value: Int) {
        val clamped = value.coerceIn(0, 0xFFFF)
        target[highIndex] = ((clamped shr 8) and 0xFF).toByte()
        target[highIndex + 1] = (clamped and 0xFF).toByte()
    }

    fun writeUInt32BE(target: ByteArray, startIndex: Int, value: Int) {
        target[startIndex] = ((value ushr 24) and 0xFF).toByte()
        target[startIndex + 1] = ((value ushr 16) and 0xFF).toByte()
        target[startIndex + 2] = ((value ushr 8) and 0xFF).toByte()
        target[startIndex + 3] = (value and 0xFF).toByte()
    }
}

sealed interface DalyParsedFrame {
    data class MainStatus(
        val totalVoltageV: Double,
        val currentA: Double,
        val socPercent: Double
    ) : DalyParsedFrame

    data class CellExtremes(
        val maxCellVoltageV: Double,
        val maxCellNumber: Int,
        val minCellVoltageV: Double,
        val minCellNumber: Int,
        val deltaMv: Int
    ) : DalyParsedFrame

    data class Temperatures(
        val maxTempC: Int,
        val maxTempSensor: Int,
        val minTempC: Int,
        val minTempSensor: Int
    ) : DalyParsedFrame

    data class MosfetStatus(
        val stateCode: Int,
        val chargeMosfetActive: Boolean,
        val dischargeMosfetActive: Boolean
    ) : DalyParsedFrame

    data class PackConfig(
        val cellCount: Int,
        val tempSensorCount: Int
    ) : DalyParsedFrame

    data class CellVoltagesFrame(
        val frameNumber: Int,
        val voltagesV: List<Double>
    ) : DalyParsedFrame

    data class WriteAck(
        val commandId: Byte,
        val accepted: Boolean
    ) : DalyParsedFrame

    data class Unknown(
        val commandId: Byte,
        val rawFrame: ByteArray
    ) : DalyParsedFrame {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Unknown) return false
            return commandId == other.commandId && rawFrame.contentEquals(other.rawFrame)
        }

        override fun hashCode(): Int = 31 * commandId.hashCode() + rawFrame.contentHashCode()
    }
}

/**
 * Reensamblador de tramas BLE de 13 bytes.
 */
class DalyFrameReassembler {
    private val buffer = ArrayList<Byte>(64)

    @Synchronized
    fun feed(chunk: ByteArray): List<ByteArray> {
        for (b in chunk) {
            buffer.add(b)
        }

        val validFrames = mutableListOf<ByteArray>()
        var offset = 0

        while (buffer.size - offset >= DalyProtocol.FRAME_LENGTH) {
            if (buffer[offset] == DalyProtocol.START_FLAG &&
                buffer[offset + 1] == DalyProtocol.BMS_ADDRESS
            ) {
                val candidate = ByteArray(DalyProtocol.FRAME_LENGTH) { i -> buffer[offset + i] }
                if (DalyProtocol.validateResponseFrame(candidate)) {
                    validFrames.add(candidate)
                    offset += DalyProtocol.FRAME_LENGTH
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

        if (buffer.size > 256) {
            val tail = buffer.takeLast(DalyProtocol.FRAME_LENGTH)
            buffer.clear()
            buffer.addAll(tail)
        }

        return validFrames
    }

    @Synchronized
    fun clear() {
        buffer.clear()
    }
}

/**
 * Acumulador de voltajes individuales de celdas para respuestas multi-trama del comando 0x95.
 */
class CellVoltageAccumulator {
    private val cellMap = LinkedHashMap<Int, Double>()
    private var expectedCellCount: Int = 0

    @Synchronized
    fun updateExpectedCellCount(count: Int) {
        if (count > 0) {
            expectedCellCount = count
            cellMap.keys.removeAll { it > count }
        }
    }

    @Synchronized
    fun ingestFrame(frame: DalyParsedFrame.CellVoltagesFrame): List<Pair<Int, Double>> {
        if (frame.frameNumber !in 1..16) return snapshot()
        val baseIndex = (frame.frameNumber - 1) * 3
        frame.voltagesV.forEachIndexed { slot, voltageV ->
            val cellNumber = baseIndex + slot + 1
            val withinExpected = expectedCellCount == 0 || cellNumber <= expectedCellCount
            if (withinExpected && voltageV > 0.1 && voltageV < 6.0) {
                cellMap[cellNumber] = voltageV
            }
        }
        return snapshot()
    }

    @Synchronized
    fun snapshot(): List<Pair<Int, Double>> {
        return cellMap.entries
            .sortedBy { it.key }
            .map { it.key to it.value }
    }

    @Synchronized
    fun clear() {
        cellMap.clear()
        expectedCellCount = 0
    }
}

fun ByteArray.toHexString(): String =
    joinToString(separator = " ") { byte -> "%02X".format(byte.toInt() and 0xFF) }
