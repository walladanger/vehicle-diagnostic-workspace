package com.openicar.diagnostic.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.ExportNaming
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.CustomPidDefinition
import com.openicar.diagnostic.obd.CustomPidRepository
import com.openicar.diagnostic.obd.ObdConnectionManager
import com.openicar.diagnostic.obd.ObdConnectionPreferences
import com.openicar.diagnostic.obd.VehicleIdentityDecoder
import org.json.JSONArray

class DiagnosticToolsActivity : InsetAwareActivity() {
    private val terminalLog = StringBuilder()
    private val monitorLog = StringBuilder()
    private var pendingExportText = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_diagnostic_tools)
        AppLogger.info("screen", "Diagnostic tools opened")

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.terminalTab).setOnClickListener { showPanel(R.id.terminalPanel) }
        findViewById<Button>(R.id.protocolTab).setOnClickListener { showPanel(R.id.protocolPanel) }
        findViewById<Button>(R.id.monitorTab).setOnClickListener { showPanel(R.id.monitorPanel) }
        findViewById<Button>(R.id.pidTab).setOnClickListener { showPanel(R.id.pidPanel) }
        findViewById<Button>(R.id.sendCommandButton).setOnClickListener { sendTerminalCommand() }
        findViewById<Button>(R.id.exportTerminalButton).setOnClickListener {
            exportText(ExportNaming.stamped(this, "terminal-log", "txt"), terminalLog.toString())
        }
        findViewById<Button>(R.id.applyHeaderButton).setOnClickListener { applyHeader() }
        findViewById<Button>(R.id.readVinDidButton).setOnClickListener { readUdsVin() }
        findViewById<Button>(R.id.startMonitorButton).setOnClickListener { startMonitor() }
        findViewById<Button>(R.id.stopMonitorButton).setOnClickListener { sendMonitorStop() }
        findViewById<Button>(R.id.savePidButton).setOnClickListener { saveCustomPid() }
        findViewById<Button>(R.id.loadVwCcPackButton).setOnClickListener { loadVwCcPack() }
        findViewById<EditText>(R.id.p2Input).setText("50")
        findViewById<EditText>(R.id.p2StarInput).setText("5000")
        findViewById<EditText>(R.id.headerInput).setText("7E0")
        findViewById<EditText>(R.id.pidModeInput).setText("01")
        findViewById<EditText>(R.id.pidUnitInput).setText("unit")
        findViewById<EditText>(R.id.pidFormulaInput).setText("A")
        findViewById<EditText>(R.id.pidMinInput).setText("0")
        findViewById<EditText>(R.id.pidMaxInput).setText("100")
        findViewById<EditText>(R.id.pidBytesInput).setText("1")
        wireProtocolSwitches()
        wireHelpDialogs()
        refreshPidList()
        populatePresetList()
        appendTerminal("INFO", "Diagnostic tools ready. Connected=${ObdConnectionManager.isConnected}")
    }

    /** Build the tappable list of ready-made AT/OBD commands under the terminal. */
    private fun populatePresetList() {
        val list = findViewById<LinearLayout>(R.id.presetList)
        TerminalPresets.all.forEach { preset ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                isClickable = true
                isFocusable = true
                setBackgroundResource(android.R.drawable.list_selector_background)
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnClickListener {
                    findViewById<EditText>(R.id.commandInput).setText(preset.command)
                    findViewById<EditText>(R.id.commandInput).setSelection(preset.command.length)
                }
            }
            row.addView(TextView(this).apply {
                text = "${preset.command} — ${preset.label}"
                setTextColor(getColor(R.color.ink))
                textSize = 14f
                setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            })
            row.addView(TextView(this).apply {
                text = preset.description
                setTextColor(getColor(R.color.muted))
                textSize = 12f
            })
            list.addView(row)
            list.addView(View(this).apply {
                setBackgroundColor(getColor(R.color.line))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    /** UDS and KWP2000 are mutually exclusive bus protocols on the same session. */
    private fun wireProtocolSwitches() {
        val uds = findViewById<Switch>(R.id.udsSwitch)
        val kwp = findViewById<Switch>(R.id.kwpSwitch)
        uds.isChecked = true
        kwp.isChecked = false
        uds.setOnCheckedChangeListener { _, checked -> if (checked) kwp.isChecked = false }
        kwp.setOnCheckedChangeListener { _, checked -> if (checked) uds.isChecked = false }
    }

    private fun wireHelpDialogs() {
        findViewById<TextView>(R.id.terminalHelp).setOnClickListener {
            help(
                "Live terminal",
                "Use this to talk directly to the OBD adapter. Type an ELM327 AT command (for " +
                    "example ATZ to reset the dongle, ATDP to display the active protocol) or any " +
                    "OBD mode/PID like 0100, 010C, 03 (read codes). The reply is the raw text the " +
                    "adapter returned — exactly what the app sees during normal polling. Helpful for " +
                    "debugging odd responses or running a one-off query without leaving the app."
            )
        }
        findViewById<TextView>(R.id.protocolHelp).setOnClickListener {
            help(
                "Protocol control",
                "Most cars use either UDS (ISO 14229, modern CAN cars from ~2008+) or KWP2000 " +
                    "(ISO 14230, older European cars) — the two switches are exclusive; whichever " +
                    "is on picks the ELM327 protocol Apply sends (UDS = CAN 11/500, KWP2000 = " +
                    "ISO 14230-4 fast init). The CAN header tells the adapter which ECU to address " +
                    "(7E0 is the engine ECU on most cars; 7E1 is the transmission) and Apply also " +
                    "sets the matching response filter. P2 and P2* set how long the ECU has to " +
                    "reply before the adapter gives up — usually 50 / 5000. Apply header sends all " +
                    "of this to the adapter live and saves the header and protocol so they survive " +
                    "the next reconnect."
            )
        }
        findViewById<TextView>(R.id.monitorHelp).setOnClickListener {
            help(
                "Message monitor",
                "Runs the adapter's AT MA (Monitor All) command, which dumps every CAN frame the " +
                    "bus is broadcasting until you press Stop. Great for spotting which IDs are " +
                    "active and what data the car sends without being asked. The monitor blocks " +
                    "ordinary polling while it runs — always stop capture before going back to the " +
                    "dashboard."
            )
        }
        findViewById<TextView>(R.id.pidHelp).setOnClickListener {
            help(
                "Custom PID builder",
                "Lets you teach the app a PID/DID it does not know natively. Pick a mode (01 for " +
                    "standard live data, 22 for UDS Data Identifiers), enter the PID code, a unit, " +
                    "and a formula that converts the response bytes into a number — for example " +
                    "(A * 256 + B) / 4 for engine RPM. Saved PIDs become available on the dashboard " +
                    "alongside the built-in metrics."
            )
        }
    }

    private fun help(title: String, body: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(body)
            .setPositiveButton("Got it", null)
            .show()
    }

    private fun showPanel(panelId: Int) {
        val panelTabs = mapOf(
            R.id.terminalPanel to R.id.terminalTab,
            R.id.protocolPanel to R.id.protocolTab,
            R.id.monitorPanel to R.id.monitorTab,
            R.id.pidPanel to R.id.pidTab
        )
        panelTabs.forEach { (panel, tab) ->
            val selected = panel == panelId
            findViewById<View>(panel).visibility = if (selected) View.VISIBLE else View.GONE
            // Same selected-tab treatment as the dashboard tabs so every tab row
            // in the app looks and behaves identically.
            findViewById<Button>(tab).apply {
                setTextColor(getColor(if (selected) R.color.accent else R.color.muted))
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                backgroundTintList =
                    getColorStateList(if (selected) R.color.selected else R.color.surface)
            }
        }
    }

    private fun sendTerminalCommand() {
        val command = findViewById<EditText>(R.id.commandInput).text.toString().trim().uppercase()
        if (command.isBlank()) {
            toast("Enter a command.")
            return
        }
        findViewById<EditText>(R.id.commandInput).text.clear()
        runCommand(command) { response ->
            appendTerminal("TX", command)
            val tag = if (response.error == null) "RX" else "ERR"
            appendTerminal(tag, response.lines.joinToString("\n").ifBlank { response.error?.name ?: "(empty)" })
        }
    }

    /**
     * Applies the selected bus protocol (UDS -> CAN 11/500, KWP2000 -> ISO 14230-4 fast init),
     * the P2/P2* timing, and the CAN header/response filter to the live adapter, then persists
     * the header and protocol into EcuConnectionSettings so a later reconnect keeps them
     * instead of silently reverting to whatever ECU Settings had before.
     */
    private fun applyHeader() {
        val header = findViewById<EditText>(R.id.headerInput).text.toString().trim().uppercase()
        if (!isHex(header)) {
            toast("Enter a hex header, e.g. 7E0.")
            return
        }
        val useUds = findViewById<Switch>(R.id.udsSwitch).isChecked
        val useKwp = findViewById<Switch>(R.id.kwpSwitch).isChecked
        val protocol = when {
            useUds -> 6 // ISO 15765-4 CAN 11/500, matches VagUdsProtocol's UDS targeting
            useKwp -> 5 // ISO 14230-4 KWP fast init
            else -> null
        }
        val p2Millis = findViewById<EditText>(R.id.p2Input).text.toString().toIntOrNull()
        val p2StarMillis = findViewById<EditText>(R.id.p2StarInput).text.toString().toIntOrNull()

        val commands = mutableListOf("ATH1")
        protocol?.let { commands += "ATSP$it" }
        p2Millis?.takeIf { it > 0 }?.let { p2 ->
            // ATST's register is 4.096 ms per unit; P2 is the ISO 14229 max ECU response time.
            val atstHex = (p2 / 4).coerceIn(1, 255).toString(16).uppercase().padStart(2, '0')
            commands += "ATST$atstHex"
        }
        commands += "ATSH$header"
        header.toIntOrNull(16)?.let { requestId ->
            commands += "ATCRA${(requestId + 8).toString(16).uppercase().padStart(3, '0')}"
        }
        val timeout = (p2StarMillis?.takeIf { it > 0 }?.toLong() ?: 5_000L).coerceIn(2_000L, 20_000L)

        runProtocolSequence(commands, timeout) {
            persistProtocolSettings(header, protocol)
            showPanel(R.id.terminalPanel)
        }
    }

    private fun readUdsVin() {
        val header = findViewById<EditText>(R.id.headerInput).text.toString().trim().uppercase()
        val requestId = header.toIntOrNull(16)
        if (requestId == null) {
            toast("Enter a hex header first, e.g. 7E0.")
            return
        }
        val responseId = requestId + 8
        val setup = listOf(
            "ATH1",
            "ATSP6",
            "ATSH${requestId.toString(16).uppercase().padStart(3, '0')}",
            "ATCRA${responseId.toString(16).uppercase().padStart(3, '0')}"
        )
        AppLogger.info("tools", "UDS VIN read requested header=$header")
        Thread {
            runCatching {
                setup.forEach { ObdConnectionManager.executeRaw(it, 5_000) }
                ObdConnectionManager.executeRaw("22F190", 10_000)
            }.onSuccess { response ->
                val identity = VehicleIdentityDecoder.decodeUdsVin(response)
                runOnUiThread {
                    appendTerminal("TX", "22F190")
                    if (identity != null) {
                        appendTerminal("RX", "VIN ${identity.vin} (${identity.manufacturer})")
                    } else {
                        appendTerminal(
                            if (response.error == null) "RX" else "ERR",
                            response.lines.joinToString("\n").ifBlank { response.error?.name ?: "(empty)" }
                        )
                    }
                    showPanel(R.id.terminalPanel)
                }
            }.onFailure { error ->
                AppLogger.error("tools", "UDS VIN read failed", error)
                runOnUiThread {
                    appendTerminal("ERR", error.message ?: "Command failed.")
                    toast(error.message ?: "Command failed.")
                }
            }
        }.start()
    }

    private fun persistProtocolSettings(header: String, protocol: Int?) {
        val current = ObdConnectionPreferences.load(this)
        val updatedEcu = current.ecu.copy(
            customFunctionalHeader = header,
            ecuProtocol = protocol ?: current.ecu.ecuProtocol
        )
        ObdConnectionPreferences.save(this, current.copy(ecu = updatedEcu))
        AppLogger.info("tools", "Persisted protocol settings header=$header protocol=${updatedEcu.ecuProtocol}")
    }

    private fun isHex(value: String): Boolean = value.isNotBlank() && value.all { it.digitToIntOrNull(16) != null }

    private fun runProtocolSequence(
        commands: List<String>,
        timeoutMillis: Long,
        onDone: () -> Unit = {}
    ) {
        AppLogger.info("tools", "Protocol sequence requested commands=$commands")
        Thread {
            var failed = false
            commands.forEach { command ->
                if (failed) return@forEach
                runCatching { ObdConnectionManager.executeRaw(command, timeoutMillis) }
                    .onSuccess { response ->
                        runOnUiThread {
                            appendTerminal("TX", command)
                            appendTerminal(
                                if (response.error == null) "RX" else "ERR",
                                response.lines.joinToString("\n").ifBlank { response.error?.name ?: "(empty)" }
                            )
                        }
                    }
                    .onFailure { error ->
                        failed = true
                        AppLogger.error("tools", "Protocol command failed command=$command", error)
                        runOnUiThread {
                            appendTerminal("ERR", error.message ?: "Command failed.")
                            toast(error.message ?: "Command failed.")
                        }
                    }
            }
            if (!failed) {
                runOnUiThread { onDone() }
            }
        }.start()
    }

    private fun startMonitor() {
        monitorLog.clear()
        appendMonitor("Starting AT MA capture. This may block some adapters until stopped.")
        runCommand("AT MA", timeoutMillis = 8_000) { response ->
            val lines = response.lines.joinToString("\n").ifBlank { response.error?.name ?: "(empty)" }
            appendMonitor(lines)
        }
    }

    private fun sendMonitorStop() {
        runCommand("AT", timeoutMillis = 2_000) { response ->
            appendMonitor("Stop requested: ${response.lines.joinToString(" ").ifBlank { response.error?.name ?: "OK" }}")
        }
    }

    private fun runCommand(
        command: String,
        timeoutMillis: Long = 5_000,
        onResult: (com.openicar.diagnostic.obd.ElmResponse) -> Unit
    ) {
        AppLogger.info("tools", "Raw command requested command=$command")
        Thread {
            runCatching { ObdConnectionManager.executeRaw(command, timeoutMillis) }
                .onSuccess { response -> runOnUiThread { onResult(response) } }
                .onFailure { error ->
                    AppLogger.error("tools", "Raw command failed command=$command", error)
                    runOnUiThread {
                        appendTerminal("ERR", error.message ?: "Command failed.")
                        toast(error.message ?: "Command failed.")
                    }
                }
        }.start()
    }

    private fun saveCustomPid() {
        val definition = CustomPidDefinition(
            name = rawText(R.id.pidNameInput),
            mode = text(R.id.pidModeInput),
            pid = text(R.id.pidCodeInput),
            unit = rawText(R.id.pidUnitInput),
            minimum = text(R.id.pidMinInput).toDoubleOrNull() ?: 0.0,
            maximum = text(R.id.pidMaxInput).toDoubleOrNull() ?: 100.0,
            byteCount = text(R.id.pidBytesInput).toIntOrNull() ?: 1,
            formula = rawText(R.id.pidFormulaInput)
        )
        val error = CustomPidRepository.validate(definition)
        if (error != null) {
            toast(error)
            return
        }
        val next = CustomPidRepository.load(this)
            .filterNot { it.command.equals(definition.command, ignoreCase = true) } + definition
        CustomPidRepository.save(this, next)
        AppLogger.info("tools", "Custom PID saved command=${definition.command}")
        refreshPidList()
        toast("Custom PID saved.")
    }

    private fun loadVwCcPack() {
        val packed = runCatching {
            assets.open("pid_packs/volkswagen_cc.json").bufferedReader().use { it.readText() }
        }.getOrNull()
        if (packed == null) {
            toast("Volkswagen CC pack not found.")
            return
        }
        val array = runCatching { JSONArray(packed) }.getOrNull()
        if (array == null) {
            toast("Volkswagen CC pack is corrupt.")
            return
        }
        val parsed = (0 until array.length()).mapNotNull { index ->
            runCatching {
                val obj = array.getJSONObject(index)
                CustomPidDefinition(
                    name = obj.getString("name"),
                    mode = obj.getString("mode"),
                    pid = obj.getString("pid"),
                    unit = obj.getString("unit"),
                    minimum = obj.getDouble("minimum"),
                    maximum = obj.getDouble("maximum"),
                    byteCount = obj.getInt("byteCount"),
                    formula = obj.getString("formula")
                )
            }.getOrNull()
        }
        // Same gate saveCustomPid() uses for a hand-entered PID, and the same
        // one-definition-per-command identity: keep the first valid entry
        // per command, drop the rest rather than store two definitions
        // under the same mode+pid.
        val incoming = parsed
            .filter { CustomPidRepository.validate(it) == null }
            .distinctBy { it.command.uppercase() }
        val invalidOrDuplicate = parsed.size - incoming.size
        if (incoming.isEmpty()) {
            toast("Volkswagen CC pack is empty or invalid.")
            return
        }
        // Never overwrite a definition the owner already has for a command --
        // there's no way to tell a previously-loaded pack entry apart from
        // one they hand-tuned themselves, so leave existing ones alone.
        val existingCommands = CustomPidRepository.load(this).map { it.command.uppercase() }.toSet()
        val additions = incoming.filterNot { it.command.uppercase() in existingCommands }
        val skippedExisting = incoming.size - additions.size
        if (additions.isEmpty()) {
            toast("Volkswagen CC pack already loaded (nothing new to add).")
            return
        }
        val next = CustomPidRepository.load(this) + additions
        CustomPidRepository.save(this, next)
        AppLogger.info(
            "tools",
            "Volkswagen CC pack loaded pids=${additions.size} " +
                "skippedExisting=$skippedExisting invalidOrDuplicate=$invalidOrDuplicate"
        )
        refreshPidList()
        toast(
            "Loaded ${additions.size} Volkswagen CC PIDs." +
                if (skippedExisting > 0) " Kept $skippedExisting existing definition(s)." else ""
        )
    }

    private fun refreshPidList() {
        val items = CustomPidRepository.load(this)
        findViewById<TextView>(R.id.customPidListText).text =
            if (items.isEmpty()) {
                "No custom PIDs saved."
            } else {
                items.joinToString("\n") {
                    "${it.command}  ${it.name}  ${it.formula} ${it.unit}"
                }
            }
    }

    private fun exportText(fileName: String, text: String) {
        pendingExportText = text.ifBlank { "(empty)\n" }
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, fileName),
            REQUEST_EXPORT_TEXT
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EXPORT_TEXT && resultCode == Activity.RESULT_OK) {
            data?.data?.let(::writeExport)
        }
    }

    private fun writeExport(uri: Uri) {
        runCatching {
            contentResolver.openOutputStream(uri)?.use {
                it.write(pendingExportText.toByteArray(Charsets.UTF_8))
            } ?: error("Unable to create export file.")
        }.onSuccess {
            toast("Export saved.")
        }.onFailure {
            toast(it.message ?: "Export failed.")
        }
    }

    private fun appendTerminal(tag: String, value: String) {
        terminalLog.appendLine("[$tag] $value")
        findViewById<TextView>(R.id.terminalOutput).text = terminalLog.toString()
    }

    private fun appendMonitor(value: String) {
        monitorLog.appendLine(value)
        findViewById<TextView>(R.id.monitorOutput).text = monitorLog.toString()
    }

    private fun text(id: Int): String = findViewById<EditText>(id).text.toString().trim().uppercase()
    private fun rawText(id: Int): String = findViewById<EditText>(id).text.toString().trim()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        private const val REQUEST_EXPORT_TEXT = 791
    }
}
