package com.openicar.diagnostic.records

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

class ComboRecordRepositoryTest {
    private val fixedDate = SimpleDateFormat("yyyy-MM-dd HH_mm_ss", Locale.US)
        .parse("2026-01-02 03_04_05")!!

    @Test
    fun discoversParentFolderAndSingleRecordFolder() {
        val root = FakeNode("ComboRecord")
        val valid = root.createDirectory("2026-01-02 03_04_05") as FakeNode
        writeRecord(valid, document())
        root.createDirectory("incomplete").writeFile("combo_info.dat", "{}".toByteArray())
        val repository = repository()

        assertEquals(1, repository.list(root).size)
        assertEquals(1, repository.list(valid).size)
    }

    @Test
    fun writesDataBeforeInfoAndAddsCollisionSuffix() {
        val root = FakeNode("ComboRecord")
        root.createDirectory("combo-record-vunknown-20260102-030405")

        val saved = repository().save(root, document()) as FakeNode

        assertEquals("combo-record-vunknown-20260102-030405 (2)", saved.name)
        assertEquals(listOf("combo_data.dat", "combo_info.dat"), saved.writeOrder)
        assertEquals(1, repository().load(saved).rows.size)
    }

    @Test
    fun requiresBothFiles() {
        val folder = FakeNode("record")
        folder.writeFile("combo_info.dat", "{}".toByteArray())

        assertThrows(ComboRecordException.MissingFile::class.java) {
            repository().load(folder)
        }
    }

    private fun repository() = ComboRecordRepository(now = { fixedDate })

    private fun writeRecord(node: RecordNode, document: ComboRecordDocument) {
        val files = ComboRecordCodec.write(document)
        node.writeFile("combo_data.dat", files.dataBytes)
        node.writeFile("combo_info.dat", files.infoBytes)
    }

    private fun document() = ComboRecordDocument(
        ComboRecordInfo("V0.1.0", "SIM", "SIM/TEST/", "", 1, "Test"),
        listOf(
            DiagnosticGridRow(
                0,
                cells = listOf(DiagnosticGridCell("Result"), DiagnosticGridCell("OK"))
            )
        )
    )

    private class FakeNode(
        override val name: String,
        override val uri: String = "fake://$name",
        override val isDirectory: Boolean = true
    ) : RecordNode {
        private val nodes = linkedMapOf<String, FakeNode>()
        private var bytes = ByteArray(0)
        val writeOrder = mutableListOf<String>()

        override fun children(): List<RecordNode> = nodes.values.toList()
        override fun find(name: String): RecordNode? = nodes[name]
        override fun readBytes(): ByteArray = bytes

        override fun createDirectory(name: String): RecordNode =
            FakeNode(name, "$uri/$name").also { nodes[name] = it }

        override fun writeFile(name: String, bytes: ByteArray) {
            writeOrder += name
            nodes[name] = FakeNode(name, "$uri/$name", false).also { it.bytes = bytes }
        }
    }
}
