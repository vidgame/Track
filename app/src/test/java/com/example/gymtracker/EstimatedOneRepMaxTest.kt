package com.example.gymtracker

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Mêmes cas que le test PC : la définition du 1RM estimé reste identique des deux côtés. */
class EstimatedOneRepMaxTest {
    @Test
    fun sharedCasesMatchDesktopDefinition() {
        val file = listOf(File("../docs/e1rm-cases.json"), File("docs/e1rm-cases.json")).first { it.isFile }
        val cases = JSONObject(file.readText(Charsets.UTF_8)).getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val exercise = Exercise(id = 1, name = "x", category = "c", isBodyweight = case.getBoolean("isBodyweight"))
            val record = Record(
                id = 1, exerciseId = 1, date = 1L, weight = case.getDouble("weight").toFloat(),
                reps = case.getInt("reps"), bodyweightKg = case.getDouble("bodyweightKg").toFloat(),
                rir = if (case.has("rir")) case.getInt("rir") else null,
                rpe = if (case.has("rpe")) case.getDouble("rpe").toFloat() else null
            )
            val actual = estimatedOneRepMax(exercise, record)
            val name = case.getString("name")
            if (case.isNull("expected")) assertNull(name, actual)
            else assertEquals(name, case.getDouble("expected"), actual!!, 0.001)
        }
    }
}
