package com.openicar.diagnostic.model

data class ServiceOption(
    val code: String,
    val name: String,
    val group: String,
    val options: String,
    val isHighRisk: Boolean = false
)
