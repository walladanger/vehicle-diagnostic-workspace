package com.openicar.diagnostic.data

import com.openicar.diagnostic.model.ServiceOption

object ServiceCatalog {
    val all = listOf(
        service("ABR", "Air-Bag Reset", "Safety and security"),
        service("ACS", "Air Conditioner", "Body and comfort"),
        service("ADB", "AdBlue", "Routine maintenance"),
        service("AFS", "Air Filter Control", "Body and comfort"),
        service("BLD", "ABS Bleeding", "Brakes and stability", highRisk = true),
        service("BLT", "Seat Belt", "Safety and security"),
        service("BMS", "BMS", "Routine maintenance"),
        service("BSC", "Body Stability Control", "Brakes and stability"),
        service("CCS", "Cruise Control System", "Driver assistance", highRisk = true),
        service("CLT", "Clutch", "Transmission and drivetrain"),
        service("CMC", "Cylinder Misfire Check", "Engine and emissions"),
        service("CSO", "Cylinder Shutoff Test", "Engine and emissions"),
        service("CST", "Crankshaft Learning", "Engine and emissions"),
        service("CUR", "Control Unit Reset", "Safety and security", highRisk = true),
        service("CYL", "Engine Cylinder", "Engine and emissions"),
        service("DOR", "Door", "Body and comfort"),
        service("DPF", "DPF", "Routine maintenance", highRisk = true),
        service("DWR", "Door-Window-Roof", "Body and comfort"),
        service("ECM", "Engine Control", "Engine and emissions"),
        service("ECT", "Engine Correction", "Engine and emissions"),
        service("EGR", "Exhaust Gas Recirculation", "Engine and emissions"),
        service("EPB", "EPB", "Routine maintenance", highRisk = true),
        service("ETC", "ETC", "Engine and emissions"),
        service("FPP", "Fuel Pump", "Engine and emissions"),
        service("GPF", "Gas Particulate Filter", "Routine maintenance", highRisk = true),
        service("HBT", "High Voltage Battery", "Electric vehicles", highRisk = true),
        service("HUD", "Head-Up Display", "Driver assistance"),
        service("IDL", "Engine Idle", "Engine and emissions"),
        service("IMM", "Immobilizer", "Safety and security", highRisk = true),
        service("INJ", "Injector Coding", "Coding and identity", highRisk = true),
        service("IRS", "Radar/Camera", "Driver assistance", highRisk = true),
        service("LAP", "Head Lamp", "Driver assistance"),
        service("LGG", "Language Setting", "Coding and identity"),
        service("MIS", "Miscellaneous", "Other"),
        service("NOX", "NOX Sensor Reset", "Routine maintenance"),
        service("O2S", "Oxygen Sensor", "Routine maintenance"),
        service("ODO", "ODO Meter Reset", "Coding and identity", highRisk = true),
        service("OIL", "Oil Reset", "Routine maintenance"),
        service("OMV", "Mileage Verification", "Coding and identity"),
        service("RAN", "Rain Light Sensor", "Driver assistance"),
        service("SAS", "SAS", "Brakes and stability", highRisk = true),
        service("SIT", "Seat", "Body and comfort"),
        service("SLA", "Speed Limit Assist", "Driver assistance"),
        service("SPS", "Air Suspension", "Brakes and stability", highRisk = true),
        service("STT", "Automatic Start Stop", "Body and comfort"),
        service("TBC", "Turbocharger", "Engine and emissions"),
        service("TCM", "Transmission Control", "Transmission and drivetrain", highRisk = true),
        service("TPM", "TPMS Reset", "Routine maintenance"),
        service("VIV", "VIN Verification", "Coding and identity"),
        service("VSP", "Vehicle Setup", "Coding and identity"),
        service("WPP", "Electronic Water Pump", "Engine and emissions")
    )

    fun find(code: String): ServiceOption? = all.firstOrNull { it.code == code }

    private fun service(
        code: String,
        name: String,
        group: String,
        highRisk: Boolean = false
    ) = ServiceOption(
        code = code,
        name = name,
        group = group,
        options = "Select a manufacturer, vehicle, control unit, and supported routine. " +
            "Exact actions and prerequisites will be supplied by a manufacturer plugin.",
        isHighRisk = highRisk
    )
}
