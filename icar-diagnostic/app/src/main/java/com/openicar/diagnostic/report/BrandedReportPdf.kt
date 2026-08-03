package com.openicar.diagnostic.report

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream

/**
 * Renders a [ScanReport] as a printable A4 PDF with a letterhead, a health-score panel and a
 * per-module code table.
 *
 * This is deliberately separate from the older [com.openicar.diagnostic.export.ObdReportExporter],
 * which dumps whatever text is on screen into a file. That is still the right tool for "save
 * what I'm looking at"; this one produces the structured document you would hand to someone
 * else, so it lays out fields rather than reflowing a transcript.
 *
 * Printed in black on white regardless of the app theme — a report that comes out of a printer
 * as a near-black page would waste the owner's toner.
 */
object BrandedReportPdf {

    private const val PAGE_WIDTH = 595   // A4 at 72 dpi
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 42f

    fun render(report: ScanReport): ByteArray {
        val doc = PdfDocument()
        val writer = PageWriter(doc)

        writer.heading(report.shop.heading(), 20f)
        report.shop.contactLines().forEach { writer.line(it, MUTED, 10f) }
        writer.rule()

        writer.heading("Vehicle", 13f)
        writer.field("Vehicle", report.vehicle.description)
        report.vehicle.vin?.let { writer.field("VIN", it) }
        writer.field("Generated", report.generatedAt)
        writer.field("App version", report.appVersion)
        writer.gap()

        report.health?.let { health ->
            writer.heading("Health score", 13f)
            writer.line("${health.score} / 100  —  ${health.band.label}", BLACK, 15f)
            health.deductions.forEach { writer.line("• ${it.reason}", MUTED, 10f) }
            if (health.isClean) writer.line(health.summary(), MUTED, 10f)
            writer.gap()
        }

        writer.heading("Results", 13f)
        writer.line(report.headline(), BLACK, 11f)
        writer.gap(6f)

        report.modules.forEach { module ->
            writer.heading(module.name, 11f)
            when {
                !module.reachable -> writer.line("No response from this module.", MUTED, 10f)
                module.codes.isEmpty() -> writer.line("No trouble codes.", MUTED, 10f)
                else -> module.codes.forEach { code ->
                    writer.line(
                        "${code.code}   [${ReportDocuments.statusLabel(code.status)}]",
                        BLACK,
                        11f
                    )
                    writer.wrapped(
                        code.description ?: "No description available.",
                        MUTED,
                        10f,
                        indent = 14f
                    )
                }
            }
            writer.gap(6f)
        }

        report.readiness?.let { readiness ->
            writer.heading("Emissions readiness", 13f)
            writer.field("Check-engine lamp", if (readiness.milOn) "ON" else "off")
            readiness.supportedMonitors.forEach { monitor ->
                writer.field(monitor.name, if (monitor.complete) "complete" else "not complete")
            }
            writer.gap()
        }

        writer.finish()
        val out = ByteArrayOutputStream()
        doc.writeTo(out)
        doc.close()
        return out.toByteArray()
    }

    private val BLACK = Color.rgb(17, 17, 17)
    private val MUTED = Color.rgb(90, 90, 90)
    private val RULE = Color.rgb(200, 200, 200)

    /** Cursor-style writer that starts a new page whenever the current one runs out. */
    private class PageWriter(private val doc: PdfDocument) {
        private var pageNo = 1
        private var page = doc.startPage(pageInfo(1))
        private var canvas = page.canvas
        private var y = MARGIN

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        private fun pageInfo(number: Int) =
            PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, number).create()

        private fun ensure(space: Float) {
            if (y + space <= PAGE_HEIGHT - MARGIN) return
            doc.finishPage(page)
            pageNo += 1
            page = doc.startPage(pageInfo(pageNo))
            canvas = page.canvas
            y = MARGIN
        }

        fun heading(text: String, size: Float) {
            ensure(size * 2f)
            paint.color = BLACK
            paint.textSize = size
            paint.isFakeBoldText = true
            canvas.drawText(text, MARGIN, y + size, paint)
            paint.isFakeBoldText = false
            y += size * 1.6f
        }

        fun line(text: String, color: Int, size: Float, indent: Float = 0f) {
            ensure(size * 1.6f)
            paint.color = color
            paint.textSize = size
            canvas.drawText(text, MARGIN + indent, y + size, paint)
            y += size * 1.5f
        }

        /** Label on the left, value after it — the layout that makes a report scannable. */
        fun field(label: String, value: String) {
            ensure(16f)
            paint.textSize = 10f
            paint.color = MUTED
            canvas.drawText("$label:", MARGIN, y + 10f, paint)
            paint.color = BLACK
            canvas.drawText(value, MARGIN + 130f, y + 10f, paint)
            y += 15f
        }

        fun wrapped(text: String, color: Int, size: Float, indent: Float) {
            paint.textSize = size
            val maxWidth = PAGE_WIDTH - 2 * MARGIN - indent
            var current = StringBuilder()
            val out = mutableListOf<String>()
            text.split(" ").forEach { word ->
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) > maxWidth && current.isNotEmpty()) {
                    out.add(current.toString())
                    current = StringBuilder(word)
                } else {
                    current = StringBuilder(candidate)
                }
            }
            if (current.isNotEmpty()) out.add(current.toString())
            out.forEach { line(it, color, size, indent) }
        }

        fun rule() {
            ensure(12f)
            paint.color = RULE
            paint.strokeWidth = 0.8f
            canvas.drawLine(MARGIN, y + 4f, PAGE_WIDTH - MARGIN, y + 4f, paint)
            y += 14f
        }

        fun gap(amount: Float = 12f) {
            y += amount
        }

        fun finish() = doc.finishPage(page)
    }
}
