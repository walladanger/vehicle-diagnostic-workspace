package com.openicar.diagnostic

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AppLogLevel { DEBUG, INFO, WARN, ERROR }

data class AppLogEntry(
    val timestampMillis: Long,
    val level: AppLogLevel,
    val area: String,
    val message: String,
    val throwable: String? = null
)

object AppLogger {
    private const val MAX_MEMORY_ENTRIES = 1_000
    private const val MAX_FILE_BYTES = 512 * 1024
    private const val MAX_ROTATED_FILES = 10
    private const val LOG_DIR = "app-logs"
    private const val LOG_PREFIX = "app-log-"
    private const val LOG_SUFFIX = ".txt"
    private const val PREFS = "app_logger"
    private const val KEY_VERBOSE = "verbose"
    private val entries = ArrayDeque<AppLogEntry>()
    private var appContext: Context? = null
    private var previousHandler: Thread.UncaughtExceptionHandler? = null
    private var sessionFile: File? = null

    val verboseEnabled: Boolean
        get() = appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            ?.getBoolean(KEY_VERBOSE, false) ?: false

    fun initialize(context: Context) {
        appContext = context.applicationContext
        sessionFile = startNewLogFile()
        pruneOldLogs()
        installCrashHandler()
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        info(
            "app",
            "App logger initialized. version=$version " +
                "device=${Build.MANUFACTURER} ${Build.MODEL} sdk=${Build.VERSION.SDK_INT}"
        )
    }

    /** All rotated log files, newest first. Used by the export UI. */
    @Synchronized
    fun rotatedLogFiles(): List<File> {
        val dir = logDir() ?: return emptyList()
        return dir.listFiles { _, name -> name.startsWith(LOG_PREFIX) && name.endsWith(LOG_SUFFIX) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
    }

    private fun startNewLogFile(): File? {
        val dir = logDir() ?: return null
        if (!dir.exists()) dir.mkdirs()
        val version = appContext?.let { ExportNaming.appVersion(it) } ?: "unknown"
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return File(dir, "${LOG_PREFIX}v$version-$stamp$LOG_SUFFIX")
    }

    @Synchronized
    private fun pruneOldLogs() {
        val files = rotatedLogFiles()
        if (files.size <= MAX_ROTATED_FILES) return
        files.drop(MAX_ROTATED_FILES).forEach { runCatching { it.delete() } }
    }

    private fun logDir(): File? = appContext?.let { File(it.filesDir, LOG_DIR) }

    fun setVerboseEnabled(enabled: Boolean) {
        val context = appContext ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_VERBOSE, enabled)
            .apply()
        info("settings", "Verbose troubleshooting logging ${if (enabled) "enabled" else "disabled"}")
    }

    fun debug(area: String, message: String) {
        if (verboseEnabled) record(AppLogLevel.DEBUG, area, message)
    }

    fun info(area: String, message: String) = record(AppLogLevel.INFO, area, message)
    fun warn(area: String, message: String) = record(AppLogLevel.WARN, area, message)
    fun error(area: String, message: String, throwable: Throwable? = null) =
        record(AppLogLevel.ERROR, area, message, throwable)

    @Synchronized
    fun recent(): List<AppLogEntry> = entries.toList()

    fun exportText(includeSensitive: Boolean = false): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val memory = recent().joinToString("\n") { entry ->
            formatEntry(formatter, entry, includeSensitive)
        }
        val context = appContext
        val version = context?.packageManager?.getPackageInfo(context.packageName, 0)?.versionName
            ?: "unknown"
        val versionCode = context?.packageManager?.getPackageInfo(context.packageName, 0)
            ?.longVersionCode ?: 0L
        val rotated = rotatedLogFiles()
        return buildString {
            appendLine("Open Vehicle Diagnostic app log")
            appendLine("Generated ${formatter.format(Date())}")
            appendLine("Version $version ($versionCode)")
            appendLine("Device ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.SDK_INT}")
            appendLine("Verbose logging: $verboseEnabled")
            appendLine("Rolling log files retained: ${rotated.size}")
            appendLine()
            appendLine("This session (in-memory)")
            appendLine(memory.ifBlank { "(none)" })
            rotated.forEachIndexed { index, file ->
                appendLine()
                appendLine("Persisted log #${index + 1}: ${file.name}")
                val text = runCatching { file.readText() }.getOrDefault("(unreadable)")
                appendLine(if (includeSensitive) text else redact(text))
            }
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        rotatedLogFiles().forEach { runCatching { it.delete() } }
        sessionFile = startNewLogFile()
        info("settings", "App troubleshooting log cleared")
    }

    @Synchronized
    private fun record(
        level: AppLogLevel,
        area: String,
        message: String,
        throwable: Throwable? = null
    ) {
        val entry = AppLogEntry(
            timestampMillis = System.currentTimeMillis(),
            level = level,
            area = area.take(32),
            message = redact(message),
            throwable = throwable?.stackTraceToString()?.let(::redact)
        )
        entries += entry
        while (entries.size > MAX_MEMORY_ENTRIES) entries.removeFirst()
        appendToFile(entry)
    }

    private fun appendToFile(entry: AppLogEntry) {
        val file = sessionFile ?: return
        runCatching {
            if (file.exists() && file.length() > MAX_FILE_BYTES) {
                val text = file.readText()
                file.writeText(text.takeLast(MAX_FILE_BYTES / 2))
            }
            val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
            file.appendText(formatEntry(formatter, entry, includeSensitive = false) + "\n")
        }
    }

    private fun formatEntry(
        formatter: SimpleDateFormat,
        entry: AppLogEntry,
        includeSensitive: Boolean
    ): String {
        val message = if (includeSensitive) entry.message else redact(entry.message)
        val throwable = entry.throwable?.let {
            "\n${if (includeSensitive) it else redact(it)}"
        }.orEmpty()
        return "${formatter.format(Date(entry.timestampMillis))} ${entry.level} " +
            "[${entry.area}] $message$throwable"
    }

    private fun installCrashHandler() {
        if (previousHandler != null) return
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            error("crash", "Uncaught exception on ${thread.name}", throwable)
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    private fun redact(value: String): String =
        value
            .replace(Regex("\\b[A-HJ-NPR-Z0-9]{17}\\b"), "[VIN]")
            .replace(Regex("(?i)(username|user|email)=\\S+"), "$1=[redacted]")
            .replace(Regex("[A-Za-z]:\\\\[^\\s]+"), "[path]")
}
