package com.openicar.diagnostic.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class ElmProtocolTest {
    @Test
    fun responseRemovesEchoPromptAndSearchingText() {
        val response = ElmResponse.parse("010C", "010C\rSEARCHING...\r41 0C 1A F8\r>")
        assertTrue(response.isSuccess)
        assertEquals(listOf("41 0C 1A F8"), response.lines)
    }

    @Test
    fun responseRecognizesNoData() {
        val response = ElmResponse.parse("010C", "NO DATA\r>")
        assertEquals(ElmError.NO_DATA, response.error)
        assertFalse(response.isSuccess)
    }

    @Test
    fun responseRecognizesConnectionAndCanErrors() {
        assertEquals(
            ElmError.UNABLE_TO_CONNECT,
            ElmResponse.parse("0100", "UNABLE TO CONNECT").error
        )
        assertEquals(ElmError.CAN_ERROR, ElmResponse.parse("0100", "CAN ERROR").error)
    }

    @Test
    fun handshakeRunsResetAndSetupInOrder() {
        val transport = FakeElmTransport(
            defaultResponse = "OK\r>",
            responses = mutableMapOf(
                "ATZ" to "ELM327 v1.5\r>",
                "ATDP" to "AUTO, ISO 15765-4 (CAN 11/500)\r>",
                "ATRV" to "12.4V\r>"
            )
        )
        val info = ElmHandshake(ElmCommandQueue(transport)).initialize()
        assertEquals("ELM327 v1.5", info.identity)
        assertEquals("12.4V", info.voltage)
        assertEquals(
            listOf("ATD", "ATZ") + ElmHandshake.SETUP_COMMANDS + listOf("ATDP", "ATRV"),
            transport.commands
        )
    }

    @Test
    fun configuredHandshakeConfirmsPositiveResponse() {
        val transport = FakeElmTransport(
            defaultResponse = "OK\r>",
            responses = mutableMapOf(
                "ATZ" to "ELM327 v1.5\r>",
                "0100" to "41 00 BE 1F A8 13\r>",
                "ATDP" to "AUTO\r>",
                "ATRV" to "12.4V\r>"
            )
        )
        ElmHandshake(
            ElmCommandQueue(transport),
            EcuConnectionSettings(decodePositiveResponse = true, tryOtherProtocols = false)
        ).initialize()
        assertTrue(transport.commands.contains("0100"))
    }

    @Test(expected = ElmTransportException::class)
    fun configuredHandshakeRejectsMissingPositiveResponse() {
        val transport = FakeElmTransport(
            defaultResponse = "OK\r>",
            responses = mutableMapOf(
                "ATZ" to "ELM327 v1.5\r>",
                "0100" to "NO DATA\r>"
            )
        )
        ElmHandshake(
            ElmCommandQueue(transport),
            EcuConnectionSettings(decodePositiveResponse = true, tryOtherProtocols = false)
        ).initialize()
    }

    @Test
    fun connectionCheckRetriesAfterTransientNoData() {
        val transport = SequencedTransport(
            mapOf(
                "ATZ" to ArrayDeque(listOf("ELM327 v1.5\r>")),
                "0100" to ArrayDeque(listOf("NO DATA\r>", "41 00 BE 1F A8 13\r>")),
                "ATDP" to ArrayDeque(listOf("AUTO\r>")),
                "ATRV" to ArrayDeque(listOf("12.4V\r>"))
            )
        )
        ElmHandshake(
            ElmCommandQueue(transport),
            EcuConnectionSettings(decodePositiveResponse = true, tryOtherProtocols = false)
        ).initialize()
        assertEquals(2, transport.commands.count { it == "0100" })
    }

    @Test
    fun connectionCheckSurfacesIgnitionHint() {
        val transport = FakeElmTransport(
            defaultResponse = "OK\r>",
            responses = mutableMapOf(
                "ATZ" to "ELM327 v1.5\r>",
                "0100" to "NO DATA\r>"
            )
        )
        val failure = runCatching {
            ElmHandshake(
                ElmCommandQueue(transport),
                EcuConnectionSettings(decodePositiveResponse = true, tryOtherProtocols = false)
            ).initialize()
        }.exceptionOrNull() as ElmTransportException
        assertTrue(failure.message!!.contains("ignition"))
    }

    @Test
    fun handshakeUsesConfiguredCheckTimeout() {
        val transport = TimeoutRecordingTransport(
            mutableMapOf(
                "ATZ" to "ELM327 v1.5\r>",
                "0100" to "41 00 BE 1F A8 13\r>",
                "ATDP" to "AUTO\r>",
                "ATRV" to "12.4V\r>"
            )
        )
        ElmHandshake(
            ElmCommandQueue(transport),
            EcuConnectionSettings(decodePositiveResponse = true, tryOtherProtocols = false),
            checkTimeoutMillis = 7_000L
        ).initialize()
        assertEquals(7_000L, transport.timeouts["0100"])
    }

    @Test
    fun sessionRetriesConnectAccordingToAdvancedSettings() {
        val transport = FailingOpenTransport()
        val config = ObdConnectionConfig.default().copy(
            advanced = AdvancedElmSettings(connectAttempts = 2)
        )
        runCatching { ObdSession(transport, config).connect() }
        assertEquals(2, transport.openCalls)
    }

    @Test
    fun cloneDetectionTogglesSocketStrategyList() {
        assertEquals(
            listOf("secure-SDP", "insecure-SDP", "reflection-channel-1"),
            BluetoothClassicElmTransport.strategyLabelsFor(true)
        )
        assertEquals(listOf("secure-SDP"), BluetoothClassicElmTransport.strategyLabelsFor(false))
    }

    @Test
    fun protocolSweepAlwaysRunsWhenAutoFails() {
        // With ATSP0 (auto) selected, if the initial 0100 comes back NO DATA the
        // handshake should now iterate ATSP1..ATSP9 before giving up. Previously the
        // sweep only fired when the user picked a non-auto protocol.
        val transport = FakeElmTransport(
            defaultResponse = "OK\r>",
            responses = mutableMapOf(
                "ATZ" to "ELM327 v1.5\r>",
                "0100" to "NO DATA\r>",
                "ATDP" to "AUTO\r>",
                "ATRV" to "12.4V\r>"
            )
        )
        runCatching {
            ElmHandshake(
                ElmCommandQueue(transport),
                EcuConnectionSettings(
                    decodePositiveResponse = true,
                    tryOtherProtocols = true,
                    ecuProtocol = 0
                )
            ).initialize()
        }
        // Expect ATSP1..ATSP9 to all have been attempted after the initial ATSP0 setup.
        val sweepAttempts = transport.commands.count { it.matches(Regex("^ATSP[1-9]$")) }
        assertTrue("Expected sweep of protocols 1-9; saw $sweepAttempts", sweepAttempts >= 9)
    }

    @Test
    fun configuredHandshakeRunsCustomInitialization() {
        val transport = FakeElmTransport(
            defaultResponse = "OK\r>",
            responses = mutableMapOf(
                "ATZ" to "ELM327 v1.5\r>",
                "ATDP" to "AUTO\r>",
                "ATRV" to "12.4V\r>"
            )
        )
        ElmHandshake(
            ElmCommandQueue(transport),
            EcuConnectionSettings(
                initializationMode = EcuInitializationMode.CUSTOM,
                decodePositiveResponse = false,
                customInitializationString = "ATE0\nATH1\nATSP0"
            )
        ).initialize()
        assertTrue(transport.commands.containsAll(listOf("ATE0", "ATH1", "ATSP0")))
    }

    @Test
    fun handshakeRetriesAnEmptyReset() {
        val transport = SequencedTransport(
            mapOf("ATZ" to ArrayDeque(listOf("\r>", "ELM327 v2.2\r>")))
        )
        ElmHandshake(ElmCommandQueue(transport)).initialize()
        assertEquals(2, transport.commands.count { it == "ATZ" })
    }

    @Test
    fun handshakeWakesLinkAndSwitchesWriteModeOnThirdAttempt() {
        val transport = AdaptiveResetTransport()
        val info = ElmHandshake(ElmCommandQueue(transport)).initialize()
        assertEquals("ELM327 v1.5", info.identity)
        assertEquals(3, transport.commands.count { it == "ATZ" })
        assertEquals(3, transport.wakeCount)
        assertEquals(1, transport.toggleCount)
    }

    @Test
    fun handshakeRejectsPromptOnlyResetResponse() {
        val transport = SequencedTransport(
            mapOf("ATZ" to ArrayDeque(listOf(">\r", " \r>\r", "ELM327 v2.2\r>")))
        )
        val info = ElmHandshake(ElmCommandQueue(transport)).initialize()
        assertEquals("ELM327 v2.2", info.identity)
        assertEquals(3, transport.commands.count { it == "ATZ" })
    }

    @Test
    fun commandQueueSerializesConcurrentCommands() {
        val transport = BlockingTransport()
        val queue = ElmCommandQueue(transport)
        val executor = Executors.newFixedThreadPool(4)
        val start = CountDownLatch(1)
        val done = CountDownLatch(4)
        repeat(4) { index ->
            executor.submit {
                start.await()
                queue.execute("01${index.toString().padStart(2, '0')}")
                done.countDown()
            }
        }
        start.countDown()
        done.await()
        executor.shutdownNow()
        assertEquals(1, transport.maxConcurrent)
    }

    @Test
    fun bleSelectorPrefersKnownServicesThenNames() {
        val knownUuid = BleElmSelector.commonServiceUuids.first()
        val ranked = BleElmSelector.rank(
            listOf(
                BleDeviceCandidate("1", "Unknown", signalStrength = -20),
                BleDeviceCandidate("2", "Vgate iCar", signalStrength = -80),
                BleDeviceCandidate("3", "Other", setOf(knownUuid), -90)
            )
        )
        assertEquals("3", ranked[0].address)
        assertEquals("2", ranked[1].address)
        assertTrue(BleElmSelector.isLikelyElm(ranked[0]))
        assertFalse(BleElmSelector.isLikelyElm(ranked[2]))
    }

    @Test
    fun unsupportedPidReturnsNothing() {
        val response = ElmResponse.parse("0199", "41 99 01\r>")
        assertTrue(ObdPids.decode(response).isEmpty())
    }

    @Test
    fun incompletePidReturnsNothing() {
        assertNull(ObdPids.decodePayload(byteArrayOf(0x41, 0x0C)))
    }
}

