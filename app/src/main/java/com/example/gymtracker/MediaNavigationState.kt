package com.example.gymtracker

import androidx.compose.runtime.saveable.Saver
import org.json.JSONObject

// Keep the picker destination when Android recreates the screen while a system picker is open.
internal val MediaExerciseSaver = Saver<Exercise?, String>(
    save = { exercise -> exercise?.let { WorkoutSnapshot(exercises = listOf(it)).toJson() } },
    restore = { WorkoutSnapshot.fromJson(it).exercises.singleOrNull() }
)

internal val MediaRecordSaver = Saver<Record?, String>(
    save = { record -> record?.let { WorkoutSnapshot(records = listOf(it)).toJson() } },
    restore = { WorkoutSnapshot.fromJson(it).records.singleOrNull() }
)

internal val MediaPersonalRecordSaver = Saver<Triple<Exercise, Record?, Int>?, String>(
    save = { selected -> selected?.let { (exercise, record, count) ->
        JSONObject().put("workout", WorkoutSnapshot(listOf(exercise), listOfNotNull(record)).toJson())
            .put("count", count).toString()
    } },
    restore = {
        val json = JSONObject(it)
        val snapshot = WorkoutSnapshot.fromJson(json.getString("workout"))
        Triple(snapshot.exercises.single(), snapshot.records.singleOrNull(), json.getInt("count"))
    }
)
