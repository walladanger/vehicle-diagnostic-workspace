package com.openicar.diagnostic.records

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

object ComboRecordCodec {
    private val rowNames = arrayOf("rowone", "rowtwo", "rowthree", "rowfour", "rowfive", "rowsix")

    fun read(info: ByteArray, data: ByteArray): ComboRecordDocument {
        val infoText = info.toString(StandardCharsets.UTF_8)
        val infoObject = try {
            JSONObject(infoText)
        } catch (error: JSONException) {
            throw ComboRecordException.InvalidInfo(error)
        }
        val recordInfo = ComboRecordInfo(
            appVersion = infoObject.optString("appVersion"),
            carType = infoObject.optString("carType"),
            path = infoObject.optString("path"),
            recordTime = infoObject.optString("recordTime"),
            recordTotal = infoObject.optInt("recordTotal", -1),
            title = infoObject.optString("title"),
            rawJson = infoText
        )

        val compressed = try {
            Base64.getMimeDecoder().decode(data.toString(StandardCharsets.US_ASCII))
        } catch (error: IllegalArgumentException) {
            throw ComboRecordException.InvalidBase64(error)
        }
        val jsonText = inflate(compressed)
        val rows = try {
            parseRows(JSONArray(jsonText))
        } catch (error: JSONException) {
            throw ComboRecordException.InvalidData(error)
        }
        if (recordInfo.recordTotal >= 0 && recordInfo.recordTotal != rows.size) {
            throw ComboRecordException.CountMismatch(recordInfo.recordTotal, rows.size)
        }
        return ComboRecordDocument(recordInfo, rows)
    }

    fun write(document: ComboRecordDocument): ComboRecordFiles {
        val info = document.info
        val infoObject = info.rawJson?.let {
            try {
                JSONObject(it)
            } catch (_: JSONException) {
                JSONObject()
            }
        } ?: JSONObject()
        infoObject.put("appVersion", info.appVersion)
        infoObject.put("carType", info.carType)
        infoObject.put("path", info.path)
        infoObject.put("recordTime", info.recordTime)
        infoObject.put("recordTotal", document.rows.size)
        infoObject.put("title", info.title)

        val rowsArray = JSONArray()
        document.rows.forEach { rowsArray.put(rowToJson(it)) }
        val compressed = deflate(rowsArray.toString().toByteArray(StandardCharsets.UTF_8))
        val encoded = Base64.getMimeEncoder(76, byteArrayOf('\n'.code.toByte()))
            .withoutPadding()
            .encodeToString(compressed)

        return ComboRecordFiles(
            infoBytes = infoObject.toString().toByteArray(StandardCharsets.UTF_8),
            dataBytes = encoded.toByteArray(StandardCharsets.US_ASCII)
        )
    }

    private fun parseRows(array: JSONArray): List<DiagnosticGridRow> =
        (0 until array.length()).map { index ->
            val row = array.getJSONObject(index)
            val cells = rowNames.map { name ->
                row.optJSONObject(name)?.let(::parseCell)
            }.trimTrailingNulls()
            DiagnosticGridRow(
                id = row.optInt("id", index),
                displayType = row.optInt("dispalyType", 0),
                isSelected = row.optBoolean("isSelected", false),
                cells = cells,
                rawJson = row.toString()
            )
        }

    private fun parseCell(column: JSONObject): DiagnosticGridCell {
        val grid = column.optJSONObject("sBlkGrid") ?: JSONObject()
        return DiagnosticGridCell(
            text = grid.optString("textContentString"),
            helpText = grid.optString("textHelpString"),
            columnWeight = column.optInt("tcol", 1).coerceAtLeast(1),
            rawJson = column.toString()
        )
    }

    private fun rowToJson(row: DiagnosticGridRow): JSONObject {
        val json = row.rawJson?.let {
            try {
                JSONObject(it)
            } catch (_: JSONException) {
                JSONObject()
            }
        } ?: JSONObject()
        json.put("dispalyType", row.displayType)
        json.put("id", row.id)
        json.put("isSelected", row.isSelected)
        rowNames.forEachIndexed { index, name ->
            val cell = row.cells.getOrNull(index)
            if (cell == null) {
                json.remove(name)
            } else {
                json.put(name, cellToJson(cell))
            }
        }
        return json
    }

    private fun cellToJson(cell: DiagnosticGridCell): JSONObject {
        val column = cell.rawJson?.let {
            try {
                JSONObject(it)
            } catch (_: JSONException) {
                JSONObject()
            }
        } ?: newColumn()
        column.put("tcol", cell.columnWeight)
        val grid = column.optJSONObject("sBlkGrid") ?: newGrid().also {
            column.put("sBlkGrid", it)
        }
        grid.put("textContentString", cell.text)
        grid.put("textHelpString", cell.helpText)
        return column
    }

    private fun newColumn() = JSONObject()
        .put("gridItemHeight", 0)
        .put("gridItemWidth", 0)
        .put("rowH", 1)
        .put("sBlkGrid", newGrid())
        .put("tcol", 1)

    private fun newGrid() = JSONObject()
        .put("bgColorType", 0)
        .put("borderColor", 0)
        .put("borderLine", JSONArray(listOf(0, 0, 0, 1)))
        .put("borderRsv", JSONArray(listOf(1, 1, 1, 1)))
        .put("commboType", 0)
        .put("iconContents", newIcon())
        .put("isNewpage", 0)
        .put("textContentString", "")
        .put("textContents", newTextBlock())
        .put("textHelp", newTextBlock())
        .put("textHelpString", "")
        .put("touchCtrl", 129)
        .put("blkType", 49)
        .put("tlen", 0)

    private fun newIcon() = JSONObject()
        .put("alingIcon", 0)
        .put("filName", "")
        .put("iconType", 0)
        .put("sBlkText", newTextBlock())
        .put("blkType", 0)
        .put("tlen", 0)

    private fun newTextBlock() = JSONObject()
        .put("align", 0)
        .put("cnt", 0)
        .put("textData", JSONArray())
        .put("blkType", 0)
        .put("tlen", 0)

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater(9)
        return try {
            deflater.setInput(input)
            deflater.finish()
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(256)
            while (!deflater.finished()) {
                output.write(buffer, 0, deflater.deflate(buffer))
            }
            output.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun inflate(input: ByteArray): String {
        val inflater = Inflater()
        return try {
            inflater.setInput(input)
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(256)
            while (!inflater.finished()) {
                val count = try {
                    inflater.inflate(buffer)
                } catch (error: DataFormatException) {
                    throw ComboRecordException.InvalidCompression(error)
                }
                if (count == 0 && inflater.needsInput()) {
                    throw ComboRecordException.InvalidCompression(
                        DataFormatException("Compressed stream ended early.")
                    )
                }
                output.write(buffer, 0, count)
            }
            output.toString(StandardCharsets.UTF_8.name())
        } finally {
            inflater.end()
        }
    }

    private fun <T> List<T?>.trimTrailingNulls(): List<T?> {
        var last = size - 1
        while (last >= 0 && this[last] == null) last--
        return take(last + 1)
    }
}