private class FakeElmTransport(
    private val defaultResponse: String,
    private val responses: MutableMap<String, String>
) : ElmTransport {
    val commands = mutableListOf<String>()
    override val endpoint = "fake"
    override var isOpen = false
    override fun open() { isOpen = true }
    override fun exchange(command: String, timeoutMillis: Long): String {
        commands += command
        return responses[command] ?: defaultResponse
    }
    override fun close() { isOpen = false }
}

private class SequencedTransport(
    private val responses: Map<String, ArrayDeque<String>>
) : ElmTransport {
    val commands = mutableListOf<String>()
    override val endpoint = "sequence"
    override var isOpen = true
    override fun open() = Unit
    override fun exchange(command: String, timeoutMillis: Long): String {
        commands += command
        return responses[command]?.removeFirstOrNull() ?: "OK\r>"
    }
    override fun close() = Unit
}

private class BlockingTransport : ElmTransport {
    private var concurrent = 0
    var maxConcurrent = 0
    override val endpoint = "blocking"
    override val isOpen = true
    override fun open() = Unit
    override fun exchange(command: String, timeoutMillis: Long): String {
        synchronized(this) {
            concurrent += 1
            maxConcurrent = maxOf(maxConcurrent, concurrent)
        }
        Thread.sleep(15)
        synchronized(this) { concurrent -= 1 }
        return "OK\r>"
    }
    override fun close() = Unit
}

