package com.openicar.diagnostic.vag

/**
 * Decoder for the text content of a VAG data pack (V34.xx).
 *
 * The language database files (`VAG_EN.vdb` and the `VAG_Xn.vdb` translations) store their
 * human-readable strings — DTC descriptions, measured-value labels, ECU/engine names —
 * obfuscated with a single-byte **XOR 0x06**. Everything else in the file (the plaintext
 * ASCII header and the binary record framing) sits around those strings. Because the framing
 * bytes fall outside printable ASCII once XORed, the simplest robust way to lift the text is:
 * XOR the whole buffer with 0x06, then keep the printable-ASCII runs.
 *
 * This is the proven building block for the higher-level lookups (DTC code -> description,
 * measured-value labels, ECU variant names). The numeric-code -> string linkage lives in the
 * separate binary index files (e.g. `DtcLib.bin`, fixed-width records) and is decoded elsewhere.
 */
object VagPackDecoder {
    /** The XOR key the pack uses to obfuscate stored text. */
    const val TEXT_XOR_KEY: Int = 0x06

    /** XOR every byte with [TEXT_XOR_KEY]. Applying it twice returns the original bytes. */
    fun decodeText(bytes: ByteArray): ByteArray {
        val out = ByteArray(bytes.size)
        for (i in bytes.indices) out[i] = (bytes[i].toInt() xor TEXT_XOR_KEY).toByte()
        return out
    }

    /**
     * Decode [bytes] (a `.vdb` language file) and return every readable string of at least
     * [minLength] printable-ASCII characters. Non-text framing bytes naturally split the runs.
     */
    fun extractStrings(bytes: ByteArray, minLength: Int = 4): List<String> {
        val decoded = decodeText(bytes)
        val strings = ArrayList<String>()
        val current = StringBuilder()
        for (b in decoded) {
            val v = b.toInt() and 0xff
            if (v in 0x20..0x7E) {
                current.append(v.toChar())
            } else {
                if (current.length >= minLength) strings.add(current.toString())
                current.setLength(0)
            }
        }
        if (current.length >= minLength) strings.add(current.toString())
        return strings
    }
}
