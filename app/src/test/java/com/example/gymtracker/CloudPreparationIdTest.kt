package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class CloudPreparationIdTest {
    @Test fun newIdentifiersCarryTheirCreationTimeAndFitFirestoreRules() {
        val now = 1_765_000_000_000L
        val id = newPreparationId(now)
        assertTrue(id.length < 64)
        assertFalse(id.contains('/'))
        assertEquals(now, preparationStartedAt(id))
        assertNotEquals(id, newPreparationId(now))
    }

    @Test fun legacyOrMalformedIdentifiersHaveNoDate() {
        assertNull(preparationStartedAt("0b8f2c7e-5d7e-4c1e-9d2b-3f1a2b3c4d5e"))
        assertNull(preparationStartedAt("123-abc"))
        assertNull(preparationStartedAt("abcdefghijklm-x"))
        assertNull(preparationStartedAt("1765000000000"))
        assertNull(preparationStartedAt(""))
    }

    @Test fun reclaimRequiresARetiredNonActiveBackup() {
        assertTrue(canReclaimBackup("a", "b", listOf("a")))
        assertFalse(canReclaimBackup("a", "a", listOf("a")))
        assertFalse(canReclaimBackup("a", null, null))
        assertFalse(canReclaimBackup("a", null, listOf("b", 1)))
        assertFalse(canReclaimBackup(" ", null, listOf(" ")))
        assertTrue(canReclaimBackup("a", null, listOf(42, "a")))
    }

    @Test fun abandonedPreparationsAreOnlyOldDatedAndInactiveOnes() {
        val now = 1_765_000_000_000L
        val old = newPreparationId(now - ABANDONED_PREPARATION_MS - 1)
        val limit = newPreparationId(now - ABANDONED_PREPARATION_MS)
        val fresh = newPreparationId(now - 1000)
        val legacy = "0b8f2c7e-5d7e-4c1e-9d2b-3f1a2b3c4d5e"
        assertEquals(listOf(old), abandonedPreparations(listOf(old, limit, fresh, legacy, 7, null), null, now))
        assertEquals(emptyList<String>(), abandonedPreparations(listOf(old), old, now))
        assertEquals(emptyList<String>(), abandonedPreparations(null, null, now))
    }
}
