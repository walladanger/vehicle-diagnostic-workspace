package com.openicar.diagnostic.diagnostic

import com.openicar.diagnostic.records.DiagnosticGridRow

data class DiagnosticPage(
    val path: String,
    val title: String,
    val body: String,
    val progress: Int,
    val continueLabel: String = "Continue",
    val gridRows: List<DiagnosticGridRow> = emptyList()
)

interface DiagnosticRuntime {
    fun start(serviceCode: String): DiagnosticPage
    fun continueProcedure(): DiagnosticPage
    fun restart(): DiagnosticPage
}
