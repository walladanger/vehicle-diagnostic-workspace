package com.openicar.diagnostic.obd

class ObdSession(
    private val transport: ElmTransport,
    private val config: ObdConnectionConfig = ObdConnectionConfig.default()
) : AutoCloseable {
    private val queue = ElmCommandQueue(transport)
    private var initialized = false
    private var lastKeepAliveAt = 0L

    fun connect(onPhase: (ElmHandshakePhase) -> Unit = {}): ElmAdapterInfo {
        // Retry the entire connect + handshake before giving up. Cheap ELM327 clones
        // frequently fail their first RFCOMM connect or first ATZ even when the second
        // or third attempt succeeds cleanly - Car Scanner defaults to three attempts.
        val attempts = config.advanced.connectAttempts.coerceIn(1, 10)
        val checkTimeoutMillis = config.advanced.ioTimeoutSeconds.coerceIn(5, 60) * 1_000L
        var lastFailure: Throwable? = null
        for (attempt in 1..attempts) {
            val result = runCatching {
                onPhase(ElmHandshakePhase.PAIR)
                transport.open()
                ElmHandshake(queue, config.ecu, checkTimeoutMillis, onPhase).initialize()
            }
            val info = result.getOrNull()
            if (info != null) {
                initialized = true
                runKeepAlive(force = true)
                return info
            }
            lastFailure = result.exceptionOrNull()
            initialized = false
            runCatching { transport.close() }
            if (attempt < attempts) {
                Thread.sleep(CONNECT_RETRY_SETTLE_MS)
            }
        }
        throw lastFailure ?: ElmTransportException(
            "Adapter did not answer after $attempts attempts."
        )
    }

    fun readPid(pid: Int, timeoutMillis: Long = 5_000): List<ObdMeasurement> {
        require(pid in ObdPids.definitions) { "Unsupported PID 0x${pid.toString(16)}." }
        ensureInitialized()
        if (!config.ecu.useObd2Pids) return emptyList()
        return ObdPids.decode(
            queue.execute("${config.ecu.obdMode01Prefix}${pid.toString(16).padStart(2, '0')}", timeoutMillis)
        )
    }

    fun readStoredDtcs(): List<DiagnosticTroubleCode> {
        ensureInitialized()
        return ObdDtcDecoder.decode(queue.execute("03"), DtcStatus.STORED)
    }

    /** Emissions readiness monitors (Mode 01 PID 01) — the "will it pass a smog test?" snapshot. */
    fun readReadiness(): ReadinessReport? {
        ensureInitialized()
        return ObdReadiness.decode(queue.execute("${config.ecu.obdMode01Prefix}01", 5_000))
    }

    fun readPendingDtcs(): List<DiagnosticTroubleCode> {
        ensureInitialized()
        return ObdDtcDecoder.decode(queue.execute("07"), DtcStatus.PENDING)
    }

    /** Permanent codes (Mode 0A): confirmed faults the user cannot clear — they only
     *  clear once the car re-runs and passes the related monitor. */
    fun readPermanentDtcs(): List<DiagnosticTroubleCode> {
        ensureInitialized()
        return ObdDtcDecoder.decode(queue.execute("0A"), DtcStatus.PERMANENT)
    }

    /**
     * Freeze frame (Mode 02, frame 0): the sensor snapshot captured when a code set. Reads the
     * trigger DTC (PID 02) plus a standard set of live values. Every read is best-effort — any
     * PID the car doesn't store in its freeze frame is simply omitted.
     */
    fun readFreezeFrame(): FreezeFrame {
        ensureInitialized()
        val trigger = runCatching {
            FreezeFrameDecoder.decodeTriggerCode(queue.execute("020200", 5_000))
        }.getOrNull()
        val values = FreezeFrameDecoder.STANDARD_PIDS.mapNotNull { pid ->
            val command = "02${pid.toString(16).padStart(2, '0')}00"
            runCatching { FreezeFrameDecoder.decodeValue(queue.execute(command, 5_000), pid) }.getOrNull()
        }
        return FreezeFrame(trigger, values)
    }

    /**
     * Read trouble codes from ONE specific ECU by pointing the adapter's CAN headers at it.
     * Powertrain ECUs (7E0-7E7) answer standard OBD mode 03/07; other modules (ABS, airbag,
     * cluster …) answer UDS service 19 02. Call [finishModuleScan] once after a set of scans.
     */
    fun readModuleDtcs(target: EcuTarget): List<DiagnosticTroubleCode> {
        ensureInitialized()
        runCatching { queue.execute("ATSP6") }
        runCatching { queue.execute("ATH1") }
        runCatching { queue.execute("ATSH${target.requestId.toString(16).padStart(3, '0').uppercase()}") }
        runCatching { queue.execute("ATCRA${target.responseId.toString(16).padStart(3, '0').uppercase()}") }
        return if (target.requestId in 0x7E0..0x7E7) {
            mergeDtcsByCode(
                ObdDtcDecoder.decode(queue.execute("03"), DtcStatus.STORED),
                ObdDtcDecoder.decode(queue.execute("07"), DtcStatus.PENDING),
                ObdDtcDecoder.decode(queue.execute("0A"), DtcStatus.PERMANENT)
            )
        } else {
            UdsDtcDecoder.decode(queue.execute("1902FF", 10_000))
        }
    }

    /**
     * Best-effort presence check for one module: point the adapter's CAN headers at it
     * and send a benign query (Mode 01 supported-PIDs for powertrain, UDS extended-session
     * for other modules). Returns true only if the module actually answered — used to
     * pre-select only the modules this car+adapter can really reach.
     */
    fun probeModule(target: EcuTarget, timeoutMillis: Long = 900): Boolean {
        ensureInitialized()
        runCatching { queue.execute("ATSP6") }
        runCatching { queue.execute("ATH1") }
        runCatching { queue.execute("ATSH${target.requestId.toString(16).padStart(3, '0').uppercase()}") }
        runCatching { queue.execute("ATCRA${target.responseId.toString(16).padStart(3, '0').uppercase()}") }
        val command = if (target.requestId in 0x7E0..0x7E7) "0100" else "1003"
        val response = runCatching { queue.execute(command, timeoutMillis) }.getOrNull() ?: return false
        return response.error == null && response.hexPayloads().any { it.isNotEmpty() }
    }

    /**
     * Read everything about the car the app can get over standard OBD-II: VIN (Mode 09),
     * odometer (Mode 01 PID A6, newer cars only), fuel type, ECU name, calibration ID and
     * CVN. Every field is best-effort - anything the car doesn't answer is left null.
     */
    fun readVehicleInfo(knownVin: String? = null): VehicleInfo {
        ensureInitialized()
        val vin = knownVin?.takeIf { it.isNotBlank() }
            ?: runCatching { VehicleIdentityDecoder.decodeMode09Vin(queue.execute("0902", 10_000))?.vin }.getOrNull()
        val odometer = runCatching { VehicleInfoDecoder.odometerKm(queue.execute("01A6", 5_000)) }.getOrNull()
        val fuel = runCatching { VehicleInfoDecoder.fuelType(queue.execute("0151", 5_000)) }.getOrNull()
        val ecuName = runCatching { VehicleInfoDecoder.ascii(queue.execute("090A", 8_000), 0x0A) }.getOrNull()
        val calibration = runCatching { VehicleInfoDecoder.ascii(queue.execute("0904", 8_000), 0x04) }.getOrNull()
        val cvn = runCatching { VehicleInfoDecoder.hex(queue.execute("0906", 8_000), 0x06) }.getOrNull()
        return VehicleInfo(vin, odometer, fuel, ecuName, calibration, cvn)
    }

    /** Release the per-ECU receive filter so ordinary live polling works again. */
    fun finishModuleScan() {
        runCatching { queue.execute("ATAR") }
        runCatching { queue.execute("ATSH7DF") }
    }

    fun clearTroubleCodes(): ElmResponse {
        ensureInitialized()
        return queue.execute("04", 10_000)
    }

    fun executeRaw(command: String, timeoutMillis: Long = 5_000): ElmResponse {
        ensureInitialized()
        val normalized = command.trim().uppercase()
        require(normalized.isNotBlank()) { "Command is required." }
        return queue.execute(normalized, timeoutMillis)
    }

    fun identifyVehicle(): VehicleIdentity? {
        ensureInitialized()
        if (!config.ecu.requestEcuInformation) return null
        val standard = VehicleIdentityDecoder.decodeMode09Vin(queue.execute("0902", 10_000))
        if (standard != null) return standard
        return runCatching { VagUdsProtocol(queue).readVin() }.getOrNull()
    }

    fun runKeepAlive(force: Boolean = false) {
        ensureInitialized()
        val now = System.currentTimeMillis()
        if (!force && now - lastKeepAliveAt < KEEP_ALIVE_INTERVAL_MS) return
        val command = config.ecu.keepAliveCommand.trim().uppercase()
        if (command.isNotBlank()) {
            runCatching { queue.execute(command, 2_000) }
            lastKeepAliveAt = now
        }
    }

    /**
     * Definitive liveness probe: sends the keep-alive command (default 0100) and reports
     * whether the ECU answered with a real positive data frame. This is the single source
     * of truth for "is the connection still alive" - individual unsupported PIDs returning
     * NO DATA must never be treated as a dropped connection while 0100 still answers.
     * Returns true on a positive reply, false on NO DATA / error / transport exception.
     */
    fun checkAlive(): Boolean {
        ensureInitialized()
        val command = config.ecu.keepAliveCommand.trim().uppercase().ifBlank { "0100" }
        lastKeepAliveAt = System.currentTimeMillis()
        val response = runCatching { queue.execute(command, KEEP_ALIVE_TIMEOUT_MS) }.getOrNull()
            ?: return false
        if (response.error != null) return false
        return response.lines.any { line ->
            val compact = line.filter { it.digitToIntOrNull(16) != null }
            compact.length >= 4 && !compact.startsWith("7F", ignoreCase = true)
        }
    }

    override fun close() = queue.close()

    private fun ensureInitialized() {
        check(initialized) { "OBD session is not initialized." }
    }

    companion object {
        private const val KEEP_ALIVE_INTERVAL_MS = 10_000L
        private const val KEEP_ALIVE_TIMEOUT_MS = 3_000L
        private const val CONNECT_RETRY_SETTLE_MS = 1_200L
    }
}
