package com.openicar.diagnostic.obd

data class ObdMeasurement(
    val pid: Int,
    val name: String,
    val value: Double,
    val unit: String
)

data class ObdPidDefinition(
    val pid: Int,
    val name: String,
    val unit: String,
    val bytesRequired: Int,
    val decode: (ByteArray) -> Double
)

object ObdPids {
    val definitions: Map<Int, ObdPidDefinition> = listOf(
        pid(0x04, "Calculated engine load", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x05, "Engine coolant temperature", "°C", 1) { a -> a[0].u() - 40.0 },
        pid(0x06, "Short-term fuel trim bank 1", "%", 1) { a -> a[0].u() * 100.0 / 128.0 - 100.0 },
        pid(0x07, "Long-term fuel trim bank 1", "%", 1) { a -> a[0].u() * 100.0 / 128.0 - 100.0 },
        pid(0x0A, "Fuel pressure", "kPa", 1) { a -> a[0].u() * 3.0 },
        pid(0x0B, "Intake manifold pressure", "kPa", 1) { a -> a[0].u().toDouble() },
        pid(0x0C, "Engine speed", "rpm", 2) { a -> word(a) / 4.0 },
        pid(0x0D, "Vehicle speed", "km/h", 1) { a -> a[0].u().toDouble() },
        pid(0x0E, "Timing advance", "°", 1) { a -> a[0].u() / 2.0 - 64.0 },
        pid(0x0F, "Intake air temperature", "°C", 1) { a -> a[0].u() - 40.0 },
        pid(0x10, "Mass air flow", "g/s", 2) { a -> word(a) / 100.0 },
        pid(0x11, "Throttle position", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x14, "Oxygen sensor bank 1 sensor 1", "V", 2) { a -> a[0].u() * 0.005 },
        pid(0x1F, "Engine run time", "s", 2) { a -> word(a).toDouble() },
        pid(0x2F, "Fuel level", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x33, "Barometric pressure", "kPa", 1) { a -> a[0].u().toDouble() },
        pid(0x42, "Control module voltage", "V", 2) { a -> word(a) / 1000.0 },
        pid(0x46, "Ambient air temperature", "°C", 1) { a -> a[0].u() - 40.0 },
        pid(0x5C, "Engine oil temperature", "°C", 1) { a -> a[0].u() - 40.0 }
    ).associateBy(ObdPidDefinition::pid)

    fun decode(response: ElmResponse): List<ObdMeasurement> =
        response.hexPayloads().mapNotNull(::decodePayload)

    fun decodePayload(payload: ByteArray): ObdMeasurement? {
        val modeIndex = payload.indexOfFirst { it.u() == 0x41 }
        if (modeIndex < 0 || modeIndex + 1 >= payload.size) return null
        val pidValue = payload[modeIndex + 1].u()
        val definition = definitions[pidValue] ?: return null
        val start = modeIndex + 2
        if (payload.size < start + definition.bytesRequired) return null
        val data = payload.copyOfRange(start, start + definition.bytesRequired)
        return ObdMeasurement(
            pidValue,
            definition.name,
            definition.decode(data),
            definition.unit
        )
    }

    private fun pid(
        value: Int,
        name: String,
        unit: String,
        bytes: Int,
        decode: (ByteArray) -> Double
    ) = ObdPidDefinition(value, name, unit, bytes, decode)

    private fun word(bytes: ByteArray): Int = bytes[0].u() * 256 + bytes[1].u()
    private fun Byte.u(): Int = toInt() and 0xff
}
