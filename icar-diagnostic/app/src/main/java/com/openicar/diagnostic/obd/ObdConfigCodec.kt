package com.openicar.diagnostic.obd

import org.json.JSONObject

object ObdConfigCodec {
    fun encode(config: ObdConnectionConfig): JSONObject = JSONObject()
        .put("format", "open-vehicle-obd-config")
        .put("version", 2)
        .put("mode", config.mode.name)
        .put("wifiHost", config.wifiHost)
        .put("wifiPort", config.wifiPort)
        .put("classicBluetoothAddress", config.classicBluetoothAddress)
        .put("classicBluetoothName", config.classicBluetoothName)
        .put("usbDeviceName", config.usbDeviceName)
        .put("usbDeviceLabel", config.usbDeviceLabel)
        .put("usbBaudRate", config.usbBaudRate)
        .put("connectOnLaunch", config.connectOnLaunch)
        .put("openDashboardAfterConnect", config.openDashboardAfterConnect)
        .put("workInBackground", config.workInBackground)
        .put("requestSleepLock", config.requestSleepLock)
        .put("showConnectionNotification", config.showConnectionNotification)
        .put("reconnectMinutes", config.reconnectMinutes)
        .put("ecu", JSONObject()
            .put("initializationMode", config.ecu.initializationMode.name)
            .put("decodePositiveResponse", config.ecu.decodePositiveResponse)
            .put("customInitializationString", config.ecu.customInitializationString)
            .put("customFunctionalHeader", config.ecu.customFunctionalHeader)
            .put("connectionCheckCommand", config.ecu.connectionCheckCommand)
            .put("keepAliveCommand", config.ecu.keepAliveCommand)
            .put("useObd2Pids", config.ecu.useObd2Pids)
            .put("requestEcuInformation", config.ecu.requestEcuInformation)
            .put("obdMode01Prefix", config.ecu.obdMode01Prefix)
            .put("ecuProtocol", config.ecu.ecuProtocol)
            .put("tryOtherProtocols", config.ecu.tryOtherProtocols)
            .put("adaptiveTiming", config.ecu.adaptiveTiming.name)
            .put("atstTimeoutHex", config.ecu.atstTimeoutHex))
        .put("advanced", JSONObject()
            .put("connectAttempts", config.advanced.connectAttempts)
            .put("preWriteDelayMs", config.advanced.preWriteDelayMs)
            .put("initializeWithoutDelay", config.advanced.initializeWithoutDelay)
            .put("noDataReconnectThreshold", config.advanced.noDataReconnectThreshold)
            .put("ioTimeoutSeconds", config.advanced.ioTimeoutSeconds)
            .put("detectBadClones", config.advanced.detectBadClones))

    fun decode(raw: String, current: ObdConnectionConfig): ObdConnectionConfig {
        val root = JSONObject(raw)
        require(root.optString("format") == "open-vehicle-obd-config") { "Unsupported config file." }
        val ecuJson = root.optJSONObject("ecu") ?: JSONObject()
        // v1 files have no "advanced" object; every field falls back to `current`.
        val advJson = root.optJSONObject("advanced") ?: JSONObject()
        val advanced = current.advanced.copy(
            connectAttempts = advJson.optInt("connectAttempts", current.advanced.connectAttempts),
            preWriteDelayMs = advJson.optInt("preWriteDelayMs", current.advanced.preWriteDelayMs),
            initializeWithoutDelay = advJson.optBoolean("initializeWithoutDelay", current.advanced.initializeWithoutDelay),
            noDataReconnectThreshold = advJson.optInt("noDataReconnectThreshold", current.advanced.noDataReconnectThreshold),
            ioTimeoutSeconds = advJson.optInt("ioTimeoutSeconds", current.advanced.ioTimeoutSeconds),
            detectBadClones = advJson.optBoolean("detectBadClones", current.advanced.detectBadClones)
        )
        val ecu = current.ecu.copy(
            initializationMode = enumValue(ecuJson.optString("initializationMode"), current.ecu.initializationMode),
            decodePositiveResponse = ecuJson.optBoolean("decodePositiveResponse", current.ecu.decodePositiveResponse),
            customInitializationString = ecuJson.optString("customInitializationString", current.ecu.customInitializationString),
            customFunctionalHeader = ecuJson.optString("customFunctionalHeader", current.ecu.customFunctionalHeader),
            connectionCheckCommand = ecuJson.optString("connectionCheckCommand", current.ecu.connectionCheckCommand),
            keepAliveCommand = ecuJson.optString("keepAliveCommand", current.ecu.keepAliveCommand),
            useObd2Pids = ecuJson.optBoolean("useObd2Pids", current.ecu.useObd2Pids),
            requestEcuInformation = ecuJson.optBoolean("requestEcuInformation", current.ecu.requestEcuInformation),
            obdMode01Prefix = ecuJson.optString("obdMode01Prefix", current.ecu.obdMode01Prefix),
            ecuProtocol = ecuJson.optInt("ecuProtocol", current.ecu.ecuProtocol),
            tryOtherProtocols = ecuJson.optBoolean("tryOtherProtocols", current.ecu.tryOtherProtocols),
            adaptiveTiming = enumValue(ecuJson.optString("adaptiveTiming"), current.ecu.adaptiveTiming),
            atstTimeoutHex = ecuJson.optString("atstTimeoutHex", current.ecu.atstTimeoutHex)
        )
        return current.copy(
            mode = enumValue(root.optString("mode"), current.mode),
            wifiHost = root.optString("wifiHost", current.wifiHost),
            wifiPort = root.optInt("wifiPort", current.wifiPort),
            classicBluetoothAddress = root.optString("classicBluetoothAddress", current.classicBluetoothAddress),
            classicBluetoothName = root.optString("classicBluetoothName", current.classicBluetoothName),
            usbDeviceName = root.optString("usbDeviceName", current.usbDeviceName),
            usbDeviceLabel = root.optString("usbDeviceLabel", current.usbDeviceLabel),
            usbBaudRate = root.optInt("usbBaudRate", current.usbBaudRate),
            connectOnLaunch = root.optBoolean("connectOnLaunch", current.connectOnLaunch),
            openDashboardAfterConnect = root.optBoolean("openDashboardAfterConnect", current.openDashboardAfterConnect),
            workInBackground = root.optBoolean("workInBackground", current.workInBackground),
            requestSleepLock = root.optBoolean("requestSleepLock", current.requestSleepLock),
            showConnectionNotification = root.optBoolean("showConnectionNotification", current.showConnectionNotification),
            reconnectMinutes = root.optInt("reconnectMinutes", current.reconnectMinutes),
            ecu = ecu,
            advanced = advanced
        )
    }

    private inline fun <reified T : Enum<T>> enumValue(value: String, fallback: T): T =
        runCatching { enumValueOf<T>(value) }.getOrDefault(fallback)
}
