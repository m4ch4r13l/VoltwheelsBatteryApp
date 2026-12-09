package com.example

import com.example.ble.sanitizeBleDeviceName
import com.example.model.BmsProtocolType
import com.example.model.BmsTelemetry
import com.example.protocol.DalyBmsDriver
import com.example.protocol.DalyProtocol
import com.example.protocol.GreenOeBmsDriver
import com.example.protocol.JbdGenericBmsDriver
import com.example.protocol.toHexString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MultiProtocolBmsDriversTest {

    @Test
    fun sanitizeBleDeviceName_stripsNullPaddingAndControlChars() {
        assertEquals("GOE-48V20A", sanitizeBleDeviceName("  GOE-48V20A\u0000\u0000\u0000EXTRA"))
        assertEquals("ESP32_BMS", sanitizeBleDeviceName("\u0001\u001FESP32_BMS\u007F\r\n"))
        assertNull(sanitizeBleDeviceName("\u0000\u0000   \u0007"))
        assertNull(sanitizeBleDeviceName(null))
    }

    @Test
    fun greenOe_crc32Mpeg2_matchesStandardVector() {
        val vector = "123456789".toByteArray(Charsets.US_ASCII)
        assertEquals(0x0376E6E7, GreenOeBmsDriver.calculateCrc32Mpeg2(vector))
    }

    @Test
    fun greenOe_framingReassemblyAndDecoding_worksEndToEnd() {
        val driver = GreenOeBmsDriver()
        val dirtyName = "GOE-PACK01\u0000\u0000\u0000"

        // Polling commands sanitize the device name in "id"
        val polls = driver.buildPollingCommands(dirtyName, timestampMs = 1700000000000L)
        assertEquals(2, polls.size)
        val basicJson = GreenOeBmsDriver.extractJson(polls[0])
        val ctrlJson = GreenOeBmsDriver.extractJson(polls[1])
        assertEquals(
            """{"mesId":"1700000000000|get_BasicInfo","cmd":"get_BasicInfo","id":"GOE-PACK01"}""",
            basicJson
        )
        assertEquals(
            """{"mesId":"1700000000001|get_CtrlInfo","cmd":"get_CtrlInfo","id":"GOE-PACK01"}""",
            ctrlJson
        )

        // Fragmented discharge BasicInfo response
        val rxBasicFrame = GreenOeBmsDriver.encodeFrame(
            """{"cmd":"get_BasicInfo","soc":82,"voltage":51.6,"current":14.5,"state":"discharge","bms_temp":31.4}"""
        )
        val part1 = byteArrayOf(0x00, 0xFF.toByte()) + rxBasicFrame.copyOfRange(0, 20)
        val part2 = rxBasicFrame.copyOfRange(20, rxBasicFrame.size)

        assertNull(driver.onRawBytesReceived(part1, BmsTelemetry()))
        val afterBasic = driver.onRawBytesReceived(part2, BmsTelemetry())
        assertNotNull(afterBasic)
        assertEquals(BmsProtocolType.GREEN_OE, afterBasic!!.protocolType)
        assertEquals(82.0, afterBasic.socPercent, 0.001)
        assertEquals(51.6, afterBasic.totalVoltageV, 0.001)
        assertEquals(-14.5, afterBasic.currentA, 0.001)
        assertEquals(31, afterBasic.maxTempC)
        assertTrue(afterBasic.hasTempData)

        // Charging BasicInfo with pack_temp1 fallback
        val rxChargeFrame = GreenOeBmsDriver.encodeFrame(
            """{"cmd":"get_BasicInfo","soc":84,"voltage":53.2,"current":5.0,"state":"charging","pack_temp1":28}"""
        )
        val afterCharge = driver.onRawBytesReceived(rxChargeFrame, afterBasic)
        assertNotNull(afterCharge)
        assertEquals(5.0, afterCharge!!.currentA, 0.001)
        assertEquals(28, afterCharge.maxTempC)

        // CtrlInfo response
        val rxCtrlFrame = GreenOeBmsDriver.encodeFrame(
            """{"cmd":"get_CtrlInfo","charge_mos":"on","discharge_mos":"off"}"""
        )
        val afterCtrl = driver.onRawBytesReceived(rxCtrlFrame, afterCharge)
        assertNotNull(afterCtrl)
        assertTrue(afterCtrl!!.chargeMosfetActive)
        assertFalse(afterCtrl.dischargeMosfetActive)

        // Switch commands
        val chgOff = driver.buildChargeSwitchCommand(false, afterCtrl, dirtyName, 1700000000500L)
        assertEquals(
            """{"mesId":"1700000000500|set_data","cmd":"set_data","id":"GOE-PACK01","charge_mos":"off"}""",
            GreenOeBmsDriver.extractJson(chgOff)
        )
        val dsgOn = driver.buildDischargeSwitchCommand(true, afterCtrl, dirtyName, 1700000000600L)
        assertEquals(
            """{"mesId":"1700000000600|set_data","cmd":"set_data","id":"GOE-PACK01","discharge_mos":"on"}""",
            GreenOeBmsDriver.extractJson(dsgOn)
        )

        // Corrupted CRC rejected
        val badCrc = rxCtrlFrame.copyOf()
        badCrc[badCrc.lastIndex] = (badCrc[badCrc.lastIndex].toInt() xor 0xFF).toByte()
        assertFalse(GreenOeBmsDriver.validateFrame(badCrc))
    }

    @Test
    fun jbd_fragmentedBasicInfoAnd0xE1Commands_workEndToEnd() {
        val driver = JbdGenericBmsDriver()
        assertEquals("DD A5 03 00 FF FD 77", JbdGenericBmsDriver.BASIC_INFO_REQUEST.toHexString())

        // Construct valid JBD 0x03 response with 27 payload bytes (2 NTC sensors)
        val payloadLen = 27
        val frame = ByteArray(payloadLen + 7)
        frame[0] = 0xDD.toByte()
        frame[1] = 0x03.toByte()
        frame[2] = 0x00.toByte()
        frame[3] = payloadLen.toByte()
        // Voltage = 5240 -> 52.40 V (bytes 4..5)
        frame[4] = ((5240 shr 8) and 0xFF).toByte()
        frame[5] = (5240 and 0xFF).toByte()
        // Current = -850 -> -8.50 A (signed int16 BE, bytes 6..7)
        val negCurrent = (-850).toShort().toInt() and 0xFFFF
        frame[6] = ((negCurrent shr 8) and 0xFF).toByte()
        frame[7] = (negCurrent and 0xFF).toByte()
        // SOC = 76% (byte 23)
        frame[23] = 76.toByte()
        // MOSFETs = charge ON (0x01) + discharge OFF (0x00) -> 0x01 (byte 24)
        frame[24] = 0x01.toByte()
        // NTC count = 2 (byte 26), NTC1 = 2981 (25.0°C), NTC2 = 3041 (31.0°C)
        frame[26] = 2.toByte()
        frame[27] = ((2981 shr 8) and 0xFF).toByte()
        frame[28] = (2981 and 0xFF).toByte()
        frame[29] = ((3041 shr 8) and 0xFF).toByte()
        frame[30] = (3041 and 0xFF).toByte()

        val cs = JbdGenericBmsDriver.calculateChecksum(frame, startIndex = 2, endInclusive = 3 + payloadLen)
        frame[4 + payloadLen] = ((cs shr 8) and 0xFF).toByte()
        frame[5 + payloadLen] = (cs and 0xFF).toByte()
        frame[6 + payloadLen] = 0x77.toByte()

        assertTrue(JbdGenericBmsDriver.validateResponseFrame(frame))

        // Split across 2 BLE packets (>20 bytes)
        val chunk1 = frame.copyOfRange(0, 20)
        val chunk2 = frame.copyOfRange(20, frame.size)
        assertNull(driver.onRawBytesReceived(chunk1, BmsTelemetry()))

        val telemetry = driver.onRawBytesReceived(chunk2, BmsTelemetry())
        assertNotNull(telemetry)
        assertEquals(BmsProtocolType.JBD, telemetry!!.protocolType)
        assertEquals(52.4, telemetry.totalVoltageV, 0.001)
        assertEquals(-8.5, telemetry.currentA, 0.001)
        assertEquals(76.0, telemetry.socPercent, 0.001)
        assertTrue(telemetry.chargeMosfetActive)
        assertFalse(telemetry.dischargeMosfetActive)
        assertEquals(31, telemetry.maxTempC)
        assertTrue(telemetry.hasTempData)

        // Verify 0xE1 MOSFET commands preserve the other switch state
        assertEquals(
            "DD 5A E1 02 00 00 FF 1D 77",
            JbdGenericBmsDriver.buildMosfetControlCommand(chargeEnabled = true, dischargeEnabled = true).toHexString()
        )
        assertEquals(
            "DD 5A E1 02 00 01 FF 1C 77",
            JbdGenericBmsDriver.buildMosfetControlCommand(chargeEnabled = false, dischargeEnabled = true).toHexString()
        )
        assertEquals(
            "DD 5A E1 02 00 02 FF 1B 77",
            JbdGenericBmsDriver.buildMosfetControlCommand(chargeEnabled = true, dischargeEnabled = false).toHexString()
        )
        assertEquals(
            "DD 5A E1 02 00 03 FF 1A 77",
            JbdGenericBmsDriver.buildMosfetControlCommand(chargeEnabled = false, dischargeEnabled = false).toHexString()
        )

        // Since telemetry has charge=true, discharge=false, turning charge OFF locks both (mask 0x03)
        val turnOffCharge = driver.buildChargeSwitchCommand(false, telemetry, "JBD-BMS")
        assertEquals("DD 5A E1 02 00 03 FF 1A 77", turnOffCharge.toHexString())

        // Turning discharge ON while charge=true unlocks both (mask 0x00)
        val turnOnDischarge = driver.buildDischargeSwitchCommand(true, telemetry, "JBD-BMS")
        assertEquals("DD 5A E1 02 00 00 FF 1D 77", turnOnDischarge.toHexString())
    }

    @Test
    fun dalyDriver_decodesRawChunksAndBuildsMosfetCommands() {
        val driver = DalyBmsDriver()
        val p90 = ByteArray(8)
        DalyProtocol.writeUInt16BE(p90, 0, 504) // 50.4 V
        DalyProtocol.writeUInt16BE(p90, 4, 30055) // +5.5 A
        DalyProtocol.writeUInt16BE(p90, 6, 910) // 91.0%
        val rx90 = DalyProtocol.buildResponseFrame(DalyProtocol.CMD_SOC_VOLTAGE_CURRENT, p90)

        val t1 = driver.onRawBytesReceived(rx90, BmsTelemetry())
        assertNotNull(t1)
        assertEquals(BmsProtocolType.DALY, t1!!.protocolType)
        assertEquals(50.4, t1.totalVoltageV, 0.001)
        assertEquals(5.5, t1.currentA, 0.001)
        assertEquals(91.0, t1.socPercent, 0.001)

        assertEquals(
            "A5 40 DA 08 00 00 00 00 00 00 00 00 C7",
            driver.buildChargeSwitchCommand(false, t1, "DL-123").toHexString()
        )
        assertEquals(
            "A5 40 D9 08 01 00 00 00 00 00 00 00 C7",
            driver.buildDischargeSwitchCommand(true, t1, "DL-123").toHexString()
        )
    }
}
