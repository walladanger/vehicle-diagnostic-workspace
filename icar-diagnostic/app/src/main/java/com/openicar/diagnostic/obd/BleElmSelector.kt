package com.openicar.diagnostic.obd

import java.util.UUID

data class BleDeviceCandidate(
    val address: String,
    val name: String?,
    val serviceUuids: Set<UUID> = emptySet(),
    val signalStrength: Int = Int.MIN_VALUE
)

object BleElmSelector {
    val commonServiceUuids = setOf(
        UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb"),
        UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e"),
        UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb")
    )

    fun rank(devices: Collection<BleDeviceCandidate>): List<BleDeviceCandidate> =
        devices.sortedWith(
            compareByDescending<BleDeviceCandidate> { score(it) }
                .thenByDescending { it.signalStrength }
        )

    fun isLikelyElm(device: BleDeviceCandidate): Boolean = score(device) > 0

    private fun score(device: BleDeviceCandidate): Int {
        val normalizedName = device.name.orEmpty().lowercase()
        var score = 0
        if (commonServiceUuids.any(device.serviceUuids::contains)) score += 100
        if (NAME_HINTS.any(normalizedName::contains)) score += 50
        if (normalizedName.contains("obd")) score += 25
        return score
    }

    private val NAME_HINTS = listOf(
        "elm327", "v-link", "vlink", "vgate", "veepeak", "obdlink", "carista"
    )
}
