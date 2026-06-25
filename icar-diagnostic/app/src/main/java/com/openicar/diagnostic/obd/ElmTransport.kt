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
     * Switches to an alternate characteristic write mode when supported.
     * Returns true when a mode change was made.
     */
    fun toggleWriteMode(): Boolean = false
}

class ElmTransportException(message: String, cause: Throwable? = null) :
    Exception(message, cause)
