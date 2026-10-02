package com.openicar.diagnostic.performance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * The automatic mount-angle finder. The fixtures simulate a phone sitting at a known angle:
 * if the real forward axis is 40° off what the meter assumes, every straight-line
 * acceleration appears 40° off, and the learner should recover exactly that.
 */
class ForwardAxisLearnerTest {

    /** A reading as it would look with the phone rotated [angleDegrees] from forward. */
    private fun readingAt(angleDegrees: Double, force: Double): GForceReading {
        val radians = Math.toRadians(angleDegrees)
        return GForceReading(force * cos(radians), force * sin(radians), 0.0)
    }

    @Test
    fun `recovers a known mount angle from straight line acceleration`() {
        val learner = ForwardAxisLearner()
        repeat(40) { learner.observe(readingAt(40.0, 0.35), 1.2) }
        assertTrue(learner.isConfident)
        assertEquals(40.0, learner.offsetDegrees!!, 0.5)
    }

    @Test
    fun `braking reinforces the same answer rather than cancelling it`() {
        val learner = ForwardAxisLearner()
        // Braking at the same mount angle pushes the opposite way, and the speed change is
        // negative - the two sign flips cancel, so the estimate agrees with the launches.
        repeat(20) { learner.observe(readingAt(40.0, 0.3), 1.0) }
        repeat(20) { learner.observe(readingAt(40.0 + 180.0, 0.5), -1.5) }
        assertTrue(learner.isConfident)
        assertEquals(40.0, learner.offsetDegrees!!, 0.5)
    }

    @Test
    fun `ignores samples with no real speed change`() {
        val learner = ForwardAxisLearner()
        repeat(30) { learner.observe(readingAt(90.0, 0.4), 0.05) }
        assertEquals(0, learner.acceptedSamples)
        assertNull(learner.offsetDegrees)
        assertFalse(learner.isConfident)
    }

    @Test
    fun `ignores coasting samples with no real force`() {
        val learner = ForwardAxisLearner()
        repeat(30) { learner.observe(readingAt(90.0, 0.01), 1.0) }
        assertEquals(0, learner.acceptedSamples)
    }

    @Test
    fun `stays unconfident when the samples disagree`() {
        val learner = ForwardAxisLearner()
        // A phone sliding around: each acceleration felt like it came from a different
        // direction, so there is no mount angle to find.
        listOf(0.0, 90.0, 180.0, 270.0).forEach { angle ->
            repeat(10) { learner.observe(readingAt(angle, 0.3), 1.0) }
        }
        assertTrue(learner.acceptedSamples >= 25)
        assertFalse(learner.isConfident)
    }

    @Test
    fun `cornering noise does not drag the estimate far off`() {
        val learner = ForwardAxisLearner()
        repeat(40) { learner.observe(readingAt(0.0, 0.4), 1.5) }
        // A few corners taken while the speed happened to be changing.
        repeat(6) { learner.observe(readingAt(if (it % 2 == 0) 80.0 else -80.0, 0.3), 0.5) }
        assertTrue(learner.isConfident)
        assertEquals(0.0, learner.offsetDegrees!!, 5.0)
    }

    @Test
    fun `needs enough samples before claiming confidence`() {
        val learner = ForwardAxisLearner()
        repeat(5) { learner.observe(readingAt(30.0, 0.4), 1.0) }
        assertFalse(learner.isConfident)
        assertEquals(30.0, learner.offsetDegrees!!, 0.5)
    }

    @Test
    fun `reset clears the estimate`() {
        val learner = ForwardAxisLearner()
        repeat(30) { learner.observe(readingAt(30.0, 0.4), 1.0) }
        learner.reset()
        assertEquals(0, learner.acceptedSamples)
        assertNull(learner.offsetDegrees)
    }
}
