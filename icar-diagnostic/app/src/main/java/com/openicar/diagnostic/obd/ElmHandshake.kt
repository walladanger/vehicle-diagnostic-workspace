package com.openicar.diagnostic.obd

data class ElmAdapterInfo(
    val identity: String,
    val protocol: String?,
    val voltage: String?,
    val completedCommands: List<String>
)

class ElmHandshake(
    private val queue: ElmCommandQueue,
    private val settings: EcuConnectionSettings = EcuConnectionSettings(
        decodePositiveResponse = false
    )
) {
    fun initialize(maxResetAttempts: Int = 3): ElmAdapterInfo {
        require(maxResetAttempts > 0)
        EcuSettingsValidator.validateEcu(settings)?.let { throw ElmTransportException(it) }
        var reset: ElmResponse? = null
        var lastFailure: Throwable? = null

        // Some clones retain a stale parser/protocol state between sessions.
        runCatching { queue.execute("ATD", DEFAULTS_TIMEOUT_MS) }

        for (attempt in 0 until maxResetAttempts) {
            if (attempt == 2) {
                queue.toggleWriteMode()
            }
            runCatching {
                queue.wake()
                Thread.sleep(WAKE_DRAIN_MS)
                queue.execute("ATZ", RESET_TIMEOUT_MS + attempt * 1_000L)
            }.onSuccess { response ->
                if (response.hasMeaningfulContent()) {
                    reset = response
                }
            }.onFailure {
                lastFailure = it
            }
            if (reset != null) {
                break
            }
            Thread.sleep(RESET_RETRY_SETTLE_MS)
        }
        val identity = reset?.lines?.joinToString(" ").orEmpty()
        if (identity.isBlank()) {
            throw ElmTransportException(
                "ELM327 did not answer the reset handshake after $maxResetAttempts attempts.",
                lastFailure
            )
        }

        val completed = mutableListOf("ATZ")
        setupCommands().forEach { command ->
            val response = queue.execute(command)
            if (response.error != null && response.error != ElmError.UNKNOWN_COMMAND) {
                throw ElmTransportException("$command failed: ${response.error}")
            }
            completed += command
        }
        if (settings.customFunctionalHeader.isNotBlank()) {
            val command = "ATSH${settings.customFunctionalHeader.trim().uppercase()}"
            val response = queue.execute(command)
            if (response.error != null && response.error != ElmError.UNKNOWN_COMMAND) {
                throw ElmTransportException("$command failed: ${response.error}")
            }
            completed += command
        }
        if (settings.decodePositiveResponse) {
            confirmPositiveResponse(settings.connectionCheckCommand.trim().uppercase())
        }
        val protocol = queue.execute("ATDP").lines.firstOrNull()
        val voltage = queue.execute("ATRV").lines.firstOrNull()
        return ElmAdapterInfo(identity, protocol, voltage, completed)
    }

    private fun setupCommands(): List<String> =
        if (settings.initializationMode == EcuInitializationMode.CUSTOM) {
            settings.customInitializationCommands
        } else {
            buildList {
                add("ATE0")
                add("ATL0")
                add("ATS0")
                add("ATH0")
                add(settings.adaptiveTiming.command)
                add("ATST${settings.atstTimeoutHex.trim().uppercase()}")
                add("ATSP${settings.ecuProtocol.coerceIn(0, 9)}")
            }
        }

    private fun confirmPositiveResponse(command: String) {
        var lastResponse: ElmResponse? = null
        if (settings.tryOtherProtocols && settings.initializationMode == EcuInitializationMode.DEFAULT) {
            val protocols = if (settings.ecuProtocol == 0) {
                listOf(0)
            } else {
                listOf(settings.ecuProtocol) + (0..9).filter { it != settings.ecuProtocol }
            }
            protocols.forEach { protocol ->
                val protocolResponse = queue.execute("ATSP$protocol")
                if (protocolResponse.error != null && protocolResponse.error != ElmError.UNKNOWN_COMMAND) {
                    lastResponse = protocolResponse
                    return@forEach
                }
                val response = queue.execute(command, CHECK_TIMEOUT_MS)
                lastResponse = response
                if (response.isPositiveDataResponse()) return
            }
        } else {
            val response = queue.execute(command, CHECK_TIMEOUT_MS)
            lastResponse = response
            if (response.isPositiveDataResponse()) return
        }
        throw ElmTransportException(
            "Connection check failed for $command: " +
                (lastResponse?.error?.name ?: "no positive response")
        )
    }

    companion object {
        private const val DEFAULTS_TIMEOUT_MS = 1_500L
        private const val RESET_TIMEOUT_MS = 8_000L
        private const val CHECK_TIMEOUT_MS = 5_000L
        private const val WAKE_DRAIN_MS = 50L
        private const val RESET_RETRY_SETTLE_MS = 400L
        val SETUP_COMMANDS = listOf(
            "ATE0", // Echo off
            "ATL0", // Line feeds off
            "ATS0", // Spaces off
            "ATH0", // Headers off for standard OBD
            "ATAT1", // Adaptive timing
            "ATST64", // ECU response timeout
            "ATSP0" // Automatic protocol
        )
    }
}

private fun ElmResponse.hasMeaningfulContent(): Boolean =
    error == null && lines.any { line ->
        line.replace(">", "").any { !it.isWhitespace() }
    }

private fun ElmResponse.isPositiveDataResponse(): Boolean =
    error == null && lines.any { line ->
        val compact = line.filter { it.digitToIntOrNull(16) != null }
        compact.length >= 4 && !compact.startsWith("7F", ignoreCase = true)
    }
