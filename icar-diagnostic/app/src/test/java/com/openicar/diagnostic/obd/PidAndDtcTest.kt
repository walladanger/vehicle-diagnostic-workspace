package com.openicar.diagnostic.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PidAndDtcTest {
    @Test fun decodesRpm() = assertMeasurement("41 0C 1A F8", 1726.0, "rpm")
    @Test fun decodesSpeed() = assertMeasurement("41 0D 64", 100.0, "km/h")
    @Test fun decodesCoolantTemperature() = assertMeasurement("41 05 7B", 83.0, "°C")
    @Test fun decodesEngineLoad() = assertMeasurement("41 04 80", 50.19607843137255, "%")
    @Test fun decodesThrottle() = assertMeasurement("41 11 FF", 100.0, "%")
    @Test fun decodesMassAirFlow() = assertMeasurement("41 10 01 F4", 5.0, "g/s")
    @Test fun decodesOxygenSensorVoltage() = assertMeasurement("41 14 64 80", 0.5, "V")
    @Test fun decodesControlModuleVoltage() = assertMeasurement("41 42 30 D4", 12.5, "V")
    @Test fun decodesFuelLevel() = assertMeasurement("41 2F 80", 50.19607843137255, "%")
    @Test fun decodesOilTemperature() = assertMeasurement("41 5C 64", 60.0, "°C")

    @Test
    fun decodesStoredPowertrainCodes() {
        val response = ElmResponse.parse("03", "43 01 71 03 00 00 00\r>")
        val codes = ObdDtcDecoder.decode(response, DtcStatus.STORED)
        assertEquals(listOf("P0171", "P0300"), codes.map { it.code })
        assertEquals("System too lean, bank 1", codes.first().description)
    }

    @Test
    fun decodesPendingNetworkCode() {
        val response = ElmResponse.parse("07", "47 C1 00 00 00\r>")
        val code = ObdDtcDecoder.decode(response, DtcStatus.PENDING).single()
        assertEquals("U0100", code.code)
        assertEquals(DtcStatus.PENDING, code.status)
    }

    @Test
    fun ignoresZeroPaddingAndDuplicates() {
        val response = ElmResponse.parse("03", "43 01 71 00 00\r43 01 71\r>")
        assertEquals(1, ObdDtcDecoder.decode(response, DtcStatus.STORED).size)
    }

    @Test
    fun unknownCodeHasNoDescription() {
        assertNull(FaultCodeTables.description("P9999"))
    }

    @Test
    fun definitionsContainCoreLiveData() {
        assertTrue(listOf(0x05, 0x0C, 0x0D, 0x10, 0x11, 0x14, 0x42).all(ObdPids.definitions::containsKey))
    }

    private fun assertMeasurement(hex: String, expected: Double, unit: String) {
        val measurement = ObdPids.decode(ElmResponse.parse("01", hex)).single()
        assertEquals(expected, measurement.value, 0.0001)
        assertEquals(unit, measurement.unit)
    }
}
