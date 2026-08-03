package com.openicar.diagnostic.vag

import java.nio.charset.StandardCharsets

object VagDataPackInspector {
    /**
     * The files that actually carry diagnostic content. A pack can look "mostly there" while
     * missing every one of these — the supporting files (menus, rules, VIN tables) are small,
     * so a partial copy still looks plausible by file count. Without these the pack cannot
     * describe a fault, name a measured value, or run a special function, which is the only
     * thing the owner actually cares about.
     */
    val contentLibraries = listOf(
        "ActLib.bin",     // actuator tests -> special functions
        "AdpLib.bin",     // adaptation / coding channels
        "BasLib.bin",     // basic settings
        "CodeLib.bin",    // control-unit coding
        "DtcLib.bin",     // fault code -> description
        "FrzzeLib.bin",   // freeze-frame definitions
        "LdsLib.bin",     // measured-value blocks -> VW live values
        "OdxLib.bin",     // protocol / data descriptions
        "Service.bin",    // service definitions
        "VAG_EN.vdb"      // the English text database every lookup resolves against
    )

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
        "VinExclusion.bin"
    )
    // license.dat is deliberately NOT required. It is the vendor's activation file: it binds a
    // pack to one tool's serial number and carries no diagnostic data at all. Our app has no
    // licence check to satisfy, so a pack without it is perfectly usable here.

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
            missingFiles = requiredFiles.filterNot { it in names },
            missingContent = contentLibraries.filterNot { it in names }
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
}

data class VagSourceFile(val name: String, val size: Long)
