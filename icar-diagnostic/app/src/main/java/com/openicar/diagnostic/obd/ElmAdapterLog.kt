package com.openicar.diagnostic.obd

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ElmLogEntry(
    val timestampMillis: Long,
    val command: String,
    val rawResponse: String,
    val error: ElmError?
)

object ElmAdapterLog {
    private const val MAX_ENTRIES = 250
    private val entries = ArrayDeque<ElmLogEntry>()

    @Synchronized
    fun record(command: String, rawResponse: String, error: ElmError?) {
        entries += ElmLogEntry(System.currentTimeMillis(), command, rawResponse, error)
        while (entries.size > MAX_ENTRIES) entries.removeFirst()
    }

    @Synchronized
    fun recordFailure(command: String, error: Throwable) {
        val message = error.message ?: error::class.simpleName.orEmpty()
        entries += ElmLogEntry(
            System.currentTimeMillis(),
            command,
            "TRANSPORT FAILURE: $message",
            ElmError.TRANSPORT_TIMEOUT
        )
        while (entries.size > MAX_ENTRIES) entries.removeFirst()
    }

    @Synchronized
    fun recent(): List<ElmLogEntry> = entries.toList()

    @Synchronized
    fun recentErrors(): List<ElmLogEntry> = entries.filter { it.error != null }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    fun exportText(): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        return buildString {
            appendLine("Open Vehicle Diagnostic adapter log")
            appendLine("Generated ${formatter.format(Date())}")
            appendLine()
            recent().forEach { entry ->
                appendLine("[${formatter.format(Date(entry.timestampMillis))}] ${entry.command}")
                if (entry.error != null) appendLine("ERROR ${entry.error}")
                appendLine(entry.rawResponse.trim().ifBlank { "(empty response)" })
                appendLine()
            }
        }
    }
}
