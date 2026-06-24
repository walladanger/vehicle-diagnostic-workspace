package com.openicar.diagnostic.records

data class ComboRecordInfo(
    val appVersion: String,
    val carType: String,
    val path: String,
    val recordTime: String,
    val recordTotal: Int,
    val title: String,
    val rawJson: String? = null
)

data class DiagnosticGridCell(
    val text: String,
    val helpText: String = "",
    val columnWeight: Int = 1,
    val rawJson: String? = null
)

data class DiagnosticGridRow(
    val id: Int,
    val displayType: Int = 0,
    val isSelected: Boolean = false,
    val cells: List<DiagnosticGridCell?>,
    val rawJson: String? = null
) {
    init {
        require(cells.size <= 6) { "Legacy ComboRecord rows support at most six cells." }
    }
}

data class ComboRecordDocument(
    val info: ComboRecordInfo,
    val rows: List<DiagnosticGridRow>
)

data class ComboRecordFiles(
    val infoBytes: ByteArray,
    val dataBytes: ByteArray
)

data class ComboRecordSummary(
    val uri: String,
    val folderName: String,
    val info: ComboRecordInfo
)
