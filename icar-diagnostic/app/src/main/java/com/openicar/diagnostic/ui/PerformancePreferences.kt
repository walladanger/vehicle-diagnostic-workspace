package com.openicar.diagnostic.ui

import android.content.Context
import android.content.SharedPreferences
import com.openicar.diagnostic.performance.StartFinishLine
import com.openicar.diagnostic.performance.Vector3

/**
 * Remembers the g-meter calibration and the start/finish line between runs.
 *
 * Both are a nuisance to redo: calibration means stopping the car, and the line means being
 * physically at it. Persisting them means the owner cradles the phone once and the meter is
 * right the next morning, and a track day picks up the same line after a coffee break.
 */
object PerformancePreferences {
    private const val FILE = "performance_meter"
    private const val KEY_GRAVITY_X = "gravity_x"
    private const val KEY_GRAVITY_Y = "gravity_y"
    private const val KEY_GRAVITY_Z = "gravity_z"
    private const val KEY_HAS_GRAVITY = "has_gravity"
    private const val KEY_FORWARD_OFFSET = "forward_offset_degrees"
    private const val KEY_LINE_LAT = "line_latitude"
    private const val KEY_LINE_LON = "line_longitude"
    private const val KEY_LINE_HEADING = "line_heading"
    private const val KEY_LINE_WIDTH = "line_width"
    private const val KEY_HAS_LINE = "has_line"

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun gravity(context: Context): Vector3? = prefs(context).run {
        if (!getBoolean(KEY_HAS_GRAVITY, false)) return null
        Vector3(
            getFloat(KEY_GRAVITY_X, 0f).toDouble(),
            getFloat(KEY_GRAVITY_Y, 0f).toDouble(),
            getFloat(KEY_GRAVITY_Z, 0f).toDouble()
        )
    }

    fun setGravity(context: Context, gravity: Vector3) {
        prefs(context).edit()
            .putFloat(KEY_GRAVITY_X, gravity.x.toFloat())
            .putFloat(KEY_GRAVITY_Y, gravity.y.toFloat())
            .putFloat(KEY_GRAVITY_Z, gravity.z.toFloat())
            .putBoolean(KEY_HAS_GRAVITY, true)
            .apply()
    }

    fun clearGravity(context: Context) {
        prefs(context).edit().putBoolean(KEY_HAS_GRAVITY, false).apply()
    }

    fun forwardOffsetDegrees(context: Context): Double =
        prefs(context).getFloat(KEY_FORWARD_OFFSET, 0f).toDouble()

    fun setForwardOffsetDegrees(context: Context, degrees: Double) {
        prefs(context).edit().putFloat(KEY_FORWARD_OFFSET, degrees.toFloat()).apply()
    }

    fun startFinishLine(context: Context): StartFinishLine? = prefs(context).run {
        if (!getBoolean(KEY_HAS_LINE, false)) return null
        StartFinishLine(
            latitude = getDouble(KEY_LINE_LAT),
            longitude = getDouble(KEY_LINE_LON),
            headingDegrees = getDouble(KEY_LINE_HEADING),
            widthMeters = getDouble(KEY_LINE_WIDTH, StartFinishLine.DEFAULT_WIDTH_METERS)
        )
    }

    fun setStartFinishLine(context: Context, line: StartFinishLine) {
        prefs(context).edit()
            .putDouble(KEY_LINE_LAT, line.latitude)
            .putDouble(KEY_LINE_LON, line.longitude)
            .putDouble(KEY_LINE_HEADING, line.headingDegrees)
            .putDouble(KEY_LINE_WIDTH, line.widthMeters)
            .putBoolean(KEY_HAS_LINE, true)
            .apply()
    }

    fun clearStartFinishLine(context: Context) {
        prefs(context).edit().putBoolean(KEY_HAS_LINE, false).apply()
    }

    /**
     * SharedPreferences has no double, and a float would round a latitude to roughly a metre -
     * the same order as the GPS noise the line is already fighting. Storing the raw bits keeps
     * the coordinate exact.
     */
    private fun SharedPreferences.getDouble(key: String, fallback: Double = 0.0): Double =
        if (contains(key)) {
            Double.fromBits(getLong(key, 0L))
        } else {
            fallback
        }

    private fun SharedPreferences.Editor.putDouble(
        key: String,
        value: Double
    ): SharedPreferences.Editor = putLong(key, value.toRawBits())
}
