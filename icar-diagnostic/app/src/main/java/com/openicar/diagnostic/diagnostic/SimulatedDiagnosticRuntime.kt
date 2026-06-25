package com.openicar.diagnostic.diagnostic

import com.openicar.diagnostic.records.DiagnosticGridCell
import com.openicar.diagnostic.records.DiagnosticGridRow

class SimulatedDiagnosticRuntime(
    private val serviceCode: String
) : DiagnosticRuntime {
    private var step = 0

    private val pages = listOf(
        DiagnosticPage(
            path = "Service / $serviceCode / Vehicle",
            title = "Confirm vehicle conditions",
            body = "Ignition is on, system voltage is stable, and the vehicle is secured. " +
                "This simulator does not connect to an adapter.",
            progress = 10,
            gridRows = rows(
                "Ignition" to "ON",
                "System voltage" to "13.8 V",
                "Engine state" to "Idle · 782 rpm",
                "Vehicle speed" to "0 km/h"
            )
        ),
        DiagnosticPage(
            path = "Service / $serviceCode / Control unit",
            title = "Select control unit",
            body = "A manufacturer plugin would discover compatible control units and present " +
                "only routines supported by the selected vehicle.",
            progress = 35,
            gridRows = rows(
                "Control unit" to controlUnitName(),
                "Address" to controlUnitAddress(),
                "Protocol" to "UDS / CAN",
                "Communication" to "PASS · 24 ms"
            )
        ),
        DiagnosticPage(
            path = "Service / $serviceCode / Preconditions",
            title = "Validate prerequisites",
            body = "Temperature, voltage, engine state, brake state, and security access would be " +
                "checked here before enabling the routine.",
            progress = 60,
            gridRows = rows(
                "Coolant temperature" to "89 °C · PASS",
                "Battery voltage" to "13.9 V · PASS",
                "Brake state" to "Applied · PASS",
                "Security access" to "Simulation granted",
                "Readiness" to "All prerequisites passed"
            )
        ),
        DiagnosticPage(
            path = "Service / $serviceCode / Execute",
            title = "Simulated routine complete",
            body = "The command path completed in simulation. The result grid can be exported " +
                "as a legacy ComboRecord. No diagnostic packet was transmitted.",
            progress = 100,
            continueLabel = "Restart",
            gridRows = rows(
                "VIN" to "TESTVIN00000000001",
                "Service" to serviceCode,
                "Control unit" to controlUnitName(),
                "Duration" to "4.2 s",
                "Result" to "PASS · Simulation complete",
                "Packets transmitted" to "0"
            )
        )
    )

    override fun start(serviceCode: String): DiagnosticPage {
        step = 0
        return pages[step]
    }

    override fun continueProcedure(): DiagnosticPage {
        step = if (step >= pages.lastIndex) 0 else step + 1
        return pages[step]
    }

    override fun restart(): DiagnosticPage {
        step = 0
        return pages[step]
    }

    private fun rows(vararg values: Pair<String, String>): List<DiagnosticGridRow> =
        values.mapIndexed { index, value ->
            DiagnosticGridRow(
                id = index,
                cells = listOf(
                    DiagnosticGridCell(value.first, columnWeight = 427),
                    DiagnosticGridCell(value.second, columnWeight = 384)
                )
            )
        }

    private fun controlUnitName(): String = when (serviceCode) {
        "BLD", "BSC", "EPB", "SAS" -> "ABS / Stability control"
        "TCM", "CLT" -> "Transmission control"
        "ABR", "BLT" -> "Airbag / Restraints"
        "DOR", "DWR", "SIT" -> "Body control"
        else -> "Engine control module"
    }

    private fun controlUnitAddress(): String = when (serviceCode) {
        "BLD", "BSC", "EPB", "SAS" -> "0x713"
        "TCM", "CLT" -> "0x7E1"
        "ABR", "BLT" -> "0x715"
        else -> "0x7E0"
    }
}
