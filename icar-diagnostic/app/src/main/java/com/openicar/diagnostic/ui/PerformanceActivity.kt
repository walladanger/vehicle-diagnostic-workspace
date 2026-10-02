package com.openicar.diagnostic.ui

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.ExportNaming
import com.openicar.diagnostic.R
import com.openicar.diagnostic.performance.ForwardAxisLearner
import com.openicar.diagnostic.performance.GForceMeter
import com.openicar.diagnostic.performance.GForceReading
import com.openicar.diagnostic.performance.Lap
import com.openicar.diagnostic.performance.LapFix
import com.openicar.diagnostic.performance.LapTimer
import com.openicar.diagnostic.performance.MotionSensorSource
import com.openicar.diagnostic.performance.StartFinishLine
import java.util.Locale

/**
 * The performance screen: a g-force traction circle fed by the phone's accelerometer, and a
 * GPS lap timer.
 *
 * Both work with no OBD adapter connected — they read the phone, not the car — so this screen
 * is useful on a back road with nothing plugged in. When an adapter *is* connected the live
 * recording on the dashboard also stores the g-forces alongside the engine data, so a
 * recording can be replayed with both.
 *
 * Built in code rather than XML to match [LiveGraphActivity]: the layout is a single column of
 * panels and the readouts are rebuilt on every tick.
 */
class PerformanceActivity : InsetAwareActivity() {

    private val handler = Handler(Looper.getMainLooper())

    private lateinit var motion: MotionSensorSource
    private lateinit var meterView: GForceMeterView
    private lateinit var gStatusView: TextView
    private lateinit var axisReadout: TextView
    private lateinit var peakReadout: TextView
    private lateinit var calibrateButton: Button
    private lateinit var learnButton: Button

    private lateinit var lapStatusView: TextView
    private lateinit var lapHeadlineView: TextView
    private lateinit var lapListView: TextView
    private lateinit var lineButton: Button

    private var locationManager: LocationManager? = null
    private var latestLocation: Location? = null
    private var lapTimer: LapTimer? = null
    private var previousGpsSpeed: Double? = null

    private var learner: ForwardAxisLearner? = null
    private var pendingReportText: String = ""

    private val locationListener = LocationListener { location ->
        latestLocation = location
        onLocation(location)
    }

    /** Redraws the readouts at a rate a human can read, independent of the sensor rate. */
    private val ticker = object : Runnable {
        override fun run() {
            refreshGReadouts()
            refreshLapReadouts()
            handler.postDelayed(this, REFRESH_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLogger.info("screen", "Performance meter opened")

        motion = MotionSensorSource(
            this,
            GForceMeter(forwardOffsetDegrees = PerformancePreferences.forwardOffsetDegrees(this))
        )
        // A stored calibration means the phone is already in its usual cradle; restoring it
        // avoids making the owner stop the car before every drive.
        PerformancePreferences.gravity(this)?.let { motion.meter.calibrate(listOf(it)) }
        motion.onCalibrated = { accepted -> onCalibrationFinished(accepted) }

        locationManager = getSystemService(LOCATION_SERVICE) as? LocationManager
        PerformancePreferences.startFinishLine(this)?.let { lapTimer = LapTimer(it) }

        setContentView(buildLayout())
        updateCalibrationStatus()
        refreshLapReadouts()
    }

    // ---------------------------------------------------------------- layout

    private fun buildLayout(): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(28))
            setBackgroundColor(getColor(R.color.chrome))
        }

        column.addView(Button(this).apply {
            text = "‹ Back"
            isAllCaps = false
            setOnClickListener { finish() }
        })

        column.addView(heading("Performance"))
        column.addView(subtitle("G-force meter and GPS lap timer — both read the phone, so they work with no adapter connected."))

