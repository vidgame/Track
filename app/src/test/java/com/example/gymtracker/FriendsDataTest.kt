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
        val encoded = encodeFriendRecords(payload)
        assertEquals(setOf("Développé couché|Pecs|0|100|5|1000", "Dips|Pecs|1|10|8|2000", ""), encoded.split(';').toSet())
        assertFalse(encoded.contains("note", ignoreCase = true))
        assertFalse(encoded.contains("83"))
    }

    /** Même expression que validRecords (firestore.rules) : ce que l'app publie doit passer les règles. */
    private val rulesRecords = Regex("^([A-Za-zÀ-ÖØ-öø-ɏḀ-ỿ0-9 .,()/+&'@-]{1,40}[|][A-Za-zÀ-ÖØ-öø-ÿ]{0,20}[|][01][|]-?[0-9]{1,5}([.][0-9]{1,2})?[|][1-9][0-9]{0,3}[|][0-9]{1,13};)*$")

    @Test fun encodedRecordsMatchTheRulesAndRoundTrip() {
        val records = listOf(FriendRecord("Squat (barre) 2/3", "Jambes", false, 102.5f, 5, 1_700_000_000_000L),
            FriendRecord("Tractions lestées", "Dos", true, -12.25f, 10, 0L),
            FriendRecord("Curl", "", false, 22.7f, 12, 3L))
        val encoded = encodeFriendRecords(records)
        assertTrue(encoded, rulesRecords.matches(encoded))
        assertEquals("Squat (barre) 2/3|Jambes|0|102.5|5|1700000000000;Tractions lestées|Dos|1|-12.25|10|0;Curl||0|22.7|12|3;", encoded)
        assertEquals(records, decodeFriendRecords(encoded))
    }

    @Test fun unpublishableRecordsAreSkipped() {
        val encoded = encodeFriendRecords(listOf(FriendRecord("A|B", "Dos", false, 1f, 1, 1L),
            FriendRecord("Lourd", "Dos", false, 200_000f, 1, 1L), FriendRecord("Reps", "Dos", false, 1f, 10_000, 1L),
            FriendRecord("Ok", "Dos", false, 0.001f, 1, 1L)))
        assertEquals("Ok|Dos|0|0|1|1;", encoded)
        assertEquals("0", formatSharedWeight(-0.001f))
        assertNull(formatSharedWeight(Float.NaN))
    }

    @Test fun customCategoriesAreNotPublished() {
        val payload = friendSharePayload(listOf(Triple(Exercise(5, "Course", "Cardio <b>"), Record(1, 5, 1L, 0f, 1), 1)))
        assertEquals("", payload.single().category)
    }

    @Test fun sharedNamesAreCutAndInvalidSetsSkipped() {
        val long = Exercise(4, "x".repeat(80), "Dos")
        val payload = friendSharePayload(listOf(Triple(long, Record(1, 4, 1L, 50f, 5), 1),
            Triple(bench, Record(2, 1, 1L, Float.NaN, 5), 1), Triple(bench, Record(3, 1, 1L, 50f, 0), 1)))
        assertEquals(listOf(40), payload.map { it.name.length })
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
        assertEquals(listOf("Curl @@@@@@@"), payload.map { it.name })
    }

    @Test fun friendSharesAreParsedDefensively() {
        val share = parseFriendShare(mapOf("pseudo" to "A", "updatedAt" to com.google.firebase.Timestamp(10, 0),
            "records" to "Squat|Jambes|0|100|5|9;Sans charge;Reps folles|Dos|0|1|10000|1;Corde|Dos|0|0|1500|2;|Dos|0|1|1|1;Charge|Dos|0|x|1|1;"))
        // Même borne qu'à la publication : jusqu'à 9999 répétitions.
        assertEquals(listOf(FriendRecord("Squat", "Jambes", false, 100f, 5, 9L), FriendRecord("Corde", "Dos", false, 0f, 1500, 2L)), share.records)
        assertEquals(10_000L, share.updatedAt)
        // Ancien format (liste) ou valeur inattendue : aucun record plutôt qu'une erreur.
        assertTrue(parseFriendShare(mapOf("records" to listOf(mapOf("n" to "Squat")))).records.isEmpty())
    }

    @Test fun reportNamesAreJoinedForTheRules() {
        val encoded = encodeReportNames(listOf("Squat", "", "x".repeat(50), "A;B"))
        assertEquals("Squat;${"x".repeat(40)};", encoded)
        assertEquals(listOf("Squat", "x".repeat(40)), decodeReportNames(encoded))
        assertTrue(decodeReportNames(listOf("Squat")).isEmpty())
    }

    @Test fun friendRecordsAreGroupedLikeMyRecords() {
        val groups = groupFriendRecords(listOf(FriendRecord("Curl", "Bras", false, 20f, 10, 1L),
            FriendRecord("Inconnu", "Autre", false, 1f, 1, 1L), FriendRecord("Squat", "Jambes", false, 100f, 5, 1L),
            FriendRecord("Marteau", "Bras", false, 30f, 10, 1L)))
        assertEquals(listOf("Bras", "Jambes", "Autre"), groups.map { it.first })
        assertEquals(listOf("Marteau", "Curl"), groups[0].second.map { it.name })
    }
}
