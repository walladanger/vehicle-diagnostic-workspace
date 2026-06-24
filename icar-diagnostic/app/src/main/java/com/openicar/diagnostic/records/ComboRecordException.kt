package com.openicar.diagnostic.records

sealed class ComboRecordException(message: String, cause: Throwable? = null) :
    Exception(message, cause) {
    class MissingFile(fileName: String) :
        ComboRecordException("Missing required file: $fileName")

    class InvalidInfo(cause: Throwable) :
        ComboRecordException("combo_info.dat contains malformed JSON.", cause)

    class InvalidBase64(cause: Throwable) :
        ComboRecordException("combo_data.dat is not valid legacy Base64.", cause)

    class InvalidCompression(cause: Throwable) :
        ComboRecordException("combo_data.dat could not be decompressed.", cause)

    class InvalidData(cause: Throwable) :
        ComboRecordException("combo_data.dat contains malformed grid JSON.", cause)

    class CountMismatch(expected: Int, actual: Int) :
        ComboRecordException(
            "Record count mismatch: combo_info.dat declares $expected rows but combo_data.dat contains $actual."
        )

    class Storage(message: String, cause: Throwable? = null) :
        ComboRecordException(message, cause)
}
