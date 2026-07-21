package com.openicar.diagnostic.obd

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Per-VIN online decode against NHTSA's free public vPIC API — no API key, ~1KB
 * per lookup, always current (new model years appear automatically). We deliberately
 * do NOT bundle or download the 40MB vPIC database: one VIN is looked up on demand
 * and then cached (see [VinDecodeCache]) so it still shows offline afterwards.
 *
 * [enrich] takes the offline base decode ([VinDecoder]) and layers the richer vPIC
 * fields on top, so make/year/region/imageKey survive even if the API is unreachable.
 */
object VpicClient {
    private const val ENDPOINT =
        "https://vpic.nhtsa.dot.gov/api/vehicles/DecodeVinValues/%s?format=json"

    /** Fetch + parse. Returns [base] unchanged if the network call or parse fails. */
    fun enrich(base: DecodedVehicle, timeoutMs: Int = 12_000): DecodedVehicle {
        val json = fetch(base.vin, timeoutMs) ?: return base
        return runCatching { parse(base, json) }.getOrNull() ?: base
    }

    private fun fetch(vin: String, timeoutMs: Int): String? = runCatching {
        val connection = (URL(ENDPOINT.format(vin)).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    /**
     * Merge the vPIC "Results[0]" object into [base]. Only overrides a base field when
     * vPIC gave a usable value; unusable placeholders ("", "Not Applicable", "0") are
     * ignored. Marks the result [detailed] when at least the model came back.
     */
    fun parse(base: DecodedVehicle, json: String): DecodedVehicle {
        val result = JSONObject(json).optJSONArray("Results")?.optJSONObject(0)
            ?: return base
        fun str(key: String): String? = result.optString(key)
            .takeIf { it.isNotBlank() && !it.equals("Not Applicable", true) && it != "0" }
        fun intOf(key: String): Int? = str(key)?.toIntOrNull()
        fun dbl(key: String): Double? = str(key)?.toDoubleOrNull()

        val make = str("Make")?.let(::titleCase)
        val year = intOf("ModelYear")
        val model = str("Model")
        return base.copy(
            manufacturer = make ?: base.manufacturer,
            modelYear = year ?: base.modelYear,
            model = model,
            bodyClass = str("BodyClass"),
            driveType = str("DriveType"),
            fuelType = str("FuelTypePrimary")?.let(::titleCase),
            engineCylinders = intOf("EngineCylinders"),
            displacementL = dbl("DisplacementL"),
            plantCountry = str("PlantCountry")?.let(::titleCase),
            plantCity = str("PlantCity")?.let(::titleCase),
            detailed = model != null || make != null
        )
    }

    /** vPIC returns ALL-CAPS strings; render them as "Ford Motor Company", "United States". */
    private fun titleCase(value: String): String =
        value.lowercase().split(' ').joinToString(" ") { word ->
            word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
}
