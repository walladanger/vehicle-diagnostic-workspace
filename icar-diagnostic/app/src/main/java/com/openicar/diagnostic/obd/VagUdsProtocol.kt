package com.openicar.diagnostic.obd

data class EcuTarget(
    val name: String,
    val requestId: Int,
    val responseId: Int
)

/** A named set of ECUs to scan, chosen to match the connected vehicle's make. */
data class EcuCategory(val label: String, val targets: List<EcuTarget>)

object EcuReferenceTables {
    val vag = listOf(
        EcuTarget("Engine", 0x7E0, 0x7E8),
        EcuTarget("Transmission", 0x7E1, 0x7E9),
        EcuTarget("ABS / Brakes", 0x713, 0x77D),
        EcuTarget("Airbag", 0x715, 0x77F),
        EcuTarget("Instrument cluster", 0x714, 0x77E),
        EcuTarget("Gateway", 0x710, 0x77A),
        EcuTarget("Steering assist", 0x712, 0x77C),
        EcuTarget("Central electronics", 0x70F, 0x779)
    )

    val bmw = listOf(
        EcuTarget("Engine DME/DDE", 0x7E0, 0x7E8),
        EcuTarget("Transmission EGS", 0x7E1, 0x7E9),
        EcuTarget("Dynamic stability DSC", 0x6F1, 0x6F9),
        EcuTarget("Airbag ACSM", 0x6F1, 0x6F9),
        EcuTarget("Body domain controller", 0x6F1, 0x6F9)
    )

    // The eight standard 11-bit OBD-II ECU addresses (physical request 7E0-7E7,
    // response 7E8-7EF). Valid on ANY OBD-II car - a Buick, a no-name clone, or a VW -
    // so it is the honest default when we don't have a make-specific module map.
    val generic = listOf(
        EcuTarget("Engine / powertrain", 0x7E0, 0x7E8),
        EcuTarget("Transmission", 0x7E1, 0x7E9),
        EcuTarget("Control module 3", 0x7E2, 0x7EA),
        EcuTarget("Control module 4", 0x7E3, 0x7EB),
        EcuTarget("Control module 5", 0x7E4, 0x7EC),
        EcuTarget("Control module 6", 0x7E5, 0x7ED),
        EcuTarget("Control module 7", 0x7E6, 0x7EE),
        EcuTarget("Control module 8", 0x7E7, 0x7EF)
    )

    /**
     * Pick the ECU set that fits the vehicle. VW-group and BMW get their detailed module
     * maps (engine plus body modules over UDS); anything else gets the universal standard
     * OBD-II set. Deliberately NOT one-size-fits-all.
     */
    fun forManufacturer(manufacturer: String?): EcuCategory {
        val make = manufacturer?.lowercase().orEmpty()
        return when {
            listOf("volkswagen", "audi", "skoda", "seat", "vw", "vag").any { it in make } ->
                EcuCategory("Volkswagen / Audi group", vag)
            "bmw" in make ->
                EcuCategory("BMW", bmw)
            else ->
                EcuCategory("Standard OBD-II", generic)
        }
    }
}

class VagUdsProtocol(private val queue: ElmCommandQueue) {
    fun readVin(target: EcuTarget = EcuReferenceTables.vag.first()): VehicleIdentity? {
        configure(target)
        val response = queue.execute("22F190", 10_000)
        return VehicleIdentityDecoder.decodeUdsVin(response)
    }

    fun readEcuIdentification(
        target: EcuTarget,
        dataIdentifier: Int = 0xF187
    ): ElmResponse {
        require(dataIdentifier in READ_ONLY_IDENTIFIERS) {
            "UDS data identifier is not allowed by read-only policy."
        }
        configure(target)
        return queue.execute("22${dataIdentifier.toString(16).padStart(4, '0')}", 10_000)
    }

    fun readDtcStatus(target: EcuTarget): ElmResponse {
        configure(target)
        return queue.execute("1902FF", 10_000)
    }

    private fun configure(target: EcuTarget) {
        queue.execute("ATH1")
        queue.execute("ATSP6")
        queue.execute("ATSH${target.requestId.toString(16).padStart(3, '0')}")
        queue.execute("ATCRA${target.responseId.toString(16).padStart(3, '0')}")
    }

    companion object {
        private val READ_ONLY_IDENTIFIERS = setOf(
            0xF187, // Spare part number
            0xF189, // Software version
            0xF18A, // Supplier identifier
            0xF18C, // ECU serial number
            0xF190 // VIN
        )
    }
}
