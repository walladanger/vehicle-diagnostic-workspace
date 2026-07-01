package com.openicar.diagnostic.obd

import android.content.Context

enum class ObdConnectionMode { AUTOMATIC, BLUETOOTH, BLUETOOTH_LE, WIFI, USB }
enum class EcuInitializationMode { DEFAULT, CUSTOM }
enum class ElmAdaptiveTiming(val command: String, val label: String) {
    DISABLED("ATAT0", "Disabled"),
    AUTO_1("ATAT1", "Automatically #1"),
    AUTO_2("ATAT2", "Automatically #2")
}

/**
 * Low-level adapter knobs matching the Car Scanner "Advanced ELM327 settings" page.
 * Defaults mirror the previously hardcoded engine constants; every consumer takes
 * these with defaults so old call sites and tests keep compiling.
 */
data class AdvancedElmSettings(
    val connectAttempts: Int = 3,
    val preWriteDelayMs: Int = 20,
    val initializeWithoutDelay: Boolean = false,
    val noDataReconnectThreshold: Int = 40,
    val ioTimeoutSeconds: Int = 15,
    val detectBadClones: Boolean = true
)

data class ObdConnectionConfig(
    val mode: ObdConnectionMode,
    val wifiHost: String,
    val wifiPort: Int,
    val classicBluetoothAddress: String = "",
    val classicBluetoothName: String = "",
    val usbDeviceName: String = "",
    val usbDeviceLabel: String = "",
    val usbBaudRate: Int = 0, // 0 = auto-detect baud on connect

    val connectOnLaunch: Boolean = true,
    val openDashboardAfterConnect: Boolean = true,
    val workInBackground: Boolean = true,
    val requestSleepLock: Boolean = false,
    val showConnectionNotification: Boolean = false,
    val reconnectMinutes: Int = 25,
    val ecu: EcuConnectionSettings = EcuConnectionSettings(),
    val advanced: AdvancedElmSettings = AdvancedElmSettings()
) {
    companion object {
        fun default() = ObdConnectionConfig(
            mode = ObdConnectionMode.AUTOMATIC,
            wifiHost = WifiElmTransport.DEFAULT_HOST,
            wifiPort = WifiElmTransport.DEFAULT_PORT
        )
    }
}

data class EcuConnectionSettings(
    val initializationMode: EcuInitializationMode = EcuInitializationMode.DEFAULT,
    val decodePositiveResponse: Boolean = true,
    val customInitializationString: String = DEFAULT_CUSTOM_INITIALIZATION,
    val customFunctionalHeader: String = "",
    val connectionCheckCommand: String = "0100",
    val keepAliveCommand: String = "0100",
    val useObd2Pids: Boolean = true,
    val requestEcuInformation: Boolean = true,
    val obdMode01Prefix: String = "01",
    val ecuProtocol: Int = 0,
    val tryOtherProtocols: Boolean = true,
    val adaptiveTiming: ElmAdaptiveTiming = ElmAdaptiveTiming.AUTO_1,
    val atstTimeoutHex: String = "64"
) {
    val customInitializationCommands: List<String>
        get() = customInitializationString
            .lineSequence()
            .map { it.trim().uppercase() }
            .filter { it.isNotBlank() }
            .toList()

    companion object {
        const val DEFAULT_CUSTOM_INITIALIZATION = "ATZ\nATE0\nATH1\nATSP0\nATS0\nATM0\nATAT1"
    }
}

