package com.openicar.diagnostic.performance

import com.openicar.diagnostic.telemetry.TelemetrySample
import com.openicar.diagnostic.telemetry.TelemetrySession
import com.openicar.diagnostic.telemetry.TelemetrySessionCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The g-force channels have to survive a save and reload, and - just as important - a file
 * written before they existed has to keep loading. The owner has telemetry on their Drive
 * from older builds.
 */
class GForceTelemetryTest {

    private fun sample(
        gLongitudinal: Double? = null,
        gLateral: Double? = null,
        gVertical: Double? = null
    ) = TelemetrySample(
        elapsedMillis = 1_000,
        rpm = 2_400.0,
        speed = 64.0,
        coolant = 90.0,
        voltage = 14.1,
        throttle = 22.0,
        engineLoad = 38.0,
        maf = 11.0,
        fuelTrim = 1.5,
        gLongitudinal = gLongitudinal,
        gLateral = gLateral,
        gVertical = gVertical
    )

    private fun roundTrip(sample: TelemetrySample): TelemetrySample {
        val session = TelemetrySession("t", "2026-01-01T00:00:00Z", "test", listOf(sample))
        return TelemetrySessionCodec.decode(TelemetrySessionCodec.encode(session)).samples.single()
    }

    @Test
    fun `g-force channels survive a round trip`() {
        val decoded = roundTrip(sample(-0.62, 0.41, 0.05))
        assertEquals(-0.62, decoded.gLongitudinal!!, 1e-9)
        assertEquals(0.41, decoded.gLateral!!, 1e-9)
        assertEquals(0.05, decoded.gVertical!!, 1e-9)
    }

    @Test
    fun `an uncalibrated recording stays null rather than reading as flat and level`() {
        val decoded = roundTrip(sample())
        assertNull(decoded.gLongitudinal)
        assertNull(decoded.gLateral)
        assertNull(decoded.gVertical)
    }

    @Test
    fun `telemetry written before the g-meter existed still decodes`() {
        val legacy = """
            {"format":"open-vehicle-telemetry","version":1,"title":"old","recordedAt":"x",
             "source":"obd","samples":[{"elapsedMillis":500,"rpm":800,"speed":0,"coolant":88,
             "voltage":14.2,"throttle":0,"engineLoad":18,"maf":2.1,"fuelTrim":0.5}]}
        """.trimIndent().toByteArray()
        val decoded = TelemetrySessionCodec.decode(legacy).samples.single()
        assertEquals(800.0, decoded.rpm, 1e-9)
        assertNull(decoded.gLongitudinal)
    }

    @Test
    fun `csv export carries the g-force columns`() {
        val session = TelemetrySession(
            "t", "2026-01-01T00:00:00Z", "test", listOf(sample(-0.62, 0.41, 0.05))
        )
        val csv = TelemetrySessionCodec.encodeCsv(session).toString(Charsets.UTF_8)
        val header = csv.lineSequence().first()
        val row = csv.lineSequence().drop(1).first()
        assertTrue(header.contains("g_longitudinal,g_lateral,g_vertical"))
        // The columns must line up, or a spreadsheet reads the wrong numbers.
        assertEquals(header.split(",").size, row.split(",").size)
        assertEquals(
            header.split(",").indexOf("g_lateral"),
            row.split(",").indexOf("0.41")
        )
    }
}
