package com.openicar.diagnostic.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class ObdConfigCodecTest {
    @Test
    fun roundTripPreservesAdvancedSettings() {
        val config = ObdConnectionConfig.default().copy(
            advanced = AdvancedElmSettings(
                connectAttempts = 5,
                preWriteDelayMs = 40,
                initializeWithoutDelay = true,
                noDataReconnectThreshold = 80,
                ioTimeoutSeconds = 25,
                detectBadClones = false
            )
        )
        val encoded = ObdConfigCodec.encode(config)
        assertEquals(2, encoded.getInt("version"))
        assertEquals("open-vehicle-obd-config", encoded.getString("format"))
        val decoded = ObdConfigCodec.decode(encoded.toString(), ObdConnectionConfig.default())
        assertEquals(config.advanced, decoded.advanced)
    }

    @Test
    fun v1FileWithoutAdvancedBlockKeepsCurrentValues() {
        val v1 = """
            {
              "format": "open-vehicle-obd-config",
              "version": 1,
              "mode": "BLUETOOTH",
              "wifiHost": "192.168.0.10",
              "wifiPort": 35000
            }
        """.trimIndent()
        val current = ObdConnectionConfig.default().copy(
            advanced = AdvancedElmSettings(connectAttempts = 7)
        )
        val decoded = ObdConfigCodec.decode(v1, current)
        assertEquals(ObdConnectionMode.BLUETOOTH, decoded.mode)
        assertEquals(7, decoded.advanced.connectAttempts)
        assertEquals(20, decoded.advanced.preWriteDelayMs)
    }

    @Test
    fun partialAdvancedBlockFallsBackPerField() {
        val partial = """
            {
              "format": "open-vehicle-obd-config",
              "version": 2,
              "advanced": { "connectAttempts": 9 }
            }
        """.trimIndent()
        val decoded = ObdConfigCodec.decode(partial, ObdConnectionConfig.default())
        assertEquals(9, decoded.advanced.connectAttempts)
        assertEquals(40, decoded.advanced.noDataReconnectThreshold)
        assertEquals(true, decoded.advanced.detectBadClones)
    }

    @Test
    fun advancedValidatorAcceptsDefaultsAndRejectsOutOfRange() {
        assertNull(EcuSettingsValidator.validateAdvanced(AdvancedElmSettings()))
        assertNotNull(EcuSettingsValidator.validateAdvanced(AdvancedElmSettings(connectAttempts = 0)))
        assertNotNull(EcuSettingsValidator.validateAdvanced(AdvancedElmSettings(connectAttempts = 11)))
        assertNotNull(EcuSettingsValidator.validateAdvanced(AdvancedElmSettings(preWriteDelayMs = -1)))
        assertNotNull(EcuSettingsValidator.validateAdvanced(AdvancedElmSettings(preWriteDelayMs = 501)))
        assertNotNull(EcuSettingsValidator.validateAdvanced(AdvancedElmSettings(noDataReconnectThreshold = 4)))
        assertNotNull(EcuSettingsValidator.validateAdvanced(AdvancedElmSettings(noDataReconnectThreshold = 501)))
        assertNotNull(EcuSettingsValidator.validateAdvanced(AdvancedElmSettings(ioTimeoutSeconds = 4)))
        assertNotNull(EcuSettingsValidator.validateAdvanced(AdvancedElmSettings(ioTimeoutSeconds = 61)))
    }
}
