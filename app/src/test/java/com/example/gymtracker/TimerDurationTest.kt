package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class TimerDurationTest {
    @Test fun blankComponentsAreOptionalButInvalidComponentsAreRejected() {
        assertEquals(30, parseTimerDuration("", "30"))
        assertEquals(120, parseTimerDuration("2", ""))
        assertEquals(150, parseTimerDuration(" 2 ", "30"))
        listOf("abc", "2147483648", "-1", "1.5").forEach {
            assertNull(parseTimerDuration(it, "30"))
            assertNull(parseTimerDuration("2", it))
        }
    }

    @Test fun zeroAndOverflowAreRejectedWithoutDiscardingUserInput() {
        assertNull(parseTimerDuration("", ""))
        assertNull(parseTimerDuration("0", "0"))
        assertEquals(Int.MAX_VALUE, parseTimerDuration("35791394", "7"))
        assertNull(parseTimerDuration("35791394", "8"))
        assertNull(parseTimerDuration(Int.MAX_VALUE.toString(), "0"))
    }
}
