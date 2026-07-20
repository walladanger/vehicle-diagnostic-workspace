package com.openicar.diagnostic.ui

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Per-VIN history of what the app did with a car: connections, VIN scans,
 * trouble-code reads, saved recordings. Stored locally, newest entries kept
 * (capped), and shown on the Garage tab when a known car is pulled up.
 */
object VehicleHistoryLog {
    private const val FILE = "vehicle_history"
    private const val MAX_ENTRIES = 60

    fun append(context: Context, vin: String?, event: String) {
        val key = vin?.takeIf { it.isNotBlank() && it != GarageRepository.UNKNOWN_VIN } ?: return
        val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val existing = runCatching {
            JSONArray(preferences.getString(key, "[]") ?: "[]")
        }.getOrDefault(JSONArray())
        existing.put(
            JSONObject()
                .put("at", System.currentTimeMillis())
                .put("event", event)
        )
        val start = (existing.length() - MAX_ENTRIES).coerceAtLeast(0)
        val trimmed = JSONArray()
        for (index in start until existing.length()) trimmed.put(existing.get(index))
        preferences.edit().putString(key, trimmed.toString()).apply()
    }

    /** Newest-first entries as (timestampMillis, event). */
    fun entries(context: Context, vin: String?): List<Pair<Long, String>> {
        val key = vin?.takeIf { it.isNotBlank() && it != GarageRepository.UNKNOWN_VIN }
            ?: return emptyList()
        val raw = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(key, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                item.optLong("at", 0L) to item.optString("event", "")
            }.asReversed()
        }.getOrDefault(emptyList())
    }

    /** Human-readable, newest-first block for the Garage tab. */
    fun displayText(context: Context, vin: String?, limit: Int = 14): String {
        val items = entries(context, vin)
        if (items.isEmpty()) {
            return "No history recorded for this vehicle yet. Connections, scans, and saved recordings will appear here."
        }
        val format = SimpleDateFormat("d MMM HH:mm", Locale.getDefault())
        return items.take(limit).joinToString("\n") { (at, event) ->
            "${format.format(Date(at))}  ·  $event"
        }
    }
}
