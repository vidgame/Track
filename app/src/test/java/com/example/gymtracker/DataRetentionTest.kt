package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Test

class DataRetentionTest {
    @Test fun onlyTheMostRecentRestoreCopiesAreKept() {
        val keys = (1L..5L).flatMap { listOf("before_restore:$it", "before_restore:$it:preferences") }
        val stale = staleRestoreBackupKeys(keys.shuffled(), keep = 3)
        assertEquals(listOf("before_restore:1", "before_restore:1:preferences",
            "before_restore:2", "before_restore:2:preferences"), stale.sorted())
    }

    @Test fun fewCopiesAreAllKeptAndMalformedKeysAreRemoved() {
        assertEquals(emptyList<String>(), staleRestoreBackupKeys(listOf("before_restore:7", "before_restore:7:preferences")))
        assertEquals(listOf("before_restore:oops"), staleRestoreBackupKeys(listOf("before_restore:oops", "before_restore:8")))
    }
}
