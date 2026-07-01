package com.openicar.diagnostic.obd

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber

class UsbElmTransport(
    context: Context,
    private val deviceName: String,
    private val baudRate: Int,
    private val onBaudDetected: (Int) -> Unit = {}
) : ElmTransport {
    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private var port: UsbSerialPort? = null
    private var activeBaud: Int = 0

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
            // CH340/FTDI-based ELM327 cables stay silent until the host asserts the
            // modem-control lines. Some drivers throw UnsupportedOperationException;
            // that's fine - those chips don't need it.
            runCatching { activePort.setDTR(true) }
            runCatching { activePort.setRTS(true) }
            port = activePort
        } catch (error: Exception) {
            runCatching { activePort.close() }
            port = null
            throw ElmTransportException("Unable to initialize USB ELM327 at ${device.label()}.", error)
        }
        try {
            activeBaud = detectWorkingBaud(activePort)
        } catch (error: ElmTransportException) {
            close()
            throw error
        }
    }

    /**
     * Configures the port at the saved baud first, then sweeps common ELM327 rates until
     * an ATZ probe gets a readable reply. Most USB clones ship at 38400 even though the
     * app default used to be 115200 - auto-detection removes that trap.
     */
    private fun detectWorkingBaud(activePort: UsbSerialPort): Int {
        val candidates = buildList {
            if (baudRate > 0) add(baudRate)
            BAUD_SWEEP.forEach { if (it != baudRate) add(it) }
        }
        val attempted = mutableListOf<Int>()
        for (candidate in candidates) {
            attempted += candidate
            val configured = runCatching {
                activePort.setParameters(
                    candidate,
                    UsbSerialPort.DATABITS_8,
                    UsbSerialPort.STOPBITS_1,
                    UsbSerialPort.PARITY_NONE
                )
            }
            if (configured.isFailure) continue
            drainStaleBytes()
            val reply = runCatching {
                activePort.write("ATI\r".toByteArray(Charsets.US_ASCII), WRITE_TIMEOUT_MS)
                readUntilPrompt(activePort, BAUD_PROBE_TIMEOUT_MS)
            }.getOrNull()
            if (reply != null && reply.any { it.isLetterOrDigit() }) {
                if (candidate != baudRate) onBaudDetected(candidate)
                return candidate
            }
        }
        throw ElmTransportException(
            "USB adapter opened but did not answer at any baud rate " +
                "(tried ${attempted.joinToString()}). Check the cable is an ELM327 " +
                "adapter and the ignition is on."
        )
    }

    override fun exchange(command: String, timeoutMillis: Long): String {
        if (!isOpen) open()
        val activePort = port ?: throw ElmTransportException("USB serial port is unavailable.")
        try {
            drainStaleBytes()
            activePort.write("${command.trim()}\r".toByteArray(Charsets.US_ASCII), WRITE_TIMEOUT_MS)
            return readUntilPrompt(activePort, timeoutMillis)
        } catch (error: ElmTransportException) {
            throw error
        } catch (error: Exception) {
            throw ElmTransportException("USB ELM327 command failed: $command", error)
        }
    }

    override fun wake() {
        if (!isOpen) open()
        runCatching { port?.write(byteArrayOf('\r'.code.toByte()), WRITE_TIMEOUT_MS) }
    }

    override fun drainStaleBytes() {
        val activePort = port ?: return
        runCatching { activePort.purgeHwBuffers(true, true) }
        // Not every driver implements purge; mop up whatever is still queued.
        runCatching {
            val buffer = ByteArray(64)
            while (activePort.read(buffer, DRAIN_SLICE_TIMEOUT_MS) > 0) {
                // discard
            }
        }
    }

    override fun close() {
        runCatching { port?.setDTR(false) }
        runCatching { port?.close() }
        port = null
        activeBaud = 0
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
        throw ElmTransportException(
            "USB ELM327 timed out waiting for prompt after ${timeoutMillis} ms" +
                if (response.isNotBlank()) " (partial: ${response.toString().trim().take(80)})" else "."
        )
    }

    companion object {
        private const val WRITE_TIMEOUT_MS = 2_000
        private const val READ_SLICE_TIMEOUT_MS = 80
        private const val DRAIN_SLICE_TIMEOUT_MS = 30
        private const val BAUD_PROBE_TIMEOUT_MS = 1_500L

        /** Common ELM327 USB rates, most-likely first. */
        val BAUD_SWEEP = listOf(38400, 115200, 9600, 57600, 500000)
    }
}

fun UsbDevice.label(): String =
    "${manufacturerName ?: "USB"} ${productName ?: "serial"} " +
        "(${vendorId.toString(16)}:${productId.toString(16)})"
