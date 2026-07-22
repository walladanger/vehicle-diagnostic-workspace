package com.openicar.diagnostic.ui

/** One ready-made command for the Terminal preset list: the exact text to send, plus a
 *  short plain-language explanation of what it does. */
data class TerminalPreset(val command: String, val label: String, val description: String)

/**
 * Common ELM327 AT commands and OBD-II mode/PID requests, for the Diagnostic tools
 * Terminal tab. Tapping one loads it into the command box (it is not sent automatically —
 * the user still presses Send, same as typing it by hand).
 */
object TerminalPresets {
    val all: List<TerminalPreset> = listOf(
        // --- Adapter basics ---
        TerminalPreset("ATZ", "Reset adapter", "Reboots the ELM327 chip. Use this if the adapter seems stuck."),
        TerminalPreset("ATI", "Adapter info", "Shows the ELM327 firmware/version string."),
        TerminalPreset("ATRV", "Read battery voltage", "Shows the voltage the adapter is measuring at the OBD port."),
        TerminalPreset("ATE0", "Echo off", "Stops the adapter echoing your command back before the reply."),
        TerminalPreset("ATE1", "Echo on", "Adapter echoes each command back — useful when debugging raw traffic."),
        TerminalPreset("ATL0", "Linefeeds off", "Compact replies without extra line breaks."),
        TerminalPreset("ATS0", "Spaces off", "Removes spaces between hex bytes in replies (denser output)."),
        TerminalPreset("ATS1", "Spaces on", "Restores spaces between hex bytes in replies."),

        // --- Headers / protocol ---
        TerminalPreset("ATH1", "Headers on", "Shows the CAN header on every reply, so you can see which module answered."),
        TerminalPreset("ATH0", "Headers off", "Hides CAN headers for cleaner, shorter output."),
        TerminalPreset("ATSP0", "Auto-detect protocol", "Lets the adapter figure out which OBD protocol the car uses."),
        TerminalPreset("ATSP6", "Force CAN 11-bit/500k", "Selects ISO 15765-4 CAN directly instead of auto-detecting."),
        TerminalPreset("ATDP", "Describe protocol", "Shows which OBD protocol is currently active."),
        TerminalPreset("ATAR", "Auto receive filter", "Clears any CAN receive filter set by ATCRA, back to normal."),
        TerminalPreset("ATCAF0", "CAN auto-format off", "Shows raw CAN frames instead of the adapter's cleaned-up version."),
        TerminalPreset("ATCAF1", "CAN auto-format on", "Lets the adapter reassemble multi-frame CAN replies for you."),

        // --- Live data (Mode 01) ---
        TerminalPreset("0100", "Supported PIDs 01-20", "Asks the car which live-data PIDs in this range it supports."),
        TerminalPreset("0101", "Monitor status", "Reads the emissions readiness-monitor bits (used by the Emissions Test)."),
        TerminalPreset("010C", "Engine RPM", "Reads current engine speed."),
        TerminalPreset("010D", "Vehicle speed", "Reads current road speed."),
        TerminalPreset("0105", "Coolant temperature", "Reads engine coolant temperature."),
        TerminalPreset("0111", "Throttle position", "Reads the accelerator/throttle percentage."),
        TerminalPreset("0104", "Calculated engine load", "Reads the engine's calculated load percentage."),
        TerminalPreset("012F", "Fuel level", "Reads the fuel tank level percentage."),
        TerminalPreset("0142", "Control module voltage", "Reads the ECU's own supply voltage."),

        // --- Diagnostic trouble codes ---
        TerminalPreset("03", "Read stored codes", "Lists confirmed trouble codes (Mode 03) — same as Current Fault Codes."),
        TerminalPreset("07", "Read pending codes", "Lists codes that haven't been confirmed yet (Mode 07)."),
        TerminalPreset("0A", "Read permanent codes", "Lists codes the driver can't clear (Mode 0A) — need real fixes + drive cycles."),
        TerminalPreset("04", "Clear codes", "Erases stored codes and resets readiness monitors. Only send this if you mean it."),

        // --- Vehicle identity ---
        TerminalPreset("0902", "Read VIN", "Requests the vehicle identification number (Mode 09 PID 02).")
    )
}
