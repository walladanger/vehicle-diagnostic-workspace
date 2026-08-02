package com.openicar.diagnostic.obd

data class DiagnosticTroubleCode(
    val code: String,
    val description: String?,
    val status: DtcStatus
)

enum class DtcStatus { STORED, PENDING, PERMANENT }

/**
 * Merge several code lists (stored / pending / permanent) into one, keeping each code once.
 *
 * The same fault usually answers more than one request — a confirmed fault is typically both
 * stored (03) and permanent (0A) — so we have to pick which label to show. Permanent wins,
 * because it is the most actionable thing the driver can be told: this code will NOT go away
 * when you clear codes, it only clears itself after the car re-runs and passes the related
 * monitor. Stored beats pending for the same reason (a confirmed fault outranks one the ECU
 * is still making its mind up about).
 */
fun mergeDtcsByCode(vararg lists: List<DiagnosticTroubleCode>): List<DiagnosticTroubleCode> {
    val rank = mapOf(DtcStatus.PERMANENT to 0, DtcStatus.STORED to 1, DtcStatus.PENDING to 2)
    // Keep first-seen order, but let a better-ranked status replace a code already collected.
    val byCode = LinkedHashMap<String, DiagnosticTroubleCode>()
    lists.forEach { list ->
        list.forEach { dtc ->
            val existing = byCode[dtc.code]
            if (existing == null || rank.getValue(dtc.status) < rank.getValue(existing.status)) {
                byCode[dtc.code] = dtc
            }
        }
    }
    return byCode.values.toList()
}

object ObdDtcDecoder {
    fun decode(response: ElmResponse, status: DtcStatus): List<DiagnosticTroubleCode> =
        response.hexPayloads().flatMap { decodePayload(it, status) }.distinctBy { it.code }

    /** Turn two raw DTC bytes into a code string like "P0299". Shared with freeze-frame decoding. */
    fun codeFromBytes(first: Int, second: Int): String = buildString {
        append("PCBU"[first shr 6])
        append((first shr 4) and 0x03)
        append((first and 0x0f).toString(16))
        append((second shr 4).toString(16))
        append((second and 0x0f).toString(16))
    }.uppercase()

    fun decodePayload(payload: ByteArray, status: DtcStatus): List<DiagnosticTroubleCode> {
        // The positive-response marker is the request mode + 0x40: 03->43, 07->47, 0A->4A.
        val expectedMode = when (status) {
            DtcStatus.STORED -> 0x43
            DtcStatus.PENDING -> 0x47
            DtcStatus.PERMANENT -> 0x4A
        }
        val modeIndex = payload.indexOfFirst { (it.toInt() and 0xff) == expectedMode }
        if (modeIndex < 0) return emptyList()
        var body = payload.copyOfRange(modeIndex + 1, payload.size)
        // On CAN (ISO 15765-4) mode 03/07 replies are "43 <count> <2 bytes per DTC>",
        // e.g. the VW CC returns "43 01 02 99" for a single P0299. If the byte right
        // after the marker is a count that exactly matches the number of DTC bytes
        // that follow, treat it as the count byte and skip it. We only skip on an
        // exact length match so pre-CAN frames (no count byte) still decode correctly.
        if (body.isNotEmpty()) {
            val count = body[0].toInt() and 0xff
            if (count in 1..0x7f && body.size - 1 == count * 2) {
                body = body.copyOfRange(1, body.size)
            }
        }
        return body
            .toList()
            .chunked(2)
            .mapNotNull { pair ->
                if (pair.size != 2) return@mapNotNull null
                val first = pair[0].toInt() and 0xff
                val second = pair[1].toInt() and 0xff
                if (first == 0 && second == 0) return@mapNotNull null
                val family = "PCBU"[first shr 6]
                val code = buildString {
                    append(family)
                    append((first shr 4) and 0x03)
                    append((first and 0x0f).toString(16))
                    append((second shr 4).toString(16))
                    append((second and 0x0f).toString(16))
                }.uppercase()
                DiagnosticTroubleCode(code, FaultCodeTables.description(code), status)
            }
    }
}

/**
 * Decoder for UDS service 19 02 (ReadDTCInformation) replies, used by non-powertrain
 * modules (ABS, airbag, cluster …) that don't answer OBD mode 03. The reply carries
 * "59 02 <availabilityMask>" then repeating 4-byte records: 3 DTC bytes + 1 status byte.
 */
