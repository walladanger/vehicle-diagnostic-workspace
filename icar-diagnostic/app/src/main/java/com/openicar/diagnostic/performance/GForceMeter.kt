package com.openicar.diagnostic.performance

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Standard gravity, m/s². Accelerometer readings are divided by this to get g. */
const val STANDARD_GRAVITY = 9.80665

/** A raw three-axis accelerometer reading in device coordinates (m/s²). */
data class Vector3(val x: Double, val y: Double, val z: Double) {
    val magnitude: Double get() = sqrt(x * x + y * y + z * z)

    operator fun plus(other: Vector3) = Vector3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vector3) = Vector3(x - other.x, y - other.y, z - other.z)
    operator fun div(scalar: Double) = Vector3(x / scalar, y / scalar, z / scalar)

    fun dot(other: Vector3): Double = x * other.x + y * other.y + z * other.z

    /** Unit vector, or null when this vector has no usable direction. */
    fun normalized(): Vector3? {
        val length = magnitude
        return if (length < 1e-6) null else this / length
    }

    fun cross(other: Vector3) = Vector3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x
    )
}

/**
 * One resolved g-force reading in *vehicle* axes.
 *
 * Signs follow how a driver would describe the force they feel:
 * - [longitudinal] positive = accelerating (pushed back into the seat), negative = braking.
 * - [lateral] positive = cornering right (thrown left), negative = cornering left.
 * - [vertical] is the deviation from 1 g, so flat road ≈ 0: positive over a crest-compression,
 *   negative going light.
 */
data class GForceReading(
    val longitudinal: Double,
    val lateral: Double,
    val vertical: Double
) {
    /** Combined horizontal force — the number a traction circle plots. */
    val combined: Double get() = hypot(longitudinal, lateral)

    /** Direction of the combined horizontal force, degrees clockwise from "straight ahead". */
    val headingDegrees: Double get() = Math.toDegrees(atan2(lateral, longitudinal))

    companion object {
        val ZERO = GForceReading(0.0, 0.0, 0.0)
    }
}

/** The largest forces seen since the last reset — what the owner actually wants to brag about. */
data class GForcePeaks(
    val acceleration: Double = 0.0,
    val braking: Double = 0.0,
    val left: Double = 0.0,
    val right: Double = 0.0,
    val combined: Double = 0.0
) {
    fun including(reading: GForceReading): GForcePeaks = GForcePeaks(
        acceleration = maxOf(acceleration, reading.longitudinal),
        braking = maxOf(braking, -reading.longitudinal),
        left = maxOf(left, -reading.lateral),
        right = maxOf(right, reading.lateral),
        combined = maxOf(combined, reading.combined)
    )
}

/**
 * Turns raw phone accelerometer vectors into vehicle-axis g-forces.
 *
 * The phone is mounted at whatever angle the cradle happens to hold it, so raw axes mean
 * nothing until the meter knows which way is down and which way is forward:
 *
 * - **Down** comes from [calibrate], averaged over a short stationary capture. Gravity is the
 *   one force we can count on while parked, so it fixes the vertical axis and lets the meter
 *   subtract the 1 g bias that would otherwise swamp every reading.
 * - **Forward** is the rotation about that vertical axis which gravity cannot tell us. The
 *   driver sets it with [forwardOffsetDegrees] (the UI offers "point the top of the phone at
 *   the windscreen" plus a nudge), or [ForwardAxisLearner] can work it out from real driving.
 *
 * Readings are low-pass filtered because a phone in a cradle rattles: raw samples at 50 Hz
 * jump ±0.3 g on a coarse road surface, which makes a dial unreadable and peak values
 * meaningless. [smoothing] is the weight given to each new sample (1.0 = no filtering).
 *
 * This class is deliberately free of Android types so the maths can be unit-tested;
 * [MotionSensorSource] is the thin part that talks to `SensorManager`.
 */
