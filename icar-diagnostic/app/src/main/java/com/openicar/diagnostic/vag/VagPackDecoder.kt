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

    /** `EcuVariantsLib.bin`'s fixed record size — see [extractEcuVariantNames]. */
    private const val ECU_VARIANT_RECORD_SIZE = 106

    /** Bytes before the name within a record: a 2-byte hash/bucket address, then a constant tag. */
    private const val ECU_VARIANT_RECORD_HEADER = 6

    /** The pack's own file-level header, before the first record. */
    private const val ECU_VARIANT_FILE_HEADER = 4

    /** The pad byte `EcuVariantsLib.bin` fills unused name space with (`~`). */
    private const val ECU_VARIANT_PAD: Int = 0x7E

    /**
     * Parse `EcuVariantsLib.bin` (no XOR — this file is plain ASCII) into its ECU/variant
     * names, e.g. `EV_Brake1ESP90iBOSCH_003`, `BV_ImmobUDS`.
     *
     * Confirmed against the real V34.30 pack: a 4-byte file header, then every one of the
     * 31,173 fixed 106-byte slots holds a 6-byte housekeeping header (2 bytes of hash/bucket
     * addressing — slots are NOT in insertion or alphabetical order — followed by a constant
     * 4-byte tag) and then the name, `~`-padded out to 100 bytes. Every slot in the real pack
     * is populated (no empty/free slots seen), so this returns exactly `(size - 4) / 106`
     * names. Generic [extractStrings] should not be used on this file: because `~` (0x7E) is
     * itself printable ASCII, it would merge each name with its trailing padding into one
     * string instead of splitting on it.
     */
    fun extractEcuVariantNames(bytes: ByteArray): List<String> {
        val names = ArrayList<String>()
        var offset = ECU_VARIANT_FILE_HEADER
        while (offset + ECU_VARIANT_RECORD_SIZE <= bytes.size) {
            val nameStart = offset + ECU_VARIANT_RECORD_HEADER
            val nameEnd = offset + ECU_VARIANT_RECORD_SIZE
            var end = nameStart
            while (end < nameEnd && (bytes[end].toInt() and 0xff) != ECU_VARIANT_PAD) end++
            if (end > nameStart) names.add(String(bytes, nameStart, end - nameStart, Charsets.US_ASCII))
            offset += ECU_VARIANT_RECORD_SIZE
        }
        return names
    }
}
