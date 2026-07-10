package com.openicar.diagnostic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GaugeMathTest {
    private fun r(c: Int) = (c shr 16) and 0xFF
    private fun g(c: Int) = (c shr 8) and 0xFF
    private fun b(c: Int) = c and 0xFF
    private fun a(c: Int) = (c shr 24) and 0xFF

    @Test fun fractionMapsAndClamps() {
        assertEquals(0f, GaugeMath.fraction(10.0, 10.0, 20.0), 1e-4f)
        assertEquals(0.5f, GaugeMath.fraction(15.0, 10.0, 20.0), 1e-4f)
        assertEquals(1f, GaugeMath.fraction(99.0, 10.0, 20.0), 1e-4f)   // clamps high
        assertEquals(0f, GaugeMath.fraction(-5.0, 10.0, 20.0), 1e-4f)   // clamps low
        assertEquals(0f, GaugeMath.fraction(5.0, 10.0, 10.0), 1e-4f)    // degenerate range
    }

    @Test fun rampIsGreenAtBottomRedAtTop() {
        val lo = GaugeMath.rampColor(0f)
        val hi = GaugeMath.rampColor(1f)
        assertEquals(255, a(lo))
        assertTrue("low end should be green", g(lo) > r(lo) && g(lo) > b(lo))
        assertEquals(198, r(hi)); assertEquals(40, g(hi)); assertEquals(40, b(hi)) // classic red
        assertTrue("high end should be red", r(hi) > g(hi))
    }

    @Test fun glowStartsAt15PercentAndReachesOne() {
        assertEquals(0f, GaugeMath.glowIntensity(0.10f), 1e-4f)  // below start
        assertEquals(0f, GaugeMath.glowIntensity(0.15f), 1e-4f)  // exactly at start
        assertTrue(GaugeMath.glowIntensity(0.30f) > 0f)          // above start
        assertEquals(1f, GaugeMath.glowIntensity(1f), 1e-4f)     // full at max
    }
}
