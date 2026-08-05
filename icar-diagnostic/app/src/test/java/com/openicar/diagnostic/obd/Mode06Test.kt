package com.openicar.diagnostic.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Mode06Test {

    @Test
    fun decodesSingleTestResult() {
        // 46 01 -> monitor 0x01. One test: TID=01 UAID=05 value=00AB min=0000 max=00FF.
        val result = Mode06Decoder.decode(
            ElmResponse.parse("0601", "46 01 01 05 00 AB 00 00 00 FF\r>"),
            monitorId = 0x01
        )!!

        assertEquals(0x01, result.monitorId)
        val test = result.tests.single()
        assertEquals(0x01, test.testId)
        assertEquals(0x05, test.unitAndScalingId)
        assertEquals(0xAB, test.value)
        assertEquals(0x0000, test.minLimit)
        assertEquals(0x00FF, test.maxLimit)
        assertTrue(test.withinLimits == true)
    }

    @Test
    fun decodesMultipleTestResultsInOneReply() {
        // Two chunked test records back to back.
        val result = Mode06Decoder.decode(
            ElmResponse.parse(
                "0601",
                "46 01 01 05 00 AB 00 00 00 FF 02 05 01 50 00 00 01 00\r>"
            ),
            monitorId = 0x01
        )!!

        assertEquals(2, result.tests.size)
        assertEquals(0x01, result.tests[0].testId)
        assertEquals(0x02, result.tests[1].testId)
        assertEquals(0x0150, result.tests[1].value)
        assertEquals(0x0100, result.tests[1].maxLimit)
    }

    @Test
    fun outsideLimitsIsFalseNotOmitted() {
        // value 0x00FF is above max 0x0080 - clearly out of range, must report false (not null).
        val result = Mode06Decoder.decode(
            ElmResponse.parse("0601", "46 01 03 00 00 FF 00 00 00 80\r>"),
            monitorId = 0x01
        )!!
        assertEquals(false, result.tests.single().withinLimits)
    }

    @Test
    fun sentinelMaxBecomesNullButRealZeroMinIsPreserved() {
        // max = FFFF is the "no limit encoded" sentinel, so it must surface as null rather
        // than 65535. min = 0000 is a genuine zero limit (0x0000 != the 0xFFFF sentinel), so
        // it must NOT be wiped out just because it happens to be zero.
        val result = Mode06Decoder.decode(
            ElmResponse.parse("0601", "46 01 04 00 00 10 00 00 FF FF\r>"),
            monitorId = 0x01
        )!!
        val test = result.tests.single()
        assertEquals(0x0000, test.minLimit)
        assertNull(test.maxLimit)
        // Only the min limit is known (max missing) - still a valid same-units comparison.
        assertEquals(true, test.withinLimits)
    }

    @Test
    fun decodesMultiFrameCanReply() {
        // Real CAN replies longer than 7 bytes arrive as ISO-TP first-frame + consecutive
        // frame(s). Same bytes as decodesSingleTestResult, split the way the adapter would
        // actually deliver them with ATH1/headers-and-length-byte framing:
        //   first frame:       10 0A 46 01 01 05 00 AB   (PCI 10=first frame, 0A=10 data bytes total)
        //   consecutive frame: 21 00 00 00 FF             (PCI 21=sequence #1, remaining 4 bytes)
        // Mirrors VehicleIdentityDecoder's VIN multi-frame handling, which shares this same
        // reassembleIsoTpFrames helper.
        val firstFrame = "100A4601010500AB"
        val consecutiveFrame = "21000000FF"
        val response = ElmResponse.parse("0601", "$firstFrame\r$consecutiveFrame\r>")

        val result = Mode06Decoder.decode(response, monitorId = 0x01)!!
        val test = result.tests.single()
        assertEquals(0x01, test.testId)
        assertEquals(0xAB, test.value)
        assertEquals(0x0000, test.minLimit)
        assertEquals(0x00FF, test.maxLimit)
    }

    @Test
    fun returnsNullWhenMonitorNotFound() {
        assertNull(Mode06Decoder.decode(ElmResponse.parse("0601", "NO DATA\r>"), monitorId = 0x01))
    }

    @Test
    fun returnsNullWhenMonitorIdDoesNotMatch() {
        // Reply is for monitor 0x02, but we asked about 0x01 - must not misattribute.
        val result = Mode06Decoder.decode(
            ElmResponse.parse("0601", "46 02 01 05 00 AB 00 00 00 FF\r>"),
            monitorId = 0x01
        )
        assertNull(result)
    }
}
