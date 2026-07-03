package com.openicar.diagnostic

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The single place that builds names for anything the app writes to a file - exported
 * logs, saved configs, telemetry downloads, and the internal rolling log files.
 *
 * Every saved file's name carries the app version (and a timestamp), e.g.
 * `adapter-log-v0.4.0-20260703-142530.txt`, so any file the owner keeps can always be
 * matched back to the exact build it came from. New file-save features MUST route their
 * names through here rather than hand-rolling a string - that is how the rule stays true
 * "now and in the future".
 */
object ExportNaming {

    /** App versionName, sanitised for use in a filename (never blank). */
    fun appVersion(context: Context): String {
        val raw = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
        return raw.ifBlank { "unknown" }.replace(Regex("[^A-Za-z0-9._-]+"), "-")
    }

    /** A filesystem-safe timestamp, e.g. `20260703-142530`. */
    fun timestamp(date: Date = Date()): String =
        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(date)

    /**
     * Build a full, version-stamped filename: `<prefix>-v<version>-<timestamp>.<extension>`.
     * The extension may be passed with or without a leading dot.
     */
    fun stamped(context: Context, prefix: String, extension: String, date: Date = Date()): String {
        val ext = extension.trimStart('.')
        return "$prefix-v${appVersion(context)}-${timestamp(date)}.$ext"
    }

    /**
     * Like [stamped] but returns just the name stem (no extension) for callers that add
     * their own `.json` / `.csv`: `<prefix>-v<version>-<timestamp>`.
     */
    fun stampedStem(context: Context, prefix: String, date: Date = Date()): String =
        "$prefix-v${appVersion(context)}-${timestamp(date)}"
}
