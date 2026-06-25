package com.openicar.diagnostic.obd

class ObdSession(private val transport: ElmTransport) : AutoCloseable {
    private val queue = ElmCommandQueue(transport)
    private var initialized = false

    fun connect(): ElmAdapterInfo {
        transport.open()
        return ElmHandshake(queue).initialize().also { initialized = true }
    }

    fun readPid(pid: Int): List<ObdMeasurement> {
        require(pid in ObdPids.definitions) { "Unsupported PID 0x${pid.toString(16)}." }
        ensureInitialized()
        return ObdPids.decode(queue.execute("01${pid.toString(16).padStart(2, '0')}"))
    }

    fun readStoredDtcs(): List<DiagnosticTroubleCode> {
        ensureInitialized()
        return ObdDtcDecoder.decode(queue.execute("03"), DtcStatus.STORED)
    }

    fun readPendingDtcs(): List<DiagnosticTroubleCode> {
        ensureInitialized()
        return ObdDtcDecoder.decode(queue.execute("07"), DtcStatus.PENDING)
    }

    fun identifyVehicle(): VehicleIdentity? {
        ensureInitialized()
        val standard = VehicleIdentityDecoder.decodeMode09Vin(queue.execute("0902", 10_000))
        if (standard != null) return standard
        return runCatching { VagUdsProtocol(queue).readVin() }.getOrNull()
    }

    override fun close() = queue.close()

    private fun ensureInitialized() {
        check(initialized) { "OBD session is not initialized." }
    }
}
