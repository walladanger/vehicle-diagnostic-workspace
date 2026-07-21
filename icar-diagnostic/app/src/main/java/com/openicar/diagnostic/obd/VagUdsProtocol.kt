package com.openicar.diagnostic.obd

data class EcuTarget(
    val name: String,
    val requestId: Int,
    val responseId: Int
)

/** A named set of ECUs to scan, chosen to match the connected vehicle's make. */
data class EcuCategory(val label: String, val targets: List<EcuTarget>)

object EcuReferenceTables {
    // The full VAG UDS module map (~86 unique ECUs) with each module's real 11-bit
    // UDS request/response CAN IDs. Source: ConnorHowell/vag-uds-ids (CAN IDs extracted
    // from ODIS; these are functional facts, no licence claimed). ASAM LL_* dataset
    // codes translated to human-readable names; alternate names sharing a request ID
    // are de-duplicated. Powertrain modules (0x7Ex) are listed first.
    val vag = listOf(
        EcuTarget("Engine control module 1", 0x7E0, 0x7E8),
        EcuTarget("Transmission control module", 0x7E1, 0x7E9),
        EcuTarget("Engine control module 2", 0x7E2, 0x7EA),
        EcuTarget("Battery energy control module", 0x7E5, 0x7ED),
        EcuTarget("Electric drive motor control", 0x7E6, 0x7EE),
        EcuTarget("Parking assist 2", 0x70A, 0x774),
        EcuTarget("Tyre pressure monitoring", 0x70B, 0x775),
        EcuTarget("Steering column electronics", 0x70C, 0x776),
        EcuTarget("Comfort system control module", 0x70D, 0x777),
        EcuTarget("Central electronics", 0x70E, 0x778),
        EcuTarget("All-wheel drive control", 0x70F, 0x779),
        EcuTarget("Gateway", 0x710, 0x77A),
        EcuTarget("Immobilizer", 0x711, 0x77B),
        EcuTarget("Power steering", 0x712, 0x77C),
        EcuTarget("ABS / brakes", 0x713, 0x77D),
        EcuTarget("Instrument cluster", 0x714, 0x77E),
        EcuTarget("Airbag", 0x715, 0x77F),
        EcuTarget("Active steering", 0x716, 0x780),
        EcuTarget("Radio", 0x718, 0x782),
        EcuTarget("A/C compressor", 0x719, 0x783),
        EcuTarget("Climate control, rear", 0x71A, 0x784),
        EcuTarget("Head-up display", 0x71B, 0x785),
        EcuTarget("Structure-borne sound actuator", 0x71C, 0x786),
        EcuTarget("Lock electronics", 0x71E, 0x788),
        EcuTarget("Wheel brake, rear left", 0x71F, 0x789),
        EcuTarget("Wheel brake, rear right", 0x720, 0x78A),
        EcuTarget("Sensor electronics", 0x721, 0x78B),
        EcuTarget("Trunk-lid control unit", 0x723, 0x78D),
        EcuTarget("On-board camera", 0x726, 0x790),
        EcuTarget("Night vision", 0x727, 0x791),
        EcuTarget("Battery regulation", 0x728, 0x792),
        EcuTarget("Reductant (AdBlue) control", 0x72A, 0x794),
        EcuTarget("Special functions 2", 0x72B, 0x795),
        EcuTarget("Special functions", 0x72C, 0x796),
        EcuTarget("Electric roof control", 0x72D, 0x797),
        EcuTarget("Adaptive engine mount", 0x72E, 0x798),
        EcuTarget("High-beam assist", 0x730, 0x79A),
        EcuTarget("Steering column lock", 0x731, 0x79B),
        EcuTarget("Keyless entry (KESSY)", 0x732, 0x79C),
        EcuTarget("Sliding door, left", 0x733, 0x79D),
        EcuTarget("Sliding door, right", 0x734, 0x79E),
        EcuTarget("Multicontour seat, driver", 0x735, 0x79F),
        EcuTarget("Multicontour seat, passenger", 0x736, 0x7A0),
        EcuTarget("Multicontour seat, rear driver", 0x737, 0x7A1),
        EcuTarget("Multicontour seat, rear passenger", 0x738, 0x7A2),
        EcuTarget("Armrest", 0x739, 0x7A3),
        EcuTarget("Auxiliary display control unit", 0x73C, 0x7A6),
        EcuTarget("Electric roof control 2", 0x73D, 0x7A7),
        EcuTarget("Door electronics, rear driver", 0x73E, 0x7A8),
        EcuTarget("Door electronics, rear passenger", 0x73F, 0x7A9),
        EcuTarget("Comfort system control module 2", 0x745, 0x7AF),
        EcuTarget("Air conditioning", 0x746, 0x7B0),
        EcuTarget("Trailer functions", 0x747, 0x7B1),
        EcuTarget("Infotainment interface", 0x749, 0x7B3),
        EcuTarget("Door electronics, driver", 0x74A, 0x7B4),
        EcuTarget("Door electronics, passenger", 0x74B, 0x7B5),
        EcuTarget("Seat adjustment, driver", 0x74C, 0x7B6),
        EcuTarget("Seat adjustment, passenger", 0x74D, 0x7B7),
        EcuTarget("Lane change assist", 0x74E, 0x7B8),
        EcuTarget("Front driver-assist sensor", 0x74F, 0x7B9),
        EcuTarget("Vehicle position detection", 0x750, 0x7BA),
        EcuTarget("Steering angle sensor", 0x751, 0x7BB),
        EcuTarget("Electronic parking brake", 0x752, 0x7BC),
        EcuTarget("Gear-shift control module", 0x753, 0x7BD),
        EcuTarget("Headlight range control", 0x754, 0x7BE),
        EcuTarget("Ride control system", 0x755, 0x7BF),
        EcuTarget("Adaptive cruise control 2", 0x756, 0x7C0),
        EcuTarget("Adaptive cruise control", 0x757, 0x7C1),
        EcuTarget("Image processing electronics", 0x758, 0x7C2),
        EcuTarget("Seatbelt pretensioner, front left", 0x75E, 0x7C8),
        EcuTarget("Seatbelt pretensioner, front right", 0x75F, 0x7C9),
        EcuTarget("Brake system sensor", 0x762, 0x7CC),
        EcuTarget("Microphone control unit", 0x763, 0x7CD),
        EcuTarget("Battery charger", 0x765, 0x7CF),
        EcuTarget("Telematics", 0x767, 0x7D1),
        EcuTarget("Rear-view camera system", 0x769, 0x7D3),
        EcuTarget("Auxiliary / parking heater", 0x76A, 0x7D4),
        EcuTarget("Telephone", 0x76B, 0x7D5),
        EcuTarget("Navigation", 0x76C, 0x7D6),
        EcuTarget("TV tuner", 0x76D, 0x7D7),
        EcuTarget("Media player 3", 0x76E, 0x7D8),
        EcuTarget("Sound system", 0x76F, 0x7D9),
        EcuTarget("Media player 1", 0x770, 0x7DA),
        EcuTarget("Tachograph", 0x771, 0x7DB),
        EcuTarget("Adaptive suspension (damping)", 0x772, 0x7DC),
        EcuTarget("Information control unit 1", 0x773, 0x7DD)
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
