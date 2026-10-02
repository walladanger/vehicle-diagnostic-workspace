package com.openicar.diagnostic.telemetry

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import kotlin.math.sqrt

data class TelemetrySample(
    val elapsedMillis: Long,
    val rpm: Double,
    val speed: Double,
    val coolant: Double,
    val voltage: Double,
    val throttle: Double,
    val engineLoad: Double,
    val maf: Double,
    val fuelTrim: Double,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val gpsSpeedMetersPerSecond: Double? = null,
    val bearingDegrees: Double? = null,
    val altitudeMeters: Double? = null,
    val gpsAccuracyMeters: Double? = null,
    // Extra PIDs the app already polls for the gauges but historically didn't record.
    // Capturing them adds no bus traffic. Default 0.0 so telemetry files written before
    // these existed still decode cleanly. `fuelTrim` above stays short-term for back-compat.
    val fuelTrimLongTerm: Double = 0.0,
    val intakeManifoldPressure: Double = 0.0,
    val timingAdvance: Double = 0.0,
    val intakeAirTemp: Double = 0.0,
    val oxygenSensor: Double = 0.0,
    val oilTemp: Double = 0.0,
    // Phone-sensor channels rather than OBD ones: the g-meter resolves these from the
    // accelerometer, so they are present even with no adapter attached. Null when the meter
    // was uncalibrated during the recording - a zero there would read as "flat and level",
    // which is a different claim from "we did not know".
    val gLongitudinal: Double? = null,
    val gLateral: Double? = null,
    val gVertical: Double? = null
)

data class TelemetrySession(
    val title: String,
    val recordedAt: String,
    val source: String,
    val samples: List<TelemetrySample>
)

data class MetricSummary(
    val minimum: Double,
    val maximum: Double,
    val average: Double,
    val standardDeviation: Double
)

data class TelemetryAnalytics(
    val durationMillis: Long,
    val sampleCount: Int,
    val sampleRateHz: Double,
    val rpm: MetricSummary,
    val speed: MetricSummary,
    val coolant: MetricSummary,
    val voltage: MetricSummary,
    val throttle: MetricSummary,
    val engineLoad: MetricSummary,
    val maf: MetricSummary,
    val fuelTrim: MetricSummary,
    val fuelTrimLongTerm: MetricSummary,
    val intakeManifoldPressure: MetricSummary,
    val timingAdvance: MetricSummary,
    val intakeAirTemp: MetricSummary,
    val oxygenSensor: MetricSummary,
    val oilTemp: MetricSummary,
    val eventNotes: List<String>
) {
    fun verboseText(): String = buildString {
        appendLine("SESSION OVERVIEW")
        appendLine("Duration: ${formatDuration(durationMillis)}")
        appendLine("Samples: $sampleCount")
        appendLine("Average sample rate: ${"%.2f".format(sampleRateHz)} Hz")
        appendLine()
        appendMetric("Engine speed", rpm, "rpm")
        appendMetric("Vehicle speed", speed, "km/h")
        appendMetric("Coolant temperature", coolant, "°C")
        appendMetric("Control-module voltage", voltage, "V")
        appendMetric("Throttle position", throttle, "%")
        appendMetric("Calculated engine load", engineLoad, "%")
        appendMetric("Mass air flow", maf, "g/s")
        appendMetric("Short-term fuel trim", fuelTrim, "%")
        appendMetric("Long-term fuel trim", fuelTrimLongTerm, "%")
        appendMetric("Intake manifold pressure", intakeManifoldPressure, "kPa")
        appendMetric("Timing advance", timingAdvance, "°")
        appendMetric("Intake air temperature", intakeAirTemp, "°C")
        appendMetric("Oxygen sensor", oxygenSensor, "V")
        appendMetric("Engine oil temperature", oilTemp, "°C")
        appendLine()
        appendLine("EVENT ANALYSIS")
        eventNotes.forEach { appendLine("• $it") }
    }

    private fun StringBuilder.appendMetric(name: String, value: MetricSummary, unit: String) {
        appendLine(name.uppercase())
        appendLine(
            "Min ${format(value.minimum)} $unit  ·  Avg ${format(value.average)} $unit  ·  " +
                "Max ${format(value.maximum)} $unit"
        )
        appendLine("Variation (σ): ${format(value.standardDeviation)} $unit")
        appendLine()
    }

    private fun format(value: Double): String = "%.2f".format(value)

    private fun formatDuration(millis: Long): String {
        val totalSeconds = millis / 1_000
        return "${totalSeconds / 60}m ${totalSeconds % 60}s"
    }
}

