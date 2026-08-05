package com.openicar.diagnostic.vag

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

class VagDataPackRepository(private val context: Context) {
    fun inspect(treeUri: Uri): VagDataPack = VagDataPackInspector.inspect(resolveSource(treeUri))

    /** Decoded ECU/software variant names (EcuVariantsLib.bin) for the same pack [inspect] reads. */
    fun readEcuVariants(treeUri: Uri): List<String> =
        EcuVariantsDecoder.decode(resolveSource(treeUri).readFile("EcuVariantsLib.bin"))

    private fun resolveSource(treeUri: Uri): AndroidVagDataSource {
        val selected = DocumentFile.fromTreeUri(context, treeUri)
            ?: error("The selected data folder is unavailable.")
        val folder = resolveVersionFolder(selected)
            ?: error("Choose a VAG version folder, such as V34.30, or its VAG parent folder.")
        return AndroidVagDataSource(context.contentResolver, folder)
    }

    private fun resolveVersionFolder(selected: DocumentFile): DocumentFile? {
        if (selected.findFile("Menu.bin") != null) return selected
        return selected.listFiles()
            .filter { it.isDirectory && it.name?.matches(VERSION_FOLDER) == true }
            .maxByOrNull { versionParts(it.name.orEmpty()) }
    }

    private fun versionParts(value: String): Int {
        val match = VERSION_FOLDER.matchEntire(value) ?: return 0
        return match.groupValues[1].toInt() * 1000 + match.groupValues[2].toInt()
    }

    companion object {
        private val VERSION_FOLDER = Regex("""V(\d{1,3})\.(\d{1,3})""")
    }
}
