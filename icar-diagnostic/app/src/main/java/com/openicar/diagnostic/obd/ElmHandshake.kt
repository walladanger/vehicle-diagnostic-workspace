package com.openicar.diagnostic.obd

data class ElmAdapterInfo(
    val identity: String,
    val protocol: String?,
    val voltage: String?,
    val completedCommands: List<String>
)

enum class ElmHandshakePhase { PAIR, WAKE, RESET, CONFIGURE, PROBE, IDENTIFY }

class ElmHandshake(
    private val queue: ElmCommandQueue,
    private val settings: EcuConnectionSettings = EcuConnectionSettings(
        decodePositiveResponse = false
    ),
    private val checkTimeoutMillis: Long = CHECK_TIMEOUT_MS,
    private val onPhase: (ElmHandshakePhase) -> Unit = {}
) {
    fun initialize(maxResetAttempts: Int = 3): ElmAdapterInfo {
        require(maxResetAttempts > 0)
        EcuSettingsValidator.validateEcu(settings)?.let { throw ElmTransportException(it) }
        var reset: ElmResponse? = null
        var lastFailure: Throwable? = null

        // Some clones retain a stale parser/protocol state between sessions.
        onPhase(ElmHandshakePhase.WAKE)
        runCatching { queue.execute("ATD", DEFAULTS_TIMEOUT_MS) }

        onPhase(ElmHandshakePhase.RESET)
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

        onPhase(ElmHandshakePhase.CONFIGURE)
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
            onPhase(ElmHandshakePhase.PROBE)
            confirmPositiveResponse(settings.connectionCheckCommand.trim().uppercase())
        }
        onPhase(ElmHandshakePhase.IDENTIFY)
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
        var lastFailure: Throwable? = null

        // First attempt: use the user-configured protocol as-is (default ATSP0 auto-search).
        if (probeWithRetry(command) { response -> lastResponse = response }) return

        // Follow-up sweep: if the initial protocol didn't yield a positive response and the
        // user opted in (default = true), iterate the remaining protocols. This matches
        // Car Scanner's "Try other protocols if selected protocol fails". Previously the
        // sweep only ran when the user picked a specific non-auto protocol.
        if (settings.tryOtherProtocols && settings.initializationMode == EcuInitializationMode.DEFAULT) {
            val remaining = (0..9).filter { it != settings.ecuProtocol }
            for (protocol in remaining) {
                val protocolResponse = runCatching { queue.execute("ATSP$protocol") }
                    .onFailure { lastFailure = it }
                    .getOrNull() ?: continue
                if (protocolResponse.error != null && protocolResponse.error != ElmError.UNKNOWN_COMMAND) {
                    lastResponse = protocolResponse
                    continue
                }
                if (probeWithRetry(command) { response -> lastResponse = response }) return
            }
        }
        val cause = lastResponse?.error?.name
            ?: lastFailure?.message
            ?: "no positive response"
        throw ElmTransportException(
            "Connection check failed for $command: $cause. " +
                "Make sure the ignition is on and the adapter is plugged into the OBD-II port.",
            lastFailure
        )
    }

    private inline fun probeWithRetry(
        command: String,
        observe: (ElmResponse) -> Unit
    ): Boolean {
        for (attempt in 0 until CHECK_ATTEMPTS) {
            val response = runCatching { queue.execute(command, checkTimeoutMillis) }.getOrNull()
            if (response != null) {
                observe(response)
                if (response.isPositiveDataResponse()) return true
                // A definitive ELM error (UNABLE TO CONNECT, CAN ERROR, etc.) means the
                // protocol is wrong - stop retrying so the caller can try the next protocol.
                if (response.error != null && response.error != ElmError.NO_DATA) return false
            }
            if (attempt < CHECK_ATTEMPTS - 1) {
                Thread.sleep(CHECK_RETRY_SETTLE_MS)
            }
        }
        return false
    }

    companion object {
        private const val DEFAULTS_TIMEOUT_MS = 1_500L
        private const val RESET_TIMEOUT_MS = 8_000L
        private const val CHECK_TIMEOUT_MS = 15_000L
        private const val CHECK_ATTEMPTS = 2
        private const val CHECK_RETRY_SETTLE_MS = 600L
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
