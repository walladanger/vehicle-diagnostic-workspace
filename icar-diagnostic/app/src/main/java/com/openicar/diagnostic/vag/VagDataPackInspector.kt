package com.openicar.diagnostic.vag

import java.nio.charset.StandardCharsets

object VagDataPackInspector {
    val requiredFiles = listOf(
        "ActLib.bin",
        "AdpLib.bin",
        "BasLib.bin",
        "CodeLib.bin",
        "Condition.bin",
        "ConstIDLib.bin",
        "DtcLib.bin",
        "EcuVariantsLib.bin",
        "FrzzeLib.bin",
        "FuncCfg.bin",
        "GfsCondition.bin",
        "GfsFunCfg.bin",
        "GfsHsqlText.bin",
        "GfsRule.bin",
        "LdsLib.bin",
        "Menu.bin",
        "OdxLib.bin",
        "Rule.bin",
        "ScanCfg.bin",
        "Service.bin",
        "SetLink.bin",
        "SpecInfo.bin",
        "Spec_ODO.bin",
        "Spec_VIN.bin",
        "VAG_EN.vdb",
        "VAG_X1.vdb",
        "VAG_X2.vdb",
        "VAG_X3.vdb",
        "VAG_XX.vdb",
        "VehicleInfo.bin",
        "VinDecode.bin",
        "VinExclusion.bin",
        "license.dat"
    )

    fun inspect(source: VagDataSource): VagDataPack {
        val files = source.files().sortedBy { it.name.lowercase() }
        val names = files.map { it.name }.toSet()
        val menuHeader = source.readPrefix("Menu.bin", 96)
        val languageHeader = source.readPrefix("VAG_EN.vdb", 96)
        val version = extractVersion(languageHeader)
            ?: extractVersion(menuHeader)
            ?: source.folderName.takeIf { VERSION.matches(it) }
            ?: "Unknown"

        return VagDataPack(
            folderName = source.folderName,
            version = version,
            menuBuildTime = extractTimestamp(menuHeader).orEmpty(),
            languageBuildTime = extractTimestamp(languageHeader).orEmpty(),
            files = files.map {
                VagDataFile(it.name, it.size, it.name in requiredFiles)
            },
            missingFiles = requiredFiles.filterNot { it in names }
        )
    }

    private fun extractVersion(bytes: ByteArray): String? =
        VERSION.find(asAscii(bytes))?.value

    private fun extractTimestamp(bytes: ByteArray): String? =
        TIMESTAMP.find(asAscii(bytes))?.value

    private fun asAscii(bytes: ByteArray): String =
        bytes.toString(StandardCharsets.US_ASCII)

    private val VERSION = Regex("""V\d{1,3}\.\d{1,3}""")
    private val TIMESTAMP =
        Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""")
}

interface VagDataSource {
    val folderName: String
    fun files(): List<VagSourceFile>
    fun readPrefix(name: String, limit: Int): ByteArray

    /**
     * Read the ENTIRE contents of [name]. Only safe for files small enough to hold in memory
     * at once (a few MB) - e.g. `EcuVariantsLib.bin` (~3.3 MB). Do NOT use this for the large
     * multi-ten-MB tables (`DtcLib.bin`, `VAG_EN.vdb`) - those need streaming decode if a full
     * read is ever needed, not a naive whole-file byte array.
     */
    fun readFile(name: String): ByteArray
}

data class VagSourceFile(val name: String, val size: Long)
