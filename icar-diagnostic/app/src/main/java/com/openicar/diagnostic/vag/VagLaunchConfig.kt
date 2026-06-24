package com.openicar.diagnostic.vag

data class VagLaunchConfig(
    val deviceSerial: String,
    val makeValue: String,
    val language: String,
    val dataPath: String,
    val function: String,
    val version: String,
    val dataEnabled: Boolean,
    val unitSystem: String,
    val mode: String,
    val historyPath: String? = null
) {
    fun encode(): ByteArray {
        val fields = mutableListOf(
            deviceSerial,
            makeValue,
            language,
            dataPath,
            function,
            version,
            if (dataEnabled) "1" else "0",
            unitSystem,
            mode
        )
        historyPath?.let(fields::add)
        return fields.joinToString("@").toByteArray(Charsets.UTF_8)
    }

    companion object {
        fun parse(bytes: ByteArray): VagLaunchConfig {
            val fields = bytes.toString(Charsets.UTF_8).split('@')
            require(fields.size in 9..10) {
                "Expected 9 or 10 launch fields, found ${fields.size}."
            }
            return VagLaunchConfig(
                deviceSerial = fields[0],
                makeValue = fields[1],
                language = fields[2],
                dataPath = fields[3],
                function = fields[4],
                version = fields[5],
                dataEnabled = fields[6] == "1",
                unitSystem = fields[7],
                mode = fields[8],
                historyPath = fields.getOrNull(9)
            )
        }
    }
}
