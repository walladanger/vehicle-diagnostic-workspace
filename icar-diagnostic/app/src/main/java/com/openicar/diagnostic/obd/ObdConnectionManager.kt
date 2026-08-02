package com.openicar.diagnostic.obd

import android.content.Context
import android.os.PowerManager
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class LiveObdData(
    val rpm: Double = 0.0,
    val speed: Double = 0.0,
    val coolantTemp: Double = 0.0,
    val throttlePosition: Double = 0.0,
    val fuelTrimShortTerm: Double = 0.0,
    val fuelTrimLongTerm: Double = 0.0,
    val intakeManifoldPressure: Double = 0.0,
    val airflowRate: Double = 0.0,
    val engineLoad: Double = 0.0,
    val batteryVoltage: Double = 0.0,
    val oxygenSensor: Double = 0.0,
    val timingAdvance: Double = 0.0,
    val intakeAirTemp: Double = 0.0,
    val oilTemp: Double = 0.0
) {
    fun value(metric: LiveMetric): Double = when (metric) {
        LiveMetric.RPM -> rpm
        LiveMetric.SPEED -> speed
        LiveMetric.COOLANT -> coolantTemp
        LiveMetric.THROTTLE -> throttlePosition
        LiveMetric.SHORT_TRIM -> fuelTrimShortTerm
        LiveMetric.LONG_TRIM -> fuelTrimLongTerm
        LiveMetric.MANIFOLD_PRESSURE -> intakeManifoldPressure
        LiveMetric.AIRFLOW -> airflowRate
        LiveMetric.ENGINE_LOAD -> engineLoad
        LiveMetric.BATTERY -> batteryVoltage
        LiveMetric.OXYGEN_SENSOR -> oxygenSensor
        LiveMetric.TIMING_ADVANCE -> timingAdvance
        LiveMetric.INTAKE_AIR_TEMP -> intakeAirTemp
        LiveMetric.OIL_TEMP -> oilTemp
    }
}

enum class LiveMetric(
    val label: String,
    val unit: String,
    val minimum: Double,
    val maximum: Double,
    val warning: Double? = null,
    val critical: Double? = null,
    val decimals: Int = 0
) {
    RPM("Engine RPM", "RPM", 0.0, 7000.0, 5500.0, 6500.0),
    SPEED("Vehicle Speed", "km/h", 0.0, 250.0, 200.0),
    ENGINE_LOAD("Engine Load", "%", 0.0, 100.0, 80.0, 95.0),
    SHORT_TRIM("Short Fuel Trim", "%", -25.0, 25.0, 15.0, 20.0, 1),
    LONG_TRIM("Long Fuel Trim", "%", -25.0, 25.0, 15.0, 20.0, 1),
    TIMING_ADVANCE("Timing Advance", "deg", -15.0, 45.0, decimals = 1),
    COOLANT("Coolant Temperature", "C", 0.0, 120.0, 100.0, 110.0),
    THROTTLE("Throttle Position", "%", 0.0, 100.0),
    BATTERY("Battery Voltage", "V", 10.0, 16.0, 14.5, decimals = 1),
    OXYGEN_SENSOR("Oxygen Sensor B1 S1", "V", 0.0, 1.0, decimals = 2),
    MANIFOLD_PRESSURE("Manifold Pressure", "kPa", 0.0, 255.0),
    AIRFLOW("Air Flow Rate", "g/s", 0.0, 50.0, decimals = 1),
    INTAKE_AIR_TEMP("Intake Air Temperature", "C", -20.0, 80.0, 60.0),
    OIL_TEMP("Engine Oil Temperature", "C", 50.0, 160.0, 140.0, 155.0)
}

/**
 * The honest answer to "are we REALLY connected?". A socket can be open while
 * the car says nothing (ignition off, bus asleep), so LIVE is only reported
 * when an actual PID value arrived within the last few seconds — everything
 * else is exactly what it claims to be.
 */
