package com.openicar.diagnostic.obd

import android.content.Context
import com.openicar.diagnostic.AppLogger
import org.json.JSONObject

/**
 * VIN decode coordinator. Decode order is:
 *   1. a previously-cached online decode for this VIN (works offline),
 *   2. a fresh online per-VIN lookup via [VpicClient] (then cached),
 *   3. the offline WMI+year [VinDecoder] fallback (never lose that baseline).
 *
 * [cached] is synchronous and never touches the network, so the UI can call it on
 * the main thread for an instant panel. [enrich] does the network work on a caller
 * background thread and reports the richer result back.
 */
object VinLookup {
    private const val PREFS = "vin_decode_cache"

    /** Instant, offline: a cached rich decode if we have one, else the WMI+year decode. */
    fun cached(context: Context, vin: String): DecodedVehicle? {
        val clean = clean(vin) ?: return null
        return readCache(context, clean) ?: VinDecoder.decode(clean)
    }

    /**
     * Ensure a rich decode for [vin], doing network work if needed. Runs the lookup on
     * the current thread (call from a background thread). [onResult] fires with the best
     * decode available. Skips the network entirely when a detailed decode is already cached.
     */
    fun enrich(context: Context, vin: String, onResult: (DecodedVehicle) -> Unit) {
        val clean = clean(vin) ?: return
        readCache(context, clean)?.takeIf { it.detailed }?.let {
            onResult(it)
            return
        }
        val base = VinDecoder.decode(clean) ?: return
        val enriched = runCatching { VpicClient.enrich(base) }.getOrDefault(base)
        if (enriched.detailed) {
            writeCache(context, clean, enriched)
            AppLogger.info("vin", "vPIC decoded $clean -> ${enriched.displayLine()}")
        } else {
            AppLogger.info("vin", "vPIC unavailable for $clean; using offline decode")
        }
        onResult(enriched)
    }

    private fun clean(vin: String): String? =
        vin.filter { it.isLetterOrDigit() }.uppercase().takeIf { it.length == 17 }

    private fun readCache(context: Context, vin: String): DecodedVehicle? {
        val json = prefs(context).getString(vin, null) ?: return null
        return runCatching { fromJson(json) }.getOrNull()
    }

    private fun writeCache(context: Context, vin: String, vehicle: DecodedVehicle) {
        prefs(context).edit().putString(vin, toJson(vehicle)).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun toJson(v: DecodedVehicle): String = JSONObject().apply {
        put("vin", v.vin); put("manufacturer", v.manufacturer)
        v.modelYear?.let { put("modelYear", it) }
        v.region?.let { put("region", it) }
        put("imageKey", v.imageKey)
        v.model?.let { put("model", it) }
        v.bodyClass?.let { put("bodyClass", it) }
        v.driveType?.let { put("driveType", it) }
        v.fuelType?.let { put("fuelType", it) }
        v.engineCylinders?.let { put("engineCylinders", it) }
        v.displacementL?.let { put("displacementL", it) }
        v.plantCountry?.let { put("plantCountry", it) }
        v.plantCity?.let { put("plantCity", it) }
        put("detailed", v.detailed)
    }.toString()

    private fun fromJson(json: String): DecodedVehicle {
        val o = JSONObject(json)
        fun opt(key: String) = if (o.has(key) && !o.isNull(key)) o.getString(key) else null
        return DecodedVehicle(
            vin = o.getString("vin"),
            manufacturer = o.getString("manufacturer"),
            modelYear = if (o.has("modelYear")) o.getInt("modelYear") else null,
            region = opt("region"),
            imageKey = o.optString("imageKey", "generic"),
            model = opt("model"),
            bodyClass = opt("bodyClass"),
            driveType = opt("driveType"),
            fuelType = opt("fuelType"),
            engineCylinders = if (o.has("engineCylinders")) o.getInt("engineCylinders") else null,
            displacementL = if (o.has("displacementL")) o.getDouble("displacementL") else null,
            plantCountry = opt("plantCountry"),
            plantCity = opt("plantCity"),
            detailed = o.optBoolean("detailed", false)
        )
    }
}
