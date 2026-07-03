package com.openicar.diagnostic.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VinDecoderTest {

    // Real VW format: WVW WMI, position 10 (the model-year char) = 'E' = 2014 for this era.
    private val vwCcVin = "WVWZZZ1KZEW123456"

    @Test
    fun decodesManufacturerRegionAndYearForAVwCc() {
        val decoded = VinDecoder.decode(vwCcVin, currentYear = 2026)
        requireNotNull(decoded)
        assertEquals("Volkswagen", decoded.manufacturer)
        assertEquals("Europe", decoded.region)
        assertEquals(2014, decoded.modelYear)
        assertEquals("volkswagen", decoded.imageKey)
        assertEquals("Volkswagen · 2014", decoded.displayLine())
    }

    @Test
    fun rejectsVinsThatAreNotSeventeenChars() {
        assertNull(VinDecoder.decode("TOOSHORT"))
        assertNull(VinDecoder.decode(vwCcVin + "TOOLONG"))
    }

    @Test
    fun ignoresSpacesAndCaseWhenDecoding() {
        val decoded = VinDecoder.decode("wvw zzz1k zew 123456", currentYear = 2026)
        requireNotNull(decoded)
        assertEquals("Volkswagen", decoded.manufacturer)
        assertEquals(2014, decoded.modelYear)
    }

    @Test
    fun picksTheMostRecentYearThatIsNotInTheFuture() {
        // Model-year char 'E' maps to 1984 / 2014 / 2044... With current year 2000 the newest
        // valid reading is 1984 (2014 would be in the future); with 2026 it is 2014.
        assertEquals(1984, VinDecoder.decode(vwCcVin, currentYear = 2000)?.modelYear)
        assertEquals(2014, VinDecoder.decode(vwCcVin, currentYear = 2026)?.modelYear)
    }

    @Test
    fun unknownManufacturerStillDecodes() {
        val decoded = VinDecoder.decode("ZZZ1234567A123456", currentYear = 2026)
        requireNotNull(decoded)
        assertEquals("Unknown manufacturer", decoded.manufacturer)
        assertEquals("unknown-manufacturer", decoded.imageKey)
    }
}
