package com.openicar.diagnostic.ui

import kotlin.math.roundToInt

/**
 * Pure (Android-free) helpers shared by the custom-dashboard gauge widgets — kept separate
 * from the View so the colour ramp, value→fraction mapping and glow curve can be unit-tested.
 * Mirrors the HTML gauge prototype: a classic green→amber→red scale, a glow that begins at
 * [GLOW_START] and intensifies to 1.0, and a plain 0..1 fraction of the metric's range.
 */
object GaugeMath {
    /** Fraction (0..1) glow begins at; below this there is no glow. */
    const val GLOW_START: Float = 0.15f

    // classic green -> yellow-green -> amber -> orange -> red
    private val RAMP: Array<Pair<Float, IntArray>> = arrayOf(
        0.00f to intArrayOf(31, 157, 87),
        0.32f to intArrayOf(134, 185, 58),
        0.58f to intArrayOf(231, 193, 58),
        0.80f to intArrayOf(232, 134, 46),
        1.00f to intArrayOf(198, 40, 40)
    )

    /** Where [value] sits in its metric range, clamped to 0..1. */
    fun fraction(value: Double, min: Double, max: Double): Float {
        if (max <= min) return 0f
        return (((value - min) / (max - min)).toFloat()).coerceIn(0f, 1f)
    }

    /** Opaque ARGB colour for fraction [t] along the classic ramp (smoothly interpolated). */
    fun rampColor(t: Float): Int {
        val x = t.coerceIn(0f, 1f)
        for (i in 1 until RAMP.size) {
            val (t1, c1) = RAMP[i]
            if (x <= t1) {
                val (t0, c0) = RAMP[i - 1]
                val k = ((x - t0) / (t1 - t0).coerceAtLeast(1e-6f))
                return argb(
                    (c0[0] + (c1[0] - c0[0]) * k).roundToInt(),
                    (c0[1] + (c1[1] - c0[1]) * k).roundToInt(),
                    (c0[2] + (c1[2] - c0[2]) * k).roundToInt()
                )
            }
        }
        return argb(198, 40, 40)
    }

    /** 0 below [GLOW_START], ramping to 1.0 at fraction 1.0. */
    fun glowIntensity(f: Float): Float =
        ((f - GLOW_START) / (1f - GLOW_START)).coerceIn(0f, 1f)

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}
