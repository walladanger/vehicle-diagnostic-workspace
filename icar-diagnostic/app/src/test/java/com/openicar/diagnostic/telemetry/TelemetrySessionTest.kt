package com.openicar.diagnostic.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetrySessionTest {
    private val samples = listOf(
        TelemetrySample(0, 800.0, 0.0, 85.0, 13.8, 8.0, 18.0, 3.4, -1.0),
        TelemetrySample(1_000, 2_000.0, 45.0, 89.0, 14.0, 25.0, 48.0, 12.0, 2.0),
        TelemetrySample(2_000, 3_200.0, 82.0, 92.0, 13.9, 52.0, 76.0, 25.0, 4.0)
    )

    @Test
    fun jsonRoundTripPreservesSessionAndSamples() {
        val session = TelemetrySession("Road test", "2026-06-24T12:00:00Z", "demo", samples)
        val decoded = TelemetrySessionCodec.decode(TelemetrySessionCodec.encode(session))
        assertEquals(session, decoded)
    }

    @Test
    fun jsonRoundTripPreservesExtraPids() {
        val rich = TelemetrySample(
            0, 900.0, 10.0, 88.0, 14.0, 12.0, 30.0, 5.0, -2.0,
            fuelTrimLongTerm = 3.5, intakeManifoldPressure = 101.3,
            timingAdvance = 14.0, intakeAirTemp = 27.0, oxygenSensor = 0.45, oilTemp = 96.0
        )
        val session = TelemetrySession("Rich", "2026-06-24T12:00:00Z", "adapter", listOf(rich))
        val decoded = TelemetrySessionCodec.decode(TelemetrySessionCodec.encode(session))
        assertEquals(session, decoded)
        assertEquals(101.3, decoded.samples[0].intakeManifoldPressure, 0.0001)
        assertEquals(96.0, decoded.samples[0].oilTemp, 0.0001)
    }

    @Test
    fun decodesLegacyJsonWithoutExtraPids() {
        // A telemetry file written before the extra PIDs existed must still load,
        // with the new fields defaulting to 0.0.
        val legacy = """{"format":"open-vehicle-telemetry","version":1,"title":"old",""" +
            """"recordedAt":"now","source":"demo","samples":[{"elapsedMillis":0,"rpm":800.0,""" +
            """"speed":0.0,"coolant":85.0,"voltage":13.8,"throttle":8.0,"engineLoad":18.0,""" +
            """"maf":3.4,"fuelTrim":-1.0}]}"""
        val decoded = TelemetrySessionCodec.decode(legacy.toByteArray())
        assertEquals(1, decoded.samples.size)
        assertEquals(0.0, decoded.samples[0].oilTemp, 0.0001)
        assertEquals(0.0, decoded.samples[0].intakeManifoldPressure, 0.0001)
    }

    @Test
    fun csvContainsHeaderAndEverySample() {
        val csv = TelemetrySessionCodec.encodeCsv(
            TelemetrySession("Road test", "now", "demo", samples)
        ).toString(Charsets.UTF_8)
        assertTrue(csv.startsWith("elapsed_ms,rpm,speed_kmh"))
        assertEquals(4, csv.lineSequence().filter(String::isNotBlank).count())
        assertTrue("3200.0,82.0,92.0" in csv)
    }

    @Test
    fun analyticsCalculatesDurationRateAndMetricStatistics() {
        val analytics = TelemetryAnalyzer.analyze(
            TelemetrySession("Road test", "now", "demo", samples)
        )
        assertEquals(2_000, analytics.durationMillis)
        assertEquals(3, analytics.sampleCount)
        assertEquals(1.0, analytics.sampleRateHz, 0.0001)
        assertEquals(800.0, analytics.rpm.minimum, 0.0001)
        assertEquals(3_200.0, analytics.rpm.maximum, 0.0001)
        assertEquals(2_000.0, analytics.rpm.average, 0.0001)
        assertTrue(analytics.eventNotes.isNotEmpty())
    }

    @Test
    fun verboseAnalyticsIncludesAllMetricSections() {
        val report = TelemetryAnalyzer.analyze(
            TelemetrySession("Road test", "now", "demo", samples)
        ).verboseText()
        assertTrue("ENGINE SPEED" in report)
        assertTrue("CONTROL-MODULE VOLTAGE" in report)
        assertTrue("FUEL TRIM" in report)
        assertTrue("EVENT ANALYSIS" in report)
    }

    @Test
    fun analyzerRejectsEmptySession() {
        assertThrows(IllegalArgumentException::class.java) {
            TelemetryAnalyzer.analyze(TelemetrySession("Empty", "now", "demo", emptyList()))
        }
    }

    @Test
    fun decoderRejectsWrongFormat() {
        assertThrows(IllegalArgumentException::class.java) {
            TelemetrySessionCodec.decode("""{"format":"other","samples":[]}""".toByteArray())
        }
    }
}
