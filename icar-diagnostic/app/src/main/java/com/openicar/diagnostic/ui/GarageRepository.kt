package com.openicar.diagnostic.ui

import android.content.Context
import com.openicar.diagnostic.obd.ObdConnectionManager
import org.json.JSONArray
import org.json.JSONObject

data class GarageVehicle(
    val vin: String,
    val name: String,
    val year: String = "",
    val notes: String = "",
    val lastSeenMillis: Long = System.currentTimeMillis()
) {
    val displayName: String
        get() = name.ifBlank { "Unidentified vehicle" }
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
            name = identity?.manufacturer?.takeIf { it.isNotBlank() } ?: "Unidentified vehicle"
        )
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
