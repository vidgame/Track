package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbandonedPreparationTest {
    private val now = 1_800_000_000_000L

    @Test
    fun newIdsCarryTheirCreationTimeAndFitTheRules() {
        val id = newPreparationId(now)
        assertEquals(now, preparationStartedAt(id))
        assertTrue(id.length <= 64)
    }

    @Test
    fun legacyUuidIdsHaveNoCreationTime() {
        assertNull(preparationStartedAt("3f2504e0-4f89-11d3-9a0c-0305e82c3301"))
        assertNull(preparationStartedAt(""))
    }

    @Test
    fun onlyOldUnactivatedPreparationsAreAbandoned() {
        val old = newPreparationId(now - ABANDONED_PREPARATION_MS - 1)
        val recent = newPreparationId(now - 30_000L)
        val activeOld = newPreparationId(now - 2 * ABANDONED_PREPARATION_MS)
        val legacy = "3f2504e0-4f89-11d3-9a0c-0305e82c3301"
        assertEquals(listOf(old), abandonedPreparations(listOf(old, recent, activeOld, legacy, 42), activeOld, now))
        assertEquals(emptyList<String>(), abandonedPreparations(null, null, now))
    }
}
