package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminModerationTest {
    private fun report(reporter: String, reported: String, at: Long, pseudo: String = "P", names: List<String> = emptyList()) =
        SocialReport("${reporter}_$reported", reporter, reported, "insult", at, "open", pseudo, names)

    @Test fun reportsAreParsedDefensively() {
        val parsed = parseSocialReport("a_b", mapOf("reporter" to "a", "reported" to "b", "reason" to "threat",
            "at" to com.google.firebase.Timestamp(5, 0), "pseudo" to "x".repeat(60), "names" to listOf("Squat", 3, "y".repeat(80))))!!
        assertEquals("threat", parsed.reason)
        assertEquals(5_000L, parsed.at)
        assertEquals("open", parsed.status)
        assertEquals(SOCIAL_PSEUDO_LENGTH, parsed.pseudo.length)
        assertEquals(listOf("Squat", "y".repeat(SOCIAL_NAME_LENGTH)), parsed.names)
        assertNull(parseSocialReport("x", mapOf("reported" to "b")))
    }

    @Test fun mostReportedAccountComesFirstWithLatestPseudo() {
        val grouped = groupReports(listOf(
            report("a", "x", 1, "Vieux", listOf("Curl")),
            report("b", "x", 3, "Nouveau", listOf("Curl", "Dips")),
            report("c", "y", 9),
        ), banned = setOf("x"))
        assertEquals(listOf("x", "y"), grouped.map { it.uid })
        assertEquals("Nouveau", grouped[0].pseudo)
        assertEquals(listOf("Curl", "Dips"), grouped[0].names.sorted())
        assertTrue(grouped[0].banned)
        assertFalse(grouped[1].banned)
    }
}
