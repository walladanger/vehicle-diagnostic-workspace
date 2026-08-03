package com.openicar.diagnostic.vag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

class VagDataPackInspectorTest {
    @Test
    fun extractsVersionBuildTimesAndCompleteness() {
        val files = VagDataPackInspector.requiredFiles.associateWith { ByteArray(4) }.toMutableMap()
        files["Menu.bin"] = "2026-01-04 11:26:48\u0000VAG\u0000V34.00".toByteArray()
        files["VAG_EN.vdb"] = "2025-12-10 17:04:16EN\u0000V34.30".toByteArray()

        val pack = VagDataPackInspector.inspect(FakeSource("V34.30", files))

        assertEquals("V34.30", pack.version)
        assertEquals("2026-01-04 11:26:48", pack.menuBuildTime)
        assertEquals("2025-12-10 17:04:16", pack.languageBuildTime)
        assertTrue(pack.isComplete)
        assertTrue(pack.hasDiagnosticContent)
        assertEquals(32, pack.files.size)
    }

    @Test
    fun reportsMissingRequiredFiles() {
        val pack = VagDataPackInspector.inspect(
            FakeSource("V34.30", mapOf("Menu.bin" to "V34.30".toByteArray()))
        )

        assertFalse(pack.isComplete)
        assertTrue("Service.bin" in pack.missingFiles)
    }

    @Test
    fun licenceFileIsNotRequired() {
        // license.dat is vendor activation, not diagnostic data — a pack without it is usable.
        assertFalse("license.dat" in VagDataPackInspector.requiredFiles)

        val files = VagDataPackInspector.requiredFiles.associateWith { ByteArray(4) }
        assertTrue(VagDataPackInspector.inspect(FakeSource("V34.30", files)).isComplete)
    }

    @Test
    fun partialPackIsFlaggedEvenWhenManyFilesArePresent() {
        // Mirrors the real partial copy: all the small supporting files, none of the content
        // libraries. It must NOT read as usable just because most file names are there.
        val supporting = VagDataPackInspector.requiredFiles
            .filterNot { it in VagDataPackInspector.contentLibraries }
            .associateWith { ByteArray(4) }

        val pack = VagDataPackInspector.inspect(FakeSource("V34.30", supporting))

        assertFalse(pack.hasDiagnosticContent)
        assertTrue("DtcLib.bin" in pack.missingContent)
        assertTrue("LdsLib.bin" in pack.missingContent)
        val warning = pack.contentWarning()
        assertTrue(warning != null && warning.contains("fault-code descriptions"))
    }

    @Test
    fun verifiesExternalDataPackWhenProvided() {
        val value = System.getenv("VAG_DATA_DIR")
        assumeTrue(!value.isNullOrBlank())
        val folder = Path.of(value!!)
        val pack = VagDataPackInspector.inspect(FileSource(folder))

        assertEquals("V34.30", pack.version)
        assertEquals(33, pack.files.size)
        assertEquals(225160308L, pack.totalBytes)
        assertTrue(pack.isComplete)
    }

    private class FakeSource(
        override val folderName: String,
        private val values: Map<String, ByteArray>
    ) : VagDataSource {
        override fun files(): List<VagSourceFile> =
            values.map { VagSourceFile(it.key, it.value.size.toLong()) }

        override fun readPrefix(name: String, limit: Int): ByteArray =
            values[name]?.copyOf(minOf(values[name]?.size ?: 0, limit)) ?: ByteArray(0)
    }

    private class FileSource(private val folder: Path) : VagDataSource {
        override val folderName: String get() = folder.fileName.toString()

        override fun files(): List<VagSourceFile> =
            Files.list(folder).use { paths ->
                paths.filter(Files::isRegularFile)
                    .map { VagSourceFile(it.fileName.toString(), Files.size(it)) }
                    .toList()
            }

        override fun readPrefix(name: String, limit: Int): ByteArray =
            Files.newInputStream(folder.resolve(name)).use { input ->
                val bytes = ByteArray(limit)
                val count = input.read(bytes)
                if (count <= 0) ByteArray(0) else bytes.copyOf(count)
            }
    }
}
