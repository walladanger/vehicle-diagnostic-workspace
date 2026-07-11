package com.openicar.diagnostic.ui

import kotlin.math.roundToInt

/** Visual family a gauge widget is drawn in. */
enum class GaugeFamily { CLASSIC, NEON, ANALOG }

/**
 * Pure (Android-free) helpers shared by the custom-dashboard gauge widgets — kept separate
 * from the View so the per-family colour ramps, value→fraction mapping and glow curve can be
 * unit-tested. Mirrors the HTML gauge prototype.
 */
object GaugeMath {
    /** Fraction glow begins at for the CLASSIC family. */
    const val GLOW_START: Float = 0.15f

    private val RAMPS: Map<GaugeFamily, Array<Pair<Float, IntArray>>> = mapOf(
        GaugeFamily.CLASSIC to arrayOf(
            0.00f to intArrayOf(31, 157, 87), 0.32f to intArrayOf(134, 185, 58),
            0.58f to intArrayOf(231, 193, 58), 0.80f to intArrayOf(232, 134, 46),
            1.00f to intArrayOf(198, 40, 40)
        ),
        GaugeFamily.NEON to arrayOf(
            0.00f to intArrayOf(41, 231, 255), 0.40f to intArrayOf(90, 150, 255),
            0.70f to intArrayOf(170, 110, 255), 0.88f to intArrayOf(255, 74, 170),
            1.00f to intArrayOf(255, 45, 91)
        ),
        GaugeFamily.ANALOG to arrayOf(
            0.00f to intArrayOf(46, 125, 50), 0.55f to intArrayOf(249, 168, 37),
            1.00f to intArrayOf(211, 47, 47)
        )
    )

    /** Where [value] sits in its metric range, clamped to 0..1. */
    fun fraction(value: Double, min: Double, max: Double): Float {
        if (max <= min) return 0f
        return (((value - min) / (max - min)).toFloat()).coerceIn(0f, 1f)
    }

    /** Opaque ARGB colour for fraction [t] along [family]'s ramp (smoothly interpolated). */
    fun rampColor(family: GaugeFamily, t: Float): Int {
        val stops = RAMPS.getValue(family)
        val x = t.coerceIn(0f, 1f)
        for (i in 1 until stops.size) {
            val (t1, c1) = stops[i]
            if (x <= t1) {
                val (t0, c0) = stops[i - 1]
                val k = ((x - t0) / (t1 - t0).coerceAtLeast(1e-6f))
                return argb(
                    (c0[0] + (c1[0] - c0[0]) * k).roundToInt(),
                    (c0[1] + (c1[1] - c0[1]) * k).roundToInt(),
                    (c0[2] + (c1[2] - c0[2]) * k).roundToInt()
                )
            }
        }
        val last = stops.last().second
        return argb(last[0], last[1], last[2])
    }

    /**
     * Glow amount 0..1. CLASSIC ramps in from [GLOW_START]; NEON glows constantly; ANALOG never
     * glows (it's a physical-instrument look).
     */
    fun glowIntensity(family: GaugeFamily, f: Float): Float = when (family) {
        GaugeFamily.NEON -> 0.75f
        GaugeFamily.ANALOG -> 0f
        GaugeFamily.CLASSIC -> ((f - GLOW_START) / (1f - GLOW_START)).coerceIn(0f, 1f)
    }

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}
