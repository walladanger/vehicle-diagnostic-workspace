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
            progress = 10
        ),
        DiagnosticPage(
            path = "Service / $serviceCode / Control unit",
            title = "Select control unit",
            body = "A manufacturer plugin would discover compatible control units and present " +
                "only routines supported by the selected vehicle.",
            progress = 35
        ),
        DiagnosticPage(
            path = "Service / $serviceCode / Preconditions",
            title = "Validate prerequisites",
            body = "Temperature, voltage, engine state, brake state, and security access would be " +
                "checked here before enabling the routine.",
            progress = 60
        ),
        DiagnosticPage(
            path = "Service / $serviceCode / Execute",
            title = "Simulated routine complete",
            body = "The command path completed in simulation. The result grid can be exported " +
                "as a legacy ComboRecord. No diagnostic packet was transmitted.",
            progress = 100,
            continueLabel = "Restart",
            gridRows = listOf(
                DiagnosticGridRow(
                    id = 0,
                    cells = listOf(
                        DiagnosticGridCell("VIN", columnWeight = 427),
                        DiagnosticGridCell("TESTVIN00000000001", columnWeight = 384)
                    )
                ),
                DiagnosticGridRow(
                    id = 1,
                    cells = listOf(
                        DiagnosticGridCell("Service", columnWeight = 427),
                        DiagnosticGridCell(serviceCode, columnWeight = 384)
                    )
                ),
                DiagnosticGridRow(
                    id = 2,
                    cells = listOf(
                        DiagnosticGridCell("Result", columnWeight = 427),
                        DiagnosticGridCell("Simulation complete", columnWeight = 384)
                    )
                )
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
}
