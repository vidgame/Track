package com.example.gymtracker

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.TimeZone

class DayKeyTest {
    private lateinit var saved: TimeZone

    @Before fun brussels() { saved = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Brussels")) }
    @After fun restore() = TimeZone.setDefault(saved)

    @Test fun dayKeysUseTheLocalCalendarDay() {
        // 23:30 UTC le 31 décembre = 00:30 le 1er janvier à Bruxelles.
        assertEquals("20270101", dayKey(1_798_759_800_000L))
        assertEquals("20261231", dayKey(1_798_759_800_000L - 3_600_000L))
    }

    @Test fun parsingAndFormattingRoundTripAcrossDaylightSavingChanges() {
        for (key in listOf("20260329", "20261025", "20240229", "20261231", "20270101")) {
            assertEquals(key, dayKey(dayKeyToMillis(key)))
        }
    }

    @Test fun invalidKeysFallBackToNowInsteadOfCrashing() {
        val before = System.currentTimeMillis()
        val parsed = dayKeyToMillis("pas une date")
        assertTrue(parsed >= before && parsed <= System.currentTimeMillis())
    }
}
