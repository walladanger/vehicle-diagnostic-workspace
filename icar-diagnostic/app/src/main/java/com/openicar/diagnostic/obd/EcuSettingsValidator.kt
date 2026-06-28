package com.openicar.diagnostic.obd

object EcuSettingsValidator {
    fun validate(config: ObdConnectionConfig): String? {
        val ecu = config.ecu
        if (config.wifiHost.isBlank()) return "Wi-Fi host is required."
        if (config.wifiPort !in 1..65535) return "Wi-Fi port must be 1-65535."
        if (config.reconnectMinutes < 0) return "Reconnect minutes cannot be negative."
        if (config.usbBaudRate !in setOf(9600, 38400, 115200, 500000)) {
            return "USB baud rate must be 9600, 38400, 115200, or 500000."
        }
        return validateEcu(ecu)
    }

    fun validateEcu(ecu: EcuConnectionSettings): String? {
        if (ecu.initializationMode == EcuInitializationMode.CUSTOM &&
            ecu.customInitializationCommands.isEmpty()
        ) {
            return "Custom initialization needs at least one command."
        }
        ecu.customInitializationCommands.forEach { command ->
            validateCommand(command)?.let { return "Custom init command '$command': $it" }
        }
        validateCommand(ecu.connectionCheckCommand)?.let {
            return "Connection check command: $it"
        }
        validateCommand(ecu.keepAliveCommand)?.let {
            return "Keepalive command: $it"
        }
        validateHexField(ecu.customFunctionalHeader, allowBlank = true)?.let {
            return "Custom functional header: $it"
        }
        validateHexField(ecu.obdMode01Prefix, allowBlank = false)?.let {
            return "OBDII prefix: $it"
        }
        validateHexField(ecu.atstTimeoutHex, allowBlank = false, maxLength = 2)?.let {
            return "ATST timeout: $it"
        }
        if (ecu.ecuProtocol !in 0..9) return "ECU protocol must be 0-9."
        return null
    }

    private fun validateCommand(command: String): String? {
        val trimmed = command.trim()
        if (trimmed.isBlank()) return "required."
        if (trimmed.length > 48) return "maximum length is 48 characters."
        if (trimmed.any { it.code < 32 || it.code > 126 }) {
            return "use printable ASCII characters only."
        }
        return null
    }

    private fun validateHexField(
        value: String,
        allowBlank: Boolean,
        maxLength: Int = 12
    ): String? {
        val trimmed = value.trim()
        if (trimmed.isBlank()) return if (allowBlank) null else "required."
        if (trimmed.length > maxLength) return "maximum length is $maxLength hex characters."
        if (trimmed.length % 2 != 0) return "must contain an even number of hex characters."
        if (trimmed.any { it.digitToIntOrNull(16) == null }) return "must be hexadecimal."
        return null
    }
}
