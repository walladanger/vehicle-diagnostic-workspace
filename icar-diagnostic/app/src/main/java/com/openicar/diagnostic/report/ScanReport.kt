package com.openicar.diagnostic.report

import com.openicar.diagnostic.obd.DiagnosticTroubleCode
import com.openicar.diagnostic.obd.DtcStatus
import com.openicar.diagnostic.obd.FreezeFrame
import com.openicar.diagnostic.obd.HealthScore
import com.openicar.diagnostic.obd.ReadinessReport
import java.util.Locale

/** The vehicle a report is about. Everything is optional except the description. */
data class ReportVehicle(
    val description: String,
    val vin: String? = null,
    val manufacturer: String? = null
)

/** One module's outcome, flattened for the report so it doesn't depend on UI types. */
data class ReportModule(
    val name: String,
    val codes: List<DiagnosticTroubleCode>,
    val reachable: Boolean = true
)

/**
 * Everything a customer report contains, gathered in one place.
 *
 * Deliberately a plain data class with no Android types: the PDF writer, the CSV writer and
 * the JSON writer all read from this, and the CSV/JSON halves stay unit-testable on the JVM.
 */
data class ScanReport(
    val shop: ShopProfile,
    val vehicle: ReportVehicle,
    val generatedAt: String,
    val appVersion: String,
    val modules: List<ReportModule> = emptyList(),
    val health: HealthScore? = null,
    val readiness: ReadinessReport? = null,
    val freezeFrame: FreezeFrame? = null
) {
    /** Every code found, across all modules, in scan order. */
    val allCodes: List<DiagnosticTroubleCode> get() = modules.flatMap { it.codes }

    val totalCodes: Int get() = allCodes.size

    /** A one-line verdict for the top of the report. */
    fun headline(): String = when {
        totalCodes == 0 -> "No trouble codes found."
        totalCodes == 1 -> "1 trouble code found."
        else -> "$totalCodes trouble codes found."
    }
}

/**
 * Report bodies that are pure text. Kept separate from the PDF writer so they can be tested
 * without an Android runtime — these are the files a customer is most likely to actually open.
 */
object ReportDocuments {

    /**
     * One row per trouble code, with the module it came from. A spreadsheet is the format
     * people actually re-sort and filter, so the columns are flat and every field is quoted.
     */
    fun csv(report: ScanReport): String {
        val sb = StringBuilder()
        sb.append("module,code,status,description\n")
        report.modules.forEach { module ->
            module.codes.forEach { code ->
                sb.append(quote(module.name)).append(',')
                sb.append(quote(code.code)).append(',')
                sb.append(quote(statusLabel(code.status))).append(',')
                sb.append(quote(code.description.orEmpty())).append('\n')
            }
        }
        return sb.toString()
    }

    /**
     * Machine-readable summary: vehicle identity, the score, and the codes. Hand-rolled rather
     * than via org.json so it stays testable off-device; the shapes here are simple enough
     * that escaping strings is the only real work.
     */
    fun json(report: ScanReport): String = buildString {
        append("{\n")
        append("  \"generatedAt\": ").append(str(report.generatedAt)).append(",\n")
        append("  \"appVersion\": ").append(str(report.appVersion)).append(",\n")
        append("  \"vehicle\": {\n")
        append("    \"description\": ").append(str(report.vehicle.description)).append(",\n")
        append("    \"vin\": ").append(str(report.vehicle.vin)).append(",\n")
        append("    \"manufacturer\": ").append(str(report.vehicle.manufacturer)).append("\n")
        append("  },\n")
        append("  \"healthScore\": ").append(report.health?.score?.toString() ?: "null").append(",\n")
        append("  \"healthBand\": ").append(str(report.health?.band?.label)).append(",\n")
        append("  \"totalCodes\": ").append(report.totalCodes).append(",\n")
        append("  \"codes\": [\n")
        val rows = report.modules.flatMap { module ->
            module.codes.map { code ->
                "    {\"module\": ${str(module.name)}, \"code\": ${str(code.code)}, " +
                    "\"status\": ${str(statusLabel(code.status))}, " +
                    "\"description\": ${str(code.description)}}"
            }
        }
        append(rows.joinToString(",\n"))
        if (rows.isNotEmpty()) append("\n")
        append("  ]\n")
        append("}\n")
    }

    /** The plain-text body, also used as the PDF's source of truth for ordering. */
    fun text(report: ScanReport): String = buildString {
        append(report.shop.heading()).append('\n')
        report.shop.contactLines().forEach { append(it).append('\n') }
        append('\n')
        append("Vehicle: ").append(report.vehicle.description).append('\n')
        report.vehicle.vin?.let { append("VIN: ").append(it).append('\n') }
        append("Generated: ").append(report.generatedAt).append('\n')
        append("App version: ").append(report.appVersion).append('\n')
        append('\n')
        report.health?.let { health ->
            append("Health score: ").append(health.score).append("/100 (")
                .append(health.band.label).append(")\n")
            health.deductions.forEach { append("  - ").append(it.reason).append('\n') }
            append('\n')
        }
        append(report.headline()).append("\n\n")
        report.modules.forEach { module ->
            append(module.name).append('\n')
            when {
                !module.reachable -> append("  No response from this module.\n")
                module.codes.isEmpty() -> append("  No trouble codes.\n")
                else -> module.codes.forEach { code ->
                    append("  ").append(code.code).append("  [")
                        .append(statusLabel(code.status)).append("]  ")
                        .append(code.description ?: "No description available").append('\n')
                }
            }
            append('\n')
        }
        report.readiness?.let { readiness ->
            append("Emissions readiness\n")
            append("  Check-engine lamp: ").append(if (readiness.milOn) "ON" else "off").append('\n')
            readiness.supportedMonitors.forEach { monitor ->
                append("  ").append(monitor.name).append(": ")
                    .append(if (monitor.complete) "complete" else "not complete").append('\n')
            }
            append('\n')
        }
        report.freezeFrame?.takeIf { !it.isEmpty }?.let { freeze ->
            append("Freeze frame")
            freeze.triggerCode?.let { append(" (triggered by ").append(it).append(')') }
            append('\n')
            freeze.values.forEach { measurement ->
                append("  ").append(measurement.name).append(": ")
                    .append(String.format(Locale.US, "%.2f", measurement.value))
                    .append(' ').append(measurement.unit).append('\n')
            }
        }
    }

    fun statusLabel(status: DtcStatus): String = when (status) {
        DtcStatus.STORED -> "Confirmed"
        DtcStatus.PENDING -> "Pending"
        DtcStatus.PERMANENT -> "Permanent"
    }

    private fun quote(value: String): String =
        '"' + value.replace("\"", "\"\"") + '"'

    /** JSON string literal, or bare null when absent. */
    private fun str(value: String?): String {
        if (value == null) return "null"
        val escaped = StringBuilder("\"")
        value.forEach { ch ->
            when (ch) {
                '"' -> escaped.append("\\\"")
                '\\' -> escaped.append("\\\\")
                '\n' -> escaped.append("\\n")
                '\r' -> escaped.append("\\r")
                '\t' -> escaped.append("\\t")
                else -> if (ch < ' ') {
                    escaped.append("\\u").append(String.format(Locale.US, "%04x", ch.code))
                } else {
                    escaped.append(ch)
                }
            }
        }
        return escaped.append('"').toString()
    }
}