object TelemetrySessionCodec {
    fun encode(session: TelemetrySession): ByteArray {
        val root = JSONObject()
            .put("format", "open-vehicle-telemetry")
            .put("version", 1)
            .put("title", session.title)
            .put("recordedAt", session.recordedAt)
            .put("source", session.source)
        val samples = JSONArray()
        session.samples.forEach { sample ->
            samples.put(
                JSONObject()
                    .put("elapsedMillis", sample.elapsedMillis)
                    .put("rpm", sample.rpm)
                    .put("speed", sample.speed)
                    .put("coolant", sample.coolant)
                    .put("voltage", sample.voltage)
                    .put("throttle", sample.throttle)
                    .put("engineLoad", sample.engineLoad)
                    .put("maf", sample.maf)
                    .put("fuelTrim", sample.fuelTrim)
                    .put("fuelTrimLongTerm", sample.fuelTrimLongTerm)
                    .put("intakeManifoldPressure", sample.intakeManifoldPressure)
                    .put("timingAdvance", sample.timingAdvance)
                    .put("intakeAirTemp", sample.intakeAirTemp)
                    .put("oxygenSensor", sample.oxygenSensor)
                    .put("oilTemp", sample.oilTemp)
                    .putOptional("gLongitudinal", sample.gLongitudinal)
                    .putOptional("gLateral", sample.gLateral)
                    .putOptional("gVertical", sample.gVertical)
                    .putOptional("latitude", sample.latitude)
                    .putOptional("longitude", sample.longitude)
                    .putOptional("gpsSpeedMetersPerSecond", sample.gpsSpeedMetersPerSecond)
                    .putOptional("bearingDegrees", sample.bearingDegrees)
                    .putOptional("altitudeMeters", sample.altitudeMeters)
                    .putOptional("gpsAccuracyMeters", sample.gpsAccuracyMeters)
            )
        }
        root.put("samples", samples)
        return root.toString().toByteArray(Charsets.UTF_8)
    }

    fun decode(bytes: ByteArray): TelemetrySession {
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        require(root.optString("format") == "open-vehicle-telemetry") {
            "Unsupported telemetry file."
        }
        val samples = root.getJSONArray("samples")
        return TelemetrySession(
            title = root.optString("title", "Imported telemetry"),
            recordedAt = root.optString("recordedAt", Instant.EPOCH.toString()),
            source = root.optString("source", "import"),
            samples = List(samples.length()) { index ->
                val item = samples.getJSONObject(index)
                TelemetrySample(
                    item.getLong("elapsedMillis"),
                    item.getDouble("rpm"),
                    item.getDouble("speed"),
                    item.getDouble("coolant"),
                    item.getDouble("voltage"),
                    item.getDouble("throttle"),
                    item.getDouble("engineLoad"),
                    item.getDouble("maf"),
                    item.getDouble("fuelTrim"),
                    item.optNullableDouble("latitude"),
                    item.optNullableDouble("longitude"),
                    item.optNullableDouble("gpsSpeedMetersPerSecond"),
                    item.optNullableDouble("bearingDegrees"),
                    item.optNullableDouble("altitudeMeters"),
                    item.optNullableDouble("gpsAccuracyMeters"),
                    item.optDouble("fuelTrimLongTerm", 0.0),
                    item.optDouble("intakeManifoldPressure", 0.0),
                    item.optDouble("timingAdvance", 0.0),
                    item.optDouble("intakeAirTemp", 0.0),
                    item.optDouble("oxygenSensor", 0.0),
                    item.optDouble("oilTemp", 0.0),
                    item.optNullableDouble("gLongitudinal"),
                    item.optNullableDouble("gLateral"),
                    item.optNullableDouble("gVertical")
                )
            }
        )
    }

