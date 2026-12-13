package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ExerciseCatalogTest {
    @Before fun french() = AppLanguageState.setForTest(AppLanguage.French)

    @Test fun everyEntryHasAKnownCategoryAndAUniqueName() {
        val categories = CATEGORIES.map { it.name }.toSet()
        assertTrue(EXERCISE_CATALOG.all { it.category in categories })
        assertEquals(EXERCISE_CATALOG.size, EXERCISE_CATALOG.map { it.name }.toSet().size)
        assertTrue(CATEGORIES.all { cat -> EXERCISE_CATALOG.any { it.category == cat.name } })
    }

    @Test fun searchIgnoresAccentsAndCase() {
        val names = filterExerciseCatalog("ELEVATIONS", null).map { it.name }
        assertEquals(listOf("Élévations frontales", "Élévations latérales"), names)
    }

    @Test fun categoryFilterKeepsOnlyThatCategory() {
        val results = filterExerciseCatalog("", "Dos")
        assertTrue(results.isNotEmpty())
        assertTrue(results.all { it.category == "Dos" })
    }

    @Test fun searchMatchesTheTranslatedName() {
        AppLanguageState.setForTest(AppLanguage.English)
        try {
            assertEquals(listOf("Développé couché"), filterExerciseCatalog("bench press", "Pecs").filter { it.label == "Bench press" }.map { it.name })
            assertTrue(filterExerciseCatalog("pull-ups", null).any { it.name == "Tractions" })
        } finally {
            AppLanguageState.setForTest(AppLanguage.French)
        }
    }

    @Test fun matchRangesPointAtTheDisplayedLetters() {
        assertEquals(listOf(0..3), catalogMatchRanges("Élévations latérales", "elev"))
        assertEquals(listOf(0..8), catalogMatchRanges("Pull-over à la poulie", "pull over"))
        assertEquals(listOf(0..5, 13..18), catalogMatchRanges("Rowing T-bar rowing", "rowing"))
        assertEquals(emptyList<IntRange>(), catalogMatchRanges("Squat", "  "))
    }
}
