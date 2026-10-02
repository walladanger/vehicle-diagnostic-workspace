package com.openicar.diagnostic.performance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The maths behind the g-meter, checked against hand-built accelerometer vectors.
 *
 * These matter because the only other way to find a sign error is to drive the car and
 * notice that braking reads as acceleration.
 */
class GForceMeterTest {

    /** A phone standing upright in a cradle: gravity along -Y, screen facing the driver. */
    private val uprightGravity = Vector3(0.0, -STANDARD_GRAVITY, 0.0)

    private fun calibratedMeter(smoothing: Double = 1.0, offset: Double = 0.0): GForceMeter =
        GForceMeter(smoothing = smoothing, forwardOffsetDegrees = offset).also {
            assertTrue(it.calibrate(List(10) { uprightGravity }))
        }

    @Test
    fun `reports nothing until calibrated`() {
        val meter = GForceMeter()
        assertFalse(meter.isCalibrated)
        assertNull(meter.process(uprightGravity))
    }

    @Test
    fun `rejects calibration taken while moving`() {
        // 0.6 g of extra force on top of gravity - the car was clearly still accelerating.
        val moving = uprightGravity + Vector3(0.0, 0.0, 6.0)
        assertFalse(GForceMeter().calibrate(List(10) { moving }))
    }

    @Test
    fun `rejects calibration whose samples disagree`() {
        val jittering = listOf(
            uprightGravity,
            uprightGravity + Vector3(3.0, 0.0, 0.0),
            uprightGravity - Vector3(3.0, 0.0, 0.0)
        )
        assertFalse(GForceMeter().calibrate(jittering))
    }

    @Test
    fun `stationary car reads zero`() {
        val reading = calibratedMeter().process(uprightGravity)
        assertNotNull(reading)
        assertEquals(0.0, reading!!.combined, 1e-9)
    }

    @Test
    fun `acceleration is positive and braking negative along the forward axis`() {
        // For an upright phone the seed forward axis is -Y projected onto horizontal, which
        // for gravity along -Y collapses, so the basis falls back to device X as forward.
        val meter = calibratedMeter()
        val halfG = STANDARD_GRAVITY / 2.0
        val accelerating = meter.process(uprightGravity + Vector3(halfG, 0.0, 0.0))!!
        assertEquals(0.5, accelerating.longitudinal, 1e-6)

        meter.reset()
        val braking = meter.process(uprightGravity - Vector3(halfG, 0.0, 0.0))!!
        assertEquals(-0.5, braking.longitudinal, 1e-6)
    }

    @Test
    fun `cornering shows on the lateral axis and not the longitudinal one`() {
        val meter = calibratedMeter()
        // Perpendicular to the forward axis in the horizontal plane.
        val sideways = meter.process(uprightGravity + Vector3(0.0, 0.0, STANDARD_GRAVITY * 0.4))!!
        assertEquals(0.0, sideways.longitudinal, 1e-6)
        assertEquals(0.4, kotlin.math.abs(sideways.lateral), 1e-6)
    }

    @Test
    fun `a ninety degree mount offset swaps the axes`() {
        val straight = calibratedMeter()
        val turned = calibratedMeter(offset = 90.0)
        val push = uprightGravity + Vector3(STANDARD_GRAVITY * 0.3, 0.0, 0.0)

        val asBuilt = straight.process(push)!!
        val asTurned = turned.process(push)!!
        // The same physical force: pure longitudinal on one mount, pure lateral on the other.
        assertEquals(0.3, asBuilt.longitudinal, 1e-6)
        assertEquals(0.0, asBuilt.lateral, 1e-6)
        assertEquals(0.0, asTurned.longitudinal, 1e-6)
        assertEquals(0.3, kotlin.math.abs(asTurned.lateral), 1e-6)
    }

    @Test
    fun `combined force follows the traction circle`() {
        val meter = calibratedMeter()
        val diagonal = meter.process(
            uprightGravity + Vector3(STANDARD_GRAVITY * 0.3, 0.0, STANDARD_GRAVITY * 0.4)
        )!!
        // 0.3 and 0.4 on perpendicular axes is 0.5 of combined grip used.
        assertEquals(0.5, diagonal.combined, 1e-6)
    }

    @Test
    fun `vertical axis measures deviation from one g`() {
        val meter = calibratedMeter()
        // Compression over a crest: an extra 0.2 g pressing down.
        val compressed = meter.process(uprightGravity + Vector3(0.0, -STANDARD_GRAVITY * 0.2, 0.0))!!
        assertEquals(0.2, kotlin.math.abs(compressed.vertical), 1e-6)
    }

    @Test
    fun `smoothing damps a single spike but converges on a sustained force`() {
        val meter = calibratedMeter(smoothing = 0.2)
        val push = uprightGravity + Vector3(STANDARD_GRAVITY, 0.0, 0.0)
        meter.process(uprightGravity)
        val afterOneSpike = meter.process(push)!!
        assertTrue("one sample should not reach full scale", afterOneSpike.longitudinal < 0.5)
        repeat(60) { meter.process(push) }
        assertEquals(1.0, meter.latest.longitudinal, 0.02)
    }

    @Test
    fun `peaks hold the hardest force in each direction until reset`() {
        val meter = calibratedMeter()
        meter.process(uprightGravity + Vector3(STANDARD_GRAVITY * 0.6, 0.0, 0.0))
        meter.process(uprightGravity - Vector3(STANDARD_GRAVITY * 0.9, 0.0, 0.0))
        meter.process(uprightGravity)

        assertEquals(0.6, meter.peaks.acceleration, 1e-6)
        assertEquals(0.9, meter.peaks.braking, 1e-6)
        meter.reset()
        assertEquals(0.0, meter.peaks.braking, 1e-9)
    }

    @Test
    fun `clearing the calibration stops readings again`() {
        val meter = calibratedMeter()
        assertNotNull(meter.process(uprightGravity))
        meter.clearCalibration()
        assertNull(meter.process(uprightGravity))
    }
}
