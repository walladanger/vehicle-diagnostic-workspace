package com.openicar.diagnostic.obd

data class VehicleIdentity(
    val vin: String,
    val manufacturer: String,
    val modelHint: String? = null
)

object VehicleIdentityDecoder {
    fun decodeMode09Vin(response: ElmResponse): VehicleIdentity? {
        val bytes = response.hexPayloads()
            .flatMap { payload ->
                val marker = payload.indexOfFirst { (it.toInt() and 0xff) == 0x49 }
                if (marker >= 0 && marker + 2 < payload.size && payload[marker + 1].toInt() and 0xff == 0x02) {
                    payload.copyOfRange(marker + 3, payload.size).toList()
                } else {
                    emptyList()
                }
            }
        return fromVin(bytes.map(Byte::toInt).map(Int::toChar).joinToString(""))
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
