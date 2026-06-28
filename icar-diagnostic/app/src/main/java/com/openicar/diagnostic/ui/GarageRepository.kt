package com.openicar.diagnostic.ui

import android.content.Context
import com.openicar.diagnostic.obd.ObdConnectionManager
import com.openicar.diagnostic.obd.VehicleIdentity
import org.json.JSONArray
import org.json.JSONObject

data class GarageVehicle(
    val vin: String,
    val name: String,
    val manufacturer: String = "",
    val modelHint: String = "",
    val year: String = "",
    val notes: String = "",
    val lastSeenMillis: Long = System.currentTimeMillis()
) {
    val displayName: String
        get() = name.ifBlank { manufacturer.ifBlank { "Unidentified vehicle" } }

    /** Identity fields scanned from the car are locked once written so the user
     *  cannot accidentally rewrite the VIN or manufacturer through the edit UI. */
    val identityLocked: Boolean
        get() = vin.isNotBlank() && vin != GarageRepository.UNKNOWN_VIN
}

class GarageRepository(private val context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun activeVehicle(): GarageVehicle {
        val activeVin = preferences.getString(KEY_ACTIVE_VIN, null).orEmpty()
        return list().firstOrNull { it.vin == activeVin } ?: connectedOrDefault()
    }

    fun connectedOrDefault(): GarageVehicle {
        val identity = ObdConnectionManager.vehicleIdentity
        val vin = identity?.vin?.takeIf { it.isNotBlank() } ?: UNKNOWN_VIN
        val existing = list().firstOrNull { it.vin == vin }
        if (existing != null) return existing
        return GarageVehicle(
            vin = vin,
            name = identity?.manufacturer?.takeIf { it.isNotBlank() } ?: "Unidentified vehicle",
            manufacturer = identity?.manufacturer.orEmpty(),
            modelHint = identity?.modelHint.orEmpty()
        )
    }

    /**
     * Save a vehicle straight from a freshly-scanned VehicleIdentity. VIN/manufacturer
     * are written from the scan and become read-only (identityLocked = true). The user's
     * existing custom name is preserved if they already saved this VIN.
     */
    fun autoSaveFromIdentity(identity: VehicleIdentity): GarageVehicle {
        val vin = identity.vin.takeIf { it.isNotBlank() } ?: UNKNOWN_VIN
        val existing = list().firstOrNull { it.vin == vin }
        val merged = GarageVehicle(
            vin = vin,
            name = existing?.name?.ifBlank { null } ?: identity.manufacturer,
            manufacturer = identity.manufacturer,
            modelHint = identity.modelHint.orEmpty(),
            year = existing?.year.orEmpty(),
            notes = existing?.notes.orEmpty()
        )
        save(merged)
        return merged
    }

    /**
     * Rename a saved vehicle without touching the locked identity fields.
     * Returns the updated vehicle, or null if the VIN isn't in the garage.
     */
    fun rename(vin: String, newName: String, notes: String? = null, year: String? = null): GarageVehicle? {
        val current = list().firstOrNull { it.vin == vin } ?: return null
        val updated = current.copy(
            name = newName,
            year = year ?: current.year,
            notes = notes ?: current.notes
        )
        save(updated)
        return updated
    }

    fun save(vehicle: GarageVehicle) {
        val normalized = vehicle.copy(
            vin = vehicle.vin.ifBlank { UNKNOWN_VIN },
            lastSeenMillis = System.currentTimeMillis()
        )
        val vehicles = list().filterNot { it.vin == normalized.vin }.toMutableList()
        vehicles += normalized
        preferences.edit()
            .putString(KEY_VEHICLES, encode(vehicles))
            .putString(KEY_ACTIVE_VIN, normalized.vin)
            .apply()
    }

    fun select(vin: String) {
        preferences.edit().putString(KEY_ACTIVE_VIN, vin).apply()
    }

    fun list(): List<GarageVehicle> {
        val raw = preferences.getString(KEY_VEHICLES, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                GarageVehicle(
                    vin = item.optString("vin", UNKNOWN_VIN),
                    name = item.optString("name", ""),
                    manufacturer = item.optString("manufacturer", ""),
                    modelHint = item.optString("modelHint", ""),
                    year = item.optString("year", ""),
                    notes = item.optString("notes", ""),
                    lastSeenMillis = item.optLong("lastSeenMillis", 0L)
                )
            }.sortedByDescending { it.lastSeenMillis }
        }.getOrDefault(emptyList())
    }

    fun ensureConnectedVehicleSaved(): GarageVehicle {
        val vehicle = connectedOrDefault()
        save(vehicle)
        return vehicle
    }

    private fun encode(vehicles: List<GarageVehicle>): String {
        val array = JSONArray()
        vehicles.sortedByDescending { it.lastSeenMillis }.forEach { vehicle ->
            array.put(
                JSONObject()
                    .put("vin", vehicle.vin)
                    .put("name", vehicle.name)
                    .put("manufacturer", vehicle.manufacturer)
                    .put("modelHint", vehicle.modelHint)
                    .put("year", vehicle.year)
                    .put("notes", vehicle.notes)
                    .put("lastSeenMillis", vehicle.lastSeenMillis)
            )
        }
        return array.toString()
    }

    companion object {
        const val UNKNOWN_VIN = "UNIDENTIFIED"
        private const val PREFERENCES = "garage_vin_workspaces"
        private const val KEY_VEHICLES = "vehicles"
        private const val KEY_ACTIVE_VIN = "active_vin"
    }
}
