package com.openicar.diagnostic.report

import android.content.Context
import com.openicar.diagnostic.ExportNaming
import java.io.ByteArrayOutputStream
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The Customer Export Pack: one ZIP holding the same scan in the three forms people actually
 * want — a PDF to read or print, a CSV to sort in a spreadsheet, and a JSON summary for
 * anything that needs to read it back.
 *
 * The names inside the ZIP carry the app version too, not just the ZIP itself. Once a file is
 * unzipped it travels on its own, and a bare `report.pdf` on someone's desktop can no longer
 * be matched to the build that produced it — which is the whole point of [ExportNaming].
 */
object CustomerExportPack {

    const val PREFIX = "scan-report"

    /** Entry names inside the ZIP, all version-stamped. Exposed so tests can assert on them. */
    fun entryNames(context: Context, date: Date = Date()): List<String> {
        val stem = ExportNaming.stampedStem(context, PREFIX, date)
        return listOf("$stem.pdf", "$stem.csv", "$stem.json")
    }

    /** The ZIP's own filename. */
    fun packName(context: Context, date: Date = Date()): String =
        ExportNaming.stamped(context, "$PREFIX-pack", "zip", date)

    /**
     * Build the ZIP. The PDF is rendered here rather than passed in so callers cannot
     * accidentally ship a pack whose PDF disagrees with its CSV.
     */
    fun build(context: Context, report: ScanReport, date: Date = Date()): ByteArray {
        val names = entryNames(context, date)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putEntry(names[0], BrandedReportPdf.render(report))
            zip.putEntry(names[1], ReportDocuments.csv(report).toByteArray(Charsets.UTF_8))
            zip.putEntry(names[2], ReportDocuments.json(report).toByteArray(Charsets.UTF_8))
        }
        return out.toByteArray()
    }

    private fun ZipOutputStream.putEntry(name: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }
}
