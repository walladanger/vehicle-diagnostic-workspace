package com.openicar.diagnostic.obd

import android.content.Context
import com.openicar.diagnostic.ExportNaming
import java.io.File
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
    private const val MAX_ROTATED_FILES = 10
    private const val LOG_DIR = "adapter-logs"
    private const val LOG_PREFIX = "adapter-log-"
    private const val LOG_SUFFIX = ".txt"
    private val entries = ArrayDeque<ElmLogEntry>()
    private var appContext: Context? = null
    private var sessionFile: File? = null

    /** Called once from Application.onCreate. Opens a fresh log file for this run and
     *  prunes anything beyond MAX_ROTATED_FILES so the on-disk history is bounded. */
    @Synchronized
    fun initialize(context: Context) {
        appContext = context.applicationContext
        sessionFile = startNewLogFile()
        pruneOldLogs()
    }

    @Synchronized
    fun record(command: String, rawResponse: String, error: ElmError?) {
        val entry = ElmLogEntry(System.currentTimeMillis(), command, rawResponse, error)
        entries += entry
        while (entries.size > MAX_ENTRIES) entries.removeFirst()
        appendToFile(entry)
    }

    @Synchronized
    fun recordFailure(command: String, error: Throwable) {
        val message = error.message ?: error::class.simpleName.orEmpty()
        val entry = ElmLogEntry(
            System.currentTimeMillis(),
            command,
            "TRANSPORT FAILURE: $message",
            ElmError.TRANSPORT_TIMEOUT
        )
        entries += entry
        while (entries.size > MAX_ENTRIES) entries.removeFirst()
        appendToFile(entry)
    }

    @Synchronized
    fun recent(): List<ElmLogEntry> = entries.toList()

    @Synchronized
    fun recentErrors(): List<ElmLogEntry> = entries.filter { it.error != null }

    @Synchronized
    fun rotatedLogFiles(): List<File> {
        val dir = logDir() ?: return emptyList()
        return dir.listFiles { _, name -> name.startsWith(LOG_PREFIX) && name.endsWith(LOG_SUFFIX) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
    }

    @Synchronized
    fun clear() {
        entries.clear()
        rotatedLogFiles().forEach { runCatching { it.delete() } }
        sessionFile = startNewLogFile()
    }

    fun exportText(): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val rotated = rotatedLogFiles()
        return buildString {
            appendLine("Open Vehicle Diagnostic adapter log")
            appendLine("Generated ${formatter.format(Date())}")
            appendLine("Rolling log files retained: ${rotated.size}")
            appendLine()
            appendLine("This session (in-memory)")
            recent().forEach { entry -> appendEntry(formatter, entry) }
            rotated.forEachIndexed { index, file ->
                appendLine()
                appendLine("Persisted log #${index + 1}: ${file.name}")
                appendLine(runCatching { file.readText() }.getOrDefault("(unreadable)"))
            }
        }
    }

    private fun StringBuilder.appendEntry(formatter: SimpleDateFormat, entry: ElmLogEntry) {
        appendLine("[${formatter.format(Date(entry.timestampMillis))}] ${entry.command}")
        if (entry.error != null) appendLine("ERROR ${entry.error}")
        appendLine(entry.rawResponse.trim().ifBlank { "(empty response)" })
        appendLine()
    }

    private fun startNewLogFile(): File? {
        val dir = logDir() ?: return null
        if (!dir.exists()) dir.mkdirs()
        val version = appContext?.let { ExportNaming.appVersion(it) } ?: "unknown"
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return File(dir, "${LOG_PREFIX}v$version-$stamp$LOG_SUFFIX")
    }

    private fun pruneOldLogs() {
        val files = rotatedLogFiles()
        if (files.size <= MAX_ROTATED_FILES) return
        files.drop(MAX_ROTATED_FILES).forEach { runCatching { it.delete() } }
    }

    private fun appendToFile(entry: ElmLogEntry) {
        val file = sessionFile ?: return
        runCatching {
            val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
            file.appendText(
                "[${formatter.format(Date(entry.timestampMillis))}] ${entry.command}\n" +
                    (entry.error?.let { "ERROR $it\n" } ?: "") +
                    entry.rawResponse.trim().ifBlank { "(empty response)" } +
                    "\n\n"
            )
        }
    }

    private fun logDir(): File? = appContext?.let { File(it.filesDir, LOG_DIR) }
}
