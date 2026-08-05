package com.openicar.diagnostic.obd

/**
 * OBD-II "readiness monitors" (Mode 01 PID 01). This is the same check emissions inspection
 * stations run: it tells you whether the car's own self-tests have all finished running since
 * codes were last cleared (or the battery was disconnected). A monitor showing "not complete"
 * doesn't mean anything is wrong - it means the car hasn't driven the right conditions yet to
 * finish that particular test. Only report "ready for emissions" when every SUPPORTED monitor
 * is complete; never claim a car failed based on an unsupported or incomplete monitor.
 */
enum class IgnitionType { SPARK, COMPRESSION }

data class MonitorStatus(
    val name: String,
    val supported: Boolean,
    /** True once the monitor has finished running since the last code clear. Meaningless if [supported] is false. */
    val ready: Boolean
)

data class ReadinessStatus(
    val milOn: Boolean,
    val dtcCount: Int,
    val ignitionType: IgnitionType,
    /** Misfire / fuel system / comprehensive component - required on every vehicle, tested continuously. */
    val continuousMonitors: List<MonitorStatus>,
    /** EGR/O2/catalyst family (spark) or EGR/NOx/boost family (compression) - "once per trip" monitors. */
    val onceMonitors: List<MonitorStatus>
) {
    val allMonitors: List<MonitorStatus> get() = continuousMonitors + onceMonitors
    val supportedMonitors: List<MonitorStatus> get() = allMonitors.filter { it.supported }

    /** Only meaningful once at least one monitor is supported - true when every supported monitor is complete. */
    val readyForEmissions: Boolean
        get() = supportedMonitors.isNotEmpty() && supportedMonitors.all { it.ready }
}

/**
 * Decodes Mode 01 PID 01 replies: "41 01 <A> <B> <C> <D>". Marker-scanning (not fixed offsets)
 * so this keeps working whether or not the ELM327 prefixes a CAN header, same approach as
 * FreezeFrameDecoder and ObdDtcDecoder.
 */
object ReadinessDecoder {

    fun decode(response: ElmResponse): ReadinessStatus? {
        response.hexPayloads().forEach { payload ->
            val marker = markerIndex(payload)
            if (marker >= 0 && payload.size >= marker + 6) {
                val a = payload[marker + 2].toInt() and 0xff
                val b = payload[marker + 3].toInt() and 0xff
                val c = payload[marker + 4].toInt() and 0xff
                val d = payload[marker + 5].toInt() and 0xff
                return build(a, b, c, d)
            }
        }
        return null
    }

    private fun build(a: Int, b: Int, c: Int, d: Int): ReadinessStatus {
        val milOn = (a and 0x80) != 0
        val dtcCount = a and 0x7f
        val compression = (b and 0x08) != 0
        val ignitionType = if (compression) IgnitionType.COMPRESSION else IgnitionType.SPARK

        // Byte B: bits 0-2 = supported, bits 4-6 = "not ready" for the same three monitors
        // (bit 3 is the ignition-type flag read above; bit 7 is reserved/always 0).
        val continuous = listOf(
            MonitorStatus("Misfire monitor", (b and 0x01) != 0, (b and 0x10) == 0),
            MonitorStatus("Fuel system monitor", (b and 0x02) != 0, (b and 0x20) == 0),
            MonitorStatus("Comprehensive component monitor", (b and 0x04) != 0, (b and 0x40) == 0)
        )

        // Bytes C (supported) and D (not-ready, same bit layout) mean different monitors
        // depending on ignition type.
        val once = if (ignitionType == IgnitionType.SPARK) {
            listOf(
                MonitorStatus("EGR system monitor", (c and 0x01) != 0, (d and 0x01) == 0),
                MonitorStatus("Oxygen sensor heater monitor", (c and 0x02) != 0, (d and 0x02) == 0),
                MonitorStatus("Oxygen sensor monitor", (c and 0x04) != 0, (d and 0x04) == 0),
                MonitorStatus("A/C refrigerant monitor", (c and 0x08) != 0, (d and 0x08) == 0),
                MonitorStatus("Secondary air system monitor", (c and 0x10) != 0, (d and 0x10) == 0),
                MonitorStatus("Evaporative system monitor", (c and 0x20) != 0, (d and 0x20) == 0),
                MonitorStatus("Heated catalyst monitor", (c and 0x40) != 0, (d and 0x40) == 0),
                MonitorStatus("Catalyst monitor", (c and 0x80) != 0, (d and 0x80) == 0)
            )
        } else {
            listOf(
                MonitorStatus("EGR/VVT system monitor", (c and 0x01) != 0, (d and 0x01) == 0),
                MonitorStatus("NMHC catalyst monitor", (c and 0x04) != 0, (d and 0x04) == 0),
                MonitorStatus("NOx/SCR monitor", (c and 0x08) != 0, (d and 0x08) == 0),
                MonitorStatus("Boost pressure monitor", (c and 0x20) != 0, (d and 0x20) == 0),
                MonitorStatus("Exhaust gas sensor monitor", (c and 0x80) != 0, (d and 0x80) == 0)
            )
        }

        return ReadinessStatus(milOn, dtcCount, ignitionType, continuous, once)
    }

    /** Index of a "41 01" marker in a payload, or -1. Same pattern as FreezeFrameDecoder.markerIndex. */
    private fun markerIndex(payload: ByteArray): Int {
        for (i in 0 until payload.size - 1) {
            if ((payload[i].toInt() and 0xff) == 0x41 && (payload[i + 1].toInt() and 0xff) == 0x01) return i
        }
        return -1
    }
}
