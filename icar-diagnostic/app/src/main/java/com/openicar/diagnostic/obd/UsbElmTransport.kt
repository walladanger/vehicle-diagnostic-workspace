package com.openicar.diagnostic.obd

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber

class UsbElmTransport(
    context: Context,
    private val deviceName: String,
    private val baudRate: Int
) : ElmTransport {
    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private var port: UsbSerialPort? = null

    override val endpoint: String get() = deviceName.ifBlank { "USB serial" }
    override val isOpen: Boolean get() = port != null
    override val transportLabel: String get() = "USB"

    override fun open() {
        if (isOpen) return
        val driver = UsbSerialProber.getDefaultProber()
            .findAllDrivers(usbManager)
            .firstOrNull { driver ->
                deviceName.isBlank() || driver.device.deviceName == deviceName
            }
            ?: throw ElmTransportException("No supported USB ELM327 serial adapter found.")
        val device = driver.device
        if (!usbManager.hasPermission(device)) {
            throw ElmTransportException("USB permission is required for ${device.label()}.")
        }
        val connection = usbManager.openDevice(device)
            ?: throw ElmTransportException("Unable to open USB device ${device.label()}.")
        val activePort = driver.ports.firstOrNull()
            ?: throw ElmTransportException("USB adapter exposes no serial ports.")
        try {
            activePort.open(connection)
            activePort.setParameters(
                baudRate,
                UsbSerialPort.DATABITS_8,
                UsbSerialPort.STOPBITS_1,
                UsbSerialPort.PARITY_NONE
            )
            port = activePort
        } catch (error: Exception) {
            runCatching { activePort.close() }
            throw ElmTransportException("Unable to initialize USB ELM327 at ${device.label()}.", error)
        }
    }

    override fun exchange(command: String, timeoutMillis: Long): String {
        if (!isOpen) open()
        val activePort = port ?: throw ElmTransportException("USB serial port is unavailable.")
        try {
            activePort.write("${command.trim()}\r".toByteArray(Charsets.US_ASCII), WRITE_TIMEOUT_MS)
            return readUntilPrompt(activePort, timeoutMillis)
        } catch (error: Exception) {
            throw ElmTransportException("USB ELM327 command failed: $command", error)
        }
    }

    override fun wake() {
        if (!isOpen) open()
        runCatching { port?.write(byteArrayOf('\r'.code.toByte()), WRITE_TIMEOUT_MS) }
    }

    override fun close() {
        runCatching { port?.close() }
        port = null
    }

    private fun readUntilPrompt(activePort: UsbSerialPort, timeoutMillis: Long): String {
        val deadline = System.currentTimeMillis() + timeoutMillis
        val buffer = ByteArray(256)
        val response = StringBuilder()
        while (System.currentTimeMillis() < deadline) {
            val read = activePort.read(buffer, READ_SLICE_TIMEOUT_MS)
            if (read <= 0) continue
            for (index in 0 until read) {
                val char = buffer[index].toInt().toChar()
                if (char == '>') return response.toString()
                response.append(char)
            }
        }
        throw ElmTransportException("USB ELM327 timed out waiting for prompt.")
    }

    companion object {
        private const val WRITE_TIMEOUT_MS = 2_000
        private const val READ_SLICE_TIMEOUT_MS = 80
    }
}

fun UsbDevice.label(): String =
    "${manufacturerName ?: "USB"} ${productName ?: "serial"} " +
        "(${vendorId.toString(16)}:${productId.toString(16)})"
