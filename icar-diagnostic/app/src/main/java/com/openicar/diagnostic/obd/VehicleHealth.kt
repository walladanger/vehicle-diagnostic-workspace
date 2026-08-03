package com.openicar.diagnostic.obd

import kotlin.math.min

/** How the vehicle's health reads at a glance. */
enum class HealthBand(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    POOR("Poor"),
    CRITICAL("Needs attention now")
}

/** One thing that pulled the score down, in words the owner can act on. */
data class HealthDeduction(val points: Int, val reason: String)

/**
 * A single 0-100 summary of what the scan found, plus the reasons behind it.
 *
 * The number on its own is not much use — a bare "68" invites the question "why?" — so the
 * gauge always ships with [deductions] and the screen shows them underneath it.
 */
data class HealthScore(
    val score: Int,
    val band: HealthBand,
    val deductions: List<HealthDeduction>
) {
    /** True when nothing at all was found to deduct for. */
    val isClean: Boolean get() = deductions.isEmpty()

    /** One-line summary for the gauge caption. */
    fun summary(): String = when {
        isClean -> "No faults found and all monitors have run."
        deductions.size == 1 -> deductions.first().reason
        else -> "${deductions.size} issues found — see below."
    }
}

/**
 * Turns a scan into a 0-100 health score.
 *
 * The weights are deliberately blunt, and chosen so the number matches what a driver would
 * intuitively expect rather than any industry formula (there isn't one):
 *  - A lit check-engine lamp is the single biggest signal, so it costs the most on its own.
 *  - Permanent codes outrank stored ones because they cannot be cleared away — the car has to
 *    re-run the monitor and pass before they clear themselves.
 *  - Pending codes are cheap: the ECU is still making its mind up, and they often clear.
 *  - Incomplete readiness monitors are not faults at all, just "we don't know yet", so they
 *    cost a little — enough to stop a freshly-cleared car scoring a perfect 100 when in truth
 *    nothing has been tested yet.
 *
 * Each category is capped so that twenty pending codes cannot swamp one real confirmed fault.
 */
object VehicleHealth {
    private const val MIL_COST = 25
    private const val PERMANENT_EACH = 12
    private const val PERMANENT_CAP = 36
    private const val STORED_EACH = 8
    private const val STORED_CAP = 32
    private const val PENDING_EACH = 3
    private const val PENDING_CAP = 12
    private const val MONITOR_EACH = 4
    private const val MONITOR_CAP = 16

    /**
     * Score a scan. [dtcs] may contain the same code more than once across lists — it is merged
     * by code first, so a fault that answers both 03 and 0A is only counted once (as permanent).
     * [readiness] is optional: on a car that would not report Mode 01 PID 01 we simply score
     * the codes.
     */
    fun score(
        dtcs: List<DiagnosticTroubleCode>,
        readiness: ReadinessReport? = null
    ): HealthScore {
        val unique = mergeDtcsByCode(dtcs)
        val deductions = mutableListOf<HealthDeduction>()

        if (readiness?.milOn == true) {
            deductions += HealthDeduction(
                MIL_COST,
                "The check-engine light is on."
            )
        }

        val permanent = unique.count { it.status == DtcStatus.PERMANENT }
        if (permanent > 0) {
            deductions += HealthDeduction(
                min(permanent * PERMANENT_EACH, PERMANENT_CAP),
                plural(permanent, "permanent fault code", "permanent fault codes") +
                    " — these will not clear until the car re-runs the test and passes."
            )
        }

        val stored = unique.count { it.status == DtcStatus.STORED }
        if (stored > 0) {
            deductions += HealthDeduction(
                min(stored * STORED_EACH, STORED_CAP),
                plural(stored, "confirmed fault code", "confirmed fault codes") + " stored."
            )
        }

        val pending = unique.count { it.status == DtcStatus.PENDING }
        if (pending > 0) {
            deductions += HealthDeduction(
                min(pending * PENDING_EACH, PENDING_CAP),
                plural(pending, "pending fault code", "pending fault codes") +
                    " — the ECU has seen a problem once but not yet confirmed it."
            )
        }

        val incomplete = readiness?.incompleteCount ?: 0
        if (incomplete > 0) {
            deductions += HealthDeduction(
                min(incomplete * MONITOR_EACH, MONITOR_CAP),
                plural(incomplete, "readiness monitor has", "readiness monitors have") +
                    " not finished running, so that part of the car is untested."
            )
        }

        val score = (100 - deductions.sumOf { it.points }).coerceIn(0, 100)
        return HealthScore(score, bandFor(score), deductions)
    }

    fun bandFor(score: Int): HealthBand = when {
        score >= 90 -> HealthBand.EXCELLENT
        score >= 75 -> HealthBand.GOOD
        score >= 50 -> HealthBand.FAIR
        score >= 25 -> HealthBand.POOR
        else -> HealthBand.CRITICAL
    }

    private fun plural(count: Int, one: String, many: String): String =
        if (count == 1) "$count $one" else "$count $many"
}
