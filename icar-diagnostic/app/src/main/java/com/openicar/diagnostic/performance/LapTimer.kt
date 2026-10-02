package com.openicar.diagnostic.performance

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong

/** One GPS fix fed to the lap timer. */
data class LapFix(
    val timestampMillis: Long,
    val latitude: Double,
    val longitude: Double,
    val speedMetersPerSecond: Double? = null
)

/**
 * A start/finish line: a point, the direction the car travels through it, and how wide it is.
 *
 * Width matters because GPS wanders by several metres and a pit lane or an adjacent straight
 * may pass near the same spot. A line that spans the whole track catches every lap; one that
 * spans the whole county would trigger on the drive home.
 */
data class StartFinishLine(
    val latitude: Double,
    val longitude: Double,
    val headingDegrees: Double,
    val widthMeters: Double = DEFAULT_WIDTH_METERS
) {
    companion object {
        const val DEFAULT_WIDTH_METERS = 40.0
    }
}

/** A completed lap. */
data class Lap(
    val number: Int,
    val durationMillis: Long,
    val startedAtMillis: Long,
    val finishedAtMillis: Long
)

/** Everything the lap screen needs to draw itself after a fix. */
data class LapTimerState(
    val laps: List<Lap> = emptyList(),
    val currentLapStartedAtMillis: Long? = null,
    val currentLapElapsedMillis: Long = 0L,
    val armed: Boolean = false
) {
    val bestLap: Lap? get() = laps.minByOrNull { it.durationMillis }
    val lastLap: Lap? get() = laps.lastOrNull()

    /**
     * How the lap in progress compares with the best so far, at the same point on track —
     * null until there is a best lap to compare against. Positive means slower.
     */
    fun deltaToBestMillis(): Long? {
        val best = bestLap ?: return null
        if (currentLapStartedAtMillis == null) return null
        return currentLapElapsedMillis - best.durationMillis
    }
}

/**
 * Detects laps by watching the car cross a start/finish line.
 *
 * Two details make the difference between a toy and a usable timer:
 *
 * 1. **Interpolated crossing times.** Android gives roughly one fix per second; at 100 km/h
 *    that is 28 m of travel between fixes, so taking the timestamp of the first fix past the
 *    line would add up to a second of error — more than the gap between a good lap and a
 *    great one. Instead the crossing instant is interpolated between the fixes either side,
 *    which pins it to within the GPS noise rather than within a whole sample.
 * 2. **Direction and width.** Only a crossing travelling the right way through the line
 *    counts, and only within the line's width. That keeps the timer from firing as the car
 *    rolls back through the line in the paddock, or on a parallel part of the circuit.
 *
 * A minimum lap time guards against a single crossing registering twice when fixes jitter
 * back and forth across the line at low speed.
 *
 * Pure Kotlin on purpose: the geometry is unit-tested with synthetic fixes.
 */
