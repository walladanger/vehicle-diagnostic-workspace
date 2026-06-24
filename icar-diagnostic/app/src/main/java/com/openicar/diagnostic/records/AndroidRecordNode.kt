package com.openicar.diagnostic.records

import android.content.ContentResolver
import androidx.documentfile.provider.DocumentFile

class AndroidRecordNode(
    private val resolver: ContentResolver,
    private val document: DocumentFile
) : RecordNode {
    override val name: String get() = document.name.orEmpty()
    override val uri: String get() = document.uri.toString()
    override val isDirectory: Boolean get() = document.isDirectory

    override fun children(): List<RecordNode> =
        document.listFiles().map { AndroidRecordNode(resolver, it) }

    override fun find(name: String): RecordNode? =
        document.findFile(name)?.let { AndroidRecordNode(resolver, it) }

    override fun readBytes(): ByteArray =
        resolver.openInputStream(document.uri)?.use { it.readBytes() }
            ?: throw ComboRecordException.Storage("Unable to read ${document.name}.")

    override fun createDirectory(name: String): RecordNode {
        val child = document.createDirectory(name)
            ?: throw ComboRecordException.Storage("Unable to create record folder $name.")
        return AndroidRecordNode(resolver, child)
    }

    override fun writeFile(name: String, bytes: ByteArray) {
        document.findFile(name)?.delete()
        val child = document.createFile("application/octet-stream", name)
            ?: throw ComboRecordException.Storage("Unable to create $name.")
        resolver.openOutputStream(child.uri, "wt")?.use { it.write(bytes) }
            ?: throw ComboRecordException.Storage("Unable to write $name.")
    }
}
