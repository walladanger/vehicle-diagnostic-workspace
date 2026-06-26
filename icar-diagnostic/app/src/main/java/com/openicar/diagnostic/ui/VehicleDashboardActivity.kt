package com.openicar.diagnostic.ui

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.EcuReferenceTables
import com.openicar.diagnostic.obd.LiveObdData
import com.openicar.diagnostic.obd.ObdConnectionManager
import com.openicar.diagnostic.telemetry.TelemetryAnalyzer
import com.openicar.diagnostic.telemetry.TelemetrySample
import com.openicar.diagnostic.telemetry.TelemetrySession
import com.openicar.diagnostic.telemetry.TelemetrySessionCodec
import java.time.Instant
import kotlin.math.sin
import kotlin.random.Random

class VehicleDashboardActivity : InsetAwareActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val recentSamples = ArrayDeque<TelemetrySample>()
    private val recordingSamples = mutableListOf<TelemetrySample>()
    private var sampleIndex = 0
    private var liveSectionVisible = true
    private var recording = false
    private var recordingStartedAt = 0L
    private var activeSession: TelemetrySession? = null
    private var playbackIndex = 0
    private var playbackPlaying = false
    private var playbackSpeed = 1.0
    private var playbackVisualization = PlaybackVisualization.LINE
    private var dashboardLayout = DashboardLayout.FULL
    private var pendingExport = ExportType.JSON
    private var liveObdData = LiveObdData()
    private var streamEnabled = true
    private var pollIntervalMillis = 500L
    @Volatile private var pollInFlight = false

    private val demoTicker = object : Runnable {
        override fun run() {
            if (liveSectionVisible && !playbackPlaying && streamEnabled) updateTelemetry()
            handler.postDelayed(this, pollIntervalMillis)
        }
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
        configureCharts()
        configureSessionControls()
        dashboardLayout = loadDashboardLayout()
        findViewById<Button>(R.id.homeButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.reconnectButton).setOnClickListener(::openReconnect)
        findViewById<Button>(R.id.dashboardTab).setOnClickListener { showDashboard() }
        findViewById<Button>(R.id.scanTab).setOnClickListener { showScan() }
        findViewById<Button>(R.id.reportsTab).setOnClickListener { showReports() }
        findViewById<Button>(R.id.garageTab).setOnClickListener { showGarage() }
        findViewById<Button>(R.id.saveVehicleButton).setOnClickListener { saveGarage() }
        findViewById<Button>(R.id.customDashboardButton).setOnClickListener {
            startActivity(Intent(this, CustomDashboardActivity::class.java))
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
        loadGarage()
        showDashboard()
        if (intent.getBooleanExtra(EXTRA_OPEN_GARAGE, false)) showGarage()
        if (intent.getBooleanExtra(EXTRA_CONNECTION_FAILED, false)) showConnectionOptions()
    }

    override fun onResume() {
        super.onResume()
        handler.post(demoTicker)
    }

    override fun onPause() {
        handler.removeCallbacks(demoTicker)
        handler.removeCallbacks(playbackTicker)
        super.onPause()
    }

    private fun configureCharts() {
        chart(R.id.rpmChart).configure(0f, 7_000f, getColor(R.color.brand))
        chart(R.id.speedChart).configure(0f, 180f, getColor(R.color.accent))
        chart(R.id.tempChart).configure(40f, 120f, getColor(R.color.danger))
        chart(R.id.voltageChart).configure(10f, 16f, getColor(R.color.brand))
        chart(R.id.loadChart).configure(0f, 100f, getColor(R.color.accent))
        chart(R.id.fuelTrimChart).configure(-25f, 25f, getColor(R.color.brand))
    }

    private fun configureSessionControls() {
        findViewById<Button>(R.id.recordButton).setOnClickListener { toggleRecording() }
        findViewById<Button>(R.id.uploadButton).setOnClickListener { openTelemetryFile() }
        findViewById<Button>(R.id.downloadButton).setOnClickListener {
            pendingExport = ExportType.JSON
            createExportFile("telemetry-session.json", "application/json")
        }
        findViewById<Button>(R.id.csvButton).setOnClickListener {
            pendingExport = ExportType.CSV
            createExportFile("telemetry-session.csv", "text/csv")
        }
        findViewById<Button>(R.id.analyticsButton).setOnClickListener { toggleAnalytics() }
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
        val sample = TelemetrySample(
            elapsed, rpm, speed, coolant, voltage, throttle, engineLoad, maf, fuelTrim
        )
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
        findViewById<ReplitGaugeDashboardView>(R.id.replitGaugeDashboard)
            .setData(liveObdData, false)
        recentSamples.addLast(sample)
        while (recentSamples.size > RECENT_SAMPLE_LIMIT) recentSamples.removeFirst()
        if (recording) recordingSamples += sample
        if (recording) {
            setText(
                R.id.recordingStatusText,
                "Recording  •  ${formatTime(elapsed)}  •  ${recordingSamples.size} samples"
            )
        }
        renderSample(sample, appendToCharts = true)
        sampleIndex += 1
    }

    private fun updateTelemetry() {
        if (!ObdConnectionManager.isConnected) {
            updateDemoTelemetry()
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
                val elapsed = if (recording) {
                    System.currentTimeMillis() - recordingStartedAt
                } else {
                    sampleIndex * pollIntervalMillis
                }
                val sample = TelemetrySample(
                    elapsed,
                    next.rpm,
                    next.speed,
                    next.coolantTemp,
                    next.batteryVoltage,
                    next.throttlePosition,
                    next.engineLoad,
                    next.airflowRate,
                    next.fuelTrimShortTerm
                )
                recentSamples.addLast(sample)
                while (recentSamples.size > RECENT_SAMPLE_LIMIT) recentSamples.removeFirst()
                if (recording) recordingSamples += sample
                renderSample(sample, appendToCharts = true)
                findViewById<ReplitGaugeDashboardView>(R.id.replitGaugeDashboard)
                    .setData(next, true)
                sampleIndex += 1
            }
        }.start()
    }

    private fun toggleLiveStream() {
        streamEnabled = !streamEnabled
        updateStreamButton()
    }

    private fun updateStreamButton() {
        findViewById<Button>(R.id.liveStreamButton).apply {
            text = when {
                streamEnabled && ObdConnectionManager.isConnected -> "Live Adapter — Tap to Pause"
                streamEnabled -> "Live — Tap to Pause"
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

    private fun updateConnectionHeader() {
        val connected = ObdConnectionManager.isConnected
        findViewById<TextView>(R.id.replitConnectionBadge).apply {
            text = if (connected) {
                "●  ${ObdConnectionManager.adapterName ?: "Connected"}"
            } else {
                "●  Demo Data"
            }
            setTextColor(
                getColor(
                    if (connected) R.color.dashboard_success
                    else R.color.dashboard_secondary_foreground
                )
            )
        }
        ObdConnectionManager.vehicleIdentity?.let {
            setText(R.id.replitVehicleTitle, it.manufacturer)
            setText(R.id.replitVehicleSubtitle, "VIN ${it.vin}")
        }
        updateStreamButton()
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

    private fun renderSample(sample: TelemetrySample, appendToCharts: Boolean) {
        setText(R.id.rpmValue, sample.rpm.toInt().toString())
        setText(R.id.speedValue, sample.speed.toInt().toString())
        setText(R.id.rpmChartValue, "${sample.rpm.toInt()} rpm")
        setText(R.id.speedChartValue, "${sample.speed.toInt()} km/h")
        setText(R.id.tempChartValue, "${sample.coolant.toInt()} °C")
        setText(R.id.voltageChartValue, "%.1f V".format(sample.voltage))
        setText(R.id.loadChartValue, "${sample.engineLoad.toInt()} %")
        setText(R.id.fuelTrimChartValue, "%+.1f %%".format(sample.fuelTrim))
        setText(R.id.coolantValue, "Coolant\n${sample.coolant.toInt()} °C")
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
            recording = true
            recordingStartedAt = System.currentTimeMillis()
            recordingSamples.clear()
            activeSession = null
            findViewById<Button>(R.id.recordButton).apply {
                text = "Stop recording"
                backgroundTintList = getColorStateList(R.color.danger)
            }
            setText(R.id.recordingStatusText, "Recording  •  0:00  •  0 samples")
            toast("Telemetry recording started.")
        } else {
            recording = false
            activeSession = TelemetrySession(
                title = "Vehicle telemetry",
                recordedAt = Instant.now().toString(),
                source = "demo",
                samples = recordingSamples.toList()
            )
            findViewById<Button>(R.id.recordButton).apply {
                text = "Record live data"
                backgroundTintList = getColorStateList(R.color.brand)
            }
            setText(
                R.id.recordingStatusText,
                "Recorded ${recordingSamples.size} samples  •  Ready for playback or download"
            )
            activeSession?.let(::preparePlayback)
            toast("Recording stopped: ${recordingSamples.size} samples.")
        }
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
                backgroundTintList = getColorStateList(if (selected) R.color.brand else R.color.surface)
                setTextColor(getColor(if (selected) R.color.surface else R.color.ink))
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
        val session = currentExportSession()
        if (session == null || session.samples.isEmpty()) {
            toast("No telemetry is available for analysis.")
            return
        }
        view.text = TelemetryAnalyzer.analyze(session).verboseText()
        view.visibility = View.VISIBLE
    }

    private fun openTelemetryFile() {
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
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQUEST_IMPORT -> importSession(uri)
            REQUEST_EXPORT -> exportSession(uri)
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
            toast("Telemetry session uploaded.")
        }.onFailure { toast(it.message ?: "Telemetry upload failed.") }
    }

    private fun exportSession(uri: Uri) {
        val session = currentExportSession() ?: return
        runCatching {
            val bytes = when (pendingExport) {
                ExportType.JSON -> TelemetrySessionCodec.encode(session)
                ExportType.CSV -> TelemetrySessionCodec.encodeCsv(session)
            }
            contentResolver.openOutputStream(uri, "w")?.use { it.write(bytes) }
                ?: error("Unable to create telemetry file.")
        }.onSuccess {
            toast(if (pendingExport == ExportType.JSON) "Telemetry downloaded." else "CSV exported.")
        }.onFailure { toast(it.message ?: "Telemetry download failed.") }
    }

    private fun showDashboard() {
        selectTab(R.id.dashboardTab)
        showSection(
            "Live data",
            "Record, upload, replay, export, and analyze telemetry. Demo data is clearly labeled."
        )
        liveSectionVisible = true
        findViewById<View>(R.id.liveContent).visibility = View.VISIBLE
        findViewById<View>(R.id.dataModeBadge).visibility = View.VISIBLE
        applyDashboardLayout()
    }

    private fun showScan() {
        selectTab(R.id.scanTab)
        showSection("ECU system scan", "Read-only controller discovery and health state.")
        findViewById<TextView>(R.id.textContent).apply {
            visibility = View.VISIBLE
            text = EcuReferenceTables.vag.joinToString("\n\n") {
                "${it.name}\nWaiting for adapter  ·  Request 0x${it.requestId.toString(16).uppercase()}"
            }
        }
    }

    private fun showReports() {
        selectTab(R.id.reportsTab)
        showSection("Health reports", "Saved scan summaries and diagnostic evidence.")
        findViewById<TextView>(R.id.textContent).apply {
            visibility = View.VISIBLE
            text = "Telemetry JSON and CSV exports can be downloaded from Live Data.\n\n" +
                "Uploaded sessions retain playback and verbose analytics."
        }
    }

    private fun showGarage() {
        selectTab(R.id.garageTab)
        showSection("Vehicle garage", "Keep a local name and notes for your vehicle.")
        findViewById<View>(R.id.garageContent).visibility = View.VISIBLE
    }

    private fun showSection(title: String, detail: String) {
        liveSectionVisible = false
        setText(R.id.contentTitle, title)
        setText(R.id.contentDetail, detail)
        findViewById<View>(R.id.liveContent).visibility = View.GONE
        findViewById<View>(R.id.dataModeBadge).visibility = View.GONE
        findViewById<View>(R.id.textContent).visibility = View.GONE
        findViewById<View>(R.id.garageContent).visibility = View.GONE
        findViewById<View>(R.id.dashboardScroll).scrollTo(0, 0)
    }

    private fun selectTab(selectedId: Int) {
        listOf(R.id.dashboardTab, R.id.scanTab, R.id.reportsTab, R.id.garageTab).forEach { id ->
            findViewById<Button>(id).apply {
                val selected = id == selectedId
                setTextColor(getColor(if (selected) R.color.brand else R.color.ink))
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                backgroundTintList =
                    getColorStateList(if (selected) R.color.selected else R.color.surface)
            }
        }
    }

    private fun openReconnect(@Suppress("UNUSED_PARAMETER") view: View? = null) {
        startActivity(Intent(this, VehicleDetectionActivity::class.java))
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
        getSharedPreferences("garage", MODE_PRIVATE).edit()
            .putString("name", findViewById<EditText>(R.id.vehicleNameInput).text.toString())
            .putString("notes", findViewById<EditText>(R.id.vehicleNotesInput).text.toString())
            .apply()
        toast("Vehicle saved.")
    }

    private fun loadGarage() {
        val preferences = getSharedPreferences("garage", MODE_PRIVATE)
        findViewById<EditText>(R.id.vehicleNameInput).setText(preferences.getString("name", ""))
        findViewById<EditText>(R.id.vehicleNotesInput).setText(preferences.getString("notes", ""))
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
        private const val SAMPLE_INTERVAL_MS = 650L
        private const val RECENT_SAMPLE_LIMIT = 600
        private const val REQUEST_IMPORT = 901
        private const val REQUEST_EXPORT = 902
        private const val VIEW_PREFERENCES = "live_data_view"
        private const val VIEW_LAYOUT_KEY = "dashboard_layout"
    }
}