enum class ObdDataFlow {
    /** No adapter session at all. */
    OFFLINE,
    /** The link dropped and is being rebuilt in the background. */
    RECONNECTING,
    /** Adapter linked, but the vehicle has not answered recently. */
    SILENT,
    /** Real vehicle data arrived within the freshness window. */
    LIVE
}

object ObdConnectionManager {
    private val lock = ReentrantLock(true)
    private var session: ObdSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var appContext: Context? = null
    private val pidFailures = mutableMapOf<Int, Int>()
    private val pidSkipUntil = mutableMapOf<Int, Long>()
    var endpoint: String? = null
        private set
    var adapterName: String? = null
        private set
    var vehicleIdentity: VehicleIdentity? = null
        private set
    @Volatile var vehicleInfo: VehicleInfo? = null
        private set

    val isConnected: Boolean get() = session != null

    /** Wall-clock time of the last REAL vehicle value (any decoded PID). 0 = never. */
    @Volatile var lastLiveDataAt: Long = 0L
        private set

    /** Milliseconds since the last real vehicle value, or null if none arrived yet. */
    val millisSinceLiveData: Long?
        get() = lastLiveDataAt.takeIf { it > 0L }?.let { System.currentTimeMillis() - it }

    /** See [ObdDataFlow] — only LIVE means verified, recent vehicle data. */
    val dataFlow: ObdDataFlow
        get() = when {
            reconnecting -> ObdDataFlow.RECONNECTING
            session == null -> ObdDataFlow.OFFLINE
            (millisSinceLiveData ?: Long.MAX_VALUE) <= LIVE_DATA_FRESH_MS -> ObdDataFlow.LIVE
            else -> ObdDataFlow.SILENT
        }

    /** Store the full vehicle-info read taken right after connecting. */
    fun recordVehicleInfo(info: VehicleInfo) = lock.withLock { vehicleInfo = info }

    /**
     * Re-read whatever vehicle identification is still missing on the live session:
     * the VIN (Mode 09 / UDS fallback) and the full vehicle-info block (odometer,
     * fuel type, ECU, calibration, CVN). Cars that were slow to wake at connect
     * time often answer these on a later attempt. Returns true if anything new
     * was learned.
     */
    fun refreshVehicleIdentity(): Boolean = lock.withLock {
        val active = session ?: return false
        var learned = false
        if (vehicleIdentity == null) {
            runCatching { active.identifyVehicle() }.getOrNull()?.let {
                vehicleIdentity = it
                learned = true
            }
        }
        val currentInfo = vehicleInfo
        if (currentInfo == null || currentInfo.vin.isNullOrBlank()) {
            runCatching { active.readVehicleInfo(vehicleIdentity?.vin) }.getOrNull()
                ?.takeUnless { it.isEmpty() }
                ?.let { fresh ->
                    // Keep any fields the earlier read already had.
                    vehicleInfo = VehicleInfo(
                        vin = fresh.vin ?: currentInfo?.vin,
                        odometerKm = fresh.odometerKm ?: currentInfo?.odometerKm,
                        fuelType = fresh.fuelType ?: currentInfo?.fuelType,
                        ecuName = fresh.ecuName ?: currentInfo?.ecuName,
                        calibrationId = fresh.calibrationId ?: currentInfo?.calibrationId,
                        cvn = fresh.cvn ?: currentInfo?.cvn
                    )
                    learned = true
                }
        }
        learned
    }

    data class ConnectionResult(
        val endpoint: String,
        val adapterIdentity: String,
        val identity: VehicleIdentity?
    )

    /** Set on attach: rebuilds a fresh connected session for auto-reconnect (or null). */
    @Volatile private var reconnector: (() -> ObdSession?)? = null
    @Volatile private var stopReconnect = false

    /** True while the live link dropped and the app is silently reopening it. */
    @Volatile var reconnecting = false
        private set

