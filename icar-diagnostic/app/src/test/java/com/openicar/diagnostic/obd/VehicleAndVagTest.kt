package com.openicar.diagnostic.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class VehicleAndVagTest {
    @Test
    fun recognizesVolkswagenVin() {
        val identity = VehicleIdentityDecoder.fromVin("WVWZZZ3CZWE123456")!!
        assertEquals("Volkswagen", identity.manufacturer)
    }

    @Test
    fun recognizesAudiBmwHondaAndFordVins() {
        assertEquals("Audi", VinManufacturerLookup.manufacturer("WAUZZZ8V1JA000001"))
        assertEquals("BMW", VinManufacturerLookup.manufacturer("WBA8E9G50GNU00001"))
        assertEquals("Honda", VinManufacturerLookup.manufacturer("1HGCM82633A000001"))
        assertEquals("Ford", VinManufacturerLookup.manufacturer("1FAFP404X1F000001"))
    }

    @Test
    fun rejectsShortVin() {
        assertNull(VehicleIdentityDecoder.fromVin("WVW123"))
    }

    @Test
    fun decodesMode09Vin() {
        val response = ElmResponse.parse(
            "0902",
            "49 02 01 57 56 57 5A 5A 5A 33 43 5A 57 45 31 32 33 34 35 36\r>"
        )
        assertEquals("WVWZZZ3CZWE123456", VehicleIdentityDecoder.decodeMode09Vin(response)?.vin)
    }

    @Test
    fun decodesUdsVin() {
        val response = ElmResponse.parse(
            "22F190",
            "62 F1 90 57 41 55 5A 5A 5A 38 56 31 4A 41 30 30 30 30 30 31\r>"
        )
        assertEquals("Audi", VehicleIdentityDecoder.decodeUdsVin(response)?.manufacturer)
    }

    @Test
    fun vagReferenceIncludesCoreModules() {
        val names = EcuReferenceTables.vag.map(EcuTarget::name)
        assertTrue("Engine" in names)
        assertTrue("ABS / Brakes" in names)
        assertTrue("Gateway" in names)
    }

    @Test
    fun bmwReferenceIncludesCoreModules() {
        val names = EcuReferenceTables.bmw.map(EcuTarget::name)
        assertTrue("Engine DME/DDE" in names)
        assertTrue("Transmission EGS" in names)
    }

    @Test
    fun udsVinUsesExpectedHeaderAndReadIdentifier() {
        val transport = RecordingTransport(
            mutableMapOf(
                "22F190" to "62 F1 90 57 56 57 5A 5A 5A 33 43 5A 57 45 31 32 33 34 35 36\r>"
            )
        )
        val identity = VagUdsProtocol(ElmCommandQueue(transport)).readVin()
        assertEquals("Volkswagen", identity?.manufacturer)
        assertEquals(
            listOf("ATH1", "ATSP6", "ATSH7e0", "ATCRA7e8", "22F190"),
            transport.commands
        )
    }

    @Test
    fun blocksUnknownUdsIdentifier() {
        val protocol = VagUdsProtocol(ElmCommandQueue(RecordingTransport()))
        assertThrows(IllegalArgumentException::class.java) {
            protocol.readEcuIdentification(EcuReferenceTables.vag.first(), 0x1234)
        }
    }
}

private class RecordingTransport(
    private val responses: MutableMap<String, String> = mutableMapOf()
) : ElmTransport {
    val commands = mutableListOf<String>()
    override val endpoint = "recording"
    override val isOpen = true
    override fun open() = Unit
    override fun exchange(command: String, timeoutMillis: Long): String {
        commands += command
        return responses[command] ?: "OK\r>"
    }
    override fun close() = Unit
}
