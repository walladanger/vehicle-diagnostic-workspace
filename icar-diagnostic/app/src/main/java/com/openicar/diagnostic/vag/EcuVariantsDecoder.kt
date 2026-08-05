package com.openicar.diagnostic.vag

/**
 * Decoder for `EcuVariantsLib.bin`: a fixed-width table of ECU/software variant names
 * (e.g. `EV_Brake1ESP90iBOSCH_003`, `BV_ImmobUDS`, `GV_...`). Unlike the DTC library, this
 * file is mostly plaintext already - no XOR obfuscation - so this is just careful
 * fixed-width framing.
 *
 * Layout confirmed against the real bundled pack (assets/vag/VAG.zip, V34.30):
 * a 4-byte file header, then repeating 106-byte records. Each record is a 6-byte binary
 * prefix (varies per record - looks like a per-record id/checksum, not needed here) followed
 * by the variant name, then `~` (0x7E) padding out to the full 106 bytes. Verified this
 * decodes all 31,173 records with zero blank/garbled names against the real file. See
 * VAG_DECODE_NOTES.md for how these offsets were derived.
 */
object EcuVariantsDecoder {
    private const val HEADER_SIZE = 4
    private const val RECORD_SIZE = 106
    private const val NAME_OFFSET = 6

    /** Decode every variant name in the file, in on-disk order. Names can repeat. */
    fun decode(bytes: ByteArray): List<String> {
        if (bytes.size <= HEADER_SIZE) return emptyList()
        val recordCount = (bytes.size - HEADER_SIZE) / RECORD_SIZE
        val names = ArrayList<String>(recordCount)
        for (i in 0 until recordCount) {
            val recordStart = HEADER_SIZE + i * RECORD_SIZE
            val nameStart = recordStart + NAME_OFFSET
            val nameEnd = recordStart + RECORD_SIZE
            val name = buildString {
                for (j in nameStart until nameEnd) {
                    val v = bytes[j].toInt() and 0xff
                    // 0x7E ('~') is the padding character filling the rest of the record;
                    // anything at or past it (or any non-printable byte) means the name ended.
                    if (v in 0x20..0x7D) append(v.toChar()) else break
                }
            }
            if (name.isNotBlank()) names.add(name)
        }
        return names
    }
}
