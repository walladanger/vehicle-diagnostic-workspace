package com.openicar.diagnostic.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleHealthTest {
    @Test
    fun cleanCarWithAllMonitorsCompleteScores100() {
        val health = VehicleHealth.score(emptyList(), readiness(milOn = false, incomplete = 0))

        assertEquals(100, health.score)
        assertEquals(HealthBand.EXCELLENT, health.band)
        assertTrue(health.isClean)
    }

    @Test
    fun freshlyClearedCarIsNotAPerfectScore() {
        // No codes, but nothing has been re-tested yet — that is "unknown", not "healthy".
        val health = VehicleHealth.score(emptyList(), readiness(milOn = false, incomplete = 3))

        assertEquals(88, health.score)
        assertFalse(health.isClean)
        assertTrue(health.deductions.single().reason.contains("not finished running"))
    }

    @Test
    fun litLampWithConfirmedFaultScoresPoorly() {
        val health = VehicleHealth.score(
            listOf(dtc("P0301", DtcStatus.STORED), dtc("P0420", DtcStatus.STORED)),
            readiness(milOn = true, incomplete = 0)
        )

        // 100 - 25 (lamp) - 16 (two stored) = 59
        assertEquals(59, health.score)
        assertEquals(HealthBand.FAIR, health.band)
    }

    @Test
    fun sameCodeInTwoListsIsOnlyCountedOnce() {
        // A confirmed fault answers both 03 and 0A; it must not be deducted for twice.
        val health = VehicleHealth.score(
            listOf(dtc("P0420", DtcStatus.STORED), dtc("P0420", DtcStatus.PERMANENT)),
            readiness(milOn = false, incomplete = 0)
        )

        assertEquals(1, health.deductions.size)
        assertEquals(88, health.score)
        assertTrue(health.deductions.single().reason.contains("permanent"))
    }

    @Test
    fun manyPendingCodesCannotSwampOneConfirmedFault() {
        val pendingOnly = VehicleHealth.score(
            (1..20).map { dtc("P01%02d".format(it), DtcStatus.PENDING) }
        )
        val oneConfirmed = VehicleHealth.score(listOf(dtc("P0301", DtcStatus.STORED)))

        // The pending pile is capped, so it stays less alarming than a single real fault.
        assertEquals(88, pendingOnly.score)
        assertEquals(92, oneConfirmed.score)
        assertTrue(pendingOnly.score < 100)
    }

    @Test
    fun cappedCategoriesStillLeaveRoomOnAWorstCaseCar() {
        // Every category maxed out: 25 + 36 + 32 + 12 + 16 = 121 points of deductions,
        // which must clamp to 0 rather than going negative.
        val health = VehicleHealth.score(
            (1..3).map { dtc("P02%02d".format(it), DtcStatus.PERMANENT) } +
                (1..4).map { dtc("P03%02d".format(it), DtcStatus.STORED) } +
                (1..4).map { dtc("P04%02d".format(it), DtcStatus.PENDING) },
            readiness(milOn = true, incomplete = 4)
        )

        assertEquals(0, health.score)
        assertEquals(HealthBand.CRITICAL, health.band)
    }

    @Test
    fun aPileOfPermanentCodesAloneIsBadButNotZero() {
        // Caps mean one category cannot flatten the score on its own.
        val health = VehicleHealth.score(
            (1..30).map { dtc("P02%02d".format(it), DtcStatus.PERMANENT) },
            readiness(milOn = true, incomplete = 8)
        )

        // 100 - 25 (lamp) - 36 (permanent cap) - 16 (monitor cap) = 23
        assertEquals(23, health.score)
        assertEquals(HealthBand.CRITICAL, health.band)
    }

    @Test
    fun readinessIsOptional() {
        val health = VehicleHealth.score(listOf(dtc("P0301", DtcStatus.STORED)))

        assertEquals(92, health.score)
        assertEquals(HealthBand.EXCELLENT, health.band)
    }

    @Test
    fun bandBoundariesAreInclusive() {
        assertEquals(HealthBand.EXCELLENT, VehicleHealth.bandFor(90))
        assertEquals(HealthBand.GOOD, VehicleHealth.bandFor(89))
        assertEquals(HealthBand.GOOD, VehicleHealth.bandFor(75))
        assertEquals(HealthBand.FAIR, VehicleHealth.bandFor(74))
        assertEquals(HealthBand.FAIR, VehicleHealth.bandFor(50))
        assertEquals(HealthBand.POOR, VehicleHealth.bandFor(49))
        assertEquals(HealthBand.POOR, VehicleHealth.bandFor(25))
        assertEquals(HealthBand.CRITICAL, VehicleHealth.bandFor(24))
    }

    @Test
    fun summaryNamesTheSingleProblem() {
        val one = VehicleHealth.score(listOf(dtc("P0301", DtcStatus.STORED)))
        assertTrue(one.summary().contains("confirmed fault code"))

        val clean = VehicleHealth.score(emptyList(), readiness(milOn = false, incomplete = 0))
        assertTrue(clean.summary().contains("No faults found"))
    }

    private fun dtc(code: String, status: DtcStatus) =
        DiagnosticTroubleCode(code, null, status)

    private fun readiness(milOn: Boolean, incomplete: Int) = ReadinessReport(
        milOn = milOn,
        dtcCount = 0,
        compressionIgnition = false,
        monitors = (1..8).map {
            ReadinessMonitor("Monitor $it", supported = true, complete = it > incomplete)
        }
    )
}
