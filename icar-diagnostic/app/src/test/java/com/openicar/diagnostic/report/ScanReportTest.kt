package com.openicar.diagnostic.report

import com.openicar.diagnostic.obd.DiagnosticTroubleCode
import com.openicar.diagnostic.obd.DtcStatus
import com.openicar.diagnostic.obd.VehicleHealth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanReportTest {

    @Test
    fun csvHasOneRowPerCodeWithItsModule() {
        val csv = ReportDocuments.csv(report())
        val lines = csv.trim().split("\n")

        assertEquals("module,code,status,description", lines[0])
        assertEquals(3, lines.size - 1)
        assertTrue(lines[1].startsWith("\"Engine\",\"P0301\",\"Confirmed\""))
        assertTrue(lines.any { it.contains("\"ABS\"") && it.contains("\"C0035\"") })
    }

    @Test
    fun csvQuotesEmbeddedQuotesRatherThanBreakingTheRow() {
        val report = report(
            codes = listOf(DiagnosticTroubleCode("P0420", "Bank 1 \"low\" efficiency", DtcStatus.STORED))
        )
        val row = ReportDocuments.csv(report).trim().split("\n")[1]

        // A doubled "" is how CSV escapes a quote; the row must still have four fields.
        assertTrue(row.contains("\"Bank 1 \"\"low\"\" efficiency\""))
    }

    @Test
    fun csvOfACleanScanIsJustTheHeader() {
        val csv = ReportDocuments.csv(report(codes = emptyList(), absCodes = emptyList()))

        assertEquals("module,code,status,description", csv.trim())
    }

    @Test
    fun jsonCarriesIdentityScoreAndCodes() {
        val json = ReportDocuments.json(report())

        assertTrue(json.contains("\"vin\": \"WVWBP7AN0EE528963\""))
        assertTrue(json.contains("\"totalCodes\": 3"))
        assertTrue(json.contains("\"code\": \"P0301\""))
        assertTrue(json.contains("\"healthScore\":"))
    }

    @Test
    fun jsonUsesBareNullForMissingFieldsNotTheStringNull() {
        val report = report(vin = null).copy(health = null)
        val json = ReportDocuments.json(report)

        assertTrue(json.contains("\"vin\": null"))
        assertTrue(json.contains("\"healthScore\": null"))
        assertFalse(json.contains("\"null\""))
    }

    @Test
    fun jsonEscapesQuotesAndNewlinesInDescriptions() {
        val report = report(
            codes = listOf(
                DiagnosticTroubleCode("P0420", "say \"hi\"\nnext line", DtcStatus.STORED)
            ),
            absCodes = emptyList()
        )
        val json = ReportDocuments.json(report)

        assertTrue(json.contains("say \\\"hi\\\"\\nnext line"))
    }

    @Test
    fun emptyCodeListStillProducesValidJsonArray() {
        val json = ReportDocuments.json(report(codes = emptyList(), absCodes = emptyList()))

        // Must not leave a dangling comma or an unterminated array.
        assertTrue(json.contains("\"codes\": [\n  ]"))
        assertTrue(json.trim().endsWith("}"))
    }

    @Test
    fun textBodyLeadsWithTheShopLetterheadWhenConfigured() {
        val text = ReportDocuments.text(report())

        assertTrue(text.startsWith("Wal's Garage"))
        assertTrue(text.contains("01234 567890"))
        assertTrue(text.contains("VIN: WVWBP7AN0EE528963"))
    }

    @Test
    fun unconfiguredShopFallsBackToAGenericHeadingNotABlankLine() {
        val text = ReportDocuments.text(report(shop = ShopProfile()))

        assertTrue(text.startsWith(ShopProfile.DEFAULT_HEADING))
    }

    @Test
    fun unreachableModuleIsReportedRatherThanLookingClean() {
        val report = report().copy(
            modules = listOf(ReportModule("Airbag", emptyList(), reachable = false))
        )
        val text = ReportDocuments.text(report)

        assertTrue(text.contains("No response from this module."))
    }

    @Test
    fun headlineCountsAllModules() {
        assertEquals("3 trouble codes found.", report().headline())
        assertEquals(
            "No trouble codes found.",
            report(codes = emptyList(), absCodes = emptyList()).headline()
        )
        assertEquals(
            "1 trouble code found.",
            report(
                codes = listOf(DiagnosticTroubleCode("P0301", null, DtcStatus.STORED)),
                absCodes = emptyList()
            ).headline()
        )
    }

    @Test
    fun shopContactLinesOmitBlanksAndPairPhoneWithEmail() {
        val full = ShopProfile(
            name = "X", strapline = "Tag", phone = "111", email = "a@b.c", address = "Road"
        )
        assertEquals(listOf("Tag", "Road", "111  •  a@b.c"), full.contactLines())

        val sparse = ShopProfile(name = "X", phone = "111")
        assertEquals(listOf("111"), sparse.contactLines())

        assertTrue(ShopProfile().contactLines().isEmpty())
        assertFalse(ShopProfile().isConfigured)
    }

    private fun report(
        shop: ShopProfile = ShopProfile(
            name = "Wal's Garage",
            strapline = "VW specialists",
            phone = "01234 567890",
            email = "wal@example.com",
            address = "1 Example Street"
        ),
        vin: String? = "WVWBP7AN0EE528963",
        codes: List<DiagnosticTroubleCode> = listOf(
            DiagnosticTroubleCode("P0301", "Cylinder 1 misfire", DtcStatus.STORED),
            DiagnosticTroubleCode("P0420", "Catalyst efficiency", DtcStatus.PENDING)
        ),
        absCodes: List<DiagnosticTroubleCode> = listOf(
            DiagnosticTroubleCode("C0035", "Wheel speed sensor", DtcStatus.STORED)
        )
    ) = ScanReport(
        shop = shop,
        vehicle = ReportVehicle("2014 Volkswagen CC", vin, "Volkswagen"),
        generatedAt = "2026-08-03 12:00:00",
        appVersion = "0.6.40",
        modules = listOf(ReportModule("Engine", codes), ReportModule("ABS", absCodes)),
        health = VehicleHealth.score(codes + absCodes)
    )
}