object UdsDtcDecoder {
    fun decode(response: ElmResponse, status: DtcStatus = DtcStatus.STORED): List<DiagnosticTroubleCode> =
        response.hexPayloads().flatMap { decodePayload(it, status) }.distinctBy { it.code }

    private fun decodePayload(payload: ByteArray, status: DtcStatus): List<DiagnosticTroubleCode> {
        // Find the "59 02" positive-response marker.
        var i = 0
        while (i + 1 < payload.size) {
            if ((payload[i].toInt() and 0xff) == 0x59 && (payload[i + 1].toInt() and 0xff) == 0x02) break
            i++
        }
        if (i + 1 >= payload.size) return emptyList()
        // Skip "59 02" and the one availability-mask byte that follows.
        val records = payload.copyOfRange((i + 3).coerceAtMost(payload.size), payload.size).toList()
        return records.chunked(4).mapNotNull { group ->
            if (group.size < 3) return@mapNotNull null
            val hi = group[0].toInt() and 0xff
            val mid = group[1].toInt() and 0xff
            val lo = group[2].toInt() and 0xff
            if (hi == 0 && mid == 0 && lo == 0) return@mapNotNull null
            val family = "PCBU"[hi shr 6]
            val base = buildString {
                append(family)
                append((hi shr 4) and 0x03)
                append((hi and 0x0f).toString(16))
                append((mid shr 4).toString(16))
                append((mid and 0x0f).toString(16))
            }.uppercase()
            // Append the UDS failure-type byte when present, e.g. P0420-64.
            val code = if (lo != 0) "$base-${lo.toString(16).padStart(2, '0').uppercase()}" else base
            DiagnosticTroubleCode(code, FaultCodeTables.description(base), status)
        }
    }
}

/**
 * Trouble-code descriptions. On device this resolves against the bundled
 * [DtcCatalog] (18,805 descriptions across 33 makes) first; the small curated
 * map below is only a fallback for when the catalog isn't open — most
 * importantly plain JUnit tests, which never initialize an Android context.
 *
 * The [description] and [detail] entry points keep the signatures that
 * [ObdDtcDecoder]/[UdsDtcDecoder] already call, so those callers are untouched.
 */
object FaultCodeTables {
    private val builtIn = mapOf(
        "P0100" to "Mass or volume air flow circuit malfunction",
        "P0101" to "Mass or volume air flow circuit range/performance",
        "P0113" to "Intake air temperature circuit high input",
        "P0128" to "Coolant thermostat temperature below regulating temperature",
        "P0171" to "System too lean, bank 1",
        "P0172" to "System too rich, bank 1",
        "P0299" to "Turbocharger or supercharger underboost",
        "P0300" to "Random or multiple cylinder misfire detected",
        "P0301" to "Cylinder 1 misfire detected",
        "P0401" to "Exhaust gas recirculation flow insufficient",
        "P0420" to "Catalyst system efficiency below threshold, bank 1",
        "P0455" to "Evaporative emission system leak detected",
        "P0500" to "Vehicle speed sensor malfunction",
        "P0562" to "System voltage low",
        "P0700" to "Transmission control system malfunction",
        "P1570" to "Engine control module immobilizer active",
        "P1649" to "Missing message from ABS controller",
        "P2015" to "Intake manifold runner position sensor range/performance",
        "P13C0" to "VANOS intake control fault",
        "P15DF" to "Cold start fuel pressure too low",
        "U0100" to "Lost communication with ECM/PCM",
        "U0121" to "Lost communication with ABS control module"
    )

    /** Description for [code], make-agnostic. Catalog first, curated map fallback. */
    fun description(code: String): String? = description(code, null)

    /**
     * Description for [code], preferring a definition that matches the connected
     * [make] when the on-device catalog is available; otherwise the curated
     * built-in map. Null if neither knows the code.
     */
    fun description(code: String, make: String?): String? =
        DtcCatalog.description(code, make) ?: builtIn[code.trim().uppercase()]

    /** Rich generic detail for [code] from the catalog, or null if unavailable. */
    fun detail(code: String): DtcDetail? = DtcCatalog.detail(code)
}
