package com.openicar.diagnostic.obd

data class EcuTarget(
    val name: String,
    val requestId: Int,
    val responseId: Int
)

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
