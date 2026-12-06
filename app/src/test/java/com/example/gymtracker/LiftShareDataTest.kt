package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test


class LiftShareDataTest {
    @get:org.junit.Rule val locale = LocaleRule()

    private val exercise = Exercise(1, "Mon exercice personnalisé", "Dos", true, 83f)
    private val record = Record(1, 1, 1000L, 0f, 8, 83f, "Note privée")

    @Test fun legacyNegativeExternalLoadKeepsItsSignWhenShared() {
        assertEquals("-15 kg", liftShareData(exercise.copy(isBodyweight = false), record.copy(weight = -15f), false).load)
    }

    @Test fun assistedSetsKeepTheirAssistanceInTheHistoryLabel() {
        assertEquals("PDC 83.0kg − 15.0kg", formatWeightDisplay(exercise, record.copy(weight = -15f)))
        assertEquals("PDC − 15.0kg", formatWeightDisplay(exercise, record.copy(weight = -15f, bodyweightKg = 0f)))
    }

    @Test fun bodyMassAndNotesCannotChangePublicShareData() {
        val public = liftShareData(exercise, record, false)
        assertEquals("PDC", public.load)
        assertEquals(public, liftShareData(exercise.copy(bodyweightKg = 110f),
            record.copy(bodyweightKg = 110f, note = "Autre note privée"), false))
        assertFalse(public.toString().contains("83"))
        assertFalse(public.toString().contains("privée"))
    }

    @Test fun weightedAssistedAndUnweightedBodyweightAreExplicit() {
        assertEquals("PDC + 12,5 kg", liftShareData(exercise, record.copy(weight = 12.5f), true).load)
        assertEquals("PDC − 15 kg", liftShareData(exercise, record.copy(weight = -15f), false).load)
        assertEquals("PDC", liftShareData(exercise, record.copy(weight = -0f), false).load)
    }

    @Test fun regularLiftUsesExternalLoadAndKeepsCustomName() {
        val data = liftShareData(exercise.copy(isBodyweight = false), record.copy(weight = 35f, reps = 1), true)
        assertEquals("35 kg", data.load)
        assertEquals("1 répétition", data.repetitions)
        assertEquals(exercise.name, data.exerciseName)
        assertTrue(data.isPersonalRecord)
    }

}
