package com.openicar.diagnostic.ui

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/**
 * Night-mode choice: follow the phone's dark-theme setting, or force the app
 * light or dark. Stored locally and applied through AppCompatDelegate, which
 * makes every activity pick the values-night resources (black/grey palette).
 */
object ThemePreferences {
    const val MODE_SYSTEM = "system"
    const val MODE_LIGHT = "light"
    const val MODE_NIGHT = "night"

    private const val FILE = "display_settings"
    private const val KEY_NIGHT_MODE = "night_mode"
    private const val KEY_IMPERIAL_UNITS = "imperial_units"

    /** Simple on/off view of night mode for the Settings toggle. */
    fun nightModeEnabled(context: Context): Boolean =
        nightMode(context) == MODE_NIGHT

    fun setNightModeEnabled(context: Context, enabled: Boolean) {
        setNightMode(context, if (enabled) MODE_NIGHT else MODE_LIGHT)
    }

    /** Measurement units: false = metric (km/h, °C), true = imperial (mph, °F). */
    fun imperialUnits(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getBoolean(KEY_IMPERIAL_UNITS, false)

    fun setImperialUnits(context: Context, imperial: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_IMPERIAL_UNITS, imperial).apply()
    }

    fun nightMode(context: Context): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY_NIGHT_MODE, MODE_SYSTEM) ?: MODE_SYSTEM

    fun setNightMode(context: Context, mode: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putString(KEY_NIGHT_MODE, mode).apply()
        applyNightMode(context)
    }

    /** Call once at app start and again whenever the setting changes. */
    fun applyNightMode(context: Context) {
        AppCompatDelegate.setDefaultNightMode(
            when (nightMode(context)) {
                MODE_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                MODE_NIGHT -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }
}
