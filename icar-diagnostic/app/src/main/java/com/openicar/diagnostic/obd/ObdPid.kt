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
    // Standard SAE J1979 Mode-01 PIDs. Formulas cross-checked against
    // walladanger/obdii (MIT) src/data/pid/01_*.js; a few (0x32, 0x5D) use the
    // SAE-correct signed/offset form rather than that repo's simplification.
    val definitions: Map<Int, ObdPidDefinition> = listOf(
        pid(0x04, "Calculated engine load", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x05, "Engine coolant temperature", "°C", 1) { a -> a[0].u() - 40.0 },
        pid(0x06, "Short-term fuel trim bank 1", "%", 1) { a -> a[0].u() * 100.0 / 128.0 - 100.0 },
        pid(0x07, "Long-term fuel trim bank 1", "%", 1) { a -> a[0].u() * 100.0 / 128.0 - 100.0 },
        pid(0x08, "Short-term fuel trim bank 2", "%", 1) { a -> a[0].u() * 100.0 / 128.0 - 100.0 },
        pid(0x09, "Long-term fuel trim bank 2", "%", 1) { a -> a[0].u() * 100.0 / 128.0 - 100.0 },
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
        pid(0x21, "Distance with MIL on", "km", 2) { a -> word(a).toDouble() },
        pid(0x22, "Fuel rail pressure (rel. to manifold)", "kPa", 2) { a -> word(a) * 0.079 },
        pid(0x23, "Fuel rail gauge pressure", "kPa", 2) { a -> word(a) * 10.0 },
        pid(0x2C, "Commanded EGR", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x2D, "EGR error", "%", 1) { a -> a[0].u() * 100.0 / 128.0 - 100.0 },
        pid(0x2E, "Commanded evaporative purge", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x2F, "Fuel level", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x30, "Warm-ups since codes cleared", "", 1) { a -> a[0].u().toDouble() },
        pid(0x31, "Distance since codes cleared", "km", 2) { a -> word(a).toDouble() },
        pid(0x32, "Evap system vapor pressure", "Pa", 2) { a -> signedWord(a) / 4.0 },
        pid(0x33, "Barometric pressure", "kPa", 1) { a -> a[0].u().toDouble() },
        pid(0x3C, "Catalyst temperature bank 1 sensor 1", "°C", 2) { a -> word(a) / 10.0 - 40.0 },
        pid(0x3D, "Catalyst temperature bank 2 sensor 1", "°C", 2) { a -> word(a) / 10.0 - 40.0 },
        pid(0x3E, "Catalyst temperature bank 1 sensor 2", "°C", 2) { a -> word(a) / 10.0 - 40.0 },
        pid(0x3F, "Catalyst temperature bank 2 sensor 2", "°C", 2) { a -> word(a) / 10.0 - 40.0 },
        pid(0x42, "Control module voltage", "V", 2) { a -> word(a) / 1000.0 },
        pid(0x43, "Absolute load value", "%", 2) { a -> word(a) * 100.0 / 255.0 },
        pid(0x44, "Fuel-air equivalence ratio", "", 2) { a -> word(a) / 32768.0 },
        pid(0x45, "Relative throttle position", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x46, "Ambient air temperature", "°C", 1) { a -> a[0].u() - 40.0 },
        pid(0x47, "Absolute throttle position B", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x48, "Absolute throttle position C", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x49, "Accelerator pedal position D", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x4A, "Accelerator pedal position E", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x4B, "Accelerator pedal position F", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x4C, "Commanded throttle actuator", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x4D, "Run time with MIL on", "min", 2) { a -> word(a).toDouble() },
        pid(0x4E, "Time since codes cleared", "min", 2) { a -> word(a).toDouble() },
        pid(0x52, "Ethanol fuel", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x53, "Absolute evap system vapor pressure", "kPa", 2) { a -> word(a) / 200.0 },
        pid(0x54, "Evap system vapor pressure (alt.)", "Pa", 2) { a -> word(a) - 32767.0 },
        pid(0x5A, "Relative accelerator pedal position", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x5B, "Hybrid battery pack remaining life", "%", 1) { a -> a[0].u() * 100.0 / 255.0 },
        pid(0x5C, "Engine oil temperature", "°C", 1) { a -> a[0].u() - 40.0 },
        pid(0x5D, "Fuel injection timing", "°", 2) { a -> word(a) / 128.0 - 210.0 },
        pid(0x5E, "Engine fuel rate", "L/h", 2) { a -> word(a) * 0.05 },
        pid(0x61, "Driver's demand engine torque", "%", 1) { a -> a[0].u() - 125.0 },
        pid(0x62, "Actual engine torque", "%", 1) { a -> a[0].u() - 125.0 },
        pid(0x63, "Engine reference torque", "Nm", 2) { a -> word(a).toDouble() }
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
    /** Two 16-bit bytes read as a signed two's-complement value (for signed PIDs like 0x32). */
    private fun signedWord(bytes: ByteArray): Int = word(bytes).let { if (it >= 0x8000) it - 0x10000 else it }
    private fun Byte.u(): Int = toInt() and 0xff
}
