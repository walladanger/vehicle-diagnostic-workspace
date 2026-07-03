package com.openicar.diagnostic.obd

import java.util.Calendar

/**
 * A best-effort decode of a 17-character VIN into the few facts we can show on the
 * vehicle hero banner: manufacturer, model year, and an assembly region. Nothing here
 * touches the network - it is pure string work so it can run at scan time and in tests.
 *
 * [imageKey] is the hook for the future "model pack" picture database: it is a stable,
 * lower-case key (e.g. "volkswagen") that a purchased pack can map to a real photo.
 * Until a pack is installed the hero banner falls back to its drawn illustration.
 */
data class DecodedVehicle(
    val vin: String,
    val manufacturer: String,
    val modelYear: Int?,
    val region: String?,
    val imageKey: String
) {
    /** Short one-line label for the banner, e.g. "Volkswagen · 2014". */
    fun displayLine(): String = buildString {
        append(manufacturer)
        modelYear?.let { append(" · ").append(it) }
    }
}

object VinDecoder {
    // Position 10 (index 9) model-year codes, starting at 1980. The letters I, O, Q, U, Z
    // and the digit 0 are never used, so this 30-symbol cycle repeats every 30 years.
    private const val YEAR_CODES = "ABCDEFGHJKLMNPRSTVWXY123456789"

    fun decode(rawVin: String, currentYear: Int = Calendar.getInstance().get(Calendar.YEAR)): DecodedVehicle? {
        val vin = rawVin.filter { it.isLetterOrDigit() }.uppercase()
        if (vin.length != 17) return null
        val manufacturer = VinManufacturerLookup.manufacturer(vin)
        return DecodedVehicle(
            vin = vin,
            manufacturer = manufacturer,
            modelYear = modelYear(vin, currentYear),
            region = region(vin.first()),
            imageKey = imageKey(manufacturer)
        )
    }

    fun modelYear(vin: String, currentYear: Int): Int? {
        if (vin.length < 10) return null
        val index = YEAR_CODES.indexOf(vin[9])
        if (index < 0) return null
        // The code maps to both 1980+index and 2010+index (and 2040+index...). Prefer the
        // most recent interpretation that is not in the future, so a modern car reads 2014,
        // not 1984, without hard-coding the current decade.
        val base = 1980 + index
        return generateSequence(base) { it + 30 }
            .takeWhile { it <= currentYear + 1 }
            .lastOrNull()
            ?: base
    }

    private fun region(firstChar: Char): String? = when (firstChar) {
        in 'A'..'H' -> "Africa"
        in 'J'..'R' -> "Asia"
        in 'S'..'Z' -> "Europe"
        in '1'..'5' -> "North America"
        in '6'..'7' -> "Oceania"
        in '8'..'9' -> "South America"
        else -> null
    }

    private fun imageKey(manufacturer: String): String =
        manufacturer.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifBlank { "generic" }
}