    fun attach(
        activeSession: ObdSession,
        activeEndpoint: String,
        activeAdapterName: String,
        identity: VehicleIdentity?,
        context: Context? = null,
        config: ObdConnectionConfig = ObdConnectionConfig.default(),
        reconnect: (() -> ObdSession?)? = null
    ) = lock.withLock {
        session?.takeUnless { it === activeSession }?.close()
        releaseWakeLock()
        dropReason = null
        reconnector = reconnect
        stopReconnect = false
        reconnecting = false
        appContext = context?.applicationContext ?: appContext
        session = activeSession
        endpoint = activeEndpoint
        adapterName = activeAdapterName
        vehicleIdentity = identity
        vehicleInfo = null
        if (config.requestSleepLock && context != null) {
            val powerManager = context.applicationContext
                .getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "OpenVehicleDiagnostic:ObdConnection"
            ).apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        pidFailures.clear()
        pidSkipUntil.clear()
        lastLiveDataAt = 0L
    }

    fun poll(previous: LiveObdData = LiveObdData()): LiveObdData = lock.withLock {
        val active = session ?: return previous
        var next = previous
        val now = System.currentTimeMillis()
        var transportFailures = 0
        for ((pid, metric) in POLL_METRICS) {
            if ((pidSkipUntil[pid] ?: 0L) > now) continue
            val result = runCatching { active.readPid(pid, LIVE_PID_TIMEOUT_MS).firstOrNull() }
            val measurement = result.getOrNull()
            val failure = result.exceptionOrNull()
            when {
                measurement != null -> {
                    pidFailures.remove(pid)
                    pidSkipUntil.remove(pid)
                    // The ONLY place "we're really getting data" is declared: a PID that
                    // decoded to a value. dataFlow == LIVE hangs off this timestamp.
                    lastLiveDataAt = System.currentTimeMillis()
                    next = next.withValue(metric, measurement.value)
                }
                failure != null -> {
                    markPidFailure(pid, now)
                    if (looksLikeTransportDrop(failure)) {
                        transportFailures += 1
                        if (transportFailures >= TRANSPORT_FAIL_BAILOUT) {
                            // The socket itself died. Don't end the session - hand off to
                            // auto-reconnect (or, without a reconnector, fall back to dropping).
                            beginReconnectOrDrop()
                            return previous
                        }
                    }
                }
                else -> {
                    // NO DATA / empty payload for THIS pid. Many cars simply do not support
                    // every PID (this VW omits 0B/14/5C), so a NO DATA here is NOT a dropped
                    // connection - it just means "this sensor isn't available". Skip such a
                    // PID for a long window so it stops adding traffic and noise.
                    markPidFailure(pid, now)
                }
            }
        }

        // Silence is NOT a disconnect. If the ECU goes quiet (key off, bus asleep) the
        // session stays open and keeps showing the last values. Only a genuine transport
        // failure (above) triggers auto-reconnect, and only the user's Disconnect ends it.
        next
    }

    /**
     * The live socket died. If a reconnector was supplied on attach, keep the session
     * "reconnecting" and retry rebuilding the adapter in the background until it succeeds
     * or the user disconnects. Without a reconnector, fall back to the old drop behavior.
     */
    private fun beginReconnectOrDrop() {
        val factory = reconnector
        if (factory == null) {
            disconnectInternal(
                "The adapter connection dropped. Reconnect when the ignition is on and the OBD-II port is seated."
            )
            return
        }
        if (reconnecting) return
        reconnecting = true
        dropReason = null
        runCatching { session?.close() }
        session = null
        pidFailures.clear()
        pidSkipUntil.clear()
        Thread {
            var attempt = 0
            while (!stopReconnect) {
                attempt += 1
                val rebuilt = runCatching { factory() }.getOrNull()
                if (rebuilt != null) {
                    lock.withLock {
                        if (stopReconnect) {
                            runCatching { rebuilt.close() }
                        } else {
                            session = rebuilt
                            reconnecting = false
                        }
                    }
                    if (!reconnecting) return@Thread
                }
                if (stopReconnect) break
                Thread.sleep((RECONNECT_BACKOFF_MS * attempt).coerceAtMost(RECONNECT_BACKOFF_MAX_MS))
            }
            reconnecting = false
        }.start()
    }

