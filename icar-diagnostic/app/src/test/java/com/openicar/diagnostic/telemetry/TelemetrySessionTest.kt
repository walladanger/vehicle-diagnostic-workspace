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
