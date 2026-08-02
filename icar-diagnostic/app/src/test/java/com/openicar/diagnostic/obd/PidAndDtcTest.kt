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
    @Test fun decodesCommandedEgr() = assertMeasurement("41 2C FF", 100.0, "%")
    @Test fun decodesCatalystTemperature() = assertMeasurement("41 3C 0F A0", 360.0, "°C")
    @Test fun decodesEquivalenceRatio() = assertMeasurement("41 44 80 00", 1.0, "")
    @Test fun decodesThrottleB() = assertMeasurement("41 47 FF", 100.0, "%")
    @Test fun decodesActualEngineTorque() = assertMeasurement("41 62 7D", 0.0, "%")
    // Evap vapour pressure (0x32) is signed: 0xFFFF is -1 raw → -0.25 Pa, so the
    // signed-word path must not read it as +16383.75.
    @Test fun decodesSignedEvapVaporPressure() = assertMeasurement("41 32 FF FF", -0.25, "Pa")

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
    fun decodesPermanentCode() {
        // Mode 0A permanent codes use the 4A marker; headered + count-byte framing as on CAN.
        val response = ElmResponse.parse("0A", "7E804 4A 01 02 99\r>")
        val code = ObdDtcDecoder.decode(response, DtcStatus.PERMANENT).single()
        assertEquals("P0299", code.code)
        assertEquals(DtcStatus.PERMANENT, code.status)
    }

    @Test
    fun mergeKeepsOneEntryPerCodePreferringPermanent() {
        // The same confirmed fault answers 03, 07 and 0A. The driver needs to be told it is
        // permanent (won't clear), so that label must win regardless of merge order.
        val stored = listOf(DiagnosticTroubleCode("P0299", null, DtcStatus.STORED))
        val pending = listOf(DiagnosticTroubleCode("P0299", null, DtcStatus.PENDING))
        val permanent = listOf(DiagnosticTroubleCode("P0299", null, DtcStatus.PERMANENT))

        val merged = mergeDtcsByCode(stored, pending, permanent).single()
        assertEquals("P0299", merged.code)
        assertEquals(DtcStatus.PERMANENT, merged.status)
        // Permanent read first must not be demoted by the later stored copy.
        assertEquals(DtcStatus.PERMANENT, mergeDtcsByCode(permanent, stored).single().status)
    }

    @Test
    fun mergePrefersStoredOverPendingAndKeepsDistinctCodes() {
        val merged = mergeDtcsByCode(
            listOf(DiagnosticTroubleCode("P0420", null, DtcStatus.PENDING)),
            listOf(DiagnosticTroubleCode("P0420", null, DtcStatus.STORED)),
            listOf(DiagnosticTroubleCode("P0171", null, DtcStatus.PENDING))
        )
        assertEquals(2, merged.size)
        assertEquals(DtcStatus.STORED, merged.first { it.code == "P0420" }.status)
        assertEquals(DtcStatus.PENDING, merged.first { it.code == "P0171" }.status)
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

    // --- Freeze frame (Mode 02): marker 42, PID, frame#, then data ---

    @Test
    fun decodesFreezeFrameValue() {
        val rpm = FreezeFrameDecoder.decodeValue(ElmResponse.parse("020C00", "42 0C 00 1A F8\r>"), 0x0C)
        assertEquals(1726.0, rpm!!.value, 0.0001)
        val coolant = FreezeFrameDecoder.decodeValue(ElmResponse.parse("020500", "42 05 00 7B\r>"), 0x05)
        assertEquals(83.0, coolant!!.value, 0.0001)
    }

    @Test
    fun decodesHeaderedFreezeFrameValue() {
        val rpm = FreezeFrameDecoder.decodeValue(ElmResponse.parse("020C00", "7E80742 0C 00 1A F8\r>"), 0x0C)
        assertEquals(1726.0, rpm!!.value, 0.0001)
    }

    @Test
    fun decodesFreezeFrameTriggerCode() {
        assertEquals(
            "P0299",
            FreezeFrameDecoder.decodeTriggerCode(ElmResponse.parse("020200", "7E80542 02 00 02 99\r>"))
        )
    }

    // --- Real-hardware framing: headers on (ATH1), spaces off (ATS0) ---
    // The ELM327 prefixes replies with the 11-bit CAN id (e.g. 7E8) and packs
    // in the ISO-TP length byte. These are the exact strings the VW CC returned
    // in the field logs; before the header/count-byte fixes they decoded to
    // nothing (live data blank) or the wrong code.

    @Test
    fun decodesHeaderedRpm() {
        val measurement = ObdPids.decode(ElmResponse.parse("010C", "7E804410C1AF8\r>")).single()
        assertEquals(1726.0, measurement.value, 0.0001)
        assertEquals("rpm", measurement.unit)
    }

    @Test
    fun decodesHeaderedStoredCodeWithCountByte() {
        val response = ElmResponse.parse("03", "7E80443010299\r>")
        val code = ObdDtcDecoder.decode(response, DtcStatus.STORED).single()
        assertEquals("P0299", code.code)
        assertEquals("Turbocharger or supercharger underboost", code.description)
    }

    @Test
    fun decodesHeaderedPendingCodeWithCountByte() {
        val response = ElmResponse.parse("07", "7E80447010299\r>")
        val code = ObdDtcDecoder.decode(response, DtcStatus.PENDING).single()
        assertEquals("P0299", code.code)
        assertEquals(DtcStatus.PENDING, code.status)
    }

    @Test
    fun definitionsContainCoreLiveData() {
        assertTrue(listOf(0x05, 0x0C, 0x0D, 0x10, 0x11, 0x14, 0x42).all(ObdPids.definitions::containsKey))
    }

    // --- I/M readiness monitors (Mode 01 PID 01) ---

    @Test
    fun decodesReadinessSparkIgnition() {
        // 41 01 83 07 FF 00: MIL on, 3 DTCs, spark ignition, all 3 continuous +
        // all 8 non-continuous supported (C=FF), everything complete (D=00).
        val report = ObdReadiness.decode(ElmResponse.parse("0101", "41 01 83 07 FF 00\r>"))!!
        assertTrue(report.milOn)
        assertEquals(3, report.dtcCount)
        assertTrue(!report.compressionIgnition)
        assertEquals(0, report.incompleteCount)
        assertTrue(report.allComplete)
        val catalyst = report.monitors.first { it.name == "Catalyst" }
        assertTrue(catalyst.supported && catalyst.complete)
    }

    @Test
    fun decodesReadinessIncompleteMonitors() {
        // B=07 (3 continuous supported, all complete), C=01 (only Catalyst supported),
        // D=01 (Catalyst not ready). Verdict path: exactly one incomplete monitor.
        val report = ObdReadiness.decode(ElmResponse.parse("0101", "41 01 00 07 01 01\r>"))!!
        assertTrue(!report.milOn)
        assertEquals(0, report.dtcCount)
        assertEquals(1, report.incompleteCount)
        assertTrue(!report.allComplete)
        val catalyst = report.monitors.first { it.name == "Catalyst" }
        assertTrue(catalyst.supported && !catalyst.complete)
    }

    @Test
    fun decodesReadinessDieselMonitorNames() {
        // B bit3 set -> compression ignition; the non-continuous set uses diesel names.
        val report = ObdReadiness.decode(ElmResponse.parse("0101", "41 01 00 0F 80 00\r>"))!!
        assertTrue(report.compressionIgnition)
        val egr = report.monitors.first { it.name == "EGR / VVT system" }
        assertTrue(egr.supported)
        assertTrue(report.monitors.any { it.name == "PM filter" })
    }

    private fun assertMeasurement(hex: String, expected: Double, unit: String) {
        val measurement = ObdPids.decode(ElmResponse.parse("01", hex)).single()
        assertEquals(expected, measurement.value, 0.0001)
        assertEquals(unit, measurement.unit)
    }
}
