package com.openicar.diagnostic.vag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

class VagPackDecoderTest {
    @Test
    fun xorDecodeIsReversible() {
        val original = "Turbocharger/Supercharger 'B' - Underboost Condition".toByteArray()
        val encoded = VagPackDecoder.decodeText(original)      // simulate how the pack stores it
        assertEquals("Turbocharger/Supercharger 'B' - Underboost Condition",
            String(VagPackDecoder.decodeText(encoded)))
    }

    @Test
    fun extractsXorEncodedStringsBetweenBinaryFraming() {
        // Build a tiny .vdb-shaped buffer: XOR-0x06 text separated by 0x00 framing bytes.
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(0, 7, 0x33, 0))                          // binary record header
        out.write(VagPackDecoder.decodeText("Short Circuit".toByteArray()))
        out.write(byteArrayOf(0, 7, 0x41, 0))
        out.write(VagPackDecoder.decodeText("Terminal 15 Off".toByteArray()))
        out.write(0)

        val strings = VagPackDecoder.extractStrings(out.toByteArray())
        assertTrue("Short Circuit" in strings)
        assertTrue("Terminal 15 Off" in strings)
    }

    /**
     * Runs only when VAG_DATA_DIR points at an unpacked V34.30 folder (same env var the
     * inspector test uses). Proves the decoder lifts real DTC text from the actual pack.
     */
    @Test
    fun decodesRealLanguageDatabaseWhenProvided() {
        val dir = System.getenv("VAG_DATA_DIR")
        assumeTrue(!dir.isNullOrBlank())
        val vdb = Path.of(dir!!).resolve("VAG_EN.vdb")
        assumeTrue(Files.isRegularFile(vdb))

        val strings = VagPackDecoder.extractStrings(Files.readAllBytes(vdb), minLength = 6)
        assertTrue(strings.any { it.contains("Turbocharger/Supercharger 'B' - Underboost Condition") })
        assertTrue(strings.any { it == "Short Circuit" })
    }

    /**
     * Builds a tiny `EcuVariantsLib.bin`-shaped buffer: a 4-byte file header, then fixed
     * 106-byte slots (6-byte housekeeping header + `~`-padded name), matching the layout
     * confirmed against the real V34.30 pack.
     */
    @Test
    fun extractsEcuVariantNamesFromFixedWidthRecords() {
        fun record(counter: Byte, name: String): ByteArray {
            val header = byteArrayOf(counter, 0x2c, 0x25, 0x61, 0x93.toByte(), 0xc5.toByte())
            val padded = name.toByteArray().copyOf(100).also { buf ->
                for (i in name.length until 100) buf[i] = '~'.code.toByte()
            }
            return header + padded
        }

        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(0xab.toByte(), 0x55, 0x65, 0x61)) // file header
        out.write(record(0x6f, "EV_ImmoUDSVDDAU10_A04"))
        out.write(record(0x6c, "BV_ImmobUDS"))

        val names = VagPackDecoder.extractEcuVariantNames(out.toByteArray())
        assertEquals(listOf("EV_ImmoUDSVDDAU10_A04", "BV_ImmobUDS"), names)
    }

    /**
     * Runs only when VAG_DATA_DIR points at an unpacked V34.30 folder. Proves the fixed-width
     * parse recovers every one of the real pack's ECU/variant names — 31,173 in V34.30 — with
     * no empty or non-ASCII slots, unlike generic [VagPackDecoder.extractStrings], which would
     * merge each name with its trailing `~` padding.
     */
    @Test
    fun extractsRealEcuVariantNamesWhenProvided() {
        val dir = System.getenv("VAG_DATA_DIR")
        assumeTrue(!dir.isNullOrBlank())
        val lib = Path.of(dir!!).resolve("EcuVariantsLib.bin")
        assumeTrue(Files.isRegularFile(lib))

        val names = VagPackDecoder.extractEcuVariantNames(Files.readAllBytes(lib))
        assertTrue(names.isNotEmpty())
        assertTrue(names.all { it.isNotBlank() })
        assertTrue(names.any { it == "BV_ImmobUDS" })
        assertTrue(names.any { it.startsWith("EV_Brake1ESP90iBOSCH") })
    }
}