    fun encodeCsv(session: TelemetrySession): ByteArray = buildString {
        appendLine(
            "elapsed_ms,rpm,speed_kmh,coolant_c,voltage_v,throttle_pct," +
                "engine_load_pct,maf_gps,fuel_trim_short_pct,fuel_trim_long_pct," +
                "intake_manifold_kpa,timing_advance_deg,intake_air_temp_c,o2_v,oil_temp_c," +
                "g_longitudinal,g_lateral,g_vertical," +
                "latitude,longitude,gps_speed_mps,bearing_deg,altitude_m,gps_accuracy_m"
        )
        session.samples.forEach {
            appendLine(
                listOf(
                    it.elapsedMillis, it.rpm, it.speed, it.coolant, it.voltage,
                    it.throttle, it.engineLoad, it.maf, it.fuelTrim, it.fuelTrimLongTerm,
                    it.intakeManifoldPressure, it.timingAdvance, it.intakeAirTemp,
                    it.oxygenSensor, it.oilTemp,
                    it.gLongitudinal.orEmptyCsv(), it.gLateral.orEmptyCsv(),
                    it.gVertical.orEmptyCsv(),
                    it.latitude.orEmptyCsv(), it.longitude.orEmptyCsv(),
                    it.gpsSpeedMetersPerSecond.orEmptyCsv(), it.bearingDegrees.orEmptyCsv(),
                    it.altitudeMeters.orEmptyCsv(), it.gpsAccuracyMeters.orEmptyCsv()
                ).joinToString(",")
            )
        }
    }.toByteArray(Charsets.UTF_8)

    private fun JSONObject.putOptional(name: String, value: Double?): JSONObject =
        if (value == null) this else put(name, value)

    private fun JSONObject.optNullableDouble(name: String): Double? =
        if (has(name) && !isNull(name)) optDouble(name) else null

    private fun Double?.orEmptyCsv(): String = this?.toString().orEmpty()
}

object TelemetryAnalyzer {
    fun analyze(session: TelemetrySession): TelemetryAnalytics {
        require(session.samples.isNotEmpty()) { "Telemetry session contains no samples." }
        val duration = session.samples.last().elapsedMillis - session.samples.first().elapsedMillis
        val rate = if (duration > 0) {
            (session.samples.size - 1) * 1_000.0 / duration
        } else {
            0.0
        }
        val analytics = TelemetryAnalytics(
            durationMillis = duration.coerceAtLeast(0),
            sampleCount = session.samples.size,
            sampleRateHz = rate,
            rpm = summary(session.samples.map(TelemetrySample::rpm)),
            speed = summary(session.samples.map(TelemetrySample::speed)),
            coolant = summary(session.samples.map(TelemetrySample::coolant)),
            voltage = summary(session.samples.map(TelemetrySample::voltage)),
            throttle = summary(session.samples.map(TelemetrySample::throttle)),
            engineLoad = summary(session.samples.map(TelemetrySample::engineLoad)),
            maf = summary(session.samples.map(TelemetrySample::maf)),
            fuelTrim = summary(session.samples.map(TelemetrySample::fuelTrim)),
            fuelTrimLongTerm = summary(session.samples.map(TelemetrySample::fuelTrimLongTerm)),
            intakeManifoldPressure = summary(session.samples.map(TelemetrySample::intakeManifoldPressure)),
            timingAdvance = summary(session.samples.map(TelemetrySample::timingAdvance)),
            intakeAirTemp = summary(session.samples.map(TelemetrySample::intakeAirTemp)),
            oxygenSensor = summary(session.samples.map(TelemetrySample::oxygenSensor)),
            oilTemp = summary(session.samples.map(TelemetrySample::oilTemp)),
            eventNotes = eventNotes(session.samples)
        )
        return analytics
    }

    private fun summary(values: List<Double>): MetricSummary {
        val average = values.average()
        val variance = values.sumOf { (it - average) * (it - average) } / values.size
        return MetricSummary(
            values.minOrNull() ?: 0.0,
            values.maxOrNull() ?: 0.0,
            average,
            sqrt(variance)
        )
    }

    private fun eventNotes(samples: List<TelemetrySample>): List<String> {
        val notes = mutableListOf<String>()
        val lowVoltage = samples.count { it.voltage < 12.0 }
        val highCoolant = samples.count { it.coolant >= 105.0 }
        val highLoad = samples.count { it.engineLoad >= 85.0 }
        val trimExcursion = samples.count { kotlin.math.abs(it.fuelTrim) >= 10.0 }
        notes += if (lowVoltage == 0) {
            "Voltage remained above 12.0 V for the full session."
        } else {
            "$lowVoltage samples showed low system voltage below 12.0 V."
        }
        notes += if (highCoolant == 0) {
            "No coolant-temperature samples exceeded 105 °C."
        } else {
            "$highCoolant samples reached the high-temperature threshold."
        }
        notes += if (highLoad == 0) {
            "Engine load stayed below the 85% high-load threshold."
        } else {
            "$highLoad samples recorded high engine load."
        }
        notes += if (trimExcursion == 0) {
            "Fuel trim stayed within ±10%, indicating a balanced simulated mixture."
        } else {
            "$trimExcursion samples exceeded the ±10% fuel-trim threshold."
        }
        return notes
    }
}
