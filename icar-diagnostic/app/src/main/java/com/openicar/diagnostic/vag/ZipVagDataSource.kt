package com.openicar.diagnostic.vag

import java.io.Closeable
import java.io.File
import java.util.Collections
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * A [VagDataSource] backed by a VAG data-pack ZIP (the app ships one at
 * assets/vag/VAG.zip), so the pack can be inspected and its text decoded without
 * unpacking ~225 MB to storage. The archive lays files out as "VAG/<version>/<file>";
 * this source exposes the version folder that contains Menu.bin, keyed by bare filename
 * so it satisfies [VagDataSource] exactly like the folder-backed source.
 */
class ZipVagDataSource(zip: File) : VagDataSource, Closeable {
    private val zipFile = ZipFile(zip)
    private val entries: Map<String, ZipEntry>
    override val folderName: String

    init {
        val all = Collections.list(zipFile.entries()).filterNot { it.isDirectory }
        val menu = all.firstOrNull { it.name.substringAfterLast('/') == "Menu.bin" }
        val prefix = menu?.name?.substringBeforeLast('/', "")?.let { if (it.isEmpty()) "" else "$it/" } ?: ""
        folderName = prefix.trimEnd('/').substringAfterLast('/')
        // Only direct children of the version folder (bare filename -> entry).
        entries = all
            .filter { it.name.startsWith(prefix) && !it.name.removePrefix(prefix).contains('/') }
            .associateBy { it.name.substringAfterLast('/') }
    }

    override fun files(): List<VagSourceFile> =
        entries.map { (name, entry) -> VagSourceFile(name, entry.size) }

    override fun readPrefix(name: String, limit: Int): ByteArray {
        val entry = entries[name] ?: return ByteArray(0)
        zipFile.getInputStream(entry).use { input ->
            val buffer = ByteArray(limit)
            var read = 0
            while (read < limit) {
                val n = input.read(buffer, read, limit - read)
                if (n < 0) break
                read += n
            }
            return if (read == limit) buffer else buffer.copyOf(read)
        }
    }

    override fun readFile(name: String): ByteArray {
        val entry = entries[name] ?: return ByteArray(0)
        zipFile.getInputStream(entry).use { input -> return input.readBytes() }
    }

    override fun close() = zipFile.close()
}
