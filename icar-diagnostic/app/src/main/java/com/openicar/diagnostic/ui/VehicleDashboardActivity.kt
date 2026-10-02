package com.openicar.diagnostic.ui

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.URLSpan
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.ExportNaming
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.EcuReferenceTables
import com.openicar.diagnostic.obd.LiveObdData
import com.openicar.diagnostic.obd.ObdConnectionManager
import com.openicar.diagnostic.performance.GForceMeter
import com.openicar.diagnostic.performance.MotionSensorSource
import com.openicar.diagnostic.obd.ObdDataFlow
import com.openicar.diagnostic.obd.VinLookup
import com.openicar.diagnostic.telemetry.TelemetryAnalyzer
import com.openicar.diagnostic.telemetry.TelemetrySample
import com.openicar.diagnostic.telemetry.TelemetrySession
import com.openicar.diagnostic.telemetry.TelemetrySessionCodec
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.sin
import kotlin.random.Random

class VehicleDashboardActivity : InsetAwareActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val recentSamples = ArrayDeque<TelemetrySample>()
    private val recordingSamples = mutableListOf<TelemetrySample>()
    private var sampleIndex = 0
    private var liveSectionVisible = true
    private var specialSectionVisible = false
    private var recording = false
    private var recordingStartedAt = 0L
    private var activeSession: TelemetrySession? = null
    private var playbackIndex = 0
    private var playbackPlaying = false
    private var playbackSpeed = 1.0
    private var playbackVisualization = PlaybackVisualization.LINE
    private var dashboardLayout = DashboardLayout.FULL
    private var pendingExport = ExportType.JSON
    private var pendingAutoSaveSession: TelemetrySession? = null

    private var liveObdData = LiveObdData()
    /** Display units for readouts; data stays metric internally and in exports. */
    private var imperialUnits = false
    private var streamEnabled = true
    private var demoEnabled = false
    private var pollIntervalMillis = 500L
    private var latestLocation: Location? = null
    private var locationManager: LocationManager? = null
    @Volatile private var destroyed = false
    @Volatile private var pollInFlight = false

    // Background connection, hosted here so status shows in the car panel and the app
    // stays usable while connecting (no separate popup screen).
    private lateinit var connectionController: ConnectionController
    private var connecting = false
    private var connectingStatus = ""
    private var connectingDetail = ""

    private val connectionListener = object : ConnectionController.Listener {
        override fun onStatus(title: String, detail: String) {
            connectingStatus = title
            connectingDetail = detail
            updateProjectVehiclePanel()
        }

        override fun onBusy(busy: Boolean) {
            connecting = busy
            findViewById<ProgressBar>(R.id.headerConnectionProgress)?.visibility =
                if (busy) View.VISIBLE else View.GONE
            updateProjectVehiclePanel()
        }

        override fun onConnected() {
            connecting = false
            connectingStatus = ""
            connectingDetail = ""
            // A known VIN pulls its garage car up (ConnectionController loads
            // name/notes) — refresh the fields and panel to show it.
            loadGarage()
            refreshGarageHistory()
            updateConnectionHeader()
        }

        override fun onFailed(friendly: String) {
            connecting = false
            connectingStatus = "Not connected"
            connectingDetail = friendly
            updateProjectVehiclePanel()
        }
    }

    private val locationListener = LocationListener { location ->
        latestLocation = location
    }

    private val demoTicker = object : Runnable {
        override fun run() {
            // Poll while the live dashboard OR the Special-tab gauge is on screen.
            if ((liveSectionVisible || specialSectionVisible) && !playbackPlaying && streamEnabled) updateTelemetry()
            // The truth indicator re-evaluates every tick so "Live data" can only
            // show while decoded PIDs keep arriving.
            refreshDataFlowIndicator()
            maybeRefreshVehicleIdentity()
            handler.postDelayed(this, pollIntervalMillis)
        }
    }

    private var vehicleRefreshInFlight = false
    private var lastVehicleRefreshAt = 0L
    // VINs we've already kicked an online vPIC enrichment for this session, so the
    // panel refresh doesn't fire a network lookup on every redraw.
    private val enrichedVins = mutableSetOf<String>()

    /**
     * While connected, keep pulling the car's identification until we have it all:
     * VIN plus the info block (odometer, fuel, ECU, calibration, CVN). Cars that
     * were slow to wake at connect time usually answer a later read; results are
     * persisted so the panel stays filled in offline.
     */
    private fun maybeRefreshVehicleIdentity() {
        if (!ObdConnectionManager.isConnected || vehicleRefreshInFlight) return
        val missing = ObdConnectionManager.vehicleIdentity == null ||
            ObdConnectionManager.vehicleInfo?.vin.isNullOrBlank()
        if (!missing) return
        val now = System.currentTimeMillis()
        if (now - lastVehicleRefreshAt < VEHICLE_REFRESH_INTERVAL_MS) return
        lastVehicleRefreshAt = now
        vehicleRefreshInFlight = true
        Thread {
            val learned = runCatching { ObdConnectionManager.refreshVehicleIdentity() }
                .getOrDefault(false)
            runOnUiThread {
                vehicleRefreshInFlight = false
                if (destroyed || isFinishing || !learned) return@runOnUiThread
                ObdConnectionManager.vehicleIdentity?.let { identity ->
                    val repository = GarageRepository(this)
                    val known = repository.list().any { it.vin == identity.vin }
                    val saved = repository.autoSaveFromIdentity(identity)
                    VehicleHistoryLog.append(this, identity.vin, "VIN identified while connected")
                    if (known) {
                        getSharedPreferences("garage", MODE_PRIVATE).edit()
                            .putString("name", saved.name)
                            .putString("notes", saved.notes)
                            .apply()
                        loadGarage()
                        toast("Known vehicle: ${saved.displayName} — garage and history loaded.")
                    }
                    refreshGarageHistory()
                }
                val info = ObdConnectionManager.vehicleInfo
                val vin = info?.vin ?: ObdConnectionManager.vehicleIdentity?.vin
                if (info != null && !vin.isNullOrBlank()) {
                    getSharedPreferences(ConnectionController.VEHICLE_INFO_PREFS, MODE_PRIVATE)
                        .edit().putString(vin, info.encode()).apply()
                }
                AppLogger.info("connection", "Vehicle identification refreshed vin=$vin")
                updateConnectionHeader()
            }
        }.start()
    }

    private val playbackTicker = object : Runnable {
        override fun run() {
            val session = activeSession
            if (!playbackPlaying || session == null || session.samples.isEmpty()) return
            if (playbackIndex >= session.samples.lastIndex) {
                playbackPlaying = false
                findViewById<Button>(R.id.playButton).text = "Play"
                return
            }
            playbackIndex += 1
            renderPlaybackSample()
            handler.postDelayed(this, (SAMPLE_INTERVAL_MS / playbackSpeed).toLong())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vehicle_dashboard)
        // Engine-bay hero fills the whole banner: blurred and slightly zoomed so
        // the vehicle text reads clearly on top of it.
        findViewById<View>(R.id.projectVehiclePanel).clipToOutline = true
        findViewById<ImageView>(R.id.projectVehicleHero).apply {
            runCatching {
                assets.open("hero/photos/cc-hero-enginebay.jpg").use(BitmapFactory::decodeStream)
            }.getOrNull()?.let(::setImageBitmap)
            scaleX = 1.08f
            scaleY = 1.08f
            if (Build.VERSION.SDK_INT >= 31) {
                setRenderEffect(
                    android.graphics.RenderEffect.createBlurEffect(
                        6f, 6f, android.graphics.Shader.TileMode.MIRROR
                    )
                )
            }
        }
        enablePanelHighlights()
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        connectionController = ConnectionController(this, connectionListener)
        connectionController.register()
        configureCharts()
        configureSessionControls()
        dashboardLayout = loadDashboardLayout()
        findViewById<Button>(R.id.homeButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.reconnectButton).setOnClickListener(::openReconnect)
        findViewById<TextView>(R.id.dataModeBadge).setOnClickListener { toggleDemoData() }
        // Only the "Special gauges" tab remains; it toggles between the live
        // dashboard and the special gauges. (OBD, Reports and Garage moved out.)
        findViewById<Button>(R.id.specialTab).setOnClickListener {
            if (specialSectionVisible) showDashboard() else showSpecial()
        }
        findViewById<Button>(R.id.saveVehicleButton).setOnClickListener { saveGarage() }
        findViewById<Button>(R.id.loadVehicleButton).setOnClickListener { showLoadVehicleDialog() }
        findViewById<Button>(R.id.customDashboardButton).setOnClickListener {
            startActivity(Intent(this, CustomDashboardActivity::class.java))
        }
        findViewById<Button>(R.id.liveGraphButton).setOnClickListener {
            startActivity(Intent(this, LiveGraphActivity::class.java))
        }
        findViewById<Button>(R.id.performanceButton).setOnClickListener {
            startActivity(Intent(this, PerformanceActivity::class.java))
        }
        findViewById<Button>(R.id.liveStreamButton).setOnClickListener { toggleLiveStream() }
        mapOf(
            R.id.poll200Button to 200L,
            R.id.poll500Button to 500L,
            R.id.poll1000Button to 1000L
        ).forEach { (id, interval) ->
            findViewById<Button>(id).setOnClickListener {
                pollIntervalMillis = interval
                updatePollButtons()
            }
        }
        updatePollButtons()
        updateConnectionHeader()
        if (intent.getBooleanExtra(EXTRA_NEW_PROJECT, false)) clearGarage()
        loadGarage()
        showDashboard()
        if (intent.getBooleanExtra(EXTRA_START_CONNECTING, false)) showInlineConnecting()
        if (intent.getBooleanExtra(EXTRA_CONNECTION_FAILED, false)) showConnectionOptions()
        // Explicit user request from the Connection panel — demo never auto-starts,
        // and a live adapter still wins (updateConnectionHeader kills demo on connect).
        if (intent.getBooleanExtra(EXTRA_START_DEMO, false) &&
            !demoEnabled && !ObdConnectionManager.isConnected
        ) {
            toggleDemoData()
        }
    }

    override fun onResume() {
        super.onResume()
        imperialUnits = ThemePreferences.imperialUnits(this)
        startGForceTracking()
        handler.post(demoTicker)
    }

    override fun onPause() {
        handler.removeCallbacks(demoTicker)
        handler.removeCallbacks(playbackTicker)
        motionSource?.stop()
        super.onPause()
    }

    override fun onDestroy() {
        destroyed = true
        stopLocationTracking()
        connectionController.unregister()
        super.onDestroy()
    }

    /**
     * Data panels (charts and metric tiles) can be tapped to highlight: a tap
     * flashes the thin red edge glow and keeps the panel glowing until it is
     * tapped again.
     */
    private fun enablePanelHighlights() {
        listOf(R.id.chartContent, R.id.primaryMetrics, R.id.secondaryMetrics).forEach { groupId ->
            val group = findViewById<ViewGroup>(groupId)
            for (index in 0 until group.childCount) {
                val panel = group.getChildAt(index)
                panel.setBackgroundResource(R.drawable.panel_glow_background)
                panel.isClickable = true
                panel.isFocusable = true
                panel.setOnClickListener { it.isSelected = !it.isSelected }
            }
        }
    }

    private fun configureCharts() {
        // Brand red is the accent, so each chart gets its own hue from the
        // CC Garage palette to stay tellable-apart at a glance.
        chart(R.id.rpmChart).configure(0f, 7_000f, getColor(R.color.danger))
        chart(R.id.speedChart).configure(0f, 180f, getColor(R.color.gunmetal_fg))
        chart(R.id.tempChart).configure(40f, 120f, getColor(R.color.amber))
        chart(R.id.voltageChart).configure(10f, 16f, getColor(R.color.success))
        chart(R.id.loadChart).configure(0f, 100f, getColor(R.color.metallic))
        chart(R.id.fuelTrimChart).configure(-25f, 25f, getColor(R.color.amber))
    }

    private fun configureSessionControls() {
        findViewById<Button>(R.id.recordButton).setOnClickListener { toggleRecording() }
        // OBD scanning moved to the dedicated OBD screen (ObdActivity).
        findViewById<Button>(R.id.scanCodesButton).visibility = View.GONE
        findViewById<Button>(R.id.analyticsButton).setOnClickListener { toggleAnalytics() }
        findViewById<Button>(R.id.clearCodesButton).setOnClickListener { confirmClearTroubleCodes() }
        findViewById<Button>(R.id.viewButton).setOnClickListener { showViewOptions() }
        findViewById<Button>(R.id.previousButton).setOnClickListener { stepPlayback(-1) }
        findViewById<Button>(R.id.nextButton).setOnClickListener { stepPlayback(1) }
        findViewById<Button>(R.id.playButton).setOnClickListener { togglePlayback() }
        findViewById<Button>(R.id.speedButton).setOnClickListener { cyclePlaybackSpeed() }
        mapOf(
            R.id.lineModeButton to PlaybackVisualization.LINE,
            R.id.dialModeButton to PlaybackVisualization.DIAL,
            R.id.percentageModeButton to PlaybackVisualization.PERCENTAGE,
            R.id.heatModeButton to PlaybackVisualization.HEAT_MAP,
            R.id.scatterModeButton to PlaybackVisualization.SCATTER
        ).forEach { (buttonId, mode) ->
            findViewById<Button>(buttonId).setOnClickListener { selectPlaybackVisualization(mode) }
        }
        updatePlaybackModeButtons()
        applyDashboardLayout()
        findViewById<SeekBar>(R.id.playbackSeek)
            .setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        playbackIndex = progress
                        renderPlaybackSample()
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
    }

    private fun updateDemoTelemetry() {
        val phase = sampleIndex / 5.5
        val rpm = (1_850 + sin(phase) * 900 + sin(phase * 0.31) * 420).coerceIn(720.0, 4_800.0)
        val speed = (48 + sin(phase * 0.42) * 31 + sin(phase * 0.11) * 12).coerceIn(0.0, 130.0)
        val coolant = (88 + sin(phase * 0.08) * 4).coerceIn(75.0, 98.0)
        val voltage = (13.8 + sin(phase * 0.35) * 0.25).coerceIn(13.1, 14.5)
        val throttle = (22 + sin(phase * 0.9) * 14).coerceIn(3.0, 72.0)
        val engineLoad = (36 + sin(phase * 0.72) * 21 + Random.nextDouble(-2.0, 2.0))
            .coerceIn(8.0, 88.0)
        val maf = (rpm / 290.0 + throttle / 8.0).coerceIn(3.0, 80.0)
        val fuelTrim = (sin(phase * 0.27) * 4.5 + sin(phase * 0.83) * 1.8)
            .coerceIn(-10.0, 10.0)
        val elapsed = if (recording) {
            System.currentTimeMillis() - recordingStartedAt
        } else {
            sampleIndex * SAMPLE_INTERVAL_MS
        }
        liveObdData = LiveObdData(
            rpm = rpm,
            speed = speed,
            coolantTemp = coolant,
            throttlePosition = throttle,
            fuelTrimShortTerm = fuelTrim,
            fuelTrimLongTerm = fuelTrim * 0.6,
            intakeManifoldPressure = 82 + sin(phase * 0.5) * 25,
            airflowRate = maf,
            engineLoad = engineLoad,
            batteryVoltage = voltage,
            oxygenSensor = 0.45 + sin(phase) * 0.25,
            timingAdvance = 12 + sin(phase * 0.3) * 8,
            intakeAirTemp = 28 + sin(phase * 0.1) * 3,
            oilTemp = 95 + sin(phase * 0.07) * 4
        )
        val sample = withGForce(withLatestLocation(TelemetrySample(
            elapsed, rpm, speed, coolant, voltage, throttle, engineLoad, maf, fuelTrim,
            fuelTrimLongTerm = liveObdData.fuelTrimLongTerm,
            intakeManifoldPressure = liveObdData.intakeManifoldPressure,
            timingAdvance = liveObdData.timingAdvance,
            intakeAirTemp = liveObdData.intakeAirTemp,
            oxygenSensor = liveObdData.oxygenSensor,
            oilTemp = liveObdData.oilTemp
        )))
        findViewById<ReplitGaugeDashboardView>(R.id.replitGaugeDashboard)
            .setData(liveObdData, false)
        feedSpecialGauge(liveObdData)
        recentSamples.addLast(sample)
        while (recentSamples.size > RECENT_SAMPLE_LIMIT) recentSamples.removeFirst()
        if (recording) recordingSamples += sample
        if (recording) {
            setText(
                R.id.recordingStatusText,
                "Recording  •  ${formatTime(elapsed)} / ${formatTime(MAX_RECORDING_MILLIS)}  •  ${recordingSamples.size} samples"
            )
        }
        renderSample(sample, appendToCharts = true)
        refreshAnalyticsIfVisible()
        stopRecordingIfLimitReached(elapsed)
        sampleIndex += 1
    }

    private fun updateTelemetry() {
        if (!ObdConnectionManager.isConnected) {
            if (demoEnabled) updateDemoTelemetry()
            return
        }
        if (pollInFlight) return
        pollInFlight = true
        Thread {
            val next = runCatching { ObdConnectionManager.poll(liveObdData) }
                .getOrDefault(liveObdData)
            runOnUiThread {
                pollInFlight = false
                liveObdData = next
                maybeShowDropNotice()
                val elapsed = if (recording) {
                    System.currentTimeMillis() - recordingStartedAt
                } else {
                    sampleIndex * pollIntervalMillis
                }
                val sample = withGForce(withLatestLocation(TelemetrySample(
                    elapsed,
                    next.rpm,
                    next.speed,
                    next.coolantTemp,
                    next.batteryVoltage,
                    next.throttlePosition,
                    next.engineLoad,
                    next.airflowRate,
                    next.fuelTrimShortTerm,
                    fuelTrimLongTerm = next.fuelTrimLongTerm,
                    intakeManifoldPressure = next.intakeManifoldPressure,
                    timingAdvance = next.timingAdvance,
                    intakeAirTemp = next.intakeAirTemp,
                    oxygenSensor = next.oxygenSensor,
                    oilTemp = next.oilTemp
                )))
                recentSamples.addLast(sample)
                while (recentSamples.size > RECENT_SAMPLE_LIMIT) recentSamples.removeFirst()
                if (recording) recordingSamples += sample
                renderSample(sample, appendToCharts = true)
                if (recording) {
                    setText(
                        R.id.recordingStatusText,
                        "Recording  •  ${formatTime(elapsed)} / ${formatTime(MAX_RECORDING_MILLIS)}  •  ${recordingSamples.size} samples"
                    )
                }
                refreshAnalyticsIfVisible()
                stopRecordingIfLimitReached(elapsed)
                findViewById<ReplitGaugeDashboardView>(R.id.replitGaugeDashboard)
                    .setData(next, true)
                feedSpecialGauge(next)
                sampleIndex += 1
            }
        }.start()
    }

    private fun toggleLiveStream() {
        streamEnabled = !streamEnabled
        updateStreamButton()
    }

    private fun toggleDemoData() {
        demoEnabled = !demoEnabled
        sampleIndex = 0
        if (!demoEnabled) {
            liveObdData = LiveObdData()
            recentSamples.clear()
            clearCharts()
            renderSample(TelemetrySample(0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0), appendToCharts = false)
            findViewById<ReplitGaugeDashboardView>(R.id.replitGaugeDashboard)
                .setData(liveObdData, false)
        }
        updateConnectionHeader()
    }

    private fun updateStreamButton() {
        findViewById<Button>(R.id.liveStreamButton).apply {
            text = when {
                streamEnabled && ObdConnectionManager.isConnected -> "Live Adapter — Tap to Pause"
                streamEnabled && demoEnabled -> "Demo Live — Tap to Pause"
                streamEnabled -> "Waiting for Adapter"
                else -> "Start Live Data"
            }
            background = getDrawable(
                if (streamEnabled) R.drawable.dashboard_primary_background
                else R.drawable.dashboard_secondary_background
            )
            setTextColor(
                getColor(
                    if (streamEnabled) R.color.dashboard_primary_foreground
                    else R.color.dashboard_foreground
                )
            )
        }
    }

    private var dropNoticeShown = false

    private fun maybeShowDropNotice() {
        val reason = ObdConnectionManager.lastDropReason ?: run {
            dropNoticeShown = false
            return
        }
        if (dropNoticeShown) return
        dropNoticeShown = true
        android.widget.Toast.makeText(this, reason, android.widget.Toast.LENGTH_LONG).show()
        AppLogger.warn("connection", "Adapter dropped: $reason")
        updateConnectionHeader()
    }

    private fun updateConnectionHeader() {
        val connected = ObdConnectionManager.isConnected
        // A live adapter always wins: kill demo data and hide its toggle entirely so
        // there is never a highlighted DEMO button while real data is flowing.
        if (connected && demoEnabled) {
            demoEnabled = false
            AppLogger.info("dashboard", "Demo data auto-stopped because adapter connected")
        }
        findViewById<TextView>(R.id.dataModeBadge).visibility =
            if (connected) View.GONE else View.VISIBLE
        findViewById<ProgressBar>(R.id.headerConnectionProgress)?.visibility = View.GONE
        refreshDataFlowIndicator()
        ObdConnectionManager.vehicleIdentity?.let {
            setText(R.id.replitVehicleTitle, it.manufacturer)
            setText(R.id.replitVehicleSubtitle, "VIN ${it.vin}")
        }
        findViewById<TextView>(R.id.dataModeBadge).text = if (demoEnabled) "STOP DEMO" else "DEMO DATA"
        updateProjectVehiclePanel()
        updateStreamButton()
    }

    /**
     * The foolproof indicator: green "Live data" ONLY while decoded PID values are
     * actually arriving (ObdDataFlow.LIVE). An open socket with a silent car shows
     * amber "no data from car" instead of pretending everything is fine.
     */
    private fun refreshDataFlowIndicator() {
        val flow = ObdConnectionManager.dataFlow
        findViewById<TextView>(R.id.replitConnectionBadge).apply {
            text = when {
                flow == ObdDataFlow.LIVE ->
                    "●  Live data · ${ObdConnectionManager.adapterName ?: "adapter"}"
                flow == ObdDataFlow.SILENT -> "●  Linked · no data from car"
                flow == ObdDataFlow.RECONNECTING -> "●  Reconnecting…"
                demoEnabled -> "●  Demo Data"
                else -> "●  Zeroed"
            }
            setTextColor(
                getColor(
                    when (flow) {
                        ObdDataFlow.LIVE -> R.color.dashboard_success
                        ObdDataFlow.SILENT, ObdDataFlow.RECONNECTING -> R.color.dashboard_warning
                        ObdDataFlow.OFFLINE -> R.color.dashboard_secondary_foreground
                    }
                )
            )
        }
        val drop = ObdConnectionManager.lastDropReason
        findViewById<TextView>(R.id.connectionText).text = when {
            flow == ObdDataFlow.LIVE -> "Connected · Live data flowing"
            flow == ObdDataFlow.SILENT -> "Connected · No data — is the ignition on?"
            flow == ObdDataFlow.RECONNECTING -> "Reconnecting to adapter…"
            drop != null -> "Adapter dropped · Tap Connect to retry"
            demoEnabled -> "Offline · Demo data"
            else -> "Offline · Dials zeroed"
        }
    }

    private fun showInlineConnecting() {
        if (ObdConnectionManager.isConnected) {
            updateConnectionHeader()
            return
        }
        // Real, non-blocking connect: the controller reports status into the car panel
        // and the header; the rest of the dashboard stays usable throughout.
        findViewById<Button>(R.id.reconnectButton).text = "Options"
        connectionController.start()
    }

    private fun updatePollButtons() {
        mapOf(
            R.id.poll200Button to 200L,
            R.id.poll500Button to 500L,
            R.id.poll1000Button to 1000L
        ).forEach { (id, interval) ->
            findViewById<Button>(id).apply {
                val selected = pollIntervalMillis == interval
                background = getDrawable(
                    if (selected) R.drawable.dashboard_primary_background
                    else R.drawable.dashboard_secondary_background
                )
                setTextColor(
                    getColor(
                        if (selected) R.color.dashboard_primary_foreground
                        else R.color.dashboard_foreground
                    )
                )
            }
        }
    }

    private fun speedText(kmh: Double): String =
        if (imperialUnits) "${(kmh * 0.621371).toInt()} mph" else "${kmh.toInt()} km/h"

    private fun tempText(celsius: Double): String =
        if (imperialUnits) "${(celsius * 9 / 5 + 32).toInt()} °F" else "${celsius.toInt()} °C"

    private fun renderSample(sample: TelemetrySample, appendToCharts: Boolean) {
        setText(R.id.rpmValue, sample.rpm.toInt().toString())
        setText(
            R.id.speedValue,
            if (imperialUnits) (sample.speed * 0.621371).toInt().toString()
            else sample.speed.toInt().toString()
        )
        setText(R.id.speedUnitLabel, if (imperialUnits) "mph" else "km/h")
        setText(R.id.rpmChartValue, "${sample.rpm.toInt()} rpm")
        setText(R.id.speedChartValue, speedText(sample.speed))
        setText(R.id.tempChartValue, tempText(sample.coolant))
        setText(R.id.voltageChartValue, "%.1f V".format(sample.voltage))
        setText(R.id.loadChartValue, "${sample.engineLoad.toInt()} %")
        setText(R.id.fuelTrimChartValue, "%+.1f %%".format(sample.fuelTrim))
        setText(R.id.coolantValue, "Coolant\n${tempText(sample.coolant)}")
        setText(R.id.voltageValue, "Voltage\n%.1f V".format(sample.voltage))
        setText(R.id.throttleValue, "Throttle\n${sample.throttle.toInt()} %")
        setText(R.id.mafValue, "Airflow\n%.1f g/s".format(sample.maf))
        if (appendToCharts) {
            chart(R.id.rpmChart).addValue(sample.rpm.toFloat())
            chart(R.id.speedChart).addValue(sample.speed.toFloat())
            chart(R.id.tempChart).addValue(sample.coolant.toFloat())
            chart(R.id.voltageChart).addValue(sample.voltage.toFloat())
            chart(R.id.loadChart).addValue(sample.engineLoad.toFloat())
            chart(R.id.fuelTrimChart).addValue(sample.fuelTrim.toFloat())
        }
    }

    private fun toggleRecording() {
        if (!recording) {
            if (!hasLocationPermission()) {
                requestPermissions(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    REQUEST_LOCATION
                )
            }
            recording = true
            recordingStartedAt = System.currentTimeMillis()
            recordingSamples.clear()
            activeSession = null
            startLocationTracking()
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            AppLogger.info("telemetry", "Recording started connected=${ObdConnectionManager.isConnected}")
            findViewById<Button>(R.id.recordButton).apply {
                text = "⏹ Stop recording"
                backgroundTintList = getColorStateList(R.color.brand_dark)
            }
            setText(R.id.recordingStatusText, "Recording  •  0:00  •  0 samples")
            toast("Telemetry recording started. GPS is recorded when permission is available.")
        } else {
            finishRecording("Recording stopped")
        }
    }

    private fun hasLocationPermission(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun startLocationTracking() {
        if (!hasLocationPermission()) {
            setText(R.id.recordingStatusText, "Recording  •  GPS permission needed")
            return
        }
        val manager = locationManager ?: return
        runCatching {
            latestLocation = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
                .maxByOrNull { it.time }
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { provider ->
                if (manager.isProviderEnabled(provider)) {
                    manager.requestLocationUpdates(provider, 1_000L, 2f, locationListener)
                }
            }
        }.onFailure {
            AppLogger.warn("telemetry", "GPS tracking unavailable: ${it.message}")
        }
    }

    private fun stopLocationTracking() {
        runCatching { locationManager?.removeUpdates(locationListener) }
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /**
     * The g-meter, so a recording carries cornering and braking force next to the engine data
     * and the two can be read together on playback - "the misfire happened under 0.5 g of
     * braking" is the kind of thing neither channel shows on its own.
     *
     * Only started when a calibration already exists: the dashboard is not the place to run
     * one, and an uncalibrated meter would silently stamp every sample with nonsense. The
     * Performance screen owns calibration.
     */
    private var motionSource: MotionSensorSource? = null

    private fun startGForceTracking() {
        val gravity = PerformancePreferences.gravity(this) ?: return
        val source = motionSource ?: MotionSensorSource(
            this,
            GForceMeter(forwardOffsetDegrees = PerformancePreferences.forwardOffsetDegrees(this))
        ).also {
            it.meter.calibrate(listOf(gravity))
            motionSource = it
        }
        if (source.meter.isCalibrated) source.start()
    }

    /** Stamp the current g-force onto a sample, leaving it null when the meter is not running. */
    private fun withGForce(sample: TelemetrySample): TelemetrySample {
        val meter = motionSource?.meter ?: return sample
        if (!meter.isCalibrated) return sample
        val reading = meter.latest
        return sample.copy(
            gLongitudinal = reading.longitudinal,
            gLateral = reading.lateral,
            gVertical = reading.vertical
        )
    }

    private fun withLatestLocation(sample: TelemetrySample): TelemetrySample {
        val location = latestLocation ?: return sample
        return sample.copy(
            latitude = location.latitude,
            longitude = location.longitude,
            gpsSpeedMetersPerSecond = if (location.hasSpeed()) location.speed.toDouble() else null,
            bearingDegrees = if (location.hasBearing()) location.bearing.toDouble() else null,
            altitudeMeters = if (location.hasAltitude()) location.altitude else null,
            gpsAccuracyMeters = if (location.hasAccuracy()) location.accuracy.toDouble() else null
        )
    }

    private fun currentExportSession(): TelemetrySession? =
        activeSession ?: recentSamples.takeIf { it.isNotEmpty() }?.let {
            TelemetrySession("Recent telemetry", Instant.now().toString(), "demo", it.toList())
        }

    private fun preparePlayback(session: TelemetrySession) {
        activeSession = session
        playbackIndex = 0
        playbackPlaying = false
        findViewById<TextView>(R.id.sessionTitleText).text =
            "${session.title} · ${session.samples.size} samples"
        findViewById<SeekBar>(R.id.playbackSeek).max = (session.samples.size - 1).coerceAtLeast(0)
        findViewById<TelemetryPlaybackView>(R.id.playbackVisualization)
            .show(session.samples, 0, playbackVisualization)
        clearCharts()
        session.samples.take(12).forEach { renderSample(it, appendToCharts = true) }
        playbackIndex = 0
        renderPlaybackSample()
        applyDashboardLayout()
    }

    private fun showViewOptions() {
        val layouts = DashboardLayout.entries
        AlertDialog.Builder(this)
            .setTitle("Live data view")
            .setSingleChoiceItems(
                layouts.map { "${it.title}\n${it.description}" }.toTypedArray(),
                layouts.indexOf(dashboardLayout)
            ) { dialog, index ->
                dashboardLayout = layouts[index]
                getSharedPreferences(VIEW_PREFERENCES, MODE_PRIVATE)
                    .edit()
                    .putString(VIEW_LAYOUT_KEY, dashboardLayout.name)
                    .apply()
                applyDashboardLayout()
                dialog.dismiss()
            }
            .setNeutralButton("Auto-save settings") { _, _ -> showTelemetryAutoSaveSettings() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showTelemetryAutoSaveSettings() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val folderText = TextView(this).apply {
            text = telemetryFolderSummary()
        }
        val chooseFolderButton = Button(this).apply {
            text = "Choose save folder"
            setOnClickListener { chooseTelemetryFolder() }
        }
        val formatGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
        }
        val jsonButton = RadioButton(this).apply {
            id = View.generateViewId()
            text = "JSON"
        }
        val csvButton = RadioButton(this).apply {
            id = View.generateViewId()
            text = "CSV"
        }
        val bothButton = RadioButton(this).apply {
            id = View.generateViewId()
            text = "JSON + CSV"
        }
        formatGroup.addView(jsonButton)
        formatGroup.addView(csvButton)
        formatGroup.addView(bothButton)
        when (TelemetryFolderPreferences.saveFormat(this)) {
            TelemetryFolderPreferences.SaveFormat.JSON -> formatGroup.check(jsonButton.id)
            TelemetryFolderPreferences.SaveFormat.CSV -> formatGroup.check(csvButton.id)
            TelemetryFolderPreferences.SaveFormat.BOTH -> formatGroup.check(bothButton.id)
        }
        val includeGpsBox = CheckBox(this).apply {
            text = "Include GPS data in saved telemetry"
            isChecked = TelemetryFolderPreferences.includeGps(this@VehicleDashboardActivity)
        }
        container.addView(folderText)
        container.addView(chooseFolderButton)
        container.addView(formatGroup)
        container.addView(includeGpsBox)

        AlertDialog.Builder(this)
            .setTitle("Telemetry auto-save")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val format = when (formatGroup.checkedRadioButtonId) {
                    csvButton.id -> TelemetryFolderPreferences.SaveFormat.CSV
                    bothButton.id -> TelemetryFolderPreferences.SaveFormat.BOTH
                    else -> TelemetryFolderPreferences.SaveFormat.JSON
                }
                TelemetryFolderPreferences.setSaveFormat(this, format)
                TelemetryFolderPreferences.setIncludeGps(this, includeGpsBox.isChecked)
                toast("Telemetry auto-save settings updated.")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun applyDashboardLayout() {
        val hasSession = !activeSession?.samples.isNullOrEmpty()
        findViewById<View>(R.id.primaryMetrics).visibility =
            if (dashboardLayout == DashboardLayout.COMPACT
            ) View.VISIBLE else View.GONE
        findViewById<View>(R.id.secondaryMetrics).visibility =
            if (dashboardLayout == DashboardLayout.COMPACT
            ) View.VISIBLE else View.GONE
        findViewById<View>(R.id.chartContent).visibility =
            if (dashboardLayout == DashboardLayout.GRAPHS
            ) View.VISIBLE else View.GONE
        findViewById<View>(R.id.replitDashboardSection).visibility =
            if (dashboardLayout == DashboardLayout.FULL) View.VISIBLE else View.GONE
        findViewById<View>(R.id.playbackPanel).visibility =
            if (dashboardLayout == DashboardLayout.PLAYBACK ||
                (dashboardLayout == DashboardLayout.FULL && hasSession)
            ) View.VISIBLE else View.GONE

        if (dashboardLayout == DashboardLayout.PLAYBACK && !hasSession) {
            findViewById<TextView>(R.id.sessionTitleText).text = "Playback · No session loaded"
            findViewById<TextView>(R.id.playbackTimeText).text = "0:00 / 0:00"
            findViewById<SeekBar>(R.id.playbackSeek).apply {
                max = 0
                progress = 0
            }
            findViewById<TelemetryPlaybackView>(R.id.playbackVisualization)
                .show(emptyList(), 0, playbackVisualization)
        }
        setText(R.id.viewLayoutText, "View: ${dashboardLayout.shortTitle}")
    }

    private fun loadDashboardLayout(): DashboardLayout {
        val stored = getSharedPreferences(VIEW_PREFERENCES, MODE_PRIVATE)
            .getString(VIEW_LAYOUT_KEY, DashboardLayout.FULL.name)
        return runCatching { DashboardLayout.valueOf(stored.orEmpty()) }
            .getOrDefault(DashboardLayout.FULL)
    }

    private fun renderPlaybackSample() {
        val session = activeSession ?: return
        if (session.samples.isEmpty()) return
        playbackIndex = playbackIndex.coerceIn(0, session.samples.lastIndex)
        val sample = session.samples[playbackIndex]
        renderSample(sample, appendToCharts = true)
        findViewById<SeekBar>(R.id.playbackSeek).progress = playbackIndex
        findViewById<TextView>(R.id.playbackTimeText).text =
            "${formatTime(sample.elapsedMillis)} / ${formatTime(session.samples.last().elapsedMillis)}"
        findViewById<TelemetryPlaybackView>(R.id.playbackVisualization)
            .show(session.samples, playbackIndex, playbackVisualization)
    }

    private fun selectPlaybackVisualization(mode: PlaybackVisualization) {
        playbackVisualization = mode
        updatePlaybackModeButtons()
        renderPlaybackSample()
    }

    private fun updatePlaybackModeButtons() {
        mapOf(
            R.id.lineModeButton to PlaybackVisualization.LINE,
            R.id.dialModeButton to PlaybackVisualization.DIAL,
            R.id.percentageModeButton to PlaybackVisualization.PERCENTAGE,
            R.id.heatModeButton to PlaybackVisualization.HEAT_MAP,
            R.id.scatterModeButton to PlaybackVisualization.SCATTER
        ).forEach { (buttonId, mode) ->
            findViewById<Button>(buttonId).apply {
                val selected = playbackVisualization == mode
                backgroundTintList = getColorStateList(if (selected) R.color.accent else R.color.surface)
                setTextColor(getColor(if (selected) R.color.on_brand else R.color.ink))
            }
        }
    }

    private fun togglePlayback() {
        if (activeSession?.samples.isNullOrEmpty()) {
            toast("Record or upload a telemetry session first.")
            return
        }
        playbackPlaying = !playbackPlaying
        findViewById<Button>(R.id.playButton).text = if (playbackPlaying) "Pause" else "Play"
        handler.removeCallbacks(playbackTicker)
        if (playbackPlaying) handler.post(playbackTicker)
    }

    private fun stepPlayback(delta: Int) {
        playbackPlaying = false
        handler.removeCallbacks(playbackTicker)
        findViewById<Button>(R.id.playButton).text = "Play"
        playbackIndex += delta
        renderPlaybackSample()
    }

    private fun cyclePlaybackSpeed() {
        playbackSpeed = when (playbackSpeed) {
            0.5 -> 1.0
            1.0 -> 2.0
            2.0 -> 4.0
            else -> 0.5
        }
        findViewById<Button>(R.id.speedButton).text = "${playbackSpeed}×"
    }

    private fun toggleAnalytics() {
        val view = findViewById<TextView>(R.id.analyticsText)
        if (view.visibility == View.VISIBLE) {
            view.visibility = View.GONE
            return
        }
        val session = currentAnalyticsSession()
        if (session == null || session.samples.isEmpty()) {
            toast("No telemetry is available for analysis.")
            return
        }
        view.text = TelemetryAnalyzer.analyze(session).verboseText()
        view.visibility = View.VISIBLE
    }

    private fun refreshAnalyticsIfVisible() {
        val view = findViewById<TextView>(R.id.analyticsText)
        if (view.visibility != View.VISIBLE) return
        val session = currentAnalyticsSession() ?: return
        if (session.samples.isEmpty()) return
        view.text = TelemetryAnalyzer.analyze(session).verboseText()
    }

    private fun currentAnalyticsSession(): TelemetrySession? {
        val samples = when {
            recordingSamples.isNotEmpty() -> recordingSamples.toList()
            !activeSession?.samples.isNullOrEmpty() -> activeSession?.samples
            recentSamples.isNotEmpty() -> recentSamples.toList()
            else -> null
        } ?: return null
        return TelemetrySession(
            title = if (recording) "Live drive recording" else "Live telemetry",
            recordedAt = Instant.now().toString(),
            source = if (ObdConnectionManager.isConnected) "adapter" else "demo",
            samples = samples
        )
    }

    private fun stopRecordingIfLimitReached(elapsedMillis: Long) {
        if (recording && elapsedMillis >= MAX_RECORDING_MILLIS) {
            finishRecording("30-minute recording complete")
        }
    }

    private fun finishRecording(message: String) {
        recording = false
        stopLocationTracking()
        val vin = activeVinTag()
        val session = TelemetrySession(
            title = if (vin.isNotBlank()) "Vehicle telemetry — $vin" else "Vehicle telemetry",
            recordedAt = Instant.now().toString(),
            source = if (ObdConnectionManager.isConnected) "adapter" else "demo",
            samples = recordingSamples.toList()
        )
        activeSession = session
        AppLogger.info("telemetry", "Recording stopped samples=${recordingSamples.size}")
        findViewById<Button>(R.id.recordButton).apply {
            text = "🔴 Record live data"
            backgroundTintList = getColorStateList(R.color.brand)
        }
        setText(
            R.id.recordingStatusText,
            "Recorded ${recordingSamples.size} samples  •  Ready for playback and analytics"
        )
        activeSession?.let(::preparePlayback)
        refreshAnalyticsIfVisible()
        autoSaveTelemetrySession(session)
        toast("$message: ${recordingSamples.size} samples.")
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (connectionController.onPermissionResult(requestCode, grantResults)) return
        if (requestCode == REQUEST_LOCATION && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
            startLocationTracking()
            toast("GPS recording enabled.")
        }
    }

    private fun openTelemetryFile() {
        AppLogger.info("telemetry", "Telemetry import picker opened")
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "application/json"
                addCategory(Intent.CATEGORY_OPENABLE)
            },
            REQUEST_IMPORT
        )
    }

    private fun createExportFile(name: String, mimeType: String) {
        if (currentExportSession() == null) {
            toast("No telemetry is available to download.")
            return
        }
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                type = mimeType
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_TITLE, name)
            },
            REQUEST_EXPORT
        )
        AppLogger.info("telemetry", "Telemetry export picker opened type=$pendingExport")
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQUEST_IMPORT -> importSession(uri)
            REQUEST_EXPORT -> exportSession(uri)
            REQUEST_TELEMETRY_FOLDER -> handleTelemetryFolder(uri, data.flags)
        }
    }

    private fun chooseTelemetryFolder() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                )
            },
            REQUEST_TELEMETRY_FOLDER
        )
    }

    private fun handleTelemetryFolder(uri: Uri, flags: Int) {
        val granted = flags and (
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        contentResolver.takePersistableUriPermission(uri, granted)
        TelemetryFolderPreferences.set(this, uri)
        AppLogger.info("telemetry", "Telemetry auto-save folder selected uri=$uri")
        val pending = pendingAutoSaveSession
        pendingAutoSaveSession = null
        if (pending != null) {
            saveTelemetrySessionToFolder(uri, pending)
        } else {
            toast("Telemetry auto-save folder updated.")
        }
    }

    private fun importSession(uri: Uri) {
        runCatching {
            contentResolver.openInputStream(uri)?.use { TelemetrySessionCodec.decode(it.readBytes()) }
                ?: error("Unable to open telemetry file.")
        }.onSuccess {
            preparePlayback(it)
            findViewById<TextView>(R.id.analyticsText).apply {
                text = TelemetryAnalyzer.analyze(it).verboseText()
                visibility = View.VISIBLE
            }
            AppLogger.info("telemetry", "Telemetry session imported samples=${it.samples.size}")
            toast("Telemetry session uploaded.")
        }.onFailure {
            AppLogger.error("telemetry", "Telemetry import failed", it)
            toast(it.message ?: "Telemetry upload failed.")
        }
    }

    private fun exportSession(uri: Uri) {
        val session = currentExportSession() ?: return
        runCatching {
            val savedSession = sessionForSavedFile(session)
            val bytes = when (pendingExport) {
                ExportType.JSON -> TelemetrySessionCodec.encode(savedSession)
                ExportType.CSV -> TelemetrySessionCodec.encodeCsv(savedSession)
            }
            contentResolver.openOutputStream(uri, "w")?.use { it.write(bytes) }
                ?: error("Unable to create telemetry file.")
        }.onSuccess {
            AppLogger.info("telemetry", "Telemetry exported type=$pendingExport samples=${session.samples.size}")
            toast(if (pendingExport == ExportType.JSON) "Telemetry downloaded." else "CSV exported.")
        }.onFailure {
            AppLogger.error("telemetry", "Telemetry export failed", it)
            toast(it.message ?: "Telemetry download failed.")
        }
    }

    private fun autoSaveTelemetrySession(session: TelemetrySession) {
        val folderUri = TelemetryFolderPreferences.get(this)
        if (folderUri == null) {
            pendingAutoSaveSession = session
            toast("Choose a telemetry save folder to auto-save recordings.")
            chooseTelemetryFolder()
            return
        }
        saveTelemetrySessionToFolder(folderUri, session)
    }

    private fun saveTelemetrySessionToFolder(folderUri: Uri, session: TelemetrySession) {
        Thread {
            runCatching {
                val folder = DocumentFile.fromTreeUri(this, folderUri)
                    ?: error("The telemetry save folder is unavailable.")
                val savedSession = sessionForSavedFile(session)
                val baseName = telemetryFileStem(savedSession)
                val savedFiles = mutableListOf<String>()
                when (TelemetryFolderPreferences.saveFormat(this)) {
                    TelemetryFolderPreferences.SaveFormat.JSON,
                    TelemetryFolderPreferences.SaveFormat.BOTH -> {
                        val jsonName = "$baseName.json"
                        val jsonFile = folder.createFile("application/json", jsonName)
                            ?: error("Unable to create JSON telemetry file.")
                        contentResolver.openOutputStream(jsonFile.uri, "w")?.use {
                            it.write(TelemetrySessionCodec.encode(savedSession))
                        } ?: error("Unable to write JSON telemetry file.")
                        savedFiles += jsonFile.name ?: jsonName
                    }
                    else -> Unit
                }
                when (TelemetryFolderPreferences.saveFormat(this)) {
                    TelemetryFolderPreferences.SaveFormat.CSV,
                    TelemetryFolderPreferences.SaveFormat.BOTH -> {
                        val csvName = "$baseName.csv"
                        val csvFile = folder.createFile("text/csv", csvName)
                            ?: error("Unable to create CSV telemetry file.")
                        contentResolver.openOutputStream(csvFile.uri, "w")?.use {
                            it.write(TelemetrySessionCodec.encodeCsv(savedSession))
                        } ?: error("Unable to write CSV telemetry file.")
                        savedFiles += csvFile.name ?: csvName
                    }
                    else -> Unit
                }
                savedFiles
            }.onSuccess { fileNames ->
                AppLogger.info("telemetry", "Telemetry auto-saved files=${fileNames.joinToString()} samples=${session.samples.size}")
                VehicleHistoryLog.append(
                    this, currentHistoryVin(),
                    "Recording saved (${session.samples.size} samples): ${fileNames.joinToString()}"
                )
                runOnUiThread {
                    val label = if (fileNames.size == 1) fileNames.first() else "${fileNames.size} files"
                    val folderName = DocumentFile.fromTreeUri(this, folderUri)?.name ?: "the chosen folder"
                    setText(
                        R.id.recordingStatusText,
                        "Recorded ${session.samples.size} samples  •  Saved to \"$folderName\":  $label"
                    )
                    toast("Telemetry saved to \"$folderName\": ${fileNames.joinToString()}")
                }
            }.onFailure { error ->
                AppLogger.error("telemetry", "Telemetry auto-save failed", error)
                runOnUiThread {
                    toast(error.message ?: "Telemetry auto-save failed.")
                }
            }
        }.start()
    }

    private fun sessionForSavedFile(session: TelemetrySession): TelemetrySession {
        if (TelemetryFolderPreferences.includeGps(this)) return session
        return session.copy(
            samples = session.samples.map {
                it.copy(
                    latitude = null,
                    longitude = null,
                    gpsSpeedMetersPerSecond = null,
                    bearingDegrees = null,
                    altitudeMeters = null,
                    gpsAccuracyMeters = null
                )
            }
        )
    }

    private fun telemetryFileStem(session: TelemetrySession): String {
        val timestamp = runCatching {
            TELEMETRY_FILE_FORMAT.format(Instant.parse(session.recordedAt))
        }.getOrElse {
            TELEMETRY_FILE_FORMAT.format(Instant.now())
        }
        val vin = activeVinTag()
        val vinPart = if (vin.isNotBlank()) "-$vin" else ""
        return "telemetry-v${ExportNaming.appVersion(this)}$vinPart-$timestamp"
    }

    /** The connected car's VIN, sanitised for use in a filename ("" if unknown). Stamping
     *  it into every recording ties the saved data to the exact vehicle it came from. */
    private fun activeVinTag(): String {
        val vin = ObdConnectionManager.vehicleInfo?.vin?.takeIf { it.isNotBlank() }
            ?: ObdConnectionManager.vehicleIdentity?.vin
        return vin?.filter { it.isLetterOrDigit() }?.uppercase().orEmpty()
    }

    private fun telemetryFolderSummary(): String {
        val folderUri = TelemetryFolderPreferences.get(this)
        val folder = folderUri?.let { DocumentFile.fromTreeUri(this, it) }
        val folderName = folder?.name ?: "Not selected"
        val format = TelemetryFolderPreferences.saveFormat(this).name
        val gps = if (TelemetryFolderPreferences.includeGps(this)) "On" else "Off"
        return "Folder: $folderName\nFormat: $format\nInclude GPS: $gps"
    }

    private fun showDashboard() {
        selectTab(0)
        showSection(
            "Live data",
            "Record, replay, and analyze telemetry. Dials stay at zero until an adapter connects or demo data is started."
        )
        liveSectionVisible = true
        findViewById<View>(R.id.liveContent).visibility = View.VISIBLE
        findViewById<View>(R.id.dataModeBadge).visibility = View.VISIBLE
        findViewById<View>(R.id.clearCodesButton).visibility = View.GONE
        if (!recording) setText(R.id.recordingStatusText, telemetrySaveLocationLine())
        applyDashboardLayout()
    }

    /** One-line, always-visible reminder of where recordings are written, shown on the
     *  dashboard when idle so the save location isn't hidden inside a settings dialog. */
    private fun telemetrySaveLocationLine(): String {
        val folder = TelemetryFolderPreferences.get(this)?.let { DocumentFile.fromTreeUri(this, it) }
        val format = TelemetryFolderPreferences.saveFormat(this).name
        return if (folder?.name != null) {
            "Recordings save to \"${folder.name}\" ($format). Change it in Auto-save settings."
        } else {
            "No save folder chosen yet — you'll be asked to pick one the first time you record."
        }
    }

    private fun showScan() {
        selectTab(0)
        showSection("Scan OBD codes", "Read stored and pending trouble codes. Live data remains available while the adapter connects.")
        findViewById<View>(R.id.clearCodesButton).visibility =
            if (ObdConnectionManager.isConnected) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.textContent).apply {
            visibility = View.VISIBLE
            clearTextLinks()
            if (ObdConnectionManager.isConnected) {
                text = "Reading stored and pending codes...\n\nThis is read-only. The app will not clear codes."
                readTroubleCodesInto(this)
            } else {
                findViewById<ProgressBar>(R.id.headerConnectionProgress)?.visibility = View.VISIBLE
                text = "Trying to connect to the adapter...\n\n" +
                    "You can stay on this page while the app attempts connection. " +
                    "If it cannot connect within 30 seconds, use Options to change Bluetooth, Wi-Fi, USB, or ECU settings."
            }
        }
    }

    private fun readTroubleCodesInto(target: TextView) {
        findViewById<ProgressBar>(R.id.headerConnectionProgress)?.visibility = View.VISIBLE
        Thread {
            val result = runCatching { ObdConnectionManager.readTroubleCodes() }
            runOnUiThread {
                if (destroyed || isFinishing) return@runOnUiThread
                findViewById<ProgressBar>(R.id.headerConnectionProgress)?.visibility = View.GONE
                val content: CharSequence = result.fold(
                    onSuccess = { codes ->
                        VehicleHistoryLog.append(
                            this, currentHistoryVin(),
                            if (codes.isEmpty()) "Code scan: no trouble codes"
                            else "Code scan: ${codes.size} trouble code(s) — ${codes.joinToString { it.code }}"
                        )
                        if (codes.isEmpty()) {
                            "No stored or pending OBD-II trouble codes were returned.\n\nRead-only scan complete."
                        } else {
                            SpannableStringBuilder().apply {
                                appendLine("Read-only trouble-code scan complete.")
                                appendLine("Use Clear OBD codes only after recording or saving what you need.")
                                appendLine()
                                codes.groupBy { it.status }.forEach { (status, statusCodes) ->
                                    appendLine(status.name)
                                    statusCodes.forEach { code ->
                                        val description = code.description ?: "No local description"
                                        appendLine("• ${code.code}  $description")
                                        append("  Cause search: ")
                                        appendLinkedText(
                                            "Google ${code.code}",
                                            googleTroubleCodeSearchUrl(code.code, code.description)
                                        )
                                        appendLine()
                                    }
                                    appendLine()
                                }
                            }
                        }
                    },
                    onFailure = { error ->
                        "Unable to read trouble codes.\n\n${error.message ?: "The adapter did not return a valid response."}"
                    }
                )
                target.text = content
                if (content is Spanned) {
                    target.movementMethod = LinkMovementMethod.getInstance()
                    target.linksClickable = true
                } else {
                    target.clearTextLinks()
                }
            }
        }.start()
    }

    private fun TextView.clearTextLinks() {
        movementMethod = null
        linksClickable = false
    }

    private fun SpannableStringBuilder.appendLinkedText(label: String, url: String) {
        val start = length
        append(label)
        setSpan(URLSpan(url), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun googleTroubleCodeSearchUrl(code: String, description: String?): String {
        val query = buildString {
            append(code)
            append(" OBD cause")
            if (!description.isNullOrBlank()) append(" ").append(description)
        }
        return "https://www.google.com/search?q=${Uri.encode(query)}"
    }

    private fun confirmClearTroubleCodes() {
        if (!ObdConnectionManager.isConnected) {
            toast("Connect to the adapter before clearing codes.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Clear OBD codes?")
            .setMessage(
                "This sends Mode 04 to clear stored emission-related trouble codes. " +
                    "It can erase freeze-frame data and reset readiness monitors. Continue?"
            )
            .setPositiveButton("Clear codes") { _, _ -> clearTroubleCodes() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun clearTroubleCodes() {
        val target = findViewById<TextView>(R.id.textContent)
        findViewById<ProgressBar>(R.id.headerConnectionProgress)?.visibility = View.VISIBLE
        target.visibility = View.VISIBLE
        target.clearTextLinks()
        target.text = "Clearing OBD codes...\n\nDo not disconnect the adapter."
        Thread {
            val result = runCatching { ObdConnectionManager.clearTroubleCodes() }
            runOnUiThread {
                if (destroyed || isFinishing) return@runOnUiThread
                findViewById<ProgressBar>(R.id.headerConnectionProgress)?.visibility = View.GONE
                target.clearTextLinks()
                target.text = result.fold(
                    onSuccess = {
                        AppLogger.info("dtc", "Clear trouble codes command sent")
                        VehicleHistoryLog.append(this, currentHistoryVin(), "Trouble codes cleared")
                        "Clear command sent successfully.\n\nRun Scan OBD codes again to verify which codes return."
                    },
                    onFailure = { error ->
                        AppLogger.error("dtc", "Clear trouble codes failed", error)
                        "Unable to clear codes.\n\n${error.message ?: "The adapter did not return a valid response."}"
                    }
                )
            }
        }.start()
    }

    private fun showReports() {
        selectTab(0)
        showSection("Health reports", "Saved scan summaries and diagnostic evidence.")
        findViewById<TextView>(R.id.textContent).apply {
            visibility = View.VISIBLE
            text = "Telemetry JSON and CSV exports can be downloaded from Live Data.\n\n" +
                "Uploaded sessions retain playback and verbose analytics."
        }
    }

    private fun showGarage() {
        selectTab(0)
        showSection("Vehicle garage", "Keep a local name and notes for your vehicle.")
        findViewById<View>(R.id.garageContent).visibility = View.VISIBLE
        refreshGarageHistory()
    }

    private fun showSpecial() {
        selectTab(R.id.specialTab)
        showSection("Special", "Specialty HTML/JS gauges fed by live data.")
        findViewById<View>(R.id.specialContent).visibility = View.VISIBLE
        // Feed a value immediately so the dial isn't blank until the next tick.
        specialSectionVisible = true
        feedSpecialGauge(liveObdData)
    }

    /** The VIN whose history is being written/shown: live scan first, else the
     *  active garage car. */
    private fun currentHistoryVin(): String? =
        ObdConnectionManager.vehicleIdentity?.vin?.takeIf { it.isNotBlank() }
            ?: ObdConnectionManager.vehicleInfo?.vin?.takeIf { it.isNotBlank() }
            ?: GarageRepository(this).activeVehicle().takeIf { it.identityLocked }?.vin

    private fun refreshGarageHistory() {
        val vin = currentHistoryVin()
        findViewById<TextView>(R.id.vehicleHistoryText).text =
            VehicleHistoryLog.displayText(this, vin)
    }

    private fun showSection(title: String, detail: String) {
        liveSectionVisible = false
        specialSectionVisible = false
        setText(R.id.contentTitle, title)
        setText(R.id.contentDetail, detail)
        findViewById<View>(R.id.liveContent).visibility = View.GONE
        findViewById<View>(R.id.dataModeBadge).visibility = View.GONE
        findViewById<View>(R.id.textContent).visibility = View.GONE
        findViewById<View>(R.id.clearCodesButton).visibility = View.GONE
        findViewById<View>(R.id.garageContent).visibility = View.GONE
        findViewById<View>(R.id.specialContent).visibility = View.GONE
        findViewById<View>(R.id.dashboardScroll).scrollTo(0, 0)
    }

    /** Push live/demo values into the Special-tab dial: outer MAF, middle RPM, inner MPH. */
    private fun feedSpecialGauge(data: LiveObdData) {
        if (!specialSectionVisible) return
        findViewById<ApexGaugeView>(R.id.specialGauge).update(
            listOf(
                data.airflowRate / 50.0 * 100.0,   // outer: MAF g/s (max 50)
                data.rpm / 7000.0 * 100.0,         // middle: engine RPM (max 7000)
                data.speed / 250.0 * 100.0          // inner: speed km/h→% (max 250 km/h ≈ 155 mph)
            )
        )
    }

    private fun selectTab(selectedId: Int) {
        listOf(R.id.specialTab).forEach { id ->
            findViewById<Button>(id).apply {
                val selected = id == selectedId
                setTextColor(getColor(if (selected) R.color.accent else R.color.muted))
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                backgroundTintList =
                    getColorStateList(if (selected) R.color.selected else R.color.surface)
            }
        }
    }

    private fun openReconnect(@Suppress("UNUSED_PARAMETER") view: View? = null) {
        // The button relabels to "Options" while connecting; in that state it opens
        // the Settings/Options page instead of retrying the connection.
        if (findViewById<Button>(R.id.reconnectButton).text == "Options") {
            startActivity(Intent(this, SettingsActivity::class.java))
            return
        }
        // Otherwise: connect right here, in the background, with status in the car panel.
        connectionController.start()
    }

    private fun showConnectionOptions() {
        AlertDialog.Builder(this)
            .setTitle("Dashboard opened offline")
            .setMessage("Graphs use demo data until an adapter connects.")
            .setPositiveButton("Reconnect") { _, _ -> openReconnect() }
            .setNeutralButton("Connection settings") { _, _ ->
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            .setNegativeButton("Manual vehicle") { _, _ ->
                startActivity(Intent(this, VehicleSelectionActivity::class.java))
            }
            .show()
    }

    private fun saveGarage() {
        val name = findViewById<EditText>(R.id.vehicleNameInput).text.toString().trim()
        val notes = findViewById<EditText>(R.id.vehicleNotesInput).text.toString().trim()
        getSharedPreferences("garage", MODE_PRIVATE).edit()
            .putString("name", name)
            .putString("notes", notes)
            .apply()
        // Also store per-VIN in the app's garage memory so Load can bring this
        // car back later — no files involved.
        val repository = GarageRepository(this)
        val current = repository.activeVehicle()
        repository.save(current.copy(name = name.ifBlank { current.name }, notes = notes))
        updateProjectVehiclePanel()
        toast("Vehicle saved to the garage.")
    }

    /** Load a car the app has saved in memory — a simple picker, not a file browser. */
    private fun showLoadVehicleDialog() {
        val repository = GarageRepository(this)
        val vehicles = repository.list()
        if (vehicles.isEmpty()) {
            toast("No vehicles saved yet. Connect to a car or tap Save vehicle first.")
            return
        }
        val labels = vehicles.map { vehicle ->
            buildString {
                append(vehicle.displayName)
                if (vehicle.vin != GarageRepository.UNKNOWN_VIN) {
                    append("\nVIN ").append(vehicle.vin)
                }
            }
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Load a saved vehicle")
            .setItems(labels) { _, index ->
                val vehicle = vehicles[index]
                repository.select(vehicle.vin)
                getSharedPreferences("garage", MODE_PRIVATE).edit()
                    .putString("name", vehicle.name)
                    .putString("notes", vehicle.notes)
                    .apply()
                loadGarage()
                AppLogger.info("garage", "Vehicle loaded from garage vin=${vehicle.vin}")
                toast("Loaded ${vehicle.displayName}.")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun loadGarage() {
        val preferences = getSharedPreferences("garage", MODE_PRIVATE)
        findViewById<EditText>(R.id.vehicleNameInput).setText(preferences.getString("name", ""))
        findViewById<EditText>(R.id.vehicleNotesInput).setText(preferences.getString("notes", ""))
        updateProjectVehiclePanel()
    }

    private fun clearGarage() {
        getSharedPreferences("garage", MODE_PRIVATE).edit().clear().apply()
    }

    private fun updateProjectVehiclePanel() {
        val preferences = getSharedPreferences("garage", MODE_PRIVATE)
        val savedName = preferences.getString("name", "").orEmpty().trim()
        val savedNotes = preferences.getString("notes", "").orEmpty().trim()
        val identity = ObdConnectionManager.vehicleIdentity
        val info = ObdConnectionManager.vehicleInfo
        val connected = ObdConnectionManager.isConnected
        // The VIN is the headline: live scan first, then the last scan saved in
        // the garage so the panel stays filled in when offline.
        val savedVehicle = GarageRepository(this).activeVehicle().takeIf { it.identityLocked }
        val vin = identity?.vin?.takeIf { it.isNotBlank() }
            ?: info?.vin?.takeIf { it.isNotBlank() }
            ?: savedVehicle?.vin
        // Instant, offline: cached online decode if we have one, else WMI+year.
        val decoded = vin?.let { VinLookup.cached(this, it) }
        // First time we see a VIN this session, look it up online (per-VIN, ~1KB) to
        // fill in model/body/engine/plant, then redraw. Cached afterwards, incl. offline.
        vin?.let { maybeEnrichVin(it) }
        val vehicleName = when {
            savedName.isNotBlank() -> savedName
            decoded != null -> decoded.displayLine()
            identity != null -> identity.manufacturer
            savedVehicle != null -> savedVehicle.displayName
            else -> "Project vehicle"
        }
        val reconnecting = ObdConnectionManager.reconnecting
        val busy = !connected && (connecting || reconnecting)
        val status = when {
            connected -> "Connected · ${ObdConnectionManager.adapterName ?: "OBD adapter"}"
            reconnecting -> "Reconnecting…"
            connecting -> connectingStatus.ifBlank { "Connecting…" }
            else -> "Offline · Demo data"
        }
        findViewById<TextView>(R.id.projectVehicleVin).text = when {
            vin != null -> "VIN $vin"
            connected -> "VIN — reading from car…"
            else -> "VIN not read yet"
        }
        // Everything the car told us: live info from the manager when connected,
        // else the last saved read for this VIN. Drop the VIN line since it is
        // already the headline above.
        val infoLines = (info?.displayLines()
            ?: vin?.let {
                getSharedPreferences(ConnectionController.VEHICLE_INFO_PREFS, MODE_PRIVATE)
                    .getString(it, null)?.split("\n")
            }
            ?: emptyList()).filterNot { it.startsWith("VIN") || it.isBlank() }
        val details = buildList {
            if (busy && connectingDetail.isNotBlank()) add(connectingDetail)
            identity?.modelHint?.takeIf { it.isNotBlank() }?.let { add(it) }
            decoded?.modelYear?.let { add("Model year: $it") }
            if (decoded?.detailed == true) {
                // Full vPIC decode: show the real specs, and prefer the plant line
                // over the coarse WMI region.
                addAll(decoded.detailLines())
            } else {
                decoded?.region?.let { add("Assembled in $it") }
            }
            addAll(infoLines)
            if (connected) {
                ObdConnectionManager.endpoint?.let { add("Adapter: ${ObdConnectionManager.adapterName ?: "ELM327"} · $it") }
            }
            if (savedNotes.isNotBlank()) add(savedNotes)
            if (isEmpty()) add("Open Garage to add the car name, notes, and vehicle details.")
        }.joinToString("\n")
        setText(R.id.projectVehicleName, vehicleName)
        setText(R.id.projectVehicleStatus, status)
        setText(R.id.projectVehicleDetails, details)
        findViewById<ProgressBar>(R.id.projectConnectingBar)?.visibility =
            if (busy) View.VISIBLE else View.GONE
    }

    /**
     * Kick a one-shot online vPIC decode for [vin] (once per VIN per session), off the
     * main thread. When it comes back with richer data, redraw the panel. Silent on
     * failure — the offline decode already shown stays put.
     */
    private fun maybeEnrichVin(vin: String) {
        val clean = vin.filter { it.isLetterOrDigit() }.uppercase()
        if (clean.length != 17 || !enrichedVins.add(clean)) return
        Thread {
            VinLookup.enrich(this, clean) { enriched ->
                if (!destroyed && enriched.detailed) {
                    runOnUiThread { if (!destroyed) updateProjectVehiclePanel() }
                }
            }
        }.start()
    }

    private fun clearCharts() {
        listOf(
            R.id.rpmChart, R.id.speedChart, R.id.tempChart,
            R.id.voltageChart, R.id.loadChart, R.id.fuelTrimChart
        ).forEach { chart(it).clear() }
    }

    private fun chart(id: Int): TelemetryChartView = findViewById(id)
    private fun setText(id: Int, value: String) { findViewById<TextView>(id).text = value }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    private fun formatTime(millis: Long): String {
        val seconds = millis / 1_000
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }

    private enum class ExportType { JSON, CSV }

    private enum class DashboardLayout(
        val title: String,
        val shortTitle: String,
        val description: String
    ) {
        FULL("Full dashboard", "Full", "Gauges, graphs, details, and session playback"),
        COMPACT("Compact gauges", "Compact", "Large values and essential supporting signals"),
        GRAPHS("Graphs only", "Graphs", "Continuous signal charts for trend comparison"),
        PLAYBACK("Playback focus", "Playback", "Timeline and selectable recorded-data visuals")
    }

    companion object {
        const val EXTRA_CONNECTION_FAILED = "connectionFailed"
        const val EXTRA_OPEN_GARAGE = "openGarage"
        const val EXTRA_OPEN_SCAN = "openScan"
        const val EXTRA_START_CONNECTING = "startConnecting"
        const val EXTRA_START_DEMO = "startDemo"
        const val EXTRA_NEW_PROJECT = "newProject"
        private const val SAMPLE_INTERVAL_MS = 650L
        // Minimum gap between VIN/vehicle-info retry reads while connected.
        private const val VEHICLE_REFRESH_INTERVAL_MS = 30_000L
        private const val MAX_RECORDING_MILLIS = 30 * 60 * 1_000L
        private const val RECENT_SAMPLE_LIMIT = 600
        private const val REQUEST_IMPORT = 901
        private const val REQUEST_EXPORT = 902
        private const val REQUEST_LOCATION = 903
        private const val REQUEST_TELEMETRY_FOLDER = 904
        private const val VIEW_PREFERENCES = "live_data_view"
        private const val VIEW_LAYOUT_KEY = "dashboard_layout"
        private val TELEMETRY_FILE_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US).withZone(ZoneOffset.UTC)
    }
}
