package com.example

import com.example.protocol.CellVoltageAccumulator
import com.example.protocol.DalyFrameReassembler
import com.example.protocol.DalyParsedFrame
import com.example.protocol.DalyProtocol
import com.example.protocol.toHexString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DalyProtocolTest {

    @Test
    fun buildRequestFrame_0x90_matchesDaly13ByteSpec() {
        val frame = DalyProtocol.buildRequestFrame(DalyProtocol.CMD_SOC_VOLTAGE_CURRENT)
        assertEquals(13, frame.size)
        // 0xA5 + 0x40 + 0x90 + 0x08 = 0x17D -> 0x7D
        assertEquals("A5 40 90 08 00 00 00 00 00 00 00 00 7D", frame.toHexString())
    }

    @Test
    fun decode0x90_decodesVoltageNegativeCurrentAndSoc() {
        val payload = ByteArray(8)
        DalyProtocol.writeUInt16BE(payload, 0, 486)
        DalyProtocol.writeUInt16BE(payload, 4, 29875)
        DalyProtocol.writeUInt16BE(payload, 6, 742)

        val rx = DalyProtocol.buildResponseFrame(DalyProtocol.CMD_SOC_VOLTAGE_CURRENT, payload)
        assertTrue(DalyProtocol.validateResponseFrame(rx))

        val decoded = DalyProtocol.decodeResponse(rx) as DalyParsedFrame.MainStatus
        assertEquals(48.6, decoded.totalVoltageV, 0.001)
        assertEquals(-12.5, decoded.currentA, 0.001)
        assertEquals(74.2, decoded.socPercent, 0.001)
    }

    @Test
    fun decode0x91_0x92_0x93_0x94_decodesCorrectly() {
        val p91 = ByteArray(8)
        DalyProtocol.writeUInt16BE(p91, 0, 3742)
        p91[2] = 4
        DalyProtocol.writeUInt16BE(p91, 3, 3704)
        p91[5] = 11
        val r91 = DalyProtocol.decodeResponse(
            DalyProtocol.buildResponseFrame(DalyProtocol.CMD_CELL_EXTREMES, p91)
        ) as DalyParsedFrame.CellExtremes
        assertEquals(3.742, r91.maxCellVoltageV, 0.0001)
        assertEquals(4, r91.maxCellNumber)
        assertEquals(3.704, r91.minCellVoltageV, 0.0001)
        assertEquals(11, r91.minCellNumber)
        assertEquals(38, r91.deltaMv)

        val p92 = ByteArray(8)
        p92[0] = (32 + 40).toByte()
        p92[1] = 1
        p92[2] = (26 + 40).toByte()
        p92[3] = 2
        val r92 = DalyProtocol.decodeResponse(
            DalyProtocol.buildResponseFrame(DalyProtocol.CMD_TEMPERATURES, p92)
        ) as DalyParsedFrame.Temperatures
        assertEquals(32, r92.maxTempC)
        assertEquals(26, r92.minTempC)

        val p93 = ByteArray(8)
        p93[0] = 1
        p93[1] = 1
        p93[2] = 0
        val r93 = DalyProtocol.decodeResponse(
            DalyProtocol.buildResponseFrame(DalyProtocol.CMD_MOSFET_STATUS, p93)
        ) as DalyParsedFrame.MosfetStatus
        assertTrue(r93.chargeMosfetActive)
        assertFalse(r93.dischargeMosfetActive)

        val p94 = ByteArray(8)
        p94[0] = 13
        val r94 = DalyProtocol.decodeResponse(
            DalyProtocol.buildResponseFrame(DalyProtocol.CMD_PACK_CONFIG, p94)
        ) as DalyParsedFrame.PackConfig
        assertEquals(13, r94.cellCount)
    }

    @Test
    fun writeCommands_encodeValid13ByteFrames() {
        val chgOff = DalyProtocol.buildChargeMosfetCommand(false)
        assertEquals(13, chgOff.size)
        assertEquals("A5 40 DA 08 00 00 00 00 00 00 00 00 C7", chgOff.toHexString())

        val dsgOn = DalyProtocol.buildDischargeMosfetCommand(true)
        assertEquals(13, dsgOn.size)
        assertEquals("A5 40 D9 08 01 00 00 00 00 00 00 00 C7", dsgOn.toHexString())

        val socCmd = DalyProtocol.buildSetSocCommand(95.0)
        assertEquals(13, socCmd.size)
        assertEquals(DalyProtocol.CMD_WRITE_SOC, socCmd[2])
        assertEquals(950, DalyProtocol.readUInt16BE(socCmd, 10))
        assertEquals(DalyProtocol.calculateChecksum(socCmd), socCmd[12])
    }

    @Test
    fun multiFrame0x95_accumulatesAll13CellsAcross5Frames() {
        val accumulator = CellVoltageAccumulator()
        accumulator.updateExpectedCellCount(13)

        val expectedMv = listOf(
            3720, 3718, 3725,
            3731, 3715, 3722,
            3719, 3728, 3712,
            3721, 3705, 3724,
            3716
        )

        for (frameIndex in 1..5) {
            val payload = ByteArray(8)
            payload[0] = frameIndex.toByte()
            for (slot in 0 until 3) {
                val cellIdx = (frameIndex - 1) * 3 + slot
                val mv = if (cellIdx < expectedMv.size) expectedMv[cellIdx] else 0
                DalyProtocol.writeUInt16BE(payload, 1 + slot * 2, mv)
            }
            val rx = DalyProtocol.buildResponseFrame(DalyProtocol.CMD_CELL_VOLTAGES, payload)
            val parsed = DalyProtocol.decodeResponse(rx) as DalyParsedFrame.CellVoltagesFrame
            accumulator.ingestFrame(parsed)
        }

        val result = accumulator.snapshot()
        assertEquals(13, result.size)
        assertEquals(1, result.first().first)
        assertEquals(3.720, result.first().second, 0.0001)
        assertEquals(13, result.last().first)
        assertEquals(3.716, result.last().second, 0.0001)
    }

    @Test
    fun frameReassembler_handlesSplitAndConcatenatedNotifications() {
        val reassembler = DalyFrameReassembler()
        val f1 = DalyProtocol.buildResponseFrame(DalyProtocol.CMD_PACK_CONFIG, ByteArray(8) { if (it == 0) 13 else 0 })
        val f2 = DalyProtocol.buildResponseFrame(DalyProtocol.CMD_TEMPERATURES, ByteArray(8) { if (it == 0) 65 else if (it == 2) 60 else 0 })

        val chunk1 = byteArrayOf(0x00, 0xFF.toByte()) + f1.copyOfRange(0, 7)
        val chunk2 = f1.copyOfRange(7, 13) + f2

        assertTrue(reassembler.feed(chunk1).isEmpty())
        val frames = reassembler.feed(chunk2)
        assertEquals(2, frames.size)
        assertNotNull(DalyProtocol.decodeResponse(frames[0]))
        assertNotNull(DalyProtocol.decodeResponse(frames[1]))
    }

    @Test
    fun validateResponseFrame_rejectsCorruptedChecksum() {
        val frame = DalyProtocol.buildResponseFrame(DalyProtocol.CMD_PACK_CONFIG, ByteArray(8))
        frame[12] = (frame[12].toInt() xor 0x01).toByte()
        assertFalse(DalyProtocol.validateResponseFrame(frame))
    }
}
