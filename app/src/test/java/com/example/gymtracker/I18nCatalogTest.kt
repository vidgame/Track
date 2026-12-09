package com.example.gymtracker

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Chaque texte passé à tr/trKey/trPlural doit exister dans chaque catalogue, avec les mêmes
 * valeurs à insérer (%s…). Les textes français sont lus dans le code source, comme dans
 * AccountDeletionSafetyTest.
 */
class I18nCatalogTest {
    private val sourceDir = listOf(File("src/main/java/com/example/gymtracker"), File("app/src/main/java/com/example/gymtracker"))
        .first { it.isDirectory }
    private val sources: Map<String, String> = sourceDir.listFiles { f -> f.extension == "kt" }!!
        .filterNot { it.name.startsWith("Translations") }
        .associate { it.name to it.readText() }
    private val catalogs = mapOf(AppLanguage.English to ENGLISH_TRANSLATIONS)

    @After fun resetLanguage() = AppLanguageState.setForTest(AppLanguage.French)

    private fun unescape(literal: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < literal.length) {
            val c = literal[i]
            if (c != '\\') { out.append(c); i++; continue }
            when (val n = literal[i + 1]) {
                'n' -> out.append('\n')
                't' -> out.append('\t')
                'u' -> { out.append(literal.substring(i + 2, i + 6).toInt(16).toChar()); i += 4 }
                else -> out.append(n)
            }
            i += 2
        }
        return out.toString()
    }

    private val literal = Regex(""""((?:[^"\\]|\\.)*)"""")

    /** Textes français à traduire, avec le fichier où ils apparaissent. */
    private fun keys(): Map<String, String> {
        val keys = linkedMapOf<String, String>()
        for ((file, text) in sources) {
            Regex("""\b(tr|trKey)\(\s*"((?:[^"\\]|\\.)*)"""").findAll(text).forEach {
                keys.putIfAbsent(unescape(it.groupValues[2]), file)
            }
            Regex("""\btrPlural\(""").findAll(text).forEach { m ->
                var depth = 1
                var j = m.range.last + 1
                while (depth > 0) { if (text[j] == '(') depth++ else if (text[j] == ')') depth--; j++ }
                literal.findAll(text.substring(m.range.last + 1, j)).forEach { keys.putIfAbsent(unescape(it.groupValues[1]), file) }
            }
        }
        return keys
    }

    private fun placeholders(s: String) = Regex("""%(\d+\$)?[-#+0,(]*\d*(\.\d+)?[sdf]""").findAll(s).count()

    @Test fun everyTextIsTranslatedInEveryLanguage() {
        val keys = keys()
        assertTrue("aucun texte trouvé dans $sourceDir", keys.size > 100)
        for ((language, catalog) in catalogs) {
            val missing = keys.filterKeys { it !in catalog }.map { (k, file) -> "$file: \"$k\"" }
            assertEquals("Textes sans traduction ($language) :\n" + missing.joinToString("\n"), 0, missing.size)
        }
    }

    @Test fun translationsKeepTheSameValuesToInsert() {
        for ((language, catalog) in catalogs) {
            val wrong = catalog.filter { (fr, translated) -> placeholders(fr) != placeholders(translated) || translated.isBlank() }
            assertEquals("Traductions incohérentes ($language) : $wrong", emptyMap<String, String>(), wrong)
        }
    }

    @Test fun catalogsHaveNoUnusedTexts() {
        val keys = keys().keys
        for ((language, catalog) in catalogs) {
            val unused = catalog.keys - keys
            assertEquals("Traductions inutilisées ($language) : $unused", emptySet<String>(), unused)
        }
    }

    @Test fun visibleTextsAreNotWrittenWithoutTranslation() {
        // Un Text("…") avec des lettres doit passer par tr() (les unités seules comme « kg » sont permises).
        // Les valeurs insérées ($x, ${…}) et les noms de marque ne sont pas du texte à traduire.
        val bare = Regex("""\bText\(\s*"([^"]*)""")
        val inserted = Regex("""\$\{[^}]*\}|\$\{.*$|\$\w+""")
        val words = Regex("""[A-Za-zÀ-ÿ]{3,}""")
        val brands = setOf("TRACK", "Track", "REWIND", "WIND", "GitHub", "pts")
        val found = sources.flatMap { (file, text) ->
            bare.findAll(text).filter { match ->
                words.findAll(inserted.replace(match.groupValues[1], " ")).any { it.value !in brands }
            }.map { "$file: ${it.value}" }.toList()
        }
        assertEquals(found.joinToString("\n"), 0, found.size)
    }

    @Test fun textsFollowTheChosenLanguage() {
        AppLanguageState.setForTest(AppLanguage.English)
        assertEquals("Up to date ✅", SyncStatus.UpToDate.label())
        assertEquals("en", uiLocale().language)
        AppLanguageState.setForTest(AppLanguage.French)
        assertEquals("À jour ✅", SyncStatus.UpToDate.label())
    }

    @Test fun pluralsFollowTheRulesOfEachLanguage() {
        assertEquals("0 série", trPlural(0, "%s série", "%s séries"))
        assertEquals("2 séries", trPlural(2, "%s série", "%s séries"))
        AppLanguageState.setForTest(AppLanguage.English)
        assertEquals("1 set", trPlural(1, "%s série", "%s séries"))
        assertEquals("0 sets", trPlural(0, "%s série", "%s séries"))
    }
}
