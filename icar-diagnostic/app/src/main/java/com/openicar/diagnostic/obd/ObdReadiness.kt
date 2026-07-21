package com.openicar.diagnostic.obd

/** One emissions readiness monitor and whether it is supported / has finished self-testing. */
data class ReadinessMonitor(
    val name: String,
    val supported: Boolean,
    val complete: Boolean
)

/**
 * The decoded result of Mode 01 PID 01 — the "will it pass a smog / MOT emissions
 * test?" snapshot. [milOn] is the check-engine lamp state, [dtcCount] the number of
 * confirmed emissions DTCs, and [monitors] the readiness monitors that apply to this
 * engine type (spark vs. compression ignition).
 */
data class ReadinessReport(
    val milOn: Boolean,
    val dtcCount: Int,
    val compressionIgnition: Boolean,
    val monitors: List<ReadinessMonitor>
) {
    val supportedMonitors: List<ReadinessMonitor> get() = monitors.filter { it.supported }
    val incompleteCount: Int get() = supportedMonitors.count { !it.complete }
    /** A car passes the readiness pre-check when every supported monitor has finished. */
    val allComplete: Boolean get() = supportedMonitors.all { it.complete }
}

/**
 * Decoder for Mode 01 PID 01 (monitor status since DTCs cleared), written from the
 * public SAE J1979 bit definitions. The reply is "41 01 A B C D":
 *  - A: bit7 = MIL on, bits0-6 = confirmed emissions DTC count.
 *  - B: bits0-2 = the three continuous monitors supported, bits4-6 = the same
 *       monitors still incomplete, bit3 = compression (diesel) vs spark ignition.
 *  - C: which of the eight non-continuous monitors are supported.
 *  - D: which of those are still incomplete (bit clear = complete or not supported).
 * The non-continuous monitor names differ between spark and compression ignition.
 */
object ObdReadiness {
    private val SPARK = listOf(
        "Catalyst", "Heated catalyst", "Evaporative system", "Secondary air system",
        "A/C refrigerant", "Oxygen sensor", "Oxygen sensor heater", "EGR / VVT system"
    )
    private val COMPRESSION = listOf(
        "NMHC catalyst", "NOx / SCR aftertreatment", "Reserved", "Boost pressure",
        "Reserved", "Exhaust gas sensor", "PM filter", "EGR / VVT system"
    )

    fun decode(response: ElmResponse): ReadinessReport? =
        response.hexPayloads().firstNotNullOfOrNull(::decodePayload)

    fun decodePayload(payload: ByteArray): ReadinessReport? {
        // Scan for the "41 01" positive-response marker (headers/count bytes may precede it).
        var i = 0
        while (i + 1 < payload.size) {
            if (payload[i].u() == 0x41 && payload[i + 1].u() == 0x01) break
            i++
        }
        val start = i + 2
        if (i + 1 >= payload.size || payload.size < start + 4) return null
        val a = payload[start].u()
        val b = payload[start + 1].u()
        val c = payload[start + 2].u()
        val d = payload[start + 3].u()

        val compression = b and 0x08 != 0
        val monitors = buildList {
            add(continuous("Misfire", b, 0x01, 0x10))
            add(continuous("Fuel system", b, 0x02, 0x20))
            add(continuous("Comprehensive components", b, 0x04, 0x40))
            val names = if (compression) COMPRESSION else SPARK
            for (bit in 0..7) {
                val mask = 1 shl bit
                val supported = c and mask != 0
                add(ReadinessMonitor(names[bit], supported, supported && d and mask == 0))
            }
        }
        return ReadinessReport(
            milOn = a and 0x80 != 0,
            dtcCount = a and 0x7f,
            compressionIgnition = compression,
            monitors = monitors
        )
    }

    private fun continuous(name: String, b: Int, supportMask: Int, statusMask: Int): ReadinessMonitor {
        val supported = b and supportMask != 0
        return ReadinessMonitor(name, supported, supported && b and statusMask == 0)
    }

    private fun Byte.u(): Int = toInt() and 0xff
}
