package com.openicar.diagnostic.vag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipVagDataSourceTest {
    private fun buildZip(files: Map<String, ByteArray>): File {
        val zip = File.createTempFile("vagpack", ".zip").apply { deleteOnExit() }
        ZipOutputStream(zip.outputStream()).use { out ->
            files.forEach { (name, bytes) ->
                out.putNextEntry(ZipEntry(name))
                out.write(bytes)
                out.closeEntry()
            }
        }
        return zip
    }

    @Test
    fun exposesVersionFolderFilesAndPrefixes() {
        val zip = buildZip(
            mapOf(
                "VAG/V34.30/Menu.bin" to "2026-01-04 11:26:48 VAG V34.00".toByteArray(),
                "VAG/V34.30/VAG_EN.vdb" to "2025-12-10 17:04:16EN V34.30".toByteArray(),
                "VAG/V34.30/DtcLib.bin" to ByteArray(10),
                "VAG/other.txt" to ByteArray(3) // sibling outside the version folder is ignored
            )
        )
        ZipVagDataSource(zip).use { source ->
            assertEquals("V34.30", source.folderName)
            val names = source.files().map { it.name }.toSet()
            assertTrue("Menu.bin" in names)
            assertTrue("VAG_EN.vdb" in names)
            assertTrue("other.txt" !in names)
            assertTrue(source.readPrefix("Menu.bin", 96).decodeToString().startsWith("2026-01-04 11:26:48"))
            assertEquals(0, source.readPrefix("missing.bin", 96).size)
            assertEquals(10, source.readFile("DtcLib.bin").size)
            assertEquals(0, source.readFile("missing.bin").size)
        }
    }

    @Test
    fun inspectorReadsVersionAndBuildTimesFromZip() {
        val files = VagDataPackInspector.requiredFiles
            .associate { "VAG/V34.30/$it" to ByteArray(4) }.toMutableMap()
        files["VAG/V34.30/Menu.bin"] = "2026-01-04 11:26:48 VAG V34.00".toByteArray()
        files["VAG/V34.30/VAG_EN.vdb"] = "2025-12-10 17:04:16EN V34.30".toByteArray()
        ZipVagDataSource(buildZip(files)).use { source ->
            val pack = VagDataPackInspector.inspect(source)
            assertEquals("V34.30", pack.version)
            assertEquals("2026-01-04 11:26:48", pack.menuBuildTime)
            assertTrue(pack.isComplete)
        }
    }
}