object ObdConnectionPreferences {
    private const val FILE = "obd_connection"
    private const val KEY_MODE = "mode"
    private const val KEY_WIFI_HOST = "wifi_host"
    private const val KEY_WIFI_PORT = "wifi_port"
    private const val KEY_CLASSIC_BT_ADDRESS = "classic_bt_address"
    private const val KEY_CLASSIC_BT_NAME = "classic_bt_name"
    private const val KEY_USB_DEVICE_NAME = "usb_device_name"
    private const val KEY_USB_DEVICE_LABEL = "usb_device_label"
    private const val KEY_USB_BAUD_RATE = "usb_baud_rate"
    private const val KEY_CONNECT_ON_LAUNCH = "connect_on_launch"
    private const val KEY_OPEN_DASHBOARD_AFTER_CONNECT = "open_dashboard_after_connect"
    private const val KEY_WORK_IN_BACKGROUND = "work_in_background"
    private const val KEY_REQUEST_SLEEP_LOCK = "request_sleep_lock"
    private const val KEY_SHOW_CONNECTION_NOTIFICATION = "show_connection_notification"
    private const val KEY_RECONNECT_MINUTES = "reconnect_minutes"
    private const val KEY_ECU_INIT_MODE = "ecu_init_mode"
    private const val KEY_DECODE_POSITIVE = "decode_positive"
    private const val KEY_CUSTOM_INIT = "custom_init"
    private const val KEY_CUSTOM_HEADER = "custom_header"
    private const val KEY_CHECK_COMMAND = "check_command"
    private const val KEY_KEEP_ALIVE_COMMAND = "keep_alive_command"
    private const val KEY_USE_OBD2_PIDS = "use_obd2_pids"
    private const val KEY_REQUEST_ECU_INFO = "request_ecu_info"
    private const val KEY_OBD_MODE_01_PREFIX = "obd_mode_01_prefix"
    private const val KEY_ECU_PROTOCOL = "ecu_protocol"
    private const val KEY_TRY_OTHER_PROTOCOLS = "try_other_protocols"
    private const val KEY_ADAPTIVE_TIMING = "adaptive_timing"
    private const val KEY_ATST_TIMEOUT = "atst_timeout"
    private const val KEY_ADV_CONNECT_ATTEMPTS = "adv_connect_attempts"
    private const val KEY_ADV_PRE_WRITE_DELAY_MS = "adv_pre_write_delay_ms"
    private const val KEY_ADV_INIT_WITHOUT_DELAY = "adv_init_without_delay"
    private const val KEY_ADV_NO_DATA_THRESHOLD = "adv_no_data_threshold"
    private const val KEY_ADV_IO_TIMEOUT_SEC = "adv_io_timeout_sec"
    private const val KEY_ADV_DETECT_BAD_CLONES = "adv_detect_bad_clones"

    fun load(context: Context): ObdConnectionConfig {
        val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val mode = runCatching {
            ObdConnectionMode.valueOf(
                preferences.getString(KEY_MODE, ObdConnectionMode.AUTOMATIC.name)
                    ?: ObdConnectionMode.AUTOMATIC.name
            )
        }.getOrDefault(ObdConnectionMode.AUTOMATIC)
        val initMode = enumValue(
            preferences.getString(KEY_ECU_INIT_MODE, EcuInitializationMode.DEFAULT.name),
            EcuInitializationMode.DEFAULT
        )
        val timing = enumValue(
            preferences.getString(KEY_ADAPTIVE_TIMING, ElmAdaptiveTiming.AUTO_1.name),
            ElmAdaptiveTiming.AUTO_1
        )
        return ObdConnectionConfig(
            mode = mode,
            wifiHost = preferences.getString(KEY_WIFI_HOST, WifiElmTransport.DEFAULT_HOST)
                ?: WifiElmTransport.DEFAULT_HOST,
            wifiPort = preferences.getInt(KEY_WIFI_PORT, WifiElmTransport.DEFAULT_PORT),
            classicBluetoothAddress = preferences.getString(KEY_CLASSIC_BT_ADDRESS, "") ?: "",
            classicBluetoothName = preferences.getString(KEY_CLASSIC_BT_NAME, "") ?: "",
            usbDeviceName = preferences.getString(KEY_USB_DEVICE_NAME, "") ?: "",
            usbDeviceLabel = preferences.getString(KEY_USB_DEVICE_LABEL, "") ?: "",
            usbBaudRate = preferences.getInt(KEY_USB_BAUD_RATE, 0),
            connectOnLaunch = preferences.getBoolean(KEY_CONNECT_ON_LAUNCH, true),
            openDashboardAfterConnect = preferences.getBoolean(KEY_OPEN_DASHBOARD_AFTER_CONNECT, true),
            workInBackground = preferences.getBoolean(KEY_WORK_IN_BACKGROUND, true),
            requestSleepLock = preferences.getBoolean(KEY_REQUEST_SLEEP_LOCK, false),
            showConnectionNotification = preferences.getBoolean(KEY_SHOW_CONNECTION_NOTIFICATION, false),
            reconnectMinutes = preferences.getInt(KEY_RECONNECT_MINUTES, 25),
            ecu = EcuConnectionSettings(
                initializationMode = initMode,
                decodePositiveResponse = preferences.getBoolean(KEY_DECODE_POSITIVE, true),
                customInitializationString = preferences.getString(
                    KEY_CUSTOM_INIT,
                    EcuConnectionSettings.DEFAULT_CUSTOM_INITIALIZATION
                ) ?: EcuConnectionSettings.DEFAULT_CUSTOM_INITIALIZATION,
                customFunctionalHeader = preferences.getString(KEY_CUSTOM_HEADER, "") ?: "",
                connectionCheckCommand = preferences.getString(KEY_CHECK_COMMAND, "0100") ?: "0100",
                keepAliveCommand = preferences.getString(KEY_KEEP_ALIVE_COMMAND, "0100") ?: "0100",
                useObd2Pids = preferences.getBoolean(KEY_USE_OBD2_PIDS, true),
                requestEcuInformation = preferences.getBoolean(KEY_REQUEST_ECU_INFO, true),
                obdMode01Prefix = preferences.getString(KEY_OBD_MODE_01_PREFIX, "01") ?: "01",
                ecuProtocol = preferences.getInt(KEY_ECU_PROTOCOL, 0),
                tryOtherProtocols = preferences.getBoolean(KEY_TRY_OTHER_PROTOCOLS, true),
                adaptiveTiming = timing,
                atstTimeoutHex = preferences.getString(KEY_ATST_TIMEOUT, "64") ?: "64"
            ),
            advanced = AdvancedElmSettings(
                connectAttempts = preferences.getInt(KEY_ADV_CONNECT_ATTEMPTS, 3),
                preWriteDelayMs = preferences.getInt(KEY_ADV_PRE_WRITE_DELAY_MS, 20),
                initializeWithoutDelay = preferences.getBoolean(KEY_ADV_INIT_WITHOUT_DELAY, false),
                noDataReconnectThreshold = preferences.getInt(KEY_ADV_NO_DATA_THRESHOLD, 40),
                ioTimeoutSeconds = preferences.getInt(KEY_ADV_IO_TIMEOUT_SEC, 15),
                detectBadClones = preferences.getBoolean(KEY_ADV_DETECT_BAD_CLONES, true)
            )
        )
    }

