package com.openicar.diagnostic.obd

data class ElmAdapterInfo(
    val identity: String,
    val protocol: String?,
    val voltage: String?,
    val completedCommands: List<String>
)

class ElmHandshake(private val queue: ElmCommandQueue) {
    fun initialize(maxResetAttempts: Int = 3): ElmAdapterInfo {
        require(maxResetAttempts > 0)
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
        SETUP_COMMANDS.forEach { command ->
            val response = queue.execute(command)
            if (response.error != null && response.error != ElmError.UNKNOWN_COMMAND) {
                throw ElmTransportException("$command failed: ${response.error}")
            }
            completed += command
        }
        val protocol = queue.execute("ATDP").lines.firstOrNull()
        val voltage = queue.execute("ATRV").lines.firstOrNull()
        return ElmAdapterInfo(identity, protocol, voltage, completed)
    }

    companion object {
        private const val DEFAULTS_TIMEOUT_MS = 1_500L
        private const val RESET_TIMEOUT_MS = 8_000L
        private const val WAKE_DRAIN_MS = 50L
        private const val RESET_RETRY_SETTLE_MS = 400L
        val SETUP_COMMANDS = listOf(
            "ATE0", // Echo off
            "ATL0", // Line feeds off
            "ATS0", // Spaces off
            "ATH0", // Headers off for standard OBD
            "ATAT1", // Adaptive timing
            "ATSP0" // Automatic protocol
        )
    }
}

private fun ElmResponse.hasMeaningfulContent(): Boolean =
    error == null && lines.any { line ->
        line.replace(">", "").any { !it.isWhitespace() }
    }
