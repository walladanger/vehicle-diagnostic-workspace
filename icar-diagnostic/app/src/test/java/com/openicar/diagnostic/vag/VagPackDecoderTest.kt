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
}
