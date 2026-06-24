package com.openicar.diagnostic.vag

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VagCommunicationTest {
    @Test
    fun parsesAndEncodesNativeLaunchContract() {
        val bytes = (
            "TESTSERIAL@0X26@en@/storage/emulated/0/MSDIAG/MAKES/VAG/V34.30@" +
                "VINSCAN@V34.30@1@metric@DIAG_NORMAL"
            ).toByteArray()

        val config = VagLaunchConfig.parse(bytes)

        assertEquals("0X26", config.makeValue)
        assertEquals("VINSCAN", config.function)
        assertEquals("V34.30", config.version)
        assertArrayEquals(bytes, config.encode())
    }

    @Test
    fun permitsReadOnlyUdsServices() {
        VagReadOnlyPolicy.requireAllowed(
            DiagnosticRequest(VagProtocol.UDS, byteArrayOf(0x22, 0xF1.toByte(), 0x90.toByte()))
        )
        VagReadOnlyPolicy.requireAllowed(
            DiagnosticRequest(VagProtocol.UDS, byteArrayOf(0x19, 0x02))
        )
    }

    @Test
    fun blocksWriteAndActuatorServices() {
        listOf(0x11, 0x14, 0x27, 0x2E, 0x2F, 0x31, 0x34, 0x36).forEach { service ->
            assertThrows(IllegalArgumentException::class.java) {
                VagReadOnlyPolicy.requireAllowed(
                    DiagnosticRequest(VagProtocol.UDS, byteArrayOf(service.toByte()))
                )
            }
        }
    }
}