    fun save(context: Context, config: ObdConnectionConfig) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODE, config.mode.name)
            .putString(KEY_WIFI_HOST, config.wifiHost)
            .putInt(KEY_WIFI_PORT, config.wifiPort)
            .putString(KEY_CLASSIC_BT_ADDRESS, config.classicBluetoothAddress)
            .putString(KEY_CLASSIC_BT_NAME, config.classicBluetoothName)
            .putString(KEY_USB_DEVICE_NAME, config.usbDeviceName)
            .putString(KEY_USB_DEVICE_LABEL, config.usbDeviceLabel)
            .putInt(KEY_USB_BAUD_RATE, config.usbBaudRate)
            .putBoolean(KEY_CONNECT_ON_LAUNCH, config.connectOnLaunch)
            .putBoolean(KEY_OPEN_DASHBOARD_AFTER_CONNECT, config.openDashboardAfterConnect)
            .putBoolean(KEY_WORK_IN_BACKGROUND, config.workInBackground)
            .putBoolean(KEY_REQUEST_SLEEP_LOCK, config.requestSleepLock)
            .putBoolean(KEY_SHOW_CONNECTION_NOTIFICATION, config.showConnectionNotification)
            .putInt(KEY_RECONNECT_MINUTES, config.reconnectMinutes)
            .putString(KEY_ECU_INIT_MODE, config.ecu.initializationMode.name)
            .putBoolean(KEY_DECODE_POSITIVE, config.ecu.decodePositiveResponse)
            .putString(KEY_CUSTOM_INIT, config.ecu.customInitializationString)
            .putString(KEY_CUSTOM_HEADER, config.ecu.customFunctionalHeader)
            .putString(KEY_CHECK_COMMAND, config.ecu.connectionCheckCommand)
            .putString(KEY_KEEP_ALIVE_COMMAND, config.ecu.keepAliveCommand)
            .putBoolean(KEY_USE_OBD2_PIDS, config.ecu.useObd2Pids)
            .putBoolean(KEY_REQUEST_ECU_INFO, config.ecu.requestEcuInformation)
            .putString(KEY_OBD_MODE_01_PREFIX, config.ecu.obdMode01Prefix)
            .putInt(KEY_ECU_PROTOCOL, config.ecu.ecuProtocol)
            .putBoolean(KEY_TRY_OTHER_PROTOCOLS, config.ecu.tryOtherProtocols)
            .putString(KEY_ADAPTIVE_TIMING, config.ecu.adaptiveTiming.name)
            .putString(KEY_ATST_TIMEOUT, config.ecu.atstTimeoutHex)
            .putInt(KEY_ADV_CONNECT_ATTEMPTS, config.advanced.connectAttempts)
            .putInt(KEY_ADV_PRE_WRITE_DELAY_MS, config.advanced.preWriteDelayMs)
            .putBoolean(KEY_ADV_INIT_WITHOUT_DELAY, config.advanced.initializeWithoutDelay)
            .putInt(KEY_ADV_NO_DATA_THRESHOLD, config.advanced.noDataReconnectThreshold)
            .putInt(KEY_ADV_IO_TIMEOUT_SEC, config.advanced.ioTimeoutSeconds)
            .putBoolean(KEY_ADV_DETECT_BAD_CLONES, config.advanced.detectBadClones)
            .apply()
    }

    fun resetDefaults(context: Context) {
        save(context, ObdConnectionConfig.default())
    }

    private inline fun <reified T : Enum<T>> enumValue(value: String?, fallback: T): T =
        runCatching { enumValueOf<T>(value ?: fallback.name) }.getOrDefault(fallback)
}
