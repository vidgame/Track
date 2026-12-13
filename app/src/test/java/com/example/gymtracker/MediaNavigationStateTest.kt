package com.example.gymtracker

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.*
import org.junit.Test

class MediaNavigationStateTest {
    private val scope = object : SaverScope { override fun canBeSaved(value: Any) = true }
    private fun <T> Saver<T, String>.roundTrip(value: T): T? = with(this) { scope.save(value) }?.let(::restore)

    private val exercise = Exercise(5, "Tractions", "Dos", isBodyweight = true, bodyweightKg = 80f)
    private val record = Record(9, 5, 1_700_000_000_000L, 10f, 6, bodyweightKg = 79.5f, note = "« lest »")

    @Test fun exerciseAndRecordSurviveRecreation() {
        assertEquals(exercise, MediaExerciseSaver.roundTrip(exercise))
        assertEquals(record, MediaRecordSaver.roundTrip(record))
    }

    @Test fun nothingSelectedSavesNothing() {
        assertNull(with(MediaExerciseSaver) { scope.save(null) })
        assertNull(with(MediaRecordSaver) { scope.save(null) })
        assertNull(with(MediaPersonalRecordSaver) { scope.save(null) })
    }

    @Test fun personalRecordSelectionKeepsItsCountAndOptionalRecord() {
        assertEquals(Triple(exercise, record, 3), MediaPersonalRecordSaver.roundTrip(Triple(exercise, record, 3)))
        assertEquals(Triple(exercise, null, 0), MediaPersonalRecordSaver.roundTrip(Triple(exercise, null, 0)))
    }
}
