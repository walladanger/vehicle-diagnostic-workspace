package com.openicar.diagnostic.diagnostic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SimulatedDiagnosticRuntimeTest {
    @Test
    fun everyStageContainsVisibleTestData() {
        val runtime = SimulatedDiagnosticRuntime("BLD")
        val pages = mutableListOf(runtime.start("BLD"))
        repeat(3) { pages += runtime.continueProcedure() }
        assertTrue(pages.all { it.gridRows.isNotEmpty() })
        assertEquals(listOf(10, 35, 60, 100), pages.map { it.progress })
    }

    @Test
    fun brakeServiceUsesBrakeControlUnitAndPassResult() {
        val runtime = SimulatedDiagnosticRuntime("EPB")
        runtime.start("EPB")
        val controlUnitPage = runtime.continueProcedure()
        assertTrue(controlUnitPage.gridRows.any { row ->
            row.cells.any { it?.text == "ABS / Stability control" }
        })
        runtime.continueProcedure()
        val result = runtime.continueProcedure()
        assertTrue(result.gridRows.any { row ->
            row.cells.any { it?.text?.contains("PASS") == true }
        })
    }
}
