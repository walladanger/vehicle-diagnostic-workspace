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

object ObdConnectionManager {
    private val lock = ReentrantLock(true)
    private var session: ObdSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val pidFailures = mutableMapOf<Int, Int>()
    private val pidSkipUntil = mutableMapOf<Int, Long>()
    var endpoint: String? = null
        private set
    var adapterName: String? = null
        private set
    var vehicleIdentity: VehicleIdentity? = null
        private set

    val isConnected: Boolean get() = session != null

    fun attach(
        activeSession: ObdSession,
        activeEndpoint: String,
        activeAdapterName: String,
        identity: VehicleIdentity?,
        context: Context? = null,
        config: ObdConnectionConfig = ObdConnectionConfig.default()
    ) = lock.withLock {
        session?.takeUnless { it === activeSession }?.close()
        releaseWakeLock()
        dropReason = null
        noDataReconnectThreshold = config.advanced.noDataReconnectThreshold.coerceIn(5, 500)
        consecutiveNoData = 0
        session = activeSession
        endpoint = activeEndpoint
        adapterName = activeAdapterName
        vehicleIdentity = identity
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
                    consecutiveNoData = 0
                    next = next.withValue(metric, measurement.value)
                }
                failure != null -> {
                    markPidFailure(pid, now)
                    if (looksLikeTransportDrop(failure)) {
                        transportFailures += 1
                        if (transportFailures >= TRANSPORT_FAIL_BAILOUT) {
                            // Tear down so the dashboard sees a clean disconnect instead of 15
                            // back-to-back exceptions hammering a dead socket.
                            disconnectInternal(
                                "The adapter connection dropped. Reconnect when the ignition is on and the OBD-II port is seated."
                            )
                            return previous
                        }
                    }
                }
                else -> {
                    // measurement == null means the PID returned a NO_DATA / empty payload
                    // rather than an exception. Track how many of these we're stacking up so
                    // the app can auto-reconnect after a real bus timeout burst (Car Scanner
                    // uses the same pattern at threshold 40).
                    markPidFailure(pid, now)
                    consecutiveNoData += 1
                    if (consecutiveNoData >= noDataReconnectThreshold) {
                        disconnectInternal(
                            "The car stopped responding to OBD requests. Turn the ignition off and on, then reconnect."
                        )
                        consecutiveNoData = 0
                        return previous
                    }
                }
            }
        }
        runCatching { active.runKeepAlive() }
        next
    }

    @Volatile private var consecutiveNoData = 0
    @Volatile private var noDataReconnectThreshold = 40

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
        dropReason = reason
        session?.close()
        releaseWakeLock()
        session = null
        endpoint = null
        adapterName = null
        vehicleIdentity = null
        pidFailures.clear()
        pidSkipUntil.clear()
    }

    fun executeRaw(command: String, timeoutMillis: Long = 5_000): ElmResponse = lock.withLock {
        val active = session ?: throw ElmTransportException("No OBD adapter is connected.")
        active.executeRaw(command, timeoutMillis)
    }

    fun readTroubleCodes(): List<DiagnosticTroubleCode> = lock.withLock {
        val active = session ?: throw ElmTransportException("No OBD adapter is connected.")
        active.readStoredDtcs() + active.readPendingDtcs()
    }

    fun clearTroubleCodes(): ElmResponse = lock.withLock {
        val active = session ?: throw ElmTransportException("No OBD adapter is connected.")
        active.clearTroubleCodes()
    }

    fun disconnect() = lock.withLock {
        dropReason = null
        session?.close()
        releaseWakeLock()
        session = null
        endpoint = null
        adapterName = null
        vehicleIdentity = null
        pidFailures.clear()
        pidSkipUntil.clear()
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

    private const val LIVE_PID_TIMEOUT_MS = 1_200L
    private const val PID_FAILURES_BEFORE_SKIP = 2
    private const val PID_SKIP_MILLIS = 30_000L
    private const val TRANSPORT_FAIL_BAILOUT = 3
}
