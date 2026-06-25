package com.openicar.diagnostic.obd

import android.content.Context

enum class ObdConnectionMode { AUTOMATIC, BLUETOOTH_LE, WIFI }

data class ObdConnectionConfig(
    val mode: ObdConnectionMode,
    val wifiHost: String,
    val wifiPort: Int
)

object ObdConnectionPreferences {
    private const val FILE = "obd_connection"
    private const val KEY_MODE = "mode"
    private const val KEY_WIFI_HOST = "wifi_host"
    private const val KEY_WIFI_PORT = "wifi_port"

    fun load(context: Context): ObdConnectionConfig {
        val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val mode = runCatching {
            ObdConnectionMode.valueOf(
                preferences.getString(KEY_MODE, ObdConnectionMode.AUTOMATIC.name)
                    ?: ObdConnectionMode.AUTOMATIC.name
            )
        }.getOrDefault(ObdConnectionMode.AUTOMATIC)
        return ObdConnectionConfig(
            mode,
            preferences.getString(KEY_WIFI_HOST, WifiElmTransport.DEFAULT_HOST)
                ?: WifiElmTransport.DEFAULT_HOST,
            preferences.getInt(KEY_WIFI_PORT, WifiElmTransport.DEFAULT_PORT)
        )
    }

    fun save(context: Context, config: ObdConnectionConfig) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODE, config.mode.name)
            .putString(KEY_WIFI_HOST, config.wifiHost)
            .putInt(KEY_WIFI_PORT, config.wifiPort)
            .apply()
    }
}
