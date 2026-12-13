package com.example.gymtracker

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/** Mêmes cas que functions/test/moderation.test.js : l'application et le serveur censurent pareil. */
class SocialModerationTest {
    private val functions = listOf(File("../functions"), File("functions")).first { it.isDirectory }
    private val moderator = TextModerator(File(functions, "moderation/blocklist.json").readText())

    @Test fun sharedVectorsMatchTheServer() {
        val vectors = JSONObject(File(functions, "test/moderation-vectors.json").readText()).getJSONArray("censor")
        for (i in 0 until vectors.length()) {
            val case = vectors.getJSONArray(i)
            assertEquals(case.getString(0), case.getString(1), moderator.censor(case.getString(0)))
        }
    }

    @Test fun everyListedTermIsHiddenOnItsOwn() {
        val terms = JSONObject(File(functions, "moderation/blocklist.json").readText()).getJSONArray("terms")
        for (i in 0 until terms.length()) {
            val term = terms.getString(i)
            assertFalse(term, moderator.censor(term).any { it.isLetterOrDigit() })
        }
    }

    @Test fun censoringKeepsLengthAndIsStable() {
        val once = moderator.censor("Curl connard 06 12 34 56 78")
        assertEquals("Curl @@@@@@@ @@ @@ @@ @@ @@", once)
        assertEquals(once, moderator.censor(once))
        assertEquals("", moderator.censor(null))
    }
}
