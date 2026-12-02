package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class StartupPromptTest {
    @Test fun loginRestorationCannotAdmitPromptsBeforeAllChecksComplete() {
        assertFalse(startupChecksComplete(false, true, false))
        assertFalse(startupChecksComplete(true, true, true))
        assertFalse(startupChecksComplete(true, false, true))
        assertFalse(startupChecksComplete(false, false, true))
        assertFalse(startupChecksComplete(true, true, false))
        assertTrue(startupChecksComplete(true, false, false))
    }

    @Test fun reinstallPromptsAppearInOrderOneAtATime() {
        val pending = StartupPrompt.entries.toMutableSet()
        var active: StartupPrompt? = null
        for (expected in StartupPrompt.entries) {
            active = nextStartupPrompt(active, pending, initialized = true)
            assertEquals(expected, active)
            pending.remove(active)
        }
        assertNull(nextStartupPrompt(active, pending, initialized = true))
    }

    @Test fun lateUpdateAndMediaDetectionCannotInterruptAnOpenRewind() {
        val active = nextStartupPrompt(null, setOf(StartupPrompt.Rewind), true)
        assertEquals(StartupPrompt.Rewind, active)
        val pending = setOf(StartupPrompt.Rewind, StartupPrompt.RecommendedUpdate, StartupPrompt.DriveRecovery)
        repeat(10) { assertEquals(active, nextStartupPrompt(active, pending, true)) }
        assertEquals(StartupPrompt.RecommendedUpdate, nextStartupPrompt(active, pending - StartupPrompt.Rewind, true))
    }

    @Test fun asynchronousDiscoveryDoesNotOpenMediaBeforeInitializationFinishes() {
        val pending = setOf(StartupPrompt.DriveRecovery)
        assertNull(nextStartupPrompt(null, pending, false))
        assertEquals(StartupPrompt.Rewind, nextStartupPrompt(null, pending + StartupPrompt.Rewind, true))
    }

    @Test fun recheckingInitializationDoesNotDismissTheCurrentPrompt() {
        assertEquals(StartupPrompt.Rewind, nextStartupPrompt(StartupPrompt.Rewind, setOf(StartupPrompt.Rewind), false))
    }
}