class LapTimer(
    val line: StartFinishLine,
    private val minimumLapMillis: Long = DEFAULT_MINIMUM_LAP_MILLIS
) {

    private val completedLaps = mutableListOf<Lap>()
    private var currentLapStart: Long? = null
    private var previousFix: LapFix? = null
    private var previousSignedDistance: Double? = null

    var state: LapTimerState = LapTimerState()
        private set

    /**
     * Feed one fix. Returns the lap that just completed, if this fix closed one.
     *
     * The first crossing starts timing rather than completing a lap — there is no way to know
     * how long the driver had already been circulating, and a fabricated first lap would sit
     * in the results looking authoritative.
     */
    fun accept(fix: LapFix): Lap? {
        val signed = signedDistanceMeters(fix)
        val lateral = lateralOffsetMeters(fix)
        val previous = previousFix
        val previousSigned = previousSignedDistance

        var completed: Lap? = null
        if (previous != null && previousSigned != null &&
            previousSigned < 0.0 && signed >= 0.0 &&
            abs(lateral) <= line.widthMeters / 2.0
        ) {
            val crossingAt = interpolateCrossingMillis(previous, fix, previousSigned, signed)
            val start = currentLapStart
            if (start == null) {
                currentLapStart = crossingAt
            } else if (crossingAt - start >= minimumLapMillis) {
                completed = Lap(
                    number = completedLaps.size + 1,
                    durationMillis = crossingAt - start,
                    startedAtMillis = start,
                    finishedAtMillis = crossingAt
                )
                completedLaps += completed
                currentLapStart = crossingAt
            }
        }

        previousFix = fix
        previousSignedDistance = signed
        state = LapTimerState(
            laps = completedLaps.toList(),
            currentLapStartedAtMillis = currentLapStart,
            currentLapElapsedMillis = currentLapStart?.let { fix.timestampMillis - it } ?: 0L,
            armed = currentLapStart != null
        )
        return completed
    }

    fun reset() {
        completedLaps.clear()
        currentLapStart = null
        previousFix = null
        previousSignedDistance = null
        state = LapTimerState()
    }

    /**
     * Distance from the line, metres, positive once past it in the direction of travel.
     * Flipping sign between consecutive fixes is what a crossing looks like.
     */
    private fun signedDistanceMeters(fix: LapFix): Double {
        val (east, north) = offsetMeters(fix.latitude, fix.longitude)
        val heading = Math.toRadians(line.headingDegrees)
        // Bearings are clockwise from north, so the travel direction is (sin, cos).
        return east * kotlin.math.sin(heading) + north * cos(heading)
    }

    /** How far along the line the car passed — used to reject crossings off the end of it. */
    private fun lateralOffsetMeters(fix: LapFix): Double {
        val (east, north) = offsetMeters(fix.latitude, fix.longitude)
        val heading = Math.toRadians(line.headingDegrees)
        return east * cos(heading) - north * kotlin.math.sin(heading)
    }

    /**
     * Local flat-earth offset from the line's origin, in metres.
     *
     * An equirectangular projection is plenty here: it is used only within a few hundred
     * metres of the line, where the error against a proper geodesic is far below GPS noise.
     */
    private fun offsetMeters(latitude: Double, longitude: Double): Pair<Double, Double> {
        val north = (latitude - line.latitude) * METERS_PER_DEGREE_LATITUDE
        val east = (longitude - line.longitude) * METERS_PER_DEGREE_LATITUDE *
            cos(Math.toRadians(line.latitude))
        return east to north
    }

    /** Linear interpolation of the moment the signed distance passed through zero. */
    private fun interpolateCrossingMillis(
        previous: LapFix,
        current: LapFix,
        previousSigned: Double,
        currentSigned: Double
    ): Long {
        val span = currentSigned - previousSigned
        if (abs(span) < 1e-9) return current.timestampMillis
        val fraction = (-previousSigned / span).coerceIn(0.0, 1.0)
        val dt = (current.timestampMillis - previous.timestampMillis).toDouble()
        return previous.timestampMillis + (fraction * dt).roundToLong()
    }

    companion object {
        private const val METERS_PER_DEGREE_LATITUDE = 111_320.0
        /** Nothing realistic laps a circuit in under 10 s; below that it is fix jitter. */
        const val DEFAULT_MINIMUM_LAP_MILLIS = 10_000L

        /** Format a lap time the way a stopwatch would: `1:23.456`. */
        fun formatLapTime(millis: Long): String {
            val totalMillis = abs(millis)
            val minutes = totalMillis / 60_000
            val seconds = (totalMillis % 60_000) / 1_000
            val remainder = totalMillis % 1_000
            val sign = if (millis < 0) "-" else ""
            return "%s%d:%02d.%03d".format(sign, minutes, seconds, remainder)
        }

        /** Format a delta with an explicit sign, e.g. `+0.842` / `-1.207`. */
        fun formatDelta(millis: Long): String {
            val sign = if (millis < 0) "-" else "+"
            val totalMillis = abs(millis)
            return "%s%d.%03d".format(sign, totalMillis / 1_000, totalMillis % 1_000)
        }

        /**
         * Build a line across the current direction of travel — what the "Set line here"
         * button uses. Returns null without a heading, since a line needs a direction to
         * know which way counts as crossing it.
         */
        fun lineAtCurrentPosition(
            latitude: Double,
            longitude: Double,
            headingDegrees: Double?,
            widthMeters: Double = StartFinishLine.DEFAULT_WIDTH_METERS
        ): StartFinishLine? = headingDegrees?.let {
            StartFinishLine(latitude, longitude, it, widthMeters)
        }

        /** Straight-line distance between two fixes, metres. */
        fun distanceMeters(from: LapFix, to: LapFix): Double {
            val north = (to.latitude - from.latitude) * METERS_PER_DEGREE_LATITUDE
            val east = (to.longitude - from.longitude) * METERS_PER_DEGREE_LATITUDE *
                cos(Math.toRadians(from.latitude))
            return hypot(east, north)
        }
    }
}