    val connectionDropped: Boolean
        get() = lock.withLock { lastDropReason != null }

    val lastDropReason: String?
        get() = dropReason

    @Volatile private var dropReason: String? = null

    private fun looksLikeTransportDrop(error: Throwable): Boolean {
        val message = error.message?.lowercase().orEmpty()
        return "link dropped" in message ||
            "remote closed" in message ||
            "command failed" in message ||
            "socket" in message ||
            "broken pipe" in message ||
            "closed" in message
    }

    private fun disconnectInternal(reason: String) {
        stopReconnect = true
        reconnecting = false
        reconnector = null
        dropReason = reason
        session?.close()
        releaseWakeLock()
        session = null
        endpoint = null
        adapterName = null
        vehicleIdentity = null
        vehicleInfo = null
        pidFailures.clear()
        pidSkipUntil.clear()
        lastLiveDataAt = 0L
    }

    fun executeRaw(command: String, timeoutMillis: Long = 5_000): ElmResponse = lock.withLock {
        val active = session ?: throw ElmTransportException("No OBD adapter is connected.")
        active.executeRaw(command, timeoutMillis)
    }

    /**
     * Every fault code the powertrain ECU will report: stored (03), pending (07) and
     * permanent (0A). Permanent codes matter most after a clear — they survive it — so they
     * are read here rather than only during a full module scan.
     */
    fun readTroubleCodes(): List<DiagnosticTroubleCode> = lock.withLock {
        val active = session ?: throw ElmTransportException("No OBD adapter is connected.")
        mergeDtcsByCode(
            active.readStoredDtcs(),
            active.readPendingDtcs(),
            runCatching { active.readPermanentDtcs() }.getOrDefault(emptyList())
        )
    }

    data class ModuleScanResult(
        val target: EcuTarget,
        val codes: List<DiagnosticTroubleCode>,
        val error: String?
    )

    /**
     * Scan a chosen set of ECUs for trouble codes, one module at a time. Per-module errors
     * are captured (not thrown) so one unresponsive module doesn't abort the whole scan.
     * [onProgress] fires (off the UI thread) as each module starts.
     */
    fun scanModules(
        targets: List<EcuTarget>,
        onProgress: ((EcuTarget) -> Unit)? = null
    ): List<ModuleScanResult> = lock.withLock {
        val active = session ?: throw ElmTransportException("No OBD adapter is connected.")
        val results = targets.map { target ->
            onProgress?.invoke(target)
            val outcome = runCatching { active.readModuleDtcs(target) }
            ModuleScanResult(target, outcome.getOrDefault(emptyList()), outcome.exceptionOrNull()?.message)
        }
        runCatching { active.finishModuleScan() }
        results
    }

    /**
     * Probe a list of modules and return only those that actually respond, so the scan
     * UI can pre-select just the reachable ones. Best-effort; per-module failures are
     * treated as "not reachable" rather than thrown.
     */
    fun probeModules(targets: List<EcuTarget>): Set<EcuTarget> = lock.withLock {
        val active = session ?: return emptySet()
        val reachable = targets.filter { runCatching { active.probeModule(it) }.getOrDefault(false) }.toSet()
        runCatching { active.finishModuleScan() }
        reachable
    }

    fun clearTroubleCodes(): ElmResponse = lock.withLock {
        val active = session ?: throw ElmTransportException("No OBD adapter is connected.")
        active.clearTroubleCodes()
    }

    /** Read the emissions readiness monitors (Mode 01 PID 01), or null if unsupported. */
    fun readReadiness(): ReadinessReport? = lock.withLock {
        val active = session ?: throw ElmTransportException("No OBD adapter is connected.")
        active.readReadiness()
    }

    /** Read the freeze-frame snapshot (Mode 02) captured when a code set. */
    fun readFreezeFrame(): FreezeFrame = lock.withLock {
        val active = session ?: throw ElmTransportException("No OBD adapter is connected.")
        active.readFreezeFrame()
    }

