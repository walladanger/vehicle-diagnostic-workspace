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
    val missingFiles: List<String>,
    /** Content libraries that are absent — see [VagDataPackInspector.contentLibraries]. */
    val missingContent: List<String> = emptyList()
) {
    val totalBytes: Long = files.sumOf { it.size }
    val isComplete: Boolean = missingFiles.isEmpty()

    /**
     * True only when the pack can actually answer a diagnostic question. A partial copy can
     * have most files present by count and still be useless, so this is the check worth
     * showing the owner rather than raw completeness.
     */
    val hasDiagnosticContent: Boolean = missingContent.isEmpty()

    /** Plain-English summary of what a partial pack cannot do, or null when it's usable. */
    fun contentWarning(): String? {
        if (hasDiagnosticContent) return null
        val lost = buildList {
            if ("DtcLib.bin" in missingContent) add("fault-code descriptions")
            if ("LdsLib.bin" in missingContent) add("VW live measured values")
            if ("ActLib.bin" in missingContent) add("special functions")
            if ("AdpLib.bin" in missingContent) add("adaptation channels")
            if ("VAG_EN.vdb" in missingContent) add("English text for every lookup")
        }
        val detail = if (lost.isEmpty()) "some diagnostic data" else lost.joinToString(", ")
        return "This copy of the data pack is incomplete — it is missing $detail. " +
            "Copy the full folder from the machine the VAG software is installed on."
    }
}
