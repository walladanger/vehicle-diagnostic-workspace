package com.openicar.diagnostic.export

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Turns a plain-text OBD report (the text shown in the results window) into a
 * downloadable file in one of four formats. All native — no third-party libraries:
 * PDF via [PdfDocument], Word via a minimal hand-written OOXML (.docx) zip, plus
 * plain TXT and CSV.
 */
object ObdReportExporter {

    enum class Format(val extension: String, val mime: String) {
        PDF("pdf", "application/pdf"),
        DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        TXT("txt", "text/plain"),
        CSV("csv", "text/csv")
    }

    fun export(format: Format, title: String, text: String): ByteArray = when (format) {
        Format.TXT -> txt(title, text)
        Format.CSV -> csv(text)
        Format.PDF -> pdf(title, text)
        Format.DOCX -> docx(title, text)
    }

    private fun txt(title: String, text: String): ByteArray =
        ("$title\n\n$text").toByteArray(Charsets.UTF_8)

    /** One row per line; a single quoted "line" column so spreadsheets open it cleanly. */
    private fun csv(text: String): ByteArray {
        val sb = StringBuilder("line\n")
        text.split("\n").forEach { line ->
            sb.append('"').append(line.replace("\"", "\"\"")).append('"').append('\n')
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    private fun pdf(title: String, text: String): ByteArray {
        val doc = PdfDocument()
        val pageWidth = 595   // A4 @ 72dpi
        val pageHeight = 842
        val margin = 40f
        val titlePaint = Paint().apply { textSize = 16f; isFakeBoldText = true }
        val bodyPaint = Paint().apply { textSize = 11f }
        val lineHeight = 16f
        val lines = text.split("\n")
        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNo).create())
        var canvas = page.canvas
        var y = margin
        canvas.drawText(title, margin, y, titlePaint)
        y += lineHeight * 1.8f
        for (raw in lines) {
            // Wrap long lines to the page width.
            for (chunk in wrap(raw, bodyPaint, pageWidth - 2 * margin)) {
                if (y > pageHeight - margin) {
                    doc.finishPage(page)
                    pageNo += 1
                    page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNo).create())
                    canvas = page.canvas
                    y = margin
                }
                canvas.drawText(chunk, margin, y, bodyPaint)
                y += lineHeight
            }
        }
        doc.finishPage(page)
        val out = ByteArrayOutputStream()
        doc.writeTo(out)
        doc.close()
        return out.toByteArray()
    }

    private fun wrap(line: String, paint: Paint, maxWidth: Float): List<String> {
        if (line.isEmpty()) return listOf("")
        val words = line.split(" ")
        val out = mutableListOf<String>()
        var current = StringBuilder()
        for (w in words) {
            val candidate = if (current.isEmpty()) w else "$current $w"
            if (paint.measureText(candidate) > maxWidth && current.isNotEmpty()) {
                out.add(current.toString())
                current = StringBuilder(w)
            } else {
                current = StringBuilder(candidate)
            }
        }
        if (current.isNotEmpty()) out.add(current.toString())
        return out
    }

    /** Minimal but valid .docx: a zip of the four required OOXML parts. */
    private fun docx(title: String, text: String): ByteArray {
        val paragraphs = (listOf(title, "") + text.split("\n")).joinToString("") { line ->
            "<w:p><w:r><w:t xml:space=\"preserve\">${xml(line)}</w:t></w:r></w:p>"
        }
        val document =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
                "<w:body>$paragraphs</w:body></w:document>"
        val contentTypes =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
                "</Types>"
        val rels =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
                "</Relationships>"
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("[Content_Types].xml", contentTypes)
            put("_rels/.rels", rels)
            put("word/document.xml", document)
        }
        return out.toByteArray()
    }

    private fun xml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