    fun disconnect() = lock.withLock {
        // User-initiated: stop any reconnect loop and tear everything down for good.
        stopReconnect = true
        reconnecting = false
        reconnector = null
        dropReason = null
        session?.close()
        releaseWakeLock()
        session = null
        endpoint = null
        adapterName = null
        vehicleIdentity = null
        vehicleInfo = null
        pidFailures.clear()
        pidSkipUntil.clear()
        lastLiveDataAt = 0L
    }

    fun clearDropReason() = lock.withLock { dropReason = null }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun markPidFailure(pid: Int, now: Long) {
        val failures = (pidFailures[pid] ?: 0) + 1
        pidFailures[pid] = failures
        if (failures >= PID_FAILURES_BEFORE_SKIP) {
            pidSkipUntil[pid] = now + PID_SKIP_MILLIS
        }
    }

    private fun LiveObdData.withValue(metric: LiveMetric, value: Double): LiveObdData = when (metric) {
        LiveMetric.RPM -> copy(rpm = value)
        LiveMetric.SPEED -> copy(speed = value)
        LiveMetric.COOLANT -> copy(coolantTemp = value)
        LiveMetric.THROTTLE -> copy(throttlePosition = value)
        LiveMetric.SHORT_TRIM -> copy(fuelTrimShortTerm = value)
        LiveMetric.LONG_TRIM -> copy(fuelTrimLongTerm = value)
        LiveMetric.MANIFOLD_PRESSURE -> copy(intakeManifoldPressure = value)
        LiveMetric.AIRFLOW -> copy(airflowRate = value)
        LiveMetric.ENGINE_LOAD -> copy(engineLoad = value)
        LiveMetric.BATTERY -> copy(batteryVoltage = value)
        LiveMetric.OXYGEN_SENSOR -> copy(oxygenSensor = value)
        LiveMetric.TIMING_ADVANCE -> copy(timingAdvance = value)
        LiveMetric.INTAKE_AIR_TEMP -> copy(intakeAirTemp = value)
        LiveMetric.OIL_TEMP -> copy(oilTemp = value)
    }

    private val POLL_METRICS = listOf(
        0x0C to LiveMetric.RPM,
        0x0D to LiveMetric.SPEED,
        0x05 to LiveMetric.COOLANT,
        0x11 to LiveMetric.THROTTLE,
        0x04 to LiveMetric.ENGINE_LOAD,
        0x06 to LiveMetric.SHORT_TRIM,
        0x07 to LiveMetric.LONG_TRIM,
        0x0B to LiveMetric.MANIFOLD_PRESSURE,
        0x10 to LiveMetric.AIRFLOW,
        0x0E to LiveMetric.TIMING_ADVANCE,
        0x0F to LiveMetric.INTAKE_AIR_TEMP,
        0x14 to LiveMetric.OXYGEN_SENSOR,
        0x42 to LiveMetric.BATTERY,
        0x5C to LiveMetric.OIL_TEMP
    )

    // How recent a decoded PID must be for dataFlow to report LIVE. Slightly more
    // than the slowest poll interval (1 s) plus one failed round so a single
    // hiccup doesn't flicker the indicator.
    private const val LIVE_DATA_FRESH_MS = 5_000L
    private const val LIVE_PID_TIMEOUT_MS = 1_200L
    private const val PID_FAILURES_BEFORE_SKIP = 2
    // Unsupported PIDs (car doesn't have that sensor) shouldn't be retried often - a long
    // skip keeps them from adding pointless traffic that can choke cheap clones.
    private const val PID_SKIP_MILLIS = 120_000L
    private const val TRANSPORT_FAIL_BAILOUT = 3
    // Auto-reconnect backoff: grows per attempt so a truly-gone adapter doesn't hammer the
    // radio, but reconnects quickly when the link returns. Never gives up on its own.
    private const val RECONNECT_BACKOFF_MS = 1_500L
    private const val RECONNECT_BACKOFF_MAX_MS = 8_000L
}
