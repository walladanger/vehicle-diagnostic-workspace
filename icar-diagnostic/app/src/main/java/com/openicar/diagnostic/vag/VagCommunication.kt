package com.openicar.diagnostic.vag

enum class VagProtocol {
    UDS,
    EXTENDED_UDS,
    KWP2000,
    TP16,
    TP20,
    DOIP
}

data class DiagnosticRequest(
    val protocol: VagProtocol,
    val payload: ByteArray
)

data class DiagnosticResponse(
    val payload: ByteArray,
    val elapsedMillis: Long
)

interface VehicleTransport : AutoCloseable {
    val endpoint: String
    fun open()
    fun transceive(request: DiagnosticRequest): DiagnosticResponse
}

class ReadOnlyVagSession(private val transport: VehicleTransport) : AutoCloseable {
    fun connect() = transport.open()

    fun transceive(request: DiagnosticRequest): DiagnosticResponse {
        VagReadOnlyPolicy.requireAllowed(request)
        return transport.transceive(request)
    }

    override fun close() = transport.close()
}

object VagReadOnlyPolicy {
    fun requireAllowed(request: DiagnosticRequest) {
        require(request.payload.isNotEmpty()) { "Diagnostic payload is empty." }
        when (request.protocol) {
            VagProtocol.UDS,
            VagProtocol.EXTENDED_UDS,
            VagProtocol.DOIP -> requireUdsRead(request.payload[0].toInt() and 0xff)
            VagProtocol.KWP2000,
            VagProtocol.TP16,
            VagProtocol.TP20 -> requireLegacyRead(request.payload[0].toInt() and 0xff)
        }
    }

    private fun requireUdsRead(serviceId: Int) {
        require(serviceId in UDS_ALLOWED) {
            "UDS service 0x${serviceId.toString(16).uppercase()} is blocked by read-only policy."
        }
    }

    private fun requireLegacyRead(serviceId: Int) {
        require(serviceId in LEGACY_ALLOWED) {
            "Legacy service 0x${serviceId.toString(16).uppercase()} is blocked by read-only policy."
        }
    }

    private val UDS_ALLOWED = setOf(
        0x10, // DiagnosticSessionControl
        0x19, // ReadDTCInformation
        0x22, // ReadDataByIdentifier
        0x3E  // TesterPresent
    )

    private val LEGACY_ALLOWED = setOf(
        0x1A, // ReadECUIdentification
        0x21, // ReadDataByLocalIdentifier
        0x22, // ReadDataByCommonIdentifier
        0x3E  // TesterPresent
    )
}

object VagNativeCapabilities {
    val protocols = VagProtocol.entries
    val candidateEndpoints = listOf("/dev/ttyACM0", "/dev/ttyS1")

    val jniEntryPoints = listOf(
        "DiagLaunch",
        "getMenuPath",
        "nativeGetByteArray",
        "readTextById",
        "readUnitBySblk",
        "dataStreamAction",
        "inputResult",
        "lowlevelmain",
        "lowleveluiresult"
    )
}
