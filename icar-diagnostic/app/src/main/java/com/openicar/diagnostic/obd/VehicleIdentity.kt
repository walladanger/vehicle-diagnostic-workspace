package com.openicar.diagnostic.obd

/**
 * Join ISO-TP frames (already header-stripped by [ElmResponse.hexPayloads]) into a single
 * payload. First frames carry a 2-byte PCI (0x1L LL), consecutive frames a 1-byte PCI (0x2N),
 * single frames a 1-byte PCI (0x0L). If nothing looks like ISO-TP framing the frames are simply
 * concatenated, so ordinary single-line replies are unaffected. Shared by any decoder whose
 * reply can span multiple CAN frames - VIN (Mode 09) and Mode 06 on-board monitor results both
 * use this.
 */
internal fun reassembleIsoTpFrames(frames: List<ByteArray>): ByteArray {
    if (frames.isEmpty()) return ByteArray(0)
    val looksMultiFrame = frames.any {
        it.isNotEmpty() && ((it[0].toInt() and 0xf0) == 0x10 || (it[0].toInt() and 0xf0) == 0x20)
    }
    if (!looksMultiFrame) return frames.reduce(ByteArray::plus)
    val out = ArrayList<Byte>()
    frames.forEach { frame ->
        if (frame.isEmpty()) return@forEach
        when (frame[0].toInt() and 0xf0) {
            0x00 -> out.addAll(frame.drop(1))   // single frame: 1-byte length PCI
            0x10 -> out.addAll(frame.drop(2))   // first frame: 2-byte PCI
            0x20 -> out.addAll(frame.drop(1))   // consecutive frame: 1-byte sequence PCI
            else -> out.addAll(frame.toList())  // no recognisable PCI: keep as-is
        }
    }
    return out.toByteArray()
}

data class VehicleIdentity(
    val vin: String,
    val manufacturer: String,
    val modelHint: String? = null
)

object VehicleIdentityDecoder {
    fun decodeMode09Vin(response: ElmResponse): VehicleIdentity? {
        // A VIN is 17 chars, so the Mode 09 PID 02 reply never fits in one 8-byte CAN
        // frame — it arrives as an ISO-TP multi-frame sequence (first frame 1x, then 2x
        // consecutive frames). Reassemble those into one byte stream first, then find the
        // "49 02" marker, skip the one item-count byte, and read the ASCII VIN. A
        // single-frame reply (e.g. from a fake transport or a truncated read) still works
        // because reassembly falls back to plain concatenation.
        val stream = reassembleIsoTpFrames(response.hexPayloads())
        val marker = (0 until stream.size - 1).firstOrNull { index ->
            (stream[index].toInt() and 0xff) == 0x49 && (stream[index + 1].toInt() and 0xff) == 0x02
        } ?: return null
        val start = (marker + 3).coerceAtMost(stream.size)
        val vinChars = stream.copyOfRange(start, stream.size)
            .map { it.toInt() and 0xff }
            .filter { it in 0x20..0x7E }
            .map(Int::toChar)
            .joinToString("")
        return fromVin(vinChars)
    }

    fun decodeUdsVin(response: ElmResponse): VehicleIdentity? {
        val payload = response.hexPayloads().firstOrNull { bytes ->
            bytes.indices.any { index ->
                index + 2 < bytes.size &&
                    bytes[index].toInt() and 0xff == 0x62 &&
                    bytes[index + 1].toInt() and 0xff == 0xF1 &&
                    bytes[index + 2].toInt() and 0xff == 0x90
            }
        } ?: return null
        val marker = payload.indices.firstOrNull { index ->
            index + 2 < payload.size &&
                payload[index].toInt() and 0xff == 0x62 &&
                payload[index + 1].toInt() and 0xff == 0xF1 &&
                payload[index + 2].toInt() and 0xff == 0x90
        } ?: return null
        return fromVin(
            payload.copyOfRange(marker + 3, payload.size)
                .map(Byte::toInt)
                .map(Int::toChar)
                .joinToString("")
        )
    }

    fun fromVin(raw: String): VehicleIdentity? {
        val vin = raw.filter { it.isLetterOrDigit() }.uppercase().take(17)
        if (vin.length != 17) return null
        return VehicleIdentity(vin, VinManufacturerLookup.manufacturer(vin))
    }
}

object VinManufacturerLookup {
    private val prefixes = mapOf(
        "WVW" to "Volkswagen",
        "WVG" to "Volkswagen",
        "WAU" to "Audi",
        "TRU" to "Audi",
        "TMB" to "Skoda",
        "VSS" to "SEAT",
        "WBA" to "BMW",
        "WBS" to "BMW M",
        "1HG" to "Honda",
        "2HG" to "Honda",
        "JHM" to "Honda",
        "JT" to "Toyota",
        "JN" to "Nissan",
        "JM1" to "Mazda",
        "KMH" to "Hyundai",
        "KNA" to "Kia",
        "1FA" to "Ford",
        "1FM" to "Ford",
        "1G1" to "Chevrolet",
        "1C4" to "Jeep"
    )

    fun manufacturer(vin: String): String =
        prefixes.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { vin.startsWith(it.key) }
            ?.value
            ?: "Unknown manufacturer"
}
