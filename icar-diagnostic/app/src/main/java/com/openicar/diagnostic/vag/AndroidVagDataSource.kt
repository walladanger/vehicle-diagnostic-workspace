package com.openicar.diagnostic.vag

import android.content.ContentResolver
import androidx.documentfile.provider.DocumentFile

class AndroidVagDataSource(
    private val resolver: ContentResolver,
    private val folder: DocumentFile
) : VagDataSource {
    override val folderName: String get() = folder.name.orEmpty()

    override fun files(): List<VagSourceFile> =
        folder.listFiles()
            .filter { it.isFile }
            .map { VagSourceFile(it.name.orEmpty(), it.length()) }

    override fun readPrefix(name: String, limit: Int): ByteArray {
        val file = folder.findFile(name) ?: return ByteArray(0)
        return resolver.openInputStream(file.uri)?.use { input ->
            val bytes = ByteArray(limit)
            val count = input.read(bytes)
            if (count <= 0) ByteArray(0) else bytes.copyOf(count)
        } ?: ByteArray(0)
    }

    override fun readFile(name: String): ByteArray {
        val file = folder.findFile(name) ?: return ByteArray(0)
        return resolver.openInputStream(file.uri)?.use { it.readBytes() } ?: ByteArray(0)
    }
}
