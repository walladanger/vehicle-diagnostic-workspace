package com.openicar.diagnostic.obd

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetSocketAddress
import java.net.Socket

class WifiElmTransport(
    private val host: String = DEFAULT_HOST,
    private val port: Int = DEFAULT_PORT,
    private val connectTimeoutMillis: Int = 5_000
) : ElmTransport {
    private var socket: Socket? = null
    private var input: BufferedInputStream? = null
    private var output: BufferedOutputStream? = null

    override val endpoint: String get() = "$host:$port"
    override val isOpen: Boolean get() = socket?.isConnected == true && socket?.isClosed == false
    override val transportLabel: String get() = "Wi-Fi"

    override fun open() {
        if (isOpen) return
        try {
            socket = Socket().also {
                it.tcpNoDelay = true
                it.connect(InetSocketAddress(host, port), connectTimeoutMillis)
            }
            input = BufferedInputStream(socket!!.getInputStream())
            output = BufferedOutputStream(socket!!.getOutputStream())
            drainStaleBytes()
        } catch (error: Exception) {
            close()
            throw ElmTransportException("Unable to connect to Wi-Fi ELM327 at $endpoint.", error)
        }
    }

    override fun exchange(command: String, timeoutMillis: Long): String {
        if (!isOpen) open()
        val activeSocket = socket ?: throw ElmTransportException("Wi-Fi socket is unavailable.")
        activeSocket.soTimeout = timeoutMillis.toInt()
        try {
            drainStaleBytes()
            output!!.apply {
                write(command.trim().toByteArray(Charsets.US_ASCII))
                write('\r'.code)
                flush()
            }
            return readUntilPrompt(input!!)
        } catch (error: ElmTransportException) {
            throw error
        } catch (error: Exception) {
            throw ElmTransportException("Wi-Fi ELM327 command failed: $command", error)
        }
    }

    override fun drainStaleBytes() {
        val stream = input ?: return
        runCatching {
            while (stream.available() > 0) {
                if (stream.read() < 0) break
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

    private fun readUntilPrompt(stream: BufferedInputStream): String {
        val response = StringBuilder()
        while (true) {
            val value = stream.read()
            if (value < 0 || value.toChar() == '>') break
            response.append(value.toChar())
        }
        return response.toString()
    }

    companion object {
        const val DEFAULT_HOST = "192.168.0.10"
        const val DEFAULT_PORT = 35000
    }
}
