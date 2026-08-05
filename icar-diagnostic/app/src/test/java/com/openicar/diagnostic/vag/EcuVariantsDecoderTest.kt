package com.openicar.diagnostic.vag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

class EcuVariantsDecoderTest {

    private fun record(name: String): ByteArray {
        val bytes = ByteArray(106) { '~'.code.toByte() }
        // 6-byte prefix - content doesn't matter for decoding, just needs to be there.
        for (i in 0 until 6) bytes[i] = 0x20
        name.forEachIndexed { i, c -> bytes[6 + i] = c.code.toByte() }
        return bytes
    }

    @Test
    fun decodesFixedWidthRecordsAfterFileHeader() {
        val header = byteArrayOf(1, 2, 3, 4)
        val body = record("EV_Brake1ESP90iBOSCH_003") + record("BV_ImmobUDS")
        val names = EcuVariantsDecoder.decode(header + body)
        assertEquals(listOf("EV_Brake1ESP90iBOSCH_003", "BV_ImmobUDS"), names)
    }

    @Test
    fun stopsAtTildePaddingRatherThanReadingIntoIt() {
        val header = byteArrayOf(0, 0, 0, 0)
        val names = EcuVariantsDecoder.decode(header + record("GV_Gateway1"))
        assertEquals(listOf("GV_Gateway1"), names)
        assertTrue(names.none { it.contains('~') })
    }

    @Test
    fun ignoresTrailingPartialRecord() {
        val header = byteArrayOf(0, 0, 0, 0)
        val partial = ByteArray(50) { '~'.code.toByte() } // shorter than one 106-byte record
        val names = EcuVariantsDecoder.decode(header + record("EV_Test") + partial)
        assertEquals(listOf("EV_Test"), names)
    }

    @Test
    fun emptyOrTooShortInputDecodesToNoNames() {
        assertEquals(emptyList<String>(), EcuVariantsDecoder.decode(ByteArray(0)))
        assertEquals(emptyList<String>(), EcuVariantsDecoder.decode(ByteArray(3)))
    }

    /**
     * Runs only when VAG_DATA_DIR points at an unpacked V34.30 folder (same convention as
     * VagPackDecoderTest/VagDataPackInspectorTest). Proves the fixed-width offsets (4-byte
     * header, 106-byte records, 6-byte prefix) hold against the real bundled pack, where this
     * decoder was originally derived and validated (31,173 records, zero blank names).
     */
    @Test
    fun decodesRealEcuVariantsLibWhenProvided() {
        val dir = System.getenv("VAG_DATA_DIR")
        assumeTrue(!dir.isNullOrBlank())
        val file = Path.of(dir!!).resolve("EcuVariantsLib.bin")
        assumeTrue(Files.isRegularFile(file))

        val names = EcuVariantsDecoder.decode(Files.readAllBytes(file))
        assertEquals(31173, names.size)
        assertTrue("EV_ImmoUDSVDDAU10_A04" in names)
        assertTrue("BV_ImmobUDS" in names)
        assertTrue(names.none { it.contains('~') })
    }
}