        // ---- G-force panel
        column.addView(sectionHeader("G-FORCE"))
        meterView = GForceMeterView(this)
        column.addView(meterView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        axisReadout = body("—").apply {
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        column.addView(axisReadout)
        peakReadout = body("—").apply {
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        column.addView(peakReadout)

        gStatusView = body("")
        column.addView(gStatusView)

        calibrateButton = actionButton("Calibrate (hold still)") { startCalibration() }
        column.addView(calibrateButton)

        learnButton = actionButton("Learn which way is forward") { toggleForwardLearning() }
        column.addView(learnButton)

        val nudgeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        nudgeRow.addView(nudgeButton("↺ 15°", -15.0), rowParams())
        nudgeRow.addView(nudgeButton("↻ 15°", 15.0), rowParams())
        nudgeRow.addView(nudgeButton("Flip 180°", 180.0), rowParams())
        column.addView(nudgeRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        column.addView(actionButton("Reset peak hold") {
            motion.meter.reset()
            meterView.clearTrail()
            toast("Peaks cleared.")
        })

        column.addView(helpLink("What am I looking at?") { showGForceHelp() })

        // ---- Lap timer panel
        column.addView(sectionHeader("LAP TIMER"))
        column.addView(subtitle("Drive through your start/finish line to start timing; each crossing closes a lap."))

        lapHeadlineView = body("—").apply {
            textSize = 28f
            typeface = Typeface.MONOSPACE
            setTextColor(getColor(R.color.ink))
            gravity = Gravity.CENTER
        }
        column.addView(lapHeadlineView)

        lapStatusView = body("")
        column.addView(lapStatusView)

        lineButton = actionButton("Set start/finish line here") { setLineHere() }
        column.addView(lineButton)

        column.addView(actionButton("Clear laps") { resetLaps() })
        column.addView(actionButton("Save session report") { saveReport() })

        lapListView = body("").apply { typeface = Typeface.MONOSPACE }
        column.addView(lapListView)

        column.addView(helpLink("How the lap line works") { showLapHelp() })

        return ScrollView(this).apply {
            setBackgroundColor(getColor(R.color.chrome))
            addView(column)
        }
    }

    // ---------------------------------------------------------------- g-force

    private fun startCalibration() {
        if (!motion.isAvailable) {
            toast("This phone has no accelerometer.")
            return
        }
        gStatusView.text = "Calibrating — keep the phone still in its cradle…"
        calibrateButton.isEnabled = false
        motion.beginCalibration()
    }

    private fun onCalibrationFinished(accepted: Boolean) {
        runOnUiThread {
            calibrateButton.isEnabled = true
            if (accepted) {
                motion.meter.gravity?.let { PerformancePreferences.setGravity(this, it) }
                meterView.clearTrail()
                AppLogger.info("performance", "G-meter calibrated")
                toast("Calibrated.")
            } else {
                // Rejected rather than silently stored: a calibration taken while rolling
                // would bias every reading afterwards by however much the car was doing.
                toast("Calibration rejected — the phone was moving. Stop the car and try again.")
            }
            updateCalibrationStatus()
        }
    }

    private fun updateCalibrationStatus() {
        val offset = motion.meter.forwardOffsetDegrees
        gStatusView.text = when {
            !motion.isAvailable -> "No accelerometer on this phone — the g-meter is unavailable."
            !motion.meter.isCalibrated ->
                "Not calibrated. Park the car, cradle the phone, then tap Calibrate."
            else -> "Calibrated  •  forward offset ${"%.0f".format(offset)}°"
        }
    }

    private fun toggleForwardLearning() {
        if (!motion.meter.isCalibrated) {
            toast("Calibrate first.")
            return
        }
        if (learner != null) {
            stopForwardLearning(applyResult = true)
            return
        }
        if (!hasLocationPermission()) {
            requestLocationPermission()
            return
        }
        // Learning needs the readings with no offset applied, so the estimate it produces is
        // the absolute heading correction rather than a correction to a correction.
        motion.meter.forwardOffsetDegrees = 0.0
        learner = ForwardAxisLearner()
        previousGpsSpeed = null
        learnButton.text = "Learning… drive straight, then tap to apply"
        toast("Accelerate and brake in a straight line.")
    }

    private fun stopForwardLearning(applyResult: Boolean) {
        val current = learner ?: return
        learner = null
        learnButton.text = "Learn which way is forward"
        val offset = current.offsetDegrees
        if (applyResult && offset != null && current.isConfident) {
            motion.meter.forwardOffsetDegrees = offset
            PerformancePreferences.setForwardOffsetDegrees(this, offset)
            AppLogger.info("performance", "Forward axis learned offset=${"%.1f".format(offset)}")
            toast("Forward axis set to ${"%.0f".format(offset)}°.")
        } else if (applyResult) {
            // Restore what the owner had rather than leaving the meter at a half-learned 0°.
            motion.meter.forwardOffsetDegrees = PerformancePreferences.forwardOffsetDegrees(this)
            toast("Not enough straight-line driving to be sure — offset unchanged.")
        }
        updateCalibrationStatus()
    }

    private fun nudgeButton(label: String, degrees: Double) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener {
            val next = (motion.meter.forwardOffsetDegrees + degrees + 540.0) % 360.0 - 180.0
            motion.meter.forwardOffsetDegrees = next
            PerformancePreferences.setForwardOffsetDegrees(this@PerformanceActivity, next)
            meterView.clearTrail()
            updateCalibrationStatus()
        }
    }

    private fun refreshGReadouts() {
        val meter = motion.meter
        val reading = meter.latest
        meterView.show(reading, meter.peaks, meter.isCalibrated)
        axisReadout.text = String.format(
            Locale.US,
            "%s %.2f g   •   %s %.2f g",
            if (reading.longitudinal >= 0) "accel" else "brake",
            kotlin.math.abs(reading.longitudinal),
            if (reading.lateral >= 0) "right" else "left",
            kotlin.math.abs(reading.lateral)
        )
        val peaks = meter.peaks
        peakReadout.text = String.format(
            Locale.US,
            "peaks  accel %.2f  brake %.2f  left %.2f  right %.2f  combined %.2f",
            peaks.acceleration, peaks.braking, peaks.left, peaks.right, peaks.combined
        )
        learner?.let { active ->
            learnButton.text = "Learning… ${active.acceptedSamples} samples " +
                "(${"%.0f".format(active.confidence * 100)}% agreed) — tap to apply"
        }
    }

    // ---------------------------------------------------------------- lap timer

    private fun setLineHere() {
        if (!hasLocationPermission()) {
            requestLocationPermission()
            return
        }
        val location = latestLocation
        if (location == null) {
            toast("Waiting for a GPS fix.")
            return
        }
        // A line needs a direction to know which way counts as crossing it, and the only
        // reliable source is the car's own heading while moving.
        if (!location.hasBearing() || (location.hasSpeed() && location.speed < MIN_BEARING_SPEED)) {
            toast("Drive through the line at speed so the phone knows which way it faces.")
            return
        }
        val line = LapTimer.lineAtCurrentPosition(
            location.latitude,
            location.longitude,
            location.bearing.toDouble()
        ) ?: return
        PerformancePreferences.setStartFinishLine(this, line)
        lapTimer = LapTimer(line)
        AppLogger.info(
            "performance",
            "Start/finish line set heading=${"%.0f".format(line.headingDegrees)}"
        )
        toast("Start/finish line set. Come round again to start timing.")
        refreshLapReadouts()
    }

    private fun resetLaps() {
        lapTimer?.reset()
        previousGpsSpeed = null
        refreshLapReadouts()
        toast("Laps cleared.")
    }

    private fun onLocation(location: Location) {
        val speed = if (location.hasSpeed()) location.speed.toDouble() else null

        // Feed the forward-axis learner: GPS supplies the "which way did the car actually
        // speed up" that the accelerometer alone cannot know.
        learner?.let { active ->
            val previous = previousGpsSpeed
            if (previous != null && speed != null) {
                active.observe(motion.meter.latest, speed - previous)
            }
        }
        previousGpsSpeed = speed

        lapTimer?.accept(
            LapFix(
                timestampMillis = location.time.takeIf { it > 0 } ?: System.currentTimeMillis(),
                latitude = location.latitude,
                longitude = location.longitude,
                speedMetersPerSecond = speed
            )
        )?.let { lap -> onLapCompleted(lap) }
    }

    private fun onLapCompleted(lap: Lap) {
        val best = lapTimer?.state?.bestLap
        val isBest = best?.number == lap.number
        AppLogger.info(
            "performance",
            "Lap ${lap.number} ${LapTimer.formatLapTime(lap.durationMillis)}${if (isBest) " (best)" else ""}"
        )
        toast(
            "Lap ${lap.number}: ${LapTimer.formatLapTime(lap.durationMillis)}" +
                if (isBest) "  — best lap" else ""
        )
    }

    private fun refreshLapReadouts() {
        val timer = lapTimer
        if (timer == null) {
            lapHeadlineView.text = "--:--.---"
            lapStatusView.text = "No start/finish line set yet."
            lapListView.text = ""
            return
        }
        val state = timer.state
        lapHeadlineView.text = if (state.armed) {
            LapTimer.formatLapTime(state.currentLapElapsedMillis)
        } else {
            "--:--.---"
        }
        val delta = state.deltaToBestMillis()
        lapStatusView.text = buildString {
            append(if (state.armed) "Timing lap ${state.laps.size + 1}" else "Waiting for you to cross the line")
            state.bestLap?.let {
                append("  •  best ${LapTimer.formatLapTime(it.durationMillis)}")
            }
            state.lastLap?.let {
                append("  •  last ${LapTimer.formatLapTime(it.durationMillis)}")
            }
            if (delta != null) append("  •  Δ ${LapTimer.formatDelta(delta)}")
            if (!hasLocationPermission()) append("\nGPS permission needed for lap timing.")
        }
        lapListView.text = state.laps.asReversed().joinToString("\n") { lap ->
            val marker = if (lap.number == state.bestLap?.number) " ★" else ""
            "Lap ${"%2d".format(lap.number)}  ${LapTimer.formatLapTime(lap.durationMillis)}$marker"
        }
    }

    // ---------------------------------------------------------------- report

    private fun saveReport() {
        val timer = lapTimer
        val peaks = motion.meter.peaks
        val state = timer?.state
        if ((state?.laps.isNullOrEmpty()) && peaks.combined <= 0.0) {
            toast("Nothing recorded yet.")
            return
        }
        pendingReportText = buildString {
            appendLine("OPEN VEHICLE DIAGNOSTIC — PERFORMANCE SESSION")
            appendLine("App version: ${ExportNaming.appVersion(this@PerformanceActivity)}")
            appendLine()
            appendLine("G-FORCE PEAKS (g)")
            appendLine("Acceleration: ${"%.2f".format(peaks.acceleration)}")
            appendLine("Braking:      ${"%.2f".format(peaks.braking)}")
            appendLine("Cornering L:  ${"%.2f".format(peaks.left)}")
            appendLine("Cornering R:  ${"%.2f".format(peaks.right)}")
            appendLine("Combined:     ${"%.2f".format(peaks.combined)}")
            appendLine()
            if (state == null || state.laps.isEmpty()) {
                appendLine("LAPS")
                appendLine("No completed laps.")
            } else {
                appendLine("LAPS")
                state.laps.forEach { lap ->
                    val marker = if (lap.number == state.bestLap?.number) "  (best)" else ""
                    appendLine("Lap ${lap.number}: ${LapTimer.formatLapTime(lap.durationMillis)}$marker")
                }
                appendLine()
                val average = state.laps.sumOf { it.durationMillis } / state.laps.size
                appendLine("Laps completed: ${state.laps.size}")
                appendLine("Average lap: ${LapTimer.formatLapTime(average)}")
                timer.line.let {
                    appendLine(
                        "Start/finish line: ${"%.6f".format(it.latitude)}, " +
                            "${"%.6f".format(it.longitude)} heading ${"%.0f".format(it.headingDegrees)}°"
                    )
                }
            }
        }
        // Every file the app writes carries the app version — ExportNaming is the only place
        // that builds these names.
        val name = ExportNaming.stamped(this, "performance-session", "txt")
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                putExtra(Intent.EXTRA_TITLE, name)
            },
            REQUEST_SAVE_REPORT
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_SAVE_REPORT || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        runCatching {
            contentResolver.openOutputStream(uri, "w")?.use {
                it.write(pendingReportText.toByteArray())
            } ?: error("Unable to write the report file.")
        }.onSuccess {
            toast("Session report saved.")
        }.onFailure {
            AppLogger.error("performance", "Report save failed", it)
            toast(it.message ?: "Report save failed.")
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onResume() {
        super.onResume()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        motion.start()
        startLocationTracking()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
        motion.stop()
        runCatching { locationManager?.removeUpdates(locationListener) }
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun hasLocationPermission(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun requestLocationPermission() {
        requestPermissions(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),
            REQUEST_LOCATION_PERMISSION
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_LOCATION_PERMISSION) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                startLocationTracking()
            } else {
                toast("Lap timing needs location access.")
            }
            refreshLapReadouts()
        }
    }

    private fun startLocationTracking() {
        if (!hasLocationPermission()) return
        val manager = locationManager ?: return
        runCatching {
            latestLocation = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
                .maxByOrNull { it.time }
            // Lap timing lives or dies on fix rate, so ask for every fix the GPS will give
            // (0 ms / 0 m) rather than the dashboard's gentler 1 s / 2 m throttle.
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, locationListener)
            }
        }.onFailure {
            AppLogger.warn("performance", "GPS unavailable: ${it.message}")
        }
    }

