package com.openicar.diagnostic.records

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

class ComboRecordCodecTest {
    @Test
    fun syntheticLegacyFixtureDecodes() {
        val files = ComboRecordCodec.write(syntheticDocument())
        val decoded = ComboRecordCodec.read(files.infoBytes, files.dataBytes)

        assertEquals("Vehicle Info", decoded.info.title)
        assertEquals("VW", decoded.info.carType)
        assertEquals("VW/VIN Identify/", decoded.info.path)
        assertEquals(2, decoded.rows.size)
        assertEquals("VIN", decoded.rows[0].cells[0]?.text)
        assertEquals("TESTVIN00000000001", decoded.rows[0].cells[1]?.text)
        assertEquals("Year", decoded.rows[1].cells[0]?.text)
        assertEquals("2014", decoded.rows[1].cells[1]?.text)
    }

    @Test
    fun outputUsesLegacyCompressionAndBase64Rules() {
        val files = ComboRecordCodec.write(syntheticDocument())
        val encoded = files.dataBytes.toString(StandardCharsets.US_ASCII)

        assertFalse(encoded.contains("="))
        assertTrue(encoded.lines().filter { it.isNotEmpty() }.all { it.length <= 76 })
        val compressed = Base64.getMimeDecoder().decode(encoded)
        assertEquals(0x78, compressed[0].toInt() and 0xff)
        assertEquals('[', inflate(compressed).first())
    }

    @Test
    fun roundTripSupportsSixCellsUnicodeAndNullColumns() {
        val row = DiagnosticGridRow(
            id = 7,
            cells = listOf(
                DiagnosticGridCell("Temperature °C"),
                null,
                DiagnosticGridCell("lambda λ"),
                DiagnosticGridCell("ohm Ω"),
                DiagnosticGridCell("中文"),
                DiagnosticGridCell("Final")
            )
        )
        val source = syntheticDocument()
        val document = source.copy(
            info = source.info.copy(recordTotal = 1),
            rows = listOf(row)
        )

        val decoded = ComboRecordCodec.write(document).let {
            ComboRecordCodec.read(it.infoBytes, it.dataBytes)
        }

        assertEquals(6, decoded.rows.single().cells.size)
        assertEquals(null, decoded.rows.single().cells[1])
        assertEquals("中文", decoded.rows.single().cells[4]?.text)
    }

    @Test
    fun preservesUnknownFieldsFromImportedJson() {
        val files = ComboRecordCodec.write(syntheticDocument())
        val rows = JSONArray(inflate(Base64.getMimeDecoder().decode(files.dataBytes)))
        rows.getJSONObject(0).put("futureRowField", "keep")
        rows.getJSONObject(0).getJSONObject("rowone").put("futureCellField", 42)
        val imported = ComboRecordCodec.read(
            JSONObject(files.infoBytes.toString(StandardCharsets.UTF_8))
                .put("futureInfoField", true)
                .toString()
                .toByteArray(),
            encode(rows.toString())
        )

        val rewritten = ComboRecordCodec.write(imported)
        val rewrittenInfo = JSONObject(rewritten.infoBytes.toString(StandardCharsets.UTF_8))
        val rewrittenRows = JSONArray(
            inflate(Base64.getMimeDecoder().decode(rewritten.dataBytes))
        )

        assertTrue(rewrittenInfo.getBoolean("futureInfoField"))
        assertEquals("keep", rewrittenRows.getJSONObject(0).getString("futureRowField"))
        assertEquals(
            42,
            rewrittenRows.getJSONObject(0).getJSONObject("rowone").getInt("futureCellField")
        )
    }

    @Test
    fun rejectsMalformedInputsAndCountMismatch() {
        val files = ComboRecordCodec.write(syntheticDocument())
        assertThrows(ComboRecordException.InvalidInfo::class.java) {
            ComboRecordCodec.read("{".toByteArray(), files.dataBytes)
        }
        assertThrows(ComboRecordException.InvalidBase64::class.java) {
            ComboRecordCodec.read(files.infoBytes, "!not-base64!".toByteArray())
        }
        val wrongInfo = JSONObject(files.infoBytes.toString(StandardCharsets.UTF_8))
            .put("recordTotal", 99)
            .toString()
            .toByteArray()
        assertThrows(ComboRecordException.CountMismatch::class.java) {
            ComboRecordCodec.read(wrongInfo, files.dataBytes)
        }
    }

    private fun syntheticDocument() = ComboRecordDocument(
        info = ComboRecordInfo(
            appVersion = "V10.31",
            carType = "VW",
            path = "VW/VIN Identify/",
            recordTime = "2026-01-02 03_04_05",
            recordTotal = 2,
            title = "Vehicle Info"
        ),
        rows = listOf(
            DiagnosticGridRow(
                id = 0,
                cells = listOf(
                    DiagnosticGridCell("VIN", columnWeight = 427),
                    DiagnosticGridCell("TESTVIN00000000001", columnWeight = 384)
                )
            ),
            DiagnosticGridRow(
                id = 1,
                cells = listOf(
                    DiagnosticGridCell("Year", columnWeight = 427),
                    DiagnosticGridCell("2014", columnWeight = 384)
                )
            )
        )
    )

    private fun inflate(compressed: ByteArray): String {
        val inflater = Inflater()
        inflater.setInput(compressed)
        val output = mutableListOf<Byte>()
        val buffer = ByteArray(256)
        while (!inflater.finished()) {
            val count = inflater.inflate(buffer)
            repeat(count) { output += buffer[it] }
        }
        inflater.end()
        return output.toByteArray().toString(StandardCharsets.UTF_8)
    }

    private fun encode(json: String): ByteArray {
        val deflater = Deflater(9)
        deflater.setInput(json.toByteArray())
        deflater.finish()
        val output = mutableListOf<Byte>()
        val buffer = ByteArray(256)
        while (!deflater.finished()) {
            val count = deflater.deflate(buffer)
            repeat(count) { output += buffer[it] }
        }
        deflater.end()
        return Base64.getMimeEncoder(76, byteArrayOf('\n'.code.toByte()))
            .withoutPadding()
            .encode(output.toByteArray())
    }
}
