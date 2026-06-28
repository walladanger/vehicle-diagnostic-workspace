package com.openicar.diagnostic.obd

interface ElmTransport : AutoCloseable {
    val endpoint: String
    val isOpen: Boolean
    fun open()
    fun exchange(command: String, timeoutMillis: Long = 5_000): String

    /**
     * Wakes UART-style BLE bridges before a real command waiter is installed.
     * Non-BLE transports do not need this.
     */
    fun wake() = Unit

    /**
     * Drops any stale bytes left in the receive buffer from a previous session.
     * Stream-backed transports override this; BLE/USB transports leave it as a no-op.
     */
    fun drainStaleBytes() = Unit

    /**
     * Switches to an alternate characteristic write mode when supported.
     * Returns true when a mode change was made.
     */
    fun toggleWriteMode(): Boolean = false

    /**
     * Short human label used in status messages and error text.
     */
    val transportLabel: String get() = "ELM327"
}

class ElmTransportException(message: String, cause: Throwable? = null) :
    Exception(message, cause)
