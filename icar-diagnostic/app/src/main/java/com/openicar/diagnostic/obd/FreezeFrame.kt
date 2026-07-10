package com.openicar.diagnostic.obd

/**
 * A "freeze frame" is the snapshot of sensor values the ECU captures at the instant a trouble
 * code sets (OBD-II Mode 02, frame 0). It's the single most useful clue for diagnosis — it tells
 * you what the engine was doing when the fault happened (idling? under load? cold? hot?).
 */
data class FreezeFrame(
    val triggerCode: String?,
    val values: List<ObdMeasurement>
) {
    val isEmpty: Boolean get() = triggerCode == null && values.isEmpty()
}

/**
 * Decodes Mode 02 replies. The maths per PID is identical to Mode 01, but the positive-response
 * marker is 0x42 (mode + 0x40) and the PID is followed by a one-byte frame number before the
 * data, e.g. request "02 0C 00" -> reply "42 0C 00 <A> <B>". Marker-scanning (not fixed offsets)
 * keeps it working when the ELM327 prefixes replies with a CAN header.
 */
object FreezeFrameDecoder {
    /** Standard freeze-frame PIDs worth capturing, in a sensible display order. */
    val STANDARD_PIDS = listOf(0x04, 0x05, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x06, 0x07)

    fun decodeValue(response: ElmResponse, pid: Int): ObdMeasurement? {
        val definition = ObdPids.definitions[pid] ?: return null
        response.hexPayloads().forEach { payload ->
            val marker = markerIndex(payload, pid)
            if (marker >= 0) {
                val start = marker + 3 // skip 0x42, PID, frame number
                if (payload.size >= start + definition.bytesRequired) {
                    val data = payload.copyOfRange(start, start + definition.bytesRequired)
                    return ObdMeasurement(pid, definition.name, definition.decode(data), definition.unit)
                }
            }
        }
        return null
    }

    /** The DTC that triggered the freeze frame (Mode 02 PID 02): reply "42 02 <frame> <hi> <lo>". */
    fun decodeTriggerCode(response: ElmResponse): String? {
        response.hexPayloads().forEach { payload ->
            val marker = markerIndex(payload, 0x02)
            if (marker >= 0 && marker + 4 <= payload.size - 1) {
                val hi = payload[marker + 3].toInt() and 0xff
                val lo = payload[marker + 4].toInt() and 0xff
                if (hi != 0 || lo != 0) return ObdDtcDecoder.codeFromBytes(hi, lo)
            }
        }
        return null
    }

    /** Index of a "42 <pid>" marker in a payload, or -1. */
    private fun markerIndex(payload: ByteArray, pid: Int): Int {
        for (i in 0 until payload.size - 1) {
            if ((payload[i].toInt() and 0xff) == 0x42 && (payload[i + 1].toInt() and 0xff) == pid) return i
        }
        return -1
    }
}
