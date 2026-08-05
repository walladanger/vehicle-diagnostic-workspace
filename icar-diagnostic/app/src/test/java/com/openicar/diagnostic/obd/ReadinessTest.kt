package com.openicar.diagnostic.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadinessTest {

    @Test
    fun decodesSparkIgnitionWithMilOffAndOneIncompleteMonitor() {
        // A=00 (MIL off, 0 codes), B=07 (spark; misfire/fuel/comprehensive supported+ready),
        // C=87 (EGR, O2 heater, O2 sensor, catalyst supported), D=01 (EGR not ready yet).
        val status = ReadinessDecoder.decode(ElmResponse.parse("0101", "41 01 00 07 87 01\r>"))!!

        assertFalse(status.milOn)
        assertEquals(0, status.dtcCount)
        assertEquals(IgnitionType.SPARK, status.ignitionType)

        assertEquals(
            listOf("Misfire monitor", "Fuel system monitor", "Comprehensive component monitor"),
            status.continuousMonitors.map { it.name }
        )
        assertTrue(status.continuousMonitors.all { it.supported && it.ready })

        val egr = status.onceMonitors.first { it.name == "EGR system monitor" }
        assertTrue(egr.supported)
        assertFalse(egr.ready)

        val o2Sensor = status.onceMonitors.first { it.name == "Oxygen sensor monitor" }
        assertTrue(o2Sensor.supported)
        assertTrue(o2Sensor.ready)

        val acRefrigerant = status.onceMonitors.first { it.name == "A/C refrigerant monitor" }
        assertFalse(acRefrigerant.supported)

        // One supported monitor (EGR) isn't ready yet, so overall readiness is false.
        assertFalse(status.readyForEmissions)
    }

    @Test
    fun decodesCompressionIgnitionAllMonitorsReady() {
        // B=0F (compression bit set + misfire/fuel/comprehensive supported+ready),
        // C=AD (EGR/VVT, NMHC cat, NOx/SCR, boost, exhaust gas sensor supported), D=00 (all ready).
        val status = ReadinessDecoder.decode(ElmResponse.parse("0101", "41 01 00 0F AD 00\r>"))!!

        assertEquals(IgnitionType.COMPRESSION, status.ignitionType)
        assertEquals(
            listOf(
                "EGR/VVT system monitor",
                "NMHC catalyst monitor",
                "NOx/SCR monitor",
                "Boost pressure monitor",
                "Exhaust gas sensor monitor"
            ),
            status.onceMonitors.map { it.name }
        )
        assertTrue(status.allMonitors.filter { it.supported }.all { it.ready })
        assertTrue(status.readyForEmissions)
    }

    @Test
    fun decodesMilOnWithDtcCountAndNoSupportedMonitors() {
        // A=83 -> MIL on (bit7) + 3 stored codes (bits 0-6).
        val status = ReadinessDecoder.decode(ElmResponse.parse("0101", "41 01 83 00 00 00\r>"))!!

        assertTrue(status.milOn)
        assertEquals(3, status.dtcCount)
        assertTrue(status.supportedMonitors.isEmpty())
        // No supported monitors at all - never claim "ready for emissions" off an empty set.
        assertFalse(status.readyForEmissions)
    }

    @Test
    fun decodesHeaderedReply() {
        // Same bytes as the first test (41 01 00 07 87 01), with a CAN header (7E8) and an
        // ISO-TP length byte (06) in front - matches how the VW CC actually replies with
        // ATH1 on. Marker-scanning finds "41 01" regardless of what precedes it.
        val status = ReadinessDecoder.decode(ElmResponse.parse("0101", "7E806410100078701\r>"))!!

        assertFalse(status.milOn)
        assertEquals(IgnitionType.SPARK, status.ignitionType)
        assertTrue(status.continuousMonitors.all { it.supported && it.ready })
    }

    @Test
    fun returnsNullOnNoData() {
        assertNull(ReadinessDecoder.decode(ElmResponse.parse("0101", "NO DATA\r>")))
    }

    @Test
    fun returnsNullOnTruncatedReply() {
        // Marker found but fewer than 4 data bytes follow - don't guess, report unavailable.
        assertNull(ReadinessDecoder.decode(ElmResponse.parse("0101", "41 01 00\r>")))
    }
}
