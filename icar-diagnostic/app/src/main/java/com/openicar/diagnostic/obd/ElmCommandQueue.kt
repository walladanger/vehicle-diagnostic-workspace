package com.openicar.diagnostic.obd

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class ElmCommandQueue(private val transport: ElmTransport) : AutoCloseable {
    private val lock = ReentrantLock(true)

    fun execute(command: String, timeoutMillis: Long = 5_000): ElmResponse =
        lock.withLock {
            try {
                val raw = transport.exchange(command, timeoutMillis)
                ElmResponse.parse(command, raw).also {
                    ElmAdapterLog.record(command, raw, it.error)
                }
            } catch (error: Throwable) {
                ElmAdapterLog.recordFailure(command, error)
                throw error
            }
        }

    fun executeAll(commands: Iterable<String>): List<ElmResponse> =
        lock.withLock {
            commands.map { command ->
                try {
                    val raw = transport.exchange(command)
                    ElmResponse.parse(command, raw).also {
                        ElmAdapterLog.record(command, raw, it.error)
                    }
                } catch (error: Throwable) {
                    ElmAdapterLog.recordFailure(command, error)
                    throw error
                }
            }
        }

    fun wake() = lock.withLock { transport.wake() }

    fun toggleWriteMode(): Boolean = lock.withLock { transport.toggleWriteMode() }

    override fun close() = lock.withLock { transport.close() }
}

data class ElmResponse(
    val command: String,
    val raw: String,
    val lines: List<String>,
    val error: ElmError? = null
) {
    val isSuccess: Boolean get() = error == null && lines.isNotEmpty()

    fun hexPayloads(): List<ByteArray> = lines.mapNotNull { line ->
        var compact = line.filter { it.digitToIntOrNull(16) != null }
        // With headers on (ATH1) the ELM327 prefixes each reply with the 11-bit
        // CAN id (e.g. "7E8") — three nibbles, which makes the whole line an odd
        // number of nibbles. Strip that 3-nibble header so the remaining payload
        // bytes stay byte-aligned; downstream decoders scan for their own mode
        // marker (41 / 43 / 47 / 49 / 62) so any leading header/PCI bytes are
        // harmless. Without this, headered replies were dropped entirely, which
        // silently killed live-data and trouble-code decoding.
        if (compact.length % 2 != 0 && compact.length >= 3) {
            compact = compact.substring(3)
        }
        if (compact.length < 2) null
        else compact.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    companion object {
        fun parse(command: String, raw: String): ElmResponse {
            val normalizedCommand = command.filterNot(Char::isWhitespace).uppercase()
            val lines = raw
                .replace("\u0000", "")
                .replace(">", "")
                .replace("SEARCHING...", "", ignoreCase = true)
                .split('\r', '\n')
                .map(String::trim)
                .filter(String::isNotBlank)
                .filterNot {
                    it.filterNot(Char::isWhitespace).uppercase() == normalizedCommand
                }
            val error = lines.firstNotNullOfOrNull(ElmError::fromLine)
            return ElmResponse(command, raw, lines.filterNot { ElmError.fromLine(it) != null }, error)
        }
    }
}

enum class ElmError {
    NO_DATA,
    UNABLE_TO_CONNECT,
    STOPPED,
    BUS_INIT_ERROR,
    CAN_ERROR,
    UNKNOWN_COMMAND,
    TRANSPORT_TIMEOUT;

    companion object {
        fun fromLine(line: String): ElmError? {
            val value = line.uppercase()
            return when {
                "NO DATA" in value -> NO_DATA
                "UNABLE TO CONNECT" in value -> UNABLE_TO_CONNECT
                "STOPPED" in value -> STOPPED
                "BUS INIT" in value -> BUS_INIT_ERROR
                "CAN ERROR" in value -> CAN_ERROR
                value == "?" -> UNKNOWN_COMMAND
                else -> null
            }
        }
    }
}
