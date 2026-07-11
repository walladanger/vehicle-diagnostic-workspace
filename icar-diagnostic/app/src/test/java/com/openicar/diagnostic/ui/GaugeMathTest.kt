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
        assertEquals(1f, GaugeMath.fraction(99.0, 10.0, 20.0), 1e-4f)
        assertEquals(0f, GaugeMath.fraction(-5.0, 10.0, 20.0), 1e-4f)
        assertEquals(0f, GaugeMath.fraction(5.0, 10.0, 10.0), 1e-4f)
    }

    @Test fun classicRampIsGreenAtBottomRedAtTop() {
        val lo = GaugeMath.rampColor(GaugeFamily.CLASSIC, 0f)
        val hi = GaugeMath.rampColor(GaugeFamily.CLASSIC, 1f)
        assertEquals(255, a(lo))
        assertTrue("low end green", g(lo) > r(lo) && g(lo) > b(lo))
        assertEquals(198, r(hi)); assertEquals(40, g(hi)); assertEquals(40, b(hi))
    }

    @Test fun neonRampStartsCyanEndsRed() {
        val lo = GaugeMath.rampColor(GaugeFamily.NEON, 0f)   // cyan: high green+blue, low red
        val hi = GaugeMath.rampColor(GaugeFamily.NEON, 1f)   // red
        assertTrue("cyan start", b(lo) > 200 && g(lo) > 200 && r(lo) < 120)
        assertTrue("red end", r(hi) > g(hi) && r(hi) > b(hi))
    }

    @Test fun glowPerFamily() {
        // classic ramps in from 15%
        assertEquals(0f, GaugeMath.glowIntensity(GaugeFamily.CLASSIC, 0.10f), 1e-4f)
        assertTrue(GaugeMath.glowIntensity(GaugeFamily.CLASSIC, 0.30f) > 0f)
        assertEquals(1f, GaugeMath.glowIntensity(GaugeFamily.CLASSIC, 1f), 1e-4f)
        // neon always glows, analog never
        assertTrue(GaugeMath.glowIntensity(GaugeFamily.NEON, 0f) > 0f)
        assertEquals(0f, GaugeMath.glowIntensity(GaugeFamily.ANALOG, 1f), 1e-4f)
    }
}
