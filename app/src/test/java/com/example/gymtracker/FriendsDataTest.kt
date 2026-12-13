package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test fun friendCodesAreFormattedAndInputCleaned() {
        assertEquals("TRK-7QF4-M2XA", formatFriendCode("7QF4M2XA"))
        assertEquals("TRK-7QF4-M2XA", cleanFriendCodeInput("trk-7qf4-m2xa  "))
        assertEquals("ABC", cleanFriendCodeInput("a<b>c"))
    }

    @Test fun serverDocumentsAreParsedDefensively() {
        val profile = parseSocialProfile(mapOf("code" to "ABCDEFGH", "sharing" to true,
            "friends" to mapOf("b" to mapOf("pseudo" to "Zoé", "since" to 5L), "a" to mapOf("pseudo" to "alex")),
            "incoming" to "pas une map"))
        assertEquals(listOf("alex", "Zoé"), profile.friends.map { it.pseudo })
        assertEquals(emptyList<SocialPerson>(), profile.incoming)
        val share = parseFriendShare(mapOf("pseudo" to "A", "records" to listOf(
            mapOf("n" to "Squat", "c" to "Jambes", "w" to 100L, "r" to 5L, "d" to 9L), mapOf("n" to "Sans charge"), "x")))
        assertEquals(listOf(FriendRecord("Squat", "Jambes", false, 100f, 5, 9L)), share.records)
        assertNull(share.records.firstOrNull { it.name == "Sans charge" })
    }

    @Test fun friendRecordsAreGroupedLikeMyRecords() {
        val groups = groupFriendRecords(listOf(FriendRecord("Curl", "Bras", false, 20f, 10, 1L),
            FriendRecord("Inconnu", "Autre", false, 1f, 1, 1L), FriendRecord("Squat", "Jambes", false, 100f, 5, 1L),
            FriendRecord("Marteau", "Bras", false, 30f, 10, 1L)))
        assertEquals(listOf("Bras", "Jambes", "Autre"), groups.map { it.first })
        assertEquals(listOf("Marteau", "Curl"), groups[0].second.map { it.name })
    }
}
