package com.openicar.diagnostic.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.util.UUID

@SuppressLint("MissingPermission")
class BluetoothClassicElmTransport(
    private val adapter: BluetoothAdapter,
    private val deviceAddress: String,
    private val advanced: AdvancedElmSettings = AdvancedElmSettings()
) : ElmTransport {
    private var socket: BluetoothSocket? = null
    private var input: BufferedInputStream? = null
    private var output: BufferedOutputStream? = null
    private val device: BluetoothDevice get() = adapter.getRemoteDevice(deviceAddress)

    @Volatile private var droppedSilently = false

    override val endpoint: String get() = deviceAddress
    override val isOpen: Boolean
        get() = !droppedSilently && socket?.isConnected == true
    override val transportLabel: String get() = "Bluetooth"

    override fun open() {
        if (isOpen) return
        adapter.cancelDiscovery()
        val failures = mutableListOf<Throwable>()
        for (strategy in strategiesFor(advanced.detectBadClones)) {
            val attempt = runCatching {
                val active = strategy.open(device)
                active.connect()
                socket = active
                input = BufferedInputStream(active.inputStream)
                output = BufferedOutputStream(active.outputStream)
            }
            if (attempt.isSuccess) {
                droppedSilently = false
                // Cheap ELM327 clones spew garbage bytes for the first few hundred ms
                // after the RFCOMM socket connects. Sleep briefly so the drain below
                // actually catches them.
                if (!advanced.initializeWithoutDelay) {
                    Thread.sleep(POST_CONNECT_WARMUP_MS)
                }
                drainStaleBytes()
                return
            }
            failures += attempt.exceptionOrNull() ?: RuntimeException(strategy.label)
            runCatching { socket?.close() }
            socket = null
            input = null
            output = null
        }
        val summary = failures.joinToString("; ") { it.message ?: it::class.simpleName.orEmpty() }
        throw ElmTransportException(
            "Unable to connect to Bluetooth ELM327 at $endpoint. Tried: $summary",
            failures.lastOrNull()
        )
    }

    internal interface SocketStrategy {
        val label: String
        fun open(device: BluetoothDevice): BluetoothSocket
    }

    override fun exchange(command: String, timeoutMillis: Long): String {
        if (!isOpen) open()
        try {
            drainStaleBytes()
            // Small delay before writing so slow clones don't miss the first byte.
            // Car Scanner uses ~20 ms for the same reason; the cost during live polling
            // is negligible and it dramatically reduces "?" / stalled first-command bugs.
            val delay = advanced.preWriteDelayMs.coerceIn(0, 500).toLong()
            if (delay > 0) Thread.sleep(delay)
            output!!.apply {
                write(command.trim().toByteArray(Charsets.US_ASCII))
                write('\r'.code)
                flush()
            }
            return readUntilPrompt(input!!, timeoutMillis)
        } catch (error: ElmTransportException) {
            throw error
        } catch (error: java.io.IOException) {
            // BluetoothSocket.isConnected stays true after the remote drops; explicitly
            // tear down so the next isOpen check returns false and the caller can reconnect.
            markDropped(error)
            throw ElmTransportException("Bluetooth ELM327 link dropped during $command.", error)
        } catch (error: Exception) {
            throw ElmTransportException("Bluetooth ELM327 command failed: $command", error)
        }
    }

    private fun markDropped(cause: Throwable) {
        droppedSilently = true
        runCatching { close() }
    }

    override fun drainStaleBytes() {
        val stream = input ?: return
        runCatching {
            while (stream.available() > 0) {
                if (stream.read() < 0) break
            }
        }
    }

    override fun wake() {
        if (!isOpen) open()
        runCatching {
            output?.apply {
                write('\r'.code)
                flush()
            }
        }
    }

    override fun close() {
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        input = null
        output = null
        socket = null
    }

    private fun readUntilPrompt(stream: BufferedInputStream, timeoutMillis: Long): String {
        val deadline = System.currentTimeMillis() + timeoutMillis
        val response = StringBuilder()
        while (System.currentTimeMillis() < deadline) {
            if (stream.available() <= 0) {
                Thread.sleep(15)
                continue
            }
            val value = stream.read()
            if (value < 0) {
                markDropped(java.io.EOFException("Bluetooth stream closed by remote"))
                throw ElmTransportException("Bluetooth ELM327 link dropped (remote closed stream).")
            }
            if (value.toChar() == '>') return response.toString()
            response.append(value.toChar())
        }
        throw ElmTransportException(
            "Bluetooth ELM327 timed out waiting for prompt after ${timeoutMillis} ms" +
                if (response.isNotBlank()) " (partial: ${response.toString().trim().take(80)})" else "."
        )
    }

    companion object {
        private val SPP_UUID: UUID =
            UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")

        private const val POST_CONNECT_WARMUP_MS = 500L
        private const val PRE_WRITE_DELAY_MS = 20L

        /** Ordered strategy list; secure-only when clone detection is disabled. */
        internal fun strategiesFor(detectBadClones: Boolean): List<SocketStrategy> =
            if (detectBadClones) SOCKET_STRATEGIES else SOCKET_STRATEGIES.take(1)

        /** Pure helper so JVM unit tests can assert strategy selection without Bluetooth. */
        fun strategyLabelsFor(detectBadClones: Boolean): List<String> =
            strategiesFor(detectBadClones).map { it.label }

        // Ordered from best-behaved to most-permissive. Some cheap clones don't answer
        // SDP so the secure path fails; some Android versions reject the reflection
        // trick. Trying all three matches the "detect bad ELM327 clones" strategy from
        // Car Scanner.
        private val SOCKET_STRATEGIES: List<SocketStrategy> = listOf(
            object : SocketStrategy {
                override val label = "secure-SDP"
                override fun open(device: BluetoothDevice): BluetoothSocket =
                    device.createRfcommSocketToServiceRecord(SPP_UUID)
            },
            object : SocketStrategy {
                override val label = "insecure-SDP"
                override fun open(device: BluetoothDevice): BluetoothSocket =
                    device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
            },
            object : SocketStrategy {
                override val label = "reflection-channel-1"
                override fun open(device: BluetoothDevice): BluetoothSocket {
                    val method = device.javaClass.getMethod(
                        "createRfcommSocket",
                        Int::class.javaPrimitiveType
                    )
                    return method.invoke(device, 1) as BluetoothSocket
                }
            }
        )
    }
}