    // ---------------------------------------------------------------- help + helpers

    private fun showGForceHelp() {
        AlertDialog.Builder(this)
            .setTitle("G-force meter")
            .setMessage(
                "The circle plots how hard the car is pushing you. Up is acceleration, down " +
                    "is braking, left and right are cornering. The ball is now; the fading " +
                    "trail is the last few seconds; the amber ring is the hardest combined " +
                    "force since you last cleared the peaks.\n\n" +
                    "Distance from the middle is what matters. Grip is one budget shared " +
                    "between braking and cornering, so a ball that swings round the rim " +
                    "rather than cutting across the middle means you are using the tyres " +
                    "well through a corner.\n\n" +
                    "CALIBRATION. The phone has no idea which way it is sitting, so park the " +
                    "car on level ground and tap Calibrate. That fixes 'down'. If you " +
                    "calibrate while rolling it is rejected rather than saved wrong.\n\n" +
                    "WHICH WAY IS FORWARD. Gravity cannot tell a phone turned sideways in its " +
                    "cradle from one facing the windscreen, so cornering could show up as " +
                    "braking. Either nudge the offset until a hard stop reads as braking, or " +
                    "tap 'Learn which way is forward' and drive a straight road with a few " +
                    "firm accelerations and stops — it works it out by comparing what the " +
                    "accelerometer felt against what the GPS says the car did.\n\n" +
                    "Readings are smoothed, because a cradle rattles. Expect roughly 0.3 g " +
                    "braking in normal driving, 0.8 g or more in a hard stop on good tyres."
            )
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showLapHelp() {
        AlertDialog.Builder(this)
            .setTitle("Lap timer")
            .setMessage(
                "Drive to your start/finish point at normal speed and tap 'Set start/finish " +
                    "line here'. The line is placed across your direction of travel, which " +
                    "is why you need to be moving — it has to know which way counts as " +
                    "crossing it, so it does not trigger when you roll back through the same " +
                    "spot in the paddock.\n\n" +
                    "The next crossing starts timing. Each crossing after that closes a lap. " +
                    "The first crossing does not produce a lap time, because there is no way " +
                    "to know how long you had already been going.\n\n" +
                    "The line is " + StartFinishLine.DEFAULT_WIDTH_METERS.toInt() + " m wide " +
                    "and the crossing moment is worked out between GPS fixes rather than " +
                    "rounded to the nearest one — at 100 km/h the phone only gets a fix every " +
                    "28 m, so without that the times would be out by up to a second.\n\n" +
                    "The line is remembered, so a break for coffee does not cost you your " +
                    "setup. 'Clear laps' wipes the times but keeps the line.\n\n" +
                    "GPS needs a clear view of the sky. Under trees or between buildings the " +
                    "fix wanders and a lap may be missed."
            )
            .setPositiveButton("Close", null)
            .show()
    }

    private fun heading(text: String) = TextView(this).apply {
        this.text = text
        textSize = 22f
        setTextColor(getColor(R.color.chrome_text))
        setPadding(0, dp(12), 0, dp(4))
    }

    private fun sectionHeader(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        letterSpacing = 0.08f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(getColor(R.color.muted))
        setPadding(0, dp(22), 0, dp(4))
    }

    private fun subtitle(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(getColor(R.color.muted))
        setPadding(0, dp(2), 0, dp(6))
    }

    private fun body(text: String) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(getColor(R.color.muted))
        setPadding(0, dp(6), 0, dp(2))
    }

    /** A clickable body-text help line, matching the convention on the settings pages. */
    private fun helpLink(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = "ⓘ $text"
        textSize = 13f
        setTextColor(getColor(R.color.accent))
        setPadding(0, dp(10), 0, dp(2))
        setOnClickListener { onClick() }
    }

    private fun actionButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) }
    }

    private fun rowParams() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        .apply { marginEnd = dp(6) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val REFRESH_MS = 60L
        private const val REQUEST_SAVE_REPORT = 9301
        private const val REQUEST_LOCATION_PERMISSION = 9302
        /** Below ~2 m/s a GPS bearing is noise, not a heading. */
        private const val MIN_BEARING_SPEED = 2.0f
    }
}
