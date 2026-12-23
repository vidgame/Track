package com.example.gymtracker

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mêmes cas que web/src/domain/deletion.test.ts. */
class ExerciseDeletionTest {
    @After fun resetLanguage() = AppLanguageState.setForTest(AppLanguage.French)

    @Test fun nameIsAskedAboveThirtySetsOnly() {
        assertFalse(needsNameToDelete(0))
        assertFalse(needsNameToDelete(30))
        assertTrue(needsNameToDelete(31))
    }

    @Test fun lossIsCountedInBothLanguages() {
        AppLanguageState.setForTest(AppLanguage.French)
        assertTrue(deletionLoss("Squat", 0).contains("aucune série"))
        assertEquals("Squat : 1 série sera supprimée définitivement.", deletionLoss("Squat", 1))
        assertEquals("Squat : 214 séries seront supprimées définitivement.", deletionLoss("Squat", 214))
        // Un nom avec « % » n'est pas lu comme une valeur à insérer.
        assertEquals("Squat 80% : 2 séries seront supprimées définitivement.", deletionLoss("Squat 80%", 2))
        AppLanguageState.setForTest(AppLanguage.English)
        assertEquals("Squat: 214 sets will be permanently deleted.", deletionLoss("Squat", 214))
    }

    @Test fun typedNameIgnoresCaseAccentsSpacesAndApostrophes() {
        assertTrue(isTypedName(" developpe  COUCHE ", "Développé couché"))
        assertTrue(isTypedName("Tirage à l’élastique", "Tirage à l'élastique"))
        for (typed in listOf("", " ", "Développé", "Développé couché 2")) assertFalse(isTypedName(typed, "Développé couché"))
        // Les noms sans lettres latines sont comparés aussi, pas ignorés.
        assertFalse(isTypedName("", "スクワット"))
        assertTrue(isTypedName("スクワット", "スクワット"))
    }
}