class GForceMeter(
    private val smoothing: Double = DEFAULT_SMOOTHING,
    forwardOffsetDegrees: Double = 0.0
) {

    /** Gravity in device axes, captured while stationary. Null until calibrated. */
    var gravity: Vector3? = null
        private set

    /** Extra rotation about the vertical axis, degrees, applied to the forward direction. */
    var forwardOffsetDegrees: Double = forwardOffsetDegrees
        set(value) {
            field = value
            basis = gravity?.let { buildBasis(it, value) }
        }

    private var basis: VehicleBasis? = null
    private var filtered: GForceReading? = null

    var peaks: GForcePeaks = GForcePeaks()
        private set

    val isCalibrated: Boolean get() = basis != null

    /** The most recent filtered reading, or zero before any sample arrives. */
    val latest: GForceReading get() = filtered ?: GForceReading.ZERO

    /**
     * Fix the vertical axis from stationary samples. Rejects a capture taken while moving:
     * if the magnitude strays far from 1 g, or the samples disagree with each other, the
     * phone was not actually still and a bad calibration would skew every later reading.
     */
    fun calibrate(samples: List<Vector3>): Boolean {
        if (samples.isEmpty()) return false
        val mean = samples.reduce(Vector3::plus) / samples.size.toDouble()
        val magnitude = mean.magnitude
        if (abs(magnitude - STANDARD_GRAVITY) > CALIBRATION_MAGNITUDE_TOLERANCE) return false
        val spread = samples.maxOf { (it - mean).magnitude }
        if (spread > CALIBRATION_SPREAD_TOLERANCE) return false
        gravity = mean
        basis = buildBasis(mean, forwardOffsetDegrees)
        reset()
        return basis != null
    }

    /** Drop the calibration and all history — used when the phone is re-cradled. */
    fun clearCalibration() {
        gravity = null
        basis = null
        reset()
    }

    /** Clear the filtered value and the peak hold, keeping the calibration. */
    fun reset() {
        filtered = null
        peaks = GForcePeaks()
    }

    /**
     * Resolve one raw sample into vehicle axes, filter it, and fold it into the peaks.
     * Returns null until [calibrate] has succeeded — a reading without a known "down"
     * would be a confidently wrong number, which is worse than no number.
     */
    fun process(raw: Vector3): GForceReading? {
        val axes = basis ?: return null
        // Subtracting gravity leaves only the forces the car is generating.
        val motion = (raw - axes.gravity) / STANDARD_GRAVITY
        val instant = GForceReading(
            longitudinal = motion.dot(axes.forward),
            lateral = motion.dot(axes.right),
            vertical = motion.dot(axes.up)
        )
        val previous = filtered
        val next = if (previous == null) {
            instant
        } else {
            val alpha = smoothing.coerceIn(0.0, 1.0)
            GForceReading(
                longitudinal = previous.longitudinal + alpha * (instant.longitudinal - previous.longitudinal),
                lateral = previous.lateral + alpha * (instant.lateral - previous.lateral),
                vertical = previous.vertical + alpha * (instant.vertical - previous.vertical)
            )
        }
        filtered = next
        peaks = peaks.including(next)
        return next
    }

    /** Vehicle axes expressed in device coordinates. */
    private data class VehicleBasis(
        val gravity: Vector3,
        val up: Vector3,
        val forward: Vector3,
        val right: Vector3
    )

    /**
     * Build vehicle axes from a gravity vector plus a rotation about vertical.
     *
     * "Up" is straight out of the measured gravity. For forward we need *some* horizontal
     * reference: the device's own -Y axis (the top of a portrait phone) projected onto the
     * horizontal plane, which is forward when the phone sits upright facing the driver.
     * Where the phone lies flat on a tray that projection collapses, so we fall back to the
     * device X axis. The driver's [offsetDegrees] then rotates that guess onto the real
     * heading, which is what makes an arbitrary mount workable.
     */
    private fun buildBasis(gravityVector: Vector3, offsetDegrees: Double): VehicleBasis? {
        val up = gravityVector.normalized() ?: return null
        val candidates = listOf(Vector3(0.0, -1.0, 0.0), Vector3(1.0, 0.0, 0.0), Vector3(0.0, 0.0, -1.0))
        val seed = candidates
            .map { candidate -> candidate - up * candidate.dot(up) }
            .firstOrNull { it.magnitude > HORIZONTAL_PROJECTION_FLOOR }
            ?.normalized()
            ?: return null
        val seedRight = up.cross(seed).normalized() ?: return null
        // Rotate the seed within the horizontal plane by the driver's offset.
        val radians = Math.toRadians(offsetDegrees)
        val forward = (seed * cos(radians) + seedRight * sin(radians)).normalized() ?: return null
        val right = up.cross(forward).normalized() ?: return null
        return VehicleBasis(gravityVector, up, forward, right)
    }

    private operator fun Vector3.times(scalar: Double) = Vector3(x * scalar, y * scalar, z * scalar)

    companion object {
        /** ~0.25 s settling at 50 Hz: steady enough to read, quick enough to catch a stab. */
        const val DEFAULT_SMOOTHING = 0.15
        private const val CALIBRATION_MAGNITUDE_TOLERANCE = 1.5
        private const val CALIBRATION_SPREAD_TOLERANCE = 1.0
        private const val HORIZONTAL_PROJECTION_FLOOR = 0.2
    }
}
