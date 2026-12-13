package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendsDataTest {
    @get:org.junit.Rule val locale = LocaleRule()

    private val bench = Exercise(1, "Développé couché", "Pecs")
    private val dips = Exercise(2, "Dips", "Pecs", isBodyweight = true, bodyweightKg = 83f)

    @Test fun sharedRecordsCarryNoNoteNoBodyweightNoId() {
        val payload = friendSharePayload(listOf(
            Triple(bench, Record(7, 1, 1_000L, 100f, 5, 0f, "Note privée"), 3),
            Triple(dips, Record(8, 2, 2_000L, 10f, 8, 83f, "Autre note"), 2),
            Triple(Exercise(3, "Jamais fait", "Dos"), null, 0),
        ))
        assertEquals(2, payload.size)
        payload.forEach { assertEquals(setOf("n", "c", "b", "w", "r", "d"), it.keys) }
        assertFalse(payload.toString().contains("note", ignoreCase = true))
        assertFalse(payload.toString().contains("83"))
        assertEquals(10.0, payload.first { it["n"] == "Dips" }["w"])
    }

    @Test fun sharedNamesAreCutAndInvalidSetsSkipped() {
        val long = Exercise(4, "x".repeat(80), "Dos")
        val payload = friendSharePayload(listOf(Triple(long, Record(1, 4, 1L, 50f, 5), 1),
            Triple(bench, Record(2, 1, 1L, Float.NaN, 5), 1), Triple(bench, Record(3, 1, 1L, 50f, 0), 1)))
        assertEquals(listOf(40), payload.map { (it["n"] as String).length })
    }

    @Test fun friendCodesAreRandomFormattedAndParsed() {
        val code = newFriendCode()
        assertTrue(code, Regex("^[A-HJ-NP-Z2-9]{10}$").matches(code))
        assertEquals("TRK-7QF4M-2XA9B", formatFriendCode("7QF4M2XA9B"))
        assertEquals("7QF4M2XA9B", parseFriendCode("trk-7qf4m-2xa9b"))
        assertEquals("7QF4M2XA9B", parseFriendCode(" 7QF4M 2XA9B "))
        assertNull(parseFriendCode("7QF4M2XA90"))
        assertNull(parseFriendCode("court"))
        assertEquals("TRK-7QF4M-2XA9B", cleanFriendCodeInput("trk-7qf4m-2xa9b  <>"))
    }

    @Test fun sharedNamesGoThroughModeration() {
        val payload = friendSharePayload(listOf(Triple(bench.copy(name = "Curl connard"), Record(1, 1, 1L, 50f, 5), 1),
            Triple(Exercise(9, "🔥", "Dos"), Record(2, 9, 1L, 50f, 5), 1))) { if (it == "🔥") "" else it.replace("connard", "@@@@@@@") }
        assertEquals(listOf("Curl @@@@@@@"), payload.map { it["n"] })
    }

    @Test fun friendSharesAreParsedDefensively() {
        val share = parseFriendShare(mapOf("pseudo" to "A", "updatedAt" to com.google.firebase.Timestamp(10, 0), "records" to listOf(
            mapOf("n" to "Squat", "c" to "Jambes", "w" to 100L, "r" to 5L, "d" to 9L), mapOf("n" to "Sans charge"),
            mapOf("n" to "Reps folles", "w" to 1L, "r" to 5000L), "x")))
        assertEquals(listOf(FriendRecord("Squat", "Jambes", false, 100f, 5, 9L)), share.records)
        assertEquals(10_000L, share.updatedAt)
    }

    @Test fun friendRecordsAreGroupedLikeMyRecords() {
        val groups = groupFriendRecords(listOf(FriendRecord("Curl", "Bras", false, 20f, 10, 1L),
            FriendRecord("Inconnu", "Autre", false, 1f, 1, 1L), FriendRecord("Squat", "Jambes", false, 100f, 5, 1L),
            FriendRecord("Marteau", "Bras", false, 30f, 10, 1L)))
        assertEquals(listOf("Bras", "Jambes", "Autre"), groups.map { it.first })
        assertEquals(listOf("Marteau", "Curl"), groups[0].second.map { it.name })
    }
}
