package com.openicar.diagnostic.vag

data class VagDataFile(
    val name: String,
    val size: Long,
    val required: Boolean
)

data class VagDataPack(
    val folderName: String,
    val version: String,
    val menuBuildTime: String,
    val languageBuildTime: String,
    val files: List<VagDataFile>,
    val missingFiles: List<String>
) {
    val totalBytes: Long = files.sumOf { it.size }
    val isComplete: Boolean = missingFiles.isEmpty()
}
