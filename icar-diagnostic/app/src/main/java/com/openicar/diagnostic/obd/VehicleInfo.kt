package com.openicar.diagnostic.obd

/**
 * Everything the app could read about the connected car beyond the VIN, using only
 * standard OBD-II requests so it works across makes. Filled in on every connect and kept
 * for display. Any field the car doesn't answer is simply left null.
 */
data class VehicleInfo(
    val vin: String? = null,
    val odometerKm: Double? = null,
    val fuelType: String? = null,
    val ecuName: String? = null,
    val calibrationId: String? = null,
    val cvn: String? = null
) {
    fun displayLines(): List<String> = buildList {
        vin?.takeIf { it.isNotBlank() }?.let { add("VIN: $it") }
        odometerKm?.let {
            val miles = it * 0.621371
            add("Odometer: ${"%,.0f".format(it)} km (${"%,.0f".format(miles)} mi)")
        }
        fuelType?.takeIf { it.isNotBlank() }?.let { add("Fuel: $it") }
        ecuName?.takeIf { it.isNotBlank() }?.let { add("ECU: $it") }
        calibrationId?.takeIf { it.isNotBlank() }?.let { add("Calibration: $it") }
        cvn?.takeIf { it.isNotBlank() }?.let { add("CVN: $it") }
    }

    fun isEmpty(): Boolean = displayLines().isEmpty()

    /** Compact one-per-line form for saving to the garage. */
    fun encode(): String = displayLines().joinToString("\n")
}

object VehicleInfoDecoder {
    /** ASCII text carried by a Mode 09 reply (49 <pid> <count> <bytes…>). */
    fun ascii(response: ElmResponse, pid: Int): String? {
        response.hexPayloads().forEach { payload ->
            val marker = markerIndex(payload, 0x49, pid)
            if (marker >= 0 && marker + 3 <= payload.size) {
                val text = payload.copyOfRange(marker + 3, payload.size)
                    .map { it.toInt() and 0xff }
                    .filter { it in 0x20..0x7E }
                    .map { it.toChar() }
                    .joinToString("")
                    .trim()
                if (text.isNotBlank()) return text
            }
        }
        return null
    }

    /** Hex text (e.g. CVN) from a Mode 09 reply. */
    fun hex(response: ElmResponse, pid: Int): String? {
        response.hexPayloads().forEach { payload ->
            val marker = markerIndex(payload, 0x49, pid)
            if (marker >= 0 && marker + 3 < payload.size) {
                val bytes = payload.copyOfRange(marker + 3, payload.size)
                val text = bytes.joinToString("") { "%02X".format(it.toInt() and 0xff) }
                if (text.isNotBlank() && text.any { it != '0' }) return text
            }
        }
        return null
    }

    /** Mode 01 PID 51 fuel-type byte → readable label. */
    fun fuelType(response: ElmResponse): String? {
        response.hexPayloads().forEach { payload ->
            val marker = markerIndex(payload, 0x41, 0x51)
            if (marker >= 0 && marker + 2 < payload.size) {
                return fuelLabel(payload[marker + 2].toInt() and 0xff)
            }
        }
        return null
    }

    /** Mode 01 PID A6 odometer (SAE J1979, 4 bytes, 0.1 km/bit). Newer cars only. */
    fun odometerKm(response: ElmResponse): Double? {
        response.hexPayloads().forEach { payload ->
            val marker = markerIndex(payload, 0x41, 0xA6)
            if (marker >= 0 && marker + 6 <= payload.size) {
                val a = payload[marker + 2].toLong() and 0xff
                val b = payload[marker + 3].toLong() and 0xff
                val c = payload[marker + 4].toLong() and 0xff
                val d = payload[marker + 5].toLong() and 0xff
                val raw = (a shl 24) or (b shl 16) or (c shl 8) or d
                if (raw > 0) return raw * 0.1
            }
        }
        return null
    }

    private fun markerIndex(payload: ByteArray, mode: Int, pid: Int): Int {
        for (i in 0 until payload.size - 1) {
            if ((payload[i].toInt() and 0xff) == mode && (payload[i + 1].toInt() and 0xff) == pid) return i
        }
        return -1
    }

    private fun fuelLabel(code: Int): String = when (code) {
        0x01 -> "Gasoline"
        0x02 -> "Methanol"
        0x03 -> "Ethanol"
        0x04 -> "Diesel"
        0x05 -> "LPG"
        0x06 -> "CNG"
        0x07 -> "Propane"
        0x08 -> "Electric"
        0x09 -> "Bifuel gasoline"
        0x0A -> "Bifuel methanol"
        0x0B -> "Bifuel ethanol"
        0x0C -> "Bifuel LPG"
        0x0D -> "Bifuel CNG"
        0x10 -> "Hybrid gasoline"
        0x11 -> "Hybrid ethanol"
        0x12 -> "Hybrid diesel"
        0x13 -> "Hybrid electric"
        else -> "Type 0x${code.toString(16).uppercase()}"
    }
}