private class TimeoutRecordingTransport(
    private val responses: MutableMap<String, String>
) : ElmTransport {
    val timeouts = mutableMapOf<String, Long>()
    override val endpoint = "timeout-recorder"
    override var isOpen = true
    override fun open() = Unit
    override fun exchange(command: String, timeoutMillis: Long): String {
        timeouts[command] = timeoutMillis
        return responses[command] ?: "OK\r>"
    }
    override fun close() = Unit
}

private class FailingOpenTransport : ElmTransport {
    var openCalls = 0
    override val endpoint = "failing-open"
    override val isOpen = false
    override fun open() {
        openCalls += 1
        throw ElmTransportException("refused")
    }
    override fun exchange(command: String, timeoutMillis: Long): String =
        throw ElmTransportException("not open")
    override fun close() = Unit
}

private class AdaptiveResetTransport : ElmTransport {
    val commands = mutableListOf<String>()
    var wakeCount = 0
    var toggleCount = 0
    override val endpoint = "adaptive"
    override val isOpen = true
    override fun open() = Unit
    override fun wake() {
        wakeCount += 1
    }
    override fun toggleWriteMode(): Boolean {
        toggleCount += 1
        return true
    }
    override fun exchange(command: String, timeoutMillis: Long): String {
        commands += command
        return when {
            command == "ATD" -> "OK\r>"
            command == "ATZ" && toggleCount == 0 -> throw ElmTransportException("rejected")
            command == "ATZ" -> "ELM327 v1.5\r>"
            command == "ATDP" -> "AUTO\r>"
            command == "ATRV" -> "12.5V\r>"
            else -> "OK\r>"
        }
    }
    override fun close() = Unit
}
