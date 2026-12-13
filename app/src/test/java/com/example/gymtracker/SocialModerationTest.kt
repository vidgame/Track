package com.example.gymtracker

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Cas de moderation/test-vectors.json et liste moderation/assets/blocklist.json. */
class SocialModerationTest {
    private val folder = listOf(File("../moderation"), File("moderation")).first { it.isDirectory }
    private val moderator = TextModerator(File(folder, "assets/blocklist.json").readText())
    private val vectors = JSONObject(File(folder, "test-vectors.json").readText())

    @Test fun censorVectors() {
        val cases = vectors.getJSONArray("censor")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONArray(i)
            assertEquals(case.getString(0), case.getString(1), moderator.censor(case.getString(0)))
        }
    }

    @Test fun cleanVectors() {
        val cases = vectors.getJSONArray("clean")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONArray(i)
            assertEquals(case.getString(0), case.getString(2), moderator.cleanName(case.getString(0), case.getInt(1)))
        }
    }

    @Test fun publishedTextsMatchTheFirestoreRules() {
        // Même jeu de caractères que validSocialText (firestore.rules).
        val allowed = Regex("^[${TextModerator.LATIN_LETTERS}0-9 .,()/+&'@-]*$")
        val rules = File(folder, "../firestore.rules").readText()
        assertTrue("firestore.rules : même jeu de caractères", rules.contains("^[A-Za-zÀ-ÖØ-öø-ɏḀ-ỿ0-9 .,()/+&'@-]*$"))
        assertTrue(allowed.matches("A-Za-zÀ-ÖØ-öø-ɏḀ-ỿ"))
        listOf("Développé <couché> 🔥", "Curl connard\nwww.site.com", "@john #1 \"x\" ; DROP",
            "sаlope", "Ωmega curl ①", "Squat 𝟏𝟎𝟎 ｋｇ", "Ŀa̧̧̧̧ zalgo").forEach {
            val clean = moderator.cleanName(it, 40)
            assertTrue(clean, allowed.matches(clean))
            assertTrue(clean, clean.length <= 40)
        }
    }

    @Test fun displayKeepsMaskedTextAndCutsLongNames() {
        assertEquals("Squat @@@@@@@", moderator.displayName("Squat @@@@@@@", 40))
        assertEquals("Curl @@@@@@@", moderator.displayName("Curl connard <script>", 12))
        assertEquals("a".repeat(24), moderator.displayName("a".repeat(500), 24))
    }

    @Test fun everyListedTermIsHiddenOnItsOwn() {
        val terms = JSONObject(File(folder, "assets/blocklist.json").readText()).getJSONArray("terms")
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
