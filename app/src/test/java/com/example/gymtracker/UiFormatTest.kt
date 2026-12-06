package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.Locale

class UiFormatTest {
    @get:Rule val locale = LocaleRule()

    @Test fun frenchVariantsOfTheDeviceAreUsed() {
        Locale.setDefault(Locale.CANADA_FRENCH)
        assertEquals(Locale.CANADA_FRENCH, uiLocale())
    }

    @Test fun untranslatedLanguagesFallBackToFrenchSoDatesMatchTheTexts() {
        Locale.setDefault(Locale.US)
        assertEquals(Locale.FRANCE, uiLocale())
        val exercise = Exercise(1, "Tractions", "Dos", isBodyweight = true)
        assertEquals("PDC + 12,5 kg", liftShareData(exercise, Record(1, 1, 0L, 12.5f, 5), true).load)
    }
}
