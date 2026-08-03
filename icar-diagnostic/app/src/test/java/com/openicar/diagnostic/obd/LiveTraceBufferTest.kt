package com.openicar.diagnostic.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTraceBufferTest {
    @Test
    fun recordsHistoryOldestFirst() {
        val buffer = LiveTraceBuffer()
        listOf(1000.0, 2000.0, 3000.0).forEach {
            buffer.record(LiveObdData(rpm = it), listOf(LiveMetric.RPM))
        }

        assertEquals(listOf(1000.0, 2000.0, 3000.0), buffer.history(LiveMetric.RPM))
        assertEquals(3000.0, buffer.latest(LiveMetric.RPM)!!, 0.001)
    }

    @Test
    fun dropsOldestSamplesPastCapacity() {
        val buffer = LiveTraceBuffer(capacity = 3)
        (1..5).forEach { buffer.record(LiveObdData(rpm = it * 1000.0), listOf(LiveMetric.RPM)) }

        assertEquals(listOf(3000.0, 4000.0, 5000.0), buffer.history(LiveMetric.RPM))
        assertEquals(3, buffer.history(LiveMetric.RPM).size)
    }

    @Test
    fun unseenChannelIsEmptyNotAnError() {
        val buffer = LiveTraceBuffer()

        assertTrue(buffer.history(LiveMetric.OIL_TEMP).isEmpty())
        assertTrue(buffer.normalized(LiveMetric.OIL_TEMP).isEmpty())
        assertNull(buffer.latest(LiveMetric.OIL_TEMP))
    }

    @Test
    fun normalisesAgainstTheDeclaredRangeNotTheObservedOne() {
        // RPM is declared 0..7000, so 3500 must read as half height even though it is the
        // only sample recorded — the trace must not rescale itself to whatever it has seen.
        val buffer = LiveTraceBuffer()
        buffer.record(LiveObdData(rpm = 3500.0), listOf(LiveMetric.RPM))

        assertEquals(0.5f, buffer.normalized(LiveMetric.RPM).single(), 0.001f)
    }

    @Test
    fun valuesOutsideTheRangeClampInsteadOfLeavingTheChart() {
        assertEquals(1f, LiveTraceBuffer.normalize(LiveMetric.RPM, 99_000.0), 0.001f)
        assertEquals(0f, LiveTraceBuffer.normalize(LiveMetric.RPM, -500.0), 0.001f)
    }

    @Test
    fun negativeRangesNormaliseCorrectly() {
        // Fuel trim runs -25..25, so 0 % is the middle of the chart, not the bottom.
        assertEquals(0.5f, LiveTraceBuffer.normalize(LiveMetric.SHORT_TRIM, 0.0), 0.001f)
        assertEquals(0f, LiveTraceBuffer.normalize(LiveMetric.SHORT_TRIM, -25.0), 0.001f)
        assertEquals(1f, LiveTraceBuffer.normalize(LiveMetric.LONG_TRIM, 25.0), 0.001f)
    }

    @Test
    fun differentUnitsShareTheSameScaleWhenMerged() {
        // The point of Merge mode: 3500 RPM and 13 V must both land mid-chart rather than
        // the voltage being pinned flat against the bottom of an RPM-scaled axis.
        val buffer = LiveTraceBuffer()
        buffer.record(
            LiveObdData(rpm = 3500.0, batteryVoltage = 13.0),
            listOf(LiveMetric.RPM, LiveMetric.BATTERY)
        )

        val rpm = buffer.normalized(LiveMetric.RPM).single()
        val volts = buffer.normalized(LiveMetric.BATTERY).single()
        assertEquals(0.5f, rpm, 0.001f)
        assertEquals(0.5f, volts, 0.001f)
    }

    @Test
    fun tracksSeveralChannelsIndependently() {
        val buffer = LiveTraceBuffer()
        buffer.record(
            LiveObdData(rpm = 1000.0, speed = 50.0),
            listOf(LiveMetric.RPM, LiveMetric.SPEED)
        )
        buffer.record(LiveObdData(rpm = 2000.0), listOf(LiveMetric.RPM))

        assertEquals(2, buffer.history(LiveMetric.RPM).size)
        assertEquals(1, buffer.history(LiveMetric.SPEED).size)
        assertEquals(listOf(LiveMetric.RPM, LiveMetric.SPEED), buffer.activeMetrics())
    }

    @Test
    fun clearEmptiesEverything() {
        val buffer = LiveTraceBuffer()
        buffer.record(LiveObdData(rpm = 1000.0), listOf(LiveMetric.RPM))
        buffer.clear()

        assertTrue(buffer.history(LiveMetric.RPM).isEmpty())
        assertTrue(buffer.activeMetrics().isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun capacityMustBePositive() {
        LiveTraceBuffer(capacity = 0)
    }
}
