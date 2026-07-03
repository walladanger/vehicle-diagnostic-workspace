package com.openicar.diagnostic.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VinDecoderTest {

    @Test
    fun decodesManufacturerRegionAndYearForAVwCc() {
        // WVWxxx = Volkswagen; position 10 'E' = model year 2014 for a car of this era.
        val decoded = VinDecoder.decode("WVWED93C56E123456", currentYear = 2026)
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
        assertNull(VinDecoder.decode("WVWED93C56E123456TOOLONG"))
    }

    @Test
    fun ignoresSpacesAndCaseWhenDecoding() {
        val decoded = VinDecoder.decode("wvw ed93c 56e 123456", currentYear = 2026)
        requireNotNull(decoded)
        assertEquals("Volkswagen", decoded.manufacturer)
        assertEquals(2014, decoded.modelYear)
    }

    @Test
    fun picksTheMostRecentYearThatIsNotInTheFuture() {
        // Position 10 'E' maps to 1984 / 2014 / 2044... With current year 2000 the newest
        // valid reading is 1984 (2014 would be in the future); with 2026 it is 2014.
        assertEquals(1984, VinDecoder.decode("WVWED93C56E123456", currentYear = 2000)?.modelYear)
        assertEquals(2014, VinDecoder.decode("WVWED93C56E123456", currentYear = 2026)?.modelYear)
    }

    @Test
    fun unknownManufacturerStillDecodes() {
        val decoded = VinDecoder.decode("ZZZ1234567A123456", currentYear = 2026)
        requireNotNull(decoded)
        assertEquals("Unknown manufacturer", decoded.manufacturer)
        assertEquals("unknown-manufacturer", decoded.imageKey)
    }
}
