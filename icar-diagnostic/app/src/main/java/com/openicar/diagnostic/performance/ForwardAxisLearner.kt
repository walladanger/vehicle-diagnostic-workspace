package com.openicar.diagnostic.performance

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Works out which way "forward" points, so the driver does not have to aim the phone.
 *
 * Gravity fixes down but says nothing about rotation about the vertical axis — a phone turned
 * 90° in its cradle reports cornering force as braking. The fix comes from physics the car
 * supplies for free: when GPS says the car sped up in a straight line, whatever horizontal
 * force the accelerometer felt at that moment *was* forward.
 *
 * So each sample is fed in as the uncalibrated-heading reading (a meter with
 * `forwardOffsetDegrees = 0`) paired with the GPS speed change over that step. Samples are
 * summed as vectors signed by the direction of the speed change — braking points backwards,
 * so negating it makes it reinforce the same estimate rather than cancel it. Cornering and
 * road noise point every which way and average out; repeated straight-line accelerations
 * agree, so the sum converges on the forward axis.
 *
 * [offsetDegrees] is then the correction to hand to [GForceMeter.forwardOffsetDegrees].
 */
class ForwardAxisLearner(
    private val minimumSpeedChange: Double = DEFAULT_MIN_SPEED_CHANGE,
    private val minimumForce: Double = DEFAULT_MIN_FORCE
) {

    private var sumLongitudinal = 0.0
    private var sumLateral = 0.0
    private var weight = 0.0

    /** How many samples actually counted towards the estimate. */
    var acceptedSamples: Int = 0
        private set

    /**
     * Fold in one observation.
     *
     * @param reading the g-force as measured with no heading offset applied.
     * @param speedChangeMetersPerSecond GPS speed now minus GPS speed at the previous sample.
     * @return true when the sample was strong enough to count.
     */
    fun observe(reading: GForceReading, speedChangeMetersPerSecond: Double): Boolean {
        if (abs(speedChangeMetersPerSecond) < minimumSpeedChange) return false
        val force = hypot(reading.longitudinal, reading.lateral)
        if (force < minimumForce) return false
        // Each sample contributes its *direction* only, scaled by how decisive it is: a hard,
        // unambiguous launch should outvote a gentle roll-on that could just as easily be
        // noise. The direction is normalised first so that [confidence] measures how well the
        // samples agree with each other and nothing else - fold the raw magnitude in here and
        // a set of perfectly consistent but gentle samples would look as doubtful as a set
        // that disagreed.
        val sign = if (speedChangeMetersPerSecond > 0) 1.0 else -1.0
        val sampleWeight = abs(speedChangeMetersPerSecond) * force
        sumLongitudinal += sign * (reading.longitudinal / force) * sampleWeight
        sumLateral += sign * (reading.lateral / force) * sampleWeight
        weight += sampleWeight
        acceptedSamples++
        return true
    }

    /** True once there is enough agreeing evidence to trust [offsetDegrees]. */
    val isConfident: Boolean
        get() = acceptedSamples >= MINIMUM_SAMPLES && confidence >= MINIMUM_CONFIDENCE

    /**
     * How consistent the accepted samples were, 0..1 — the length of the summed direction
     * vector against the total weight. Straight-line driving in one mount position pushes this
     * towards 1; a phone sliding around the passenger seat keeps it near 0, because
     * directions that disagree cancel while the weight still accumulates.
     */
    val confidence: Double
        get() = if (weight <= 0.0) 0.0 else (hypot(sumLongitudinal, sumLateral) / weight).coerceIn(0.0, 1.0)

    /** The rotation to apply, or null before any sample has been accepted. */
    val offsetDegrees: Double?
        get() = if (acceptedSamples == 0 || hypot(sumLongitudinal, sumLateral) < 1e-9) {
            null
        } else {
            Math.toDegrees(atan2(sumLateral, sumLongitudinal))
        }

    fun reset() {
        sumLongitudinal = 0.0
        sumLateral = 0.0
        weight = 0.0
        acceptedSamples = 0
    }

    companion object {
        /** Below this the GPS speed delta is mostly receiver jitter, not real acceleration. */
        private const val DEFAULT_MIN_SPEED_CHANGE = 0.4
        /** Below this the car is coasting and the horizontal force is road noise. */
        private const val DEFAULT_MIN_FORCE = 0.04
        private const val MINIMUM_SAMPLES = 25
        private const val MINIMUM_CONFIDENCE = 0.55
    }
}
