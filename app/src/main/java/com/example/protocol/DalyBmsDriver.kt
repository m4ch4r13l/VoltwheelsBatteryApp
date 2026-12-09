package com.example.protocol

import com.example.model.BmsProtocolType
import com.example.model.BmsTelemetry

/**
 * Driver nativo para BMS Daly usando tramas binarias de 13 bytes (0xA5).
 * Sondea los comandos esenciales 0x90 (SOC/V/A), 0x92 (Temperaturas) y 0x93 (MOSFETs)
 * y controla Carga (0xDA) y Descarga (0xD9).
 */
class DalyBmsDriver : BmsProtocolDriver {

    companion object {
        private val ESSENTIAL_POLL_COMMANDS: List<Byte> = listOf(
            DalyProtocol.CMD_SOC_VOLTAGE_CURRENT,
            DalyProtocol.CMD_TEMPERATURES,
            DalyProtocol.CMD_MOSFET_STATUS
        )
    }

    override val protocolType: BmsProtocolType = BmsProtocolType.DALY
    override val pollIntervalMs: Long = DalyProtocol.POLL_CYCLE_INTERVAL_MS
    override val interCommandDelayMs: Long = DalyProtocol.INTER_COMMAND_DELAY_MS

    private val reassembler = DalyFrameReassembler()

    override fun reset() {
        reassembler.clear()
    }

    override fun buildPollingCommands(deviceName: String, timestampMs: Long): List<ByteArray> =
        ESSENTIAL_POLL_COMMANDS.map { DalyProtocol.buildRequestFrame(it) }

    override fun buildChargeSwitchCommand(
        enable: Boolean,
        current: BmsTelemetry,
        deviceName: String,
        timestampMs: Long
    ): ByteArray = DalyProtocol.buildChargeMosfetCommand(enable)

    override fun buildDischargeSwitchCommand(
        enable: Boolean,
        current: BmsTelemetry,
        deviceName: String,
        timestampMs: Long
    ): ByteArray = DalyProtocol.buildDischargeMosfetCommand(enable)

    override fun buildSwitchRefreshCommand(deviceName: String, timestampMs: Long): ByteArray =
        DalyProtocol.buildRequestFrame(DalyProtocol.CMD_MOSFET_STATUS)

    override fun onRawBytesReceived(
        chunk: ByteArray,
        current: BmsTelemetry,
        nowMillis: Long
    ): BmsTelemetry? {
        val frames = reassembler.feed(chunk)
        if (frames.isEmpty()) return null

        var updated = current
        var anyApplied = false
        for (frame in frames) {
            val parsed = DalyProtocol.decodeResponse(frame) ?: continue
            updated = when (parsed) {
                is DalyParsedFrame.MainStatus -> updated.copy(
                    hasLiveData = true,
                    protocolType = BmsProtocolType.DALY,
                    totalVoltageV = parsed.totalVoltageV,
                    currentA = parsed.currentA,
                    socPercent = parsed.socPercent,
                    lastUpdatedMillis = nowMillis
                )

                is DalyParsedFrame.Temperatures -> updated.copy(
                    hasLiveData = true,
                    protocolType = BmsProtocolType.DALY,
                    maxTempC = parsed.maxTempC,
                    hasTempData = true,
                    lastUpdatedMillis = nowMillis
                )

                is DalyParsedFrame.MosfetStatus -> updated.copy(
                    hasLiveData = true,
                    protocolType = BmsProtocolType.DALY,
                    chargeMosfetActive = parsed.chargeMosfetActive,
                    dischargeMosfetActive = parsed.dischargeMosfetActive,
                    hasSwitchState = true,
                    lastUpdatedMillis = nowMillis
                )

                else -> updated.copy(
                    protocolType = BmsProtocolType.DALY,
                    lastUpdatedMillis = nowMillis
                )
            }
            anyApplied = true
        }
        return if (anyApplied) updated else null
    }
}
