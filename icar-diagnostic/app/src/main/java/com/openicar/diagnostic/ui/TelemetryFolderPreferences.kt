package com.openicar.diagnostic.ui

import android.content.Context
import android.net.Uri

object TelemetryFolderPreferences {
    private const val FILE = "telemetry_storage"
    private const val KEY_URI = "tree_uri"
    private const val KEY_FORMAT = "save_format"
    private const val KEY_INCLUDE_GPS = "include_gps"

    enum class SaveFormat {
        JSON,
        CSV,
        BOTH
    }

    fun get(context: Context): Uri? =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY_URI, null)
            ?.let(Uri::parse)

    fun set(context: Context, uri: Uri) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_URI, uri.toString())
            .apply()
    }

    fun saveFormat(context: Context): SaveFormat =
        runCatching {
            SaveFormat.valueOf(
                context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                    .getString(KEY_FORMAT, SaveFormat.JSON.name)
                    .orEmpty()
            )
        }.getOrDefault(SaveFormat.JSON)

    fun setSaveFormat(context: Context, format: SaveFormat) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FORMAT, format.name)
            .apply()
    }

    fun includeGps(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getBoolean(KEY_INCLUDE_GPS, true)

    fun setIncludeGps(context: Context, includeGps: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_INCLUDE_GPS, includeGps)
            .apply()
    }
}
