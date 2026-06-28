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
    private val deviceAddress: String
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
        try {
            adapter.cancelDiscovery()
            socket = device.createRfcommSocketToServiceRecord(SPP_UUID).also { active ->
                active.connect()
                input = BufferedInputStream(active.inputStream)
                output = BufferedOutputStream(active.outputStream)
            }
            droppedSilently = false
            drainStaleBytes()
        } catch (error: Exception) {
            close()
            throw ElmTransportException("Unable to connect to Bluetooth ELM327 at $endpoint.", error)
        }
    }

    override fun exchange(command: String, timeoutMillis: Long): String {
        if (!isOpen) open()
        try {
            drainStaleBytes()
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
    }
}
