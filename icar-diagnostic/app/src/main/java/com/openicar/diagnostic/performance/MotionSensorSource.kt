package com.openicar.diagnostic.performance

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * The thin Android layer over [GForceMeter]: subscribes to the accelerometer and pushes each
 * sample through the meter. All the maths lives in the meter so it stays testable; everything
 * here is lifecycle and `SensorManager` plumbing.
 *
 * This is the app's first use of a phone sensor — every other reading comes off the OBD
 * adapter — so note that it costs nothing on the bus and works with no adapter connected at
 * all. The g-meter is usable on a phone alone.
 */
class MotionSensorSource(
    context: Context,
    val meter: GForceMeter = GForceMeter()
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    /** Called on the sensor thread's delivery to the main looper with each resolved reading. */
    var onReading: ((GForceReading) -> Unit)? = null

    /** Called when a calibration capture finishes, with whether it was accepted. */
    var onCalibrated: ((Boolean) -> Unit)? = null

    private var calibrationSamples: MutableList<Vector3>? = null

    /** True when the device actually has an accelerometer to read. */
    val isAvailable: Boolean get() = accelerometer != null

    fun start(): Boolean {
        val sensor = accelerometer ?: return false
        return sensorManager?.registerListener(
            this,
            sensor,
            SensorManager.SENSOR_DELAY_GAME
        ) == true
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
        calibrationSamples = null
    }

    /**
     * Begin a stationary calibration. Samples accumulate until [CALIBRATION_SAMPLES] arrive,
     * then [onCalibrated] fires. The caller is responsible for telling the driver to hold
     * still — the meter itself rejects a capture that was clearly taken on the move.
     */
    fun beginCalibration() {
        calibrationSamples = mutableListOf()
    }

    val isCalibrating: Boolean get() = calibrationSamples != null

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val raw = Vector3(
            event.values[0].toDouble(),
            event.values[1].toDouble(),
            event.values[2].toDouble()
        )
        val capture = calibrationSamples
        if (capture != null) {
            capture += raw
            if (capture.size >= CALIBRATION_SAMPLES) {
                calibrationSamples = null
                onCalibrated?.invoke(meter.calibrate(capture))
            }
            return
        }
        meter.process(raw)?.let { onReading?.invoke(it) }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        /** About a second at SENSOR_DELAY_GAME — long enough to average out hand tremor. */
        const val CALIBRATION_SAMPLES = 50
    }
}
