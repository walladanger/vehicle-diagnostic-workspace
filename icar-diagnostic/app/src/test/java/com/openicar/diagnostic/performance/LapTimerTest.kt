package com.openicar.diagnostic.performance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lap detection driven by synthetic GPS fixes.
 *
 * The line here sits at the origin facing north, so a car driving north crosses it when its
 * latitude goes from negative to positive — which makes the fixtures easy to read.
 */
class LapTimerTest {

    private val line = StartFinishLine(
        latitude = 0.0,
        longitude = 0.0,
        headingDegrees = 0.0,
        widthMeters = 40.0
    )

    private val tenMetersOfLatitude = 10.0 / 111_320.0

    /** Two fixes either side of the line, so the crossing falls halfway between them. */
    private fun crossingPair(
        startMillis: Long,
        longitudeMeters: Double = 0.0
    ): List<LapFix> {
        val longitude = longitudeMeters / 111_320.0
        return listOf(
            LapFix(startMillis, -tenMetersOfLatitude, longitude, 25.0),
            LapFix(startMillis + 1_000, tenMetersOfLatitude, longitude, 25.0)
        )
    }

    private fun LapTimer.acceptAll(fixes: List<LapFix>): Lap? =
        fixes.fold(null as Lap?) { found, fix -> accept(fix) ?: found }

    @Test
    fun `first crossing starts timing without inventing a lap`() {
        val timer = LapTimer(line)
        assertNull(timer.acceptAll(crossingPair(0)))
        assertTrue(timer.state.armed)
        assertTrue(timer.state.laps.isEmpty())
    }

    @Test
    fun `second crossing completes a lap`() {
        val timer = LapTimer(line)
        timer.acceptAll(crossingPair(0))
        val lap = timer.acceptAll(crossingPair(60_000))
        assertNotNull(lap)
        // Both crossings interpolate to the midpoint of their pair, so the 60 s offset
        // between the pairs is the lap time exactly.
        assertEquals(60_000L, lap!!.durationMillis)
        assertEquals(1, lap.number)
    }

    @Test
    fun `crossing time is interpolated between fixes rather than snapped to one`() {
        val timer = LapTimer(line)
        // Three quarters of the gap before the line, one quarter after: the crossing is 750 ms
        // into the second. Snapping to a fix would give 0 or 1000 and lose a lap time's worth
        // of precision.
        timer.accept(LapFix(0, -tenMetersOfLatitude * 3, 0.0, 25.0))
        timer.accept(LapFix(1_000, tenMetersOfLatitude, 0.0, 25.0))
        assertEquals(750L, timer.state.currentLapStartedAtMillis)
    }

    @Test
    fun `crossing the wrong way does not count`() {
        val timer = LapTimer(line)
        timer.acceptAll(crossingPair(0))
        // Rolling back through the line in the paddock: positive to negative.
        val backwards = listOf(
            LapFix(30_000, tenMetersOfLatitude, 0.0, 2.0),
            LapFix(31_000, -tenMetersOfLatitude, 0.0, 2.0)
        )
        assertNull(timer.acceptAll(backwards))
        assertTrue(timer.state.laps.isEmpty())
    }

    @Test
    fun `a crossing beyond the width of the line is ignored`() {
        val timer = LapTimer(line)
        timer.acceptAll(crossingPair(0))
        // 100 m off to the side - a parallel part of the circuit, not the start line.
        assertNull(timer.acceptAll(crossingPair(60_000, longitudeMeters = 100.0)))
        assertTrue(timer.state.laps.isEmpty())
    }

    @Test
    fun `jitter across the line does not register a second lap`() {
        val timer = LapTimer(line)
        timer.acceptAll(crossingPair(0))
        // A fix wobbling back and forth over the line while parked on it.
        assertNull(timer.acceptAll(crossingPair(3_000)))
        assertTrue(timer.state.laps.isEmpty())
    }

    @Test
    fun `best lap is the quickest and delta compares against it`() {
        val timer = LapTimer(line)
        timer.acceptAll(crossingPair(0))
        timer.acceptAll(crossingPair(90_000))   // lap 1: 90 s
        timer.acceptAll(crossingPair(160_000))  // lap 2: 70 s
        assertEquals(2, timer.state.laps.size)
        assertEquals(70_000L, timer.state.bestLap?.durationMillis)
        assertEquals(90_000L, timer.state.laps.first().durationMillis)

        // Part way round lap 3, 5 s slower than the best at this point on track.
        timer.accept(LapFix(235_500, -tenMetersOfLatitude * 5, 0.0, 25.0))
        assertEquals(75_000L, timer.state.currentLapElapsedMillis)
        assertEquals(5_000L, timer.state.deltaToBestMillis())
    }

    @Test
    fun `reset clears laps and disarms`() {
        val timer = LapTimer(line)
        timer.acceptAll(crossingPair(0))
        timer.acceptAll(crossingPair(60_000))
        timer.reset()
        assertTrue(timer.state.laps.isEmpty())
        assertTrue(!timer.state.armed)
        assertNull(timer.state.bestLap)
    }

    @Test
    fun `lap times format as a stopwatch`() {
        assertEquals("1:23.456", LapTimer.formatLapTime(83_456))
        assertEquals("0:09.000", LapTimer.formatLapTime(9_000))
        assertEquals("12:00.001", LapTimer.formatLapTime(720_001))
    }

    @Test
    fun `deltas carry an explicit sign`() {
        assertEquals("+0.842", LapTimer.formatDelta(842))
        assertEquals("-1.207", LapTimer.formatDelta(-1_207))
    }

    @Test
    fun `a line needs a heading to be placed`() {
        assertNull(LapTimer.lineAtCurrentPosition(51.5, -0.12, null))
        assertNotNull(LapTimer.lineAtCurrentPosition(51.5, -0.12, 180.0))
    }

    @Test
    fun `distance between fixes is in metres`() {
        val from = LapFix(0, 0.0, 0.0)
        val to = LapFix(0, tenMetersOfLatitude, 0.0)
        assertEquals(10.0, LapTimer.distanceMeters(from, to), 0.01)
    }
}
