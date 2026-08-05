package com.openicar.diagnostic.obd

/**
 * OBD-II Mode 06 ("Request On-Board Monitoring Test Results"). Unlike Mode 01 readiness,
 * which monitors exist and what their test IDs (TID) / unit-and-scaling IDs (UAID) mean is
 * manufacturer- and vehicle-specific - there is no single universal table. This deliberately
 * stays a RAW decoder: it exposes monitor ID, test ID, UAID, value, min, and max exactly as
 * the ECU sent them, without attaching a human label or unit conversion, because guessing
 * wrong here could show the owner a false "pass" or "fail". See the migration handoff's
 * Work Order 3: human labels should only be added once a verified TID/UAID reference table
 * exists for this specific vehicle/ECU.
 */
data class Mode06TestResult(
    val testId: Int,
    val unitAndScalingId: Int,
    val value: Int,
    /** Null when the ECU sent the "no limit" sentinel (0xFFFF) - don't invent a limit. */
    val minLimit: Int?,
    val maxLimit: Int?
) {
    /**
     * Same-units comparison only (value/min/max all share one UAID scaling, so comparing the
     * raw ints is valid regardless of what physical unit that UAID represents). Null - not
     * false - when a limit is missing, so callers never report a fake pass/fail.
     */
    val withinLimits: Boolean?
        get() {
            val min = minLimit
            val max = maxLimit
            return when {
                min == null && max == null -> null
                min == null -> value <= max!!
                max == null -> value >= min
                else -> value in min..max
            }
        }
}

data class Mode06Result(
    val monitorId: Int,
    val tests: List<Mode06TestResult>
)

object Mode06Decoder {
    private const val NO_LIMIT_SENTINEL = 0xFFFF

    /**
     * Decode a Mode 06 reply for one monitor ID: "46 <MID> [<TID> <UAID> <value:2> <min:2>
     * <max:2>]..." repeated per test. Longer replies (several tests) commonly span multiple
     * ISO-TP frames, so reassemble first - same helper Mode 09 VIN decoding uses. Returns null
     * if the monitor ID isn't found (car doesn't support it, or didn't answer) - that's a normal
     * "not applicable" outcome, not an error.
     */
    fun decode(response: ElmResponse, monitorId: Int): Mode06Result? {
        val stream = reassembleIsoTpFrames(response.hexPayloads())
        val marker = (0 until stream.size - 1).firstOrNull { index ->
            (stream[index].toInt() and 0xff) == 0x46 && (stream[index + 1].toInt() and 0xff) == monitorId
        } ?: return null
        val recordBytes = stream.copyOfRange((marker + 2).coerceAtMost(stream.size), stream.size)
        val tests = recordBytes.toList().chunked(8).mapNotNull { chunk ->
            if (chunk.size < 8) return@mapNotNull null
            val tid = chunk[0].toInt() and 0xff
            val uaid = chunk[1].toInt() and 0xff
            val value = word(chunk[2], chunk[3])
            val min = word(chunk[4], chunk[5])
            val max = word(chunk[6], chunk[7])
            Mode06TestResult(
                testId = tid,
                unitAndScalingId = uaid,
                value = value,
                minLimit = min.takeUnless { it == NO_LIMIT_SENTINEL },
                maxLimit = max.takeUnless { it == NO_LIMIT_SENTINEL }
            )
        }
        return Mode06Result(monitorId, tests)
    }

    private fun word(hi: Byte, lo: Byte): Int = ((hi.toInt() and 0xff) shl 8) or (lo.toInt() and 0xff)
}
