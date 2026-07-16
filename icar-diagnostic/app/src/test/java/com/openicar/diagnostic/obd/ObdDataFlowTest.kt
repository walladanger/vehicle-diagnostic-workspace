package com.openicar.diagnostic.obd

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The "foolproof connected" contract: dataFlow only reports LIVE when a real
 * decoded PID value arrived recently — an open session with a silent car is
 * SILENT, and no session at all is OFFLINE.
 */
class ObdDataFlowTest {

    @After
    fun tearDown() {
        ObdConnectionManager.disconnect()
    }

    private fun connectedSession(responses: MutableMap<String, String>): ObdSession {
        // Adapter identification + positive connection check so the handshake completes.
        responses.putIfAbsent("ATZ", "ELM327 v1.5\r>")
        responses.putIfAbsent("0100", "41 00 BE 3E B8 11\r>")
        val session = ObdSession(DataFlowFakeTransport(responses), ObdConnectionConfig.default())
        session.connect()
        return session
    }

    @Test
    fun pollWithRealDataReportsLive() {
        val session = connectedSession(
            mutableMapOf("010C" to "41 0C 1A F8\r>")
        )
        ObdConnectionManager.attach(session, "fake", "FakeELM", identity = null)
        assertEquals(ObdDataFlow.SILENT, ObdConnectionManager.dataFlow)

        val data = ObdConnectionManager.poll()

        assertTrue(data.rpm > 0)
        assertEquals(ObdDataFlow.LIVE, ObdConnectionManager.dataFlow)
        assertNotNull(ObdConnectionManager.millisSinceLiveData)
    }

    @Test
    fun openSessionWithSilentCarReportsSilentNotLive() {
        val session = connectedSession(mutableMapOf())
        ObdConnectionManager.attach(session, "fake", "FakeELM", identity = null)

        ObdConnectionManager.poll()

        // Still "connected" (socket open) but NOT live — the honest distinction.
        assertTrue(ObdConnectionManager.isConnected)
        assertEquals(ObdDataFlow.SILENT, ObdConnectionManager.dataFlow)
    }

    @Test
    fun disconnectReportsOfflineAndClearsFreshness() {
        val session = connectedSession(
            mutableMapOf("010C" to "41 0C 1A F8\r>")
        )
        ObdConnectionManager.attach(session, "fake", "FakeELM", identity = null)
        ObdConnectionManager.poll()
        assertEquals(ObdDataFlow.LIVE, ObdConnectionManager.dataFlow)

        ObdConnectionManager.disconnect()

        assertEquals(ObdDataFlow.OFFLINE, ObdConnectionManager.dataFlow)
        assertEquals(null, ObdConnectionManager.millisSinceLiveData)
    }
}

private class DataFlowFakeTransport(
    private val responses: Map<String, String>
) : ElmTransport {
    override val endpoint = "fake"
    override var isOpen = false
    override fun open() { isOpen = true }
    // AT setup commands succeed; unmapped PID requests act like a silent car.
    // Lookup is case-insensitive because readPid builds lowercase hex commands.
    override fun exchange(command: String, timeoutMillis: Long): String {
        val key = command.uppercase()
        return responses[key] ?: if (key.startsWith("AT")) "OK\r>" else "NO DATA\r>"
    }
    override fun close() { isOpen = false }
}
