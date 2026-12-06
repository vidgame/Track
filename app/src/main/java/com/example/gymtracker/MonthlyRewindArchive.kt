package com.example.gymtracker

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth

internal class MonthlyRewindArchive(private val prefs: SharedPreferences, private val owner: String) {
    private val prefix = "$owner|"
    fun firstObserved(today: LocalDate = LocalDate.now()): LocalDate {
        val key = "firstObserved|$owner"
        val saved = prefs.getString(key, null)?.let { runCatchingCancellable { LocalDate.parse(it) }.getOrNull() }
        if (saved != null) return saved
        check(prefs.edit().putString(key, today.toString()).commit())
        return today
    }
    fun pendingLaunch(): YearMonth? = prefs.getString("pendingLaunch|$owner", null)?.let {
        runCatchingCancellable { YearMonth.parse(it) }.getOrNull()?.takeIf { month -> read(month)?.isEligible(firstObserved()) == true }
    }
    fun acknowledgeLaunch() { prefs.edit().remove("pendingLaunch|$owner").commit() }
    fun months(): List<YearMonth> = prefs.all.keys.asSequence().filter { it.startsWith(prefix) }
        .mapNotNull { runCatchingCancellable { YearMonth.parse(it.removePrefix(prefix)) }.getOrNull() }
        .filter { read(it) != null }.sortedDescending().toList()
    fun read(month: YearMonth): MonthlyRewindData? = prefs.getString(prefix + month, null)?.let {
        runCatchingCancellable { rewindFromJson(JSONObject(it)) }.getOrNull()
    }
    fun isActivityComplete(month: YearMonth): Boolean = prefs.getString(prefix + month, null)?.let {
        runCatchingCancellable { JSONObject(it).optBoolean("activityComplete", false) }.getOrDefault(false)
    } ?: false
    fun revisions(month: YearMonth): List<String> = prefs.all.filterKeys { it.startsWith("revision|$prefix$month|") }.values.filterIsInstance<String>()
    fun save(data: MonthlyRewindData, activityComplete: Boolean = false, pendingLaunch: Boolean = false): Boolean {
        val key = prefix + data.month
        val editor = prefs.edit()
        if (pendingLaunch && data.isEligible(firstObserved())) editor.putString("pendingLaunch|$owner", data.month.toString())
        // Keep the first published version of the month once, not one copy per recalculation:
        // SharedPreferences is loaded entirely in memory and rewritten on every commit.
        val hasRevision = prefs.all.keys.any { it.startsWith("revision|$key|") }
        prefs.getString(key, null)?.takeIf { !hasRevision }?.let { previous ->
            editor.putString("revision|$key|${java.util.UUID.randomUUID()}", previous)
        }
        return editor.putString(key, rewindToJson(data).put("activityComplete", activityComplete).toString()).commit()
    }
}

internal fun rewindToJson(d: MonthlyRewindData) = JSONObject().apply {
    put("month", d.month.toString()); put("through", d.through.toString())
    put("days", JSONArray(d.trainingDays.toList())); put("sets", d.setCount); put("reps", d.reps)
    put("volume", d.volumeKg); put("previousVolume", d.previousVolumeKg); put("previousDays", d.previousTrainingDays)
    put("exerciseCount", d.exerciseCount); put("streak", d.longestStreak)
    put("categories", JSONArray().apply { d.categories.forEach { (name, count) -> put(JSONObject().put("name", name).put("count", count)) } })
    put("records", JSONArray().apply { d.records.forEach { pr -> put(JSONObject().apply {
        put("id", pr.exercise.id); put("name", pr.exercise.name); put("category", pr.exercise.category); put("bodyweight", pr.exercise.isBodyweight)
        put("recordId", pr.record.id); put("date", pr.record.date); put("weight", pr.record.weight.toDouble()); put("reps", pr.record.reps); put("bodyweightKg", pr.record.bodyweightKg.toDouble())
        put("gain", pr.gainPercent?.toDouble() ?: JSONObject.NULL)
    }) } })
    put("steps", JSONArray().apply { d.dailySteps.forEach { put(it ?: JSONObject.NULL) } })
    put("averageSteps", d.averageSteps ?: JSONObject.NULL); put("averageCalories", d.averageCalories ?: JSONObject.NULL)
    put("stepDays", d.stepDays); put("calorieDays", d.calorieDays)
    put("calorieKind", CalorieKind.ACTIVE.name)
    put("observedStepDays", JSONArray(d.observedStepDays.toList()))
}

internal fun rewindFromJson(o: JSONObject): MonthlyRewindData {
    fun ints(array: JSONArray) = (0 until array.length()).map { array.getInt(it) }
    val categories = o.getJSONArray("categories").let { a -> (0 until a.length()).map { a.getJSONObject(it).let { c -> c.getString("name") to c.getInt("count") } } }
    val records = o.getJSONArray("records").let { a -> (0 until a.length()).map { a.getJSONObject(it).let { p ->
        val ex = Exercise(p.getInt("id"), p.getString("name"), p.getString("category"), p.getBoolean("bodyweight"))
        val record = Record(p.getInt("recordId"), ex.id, p.getLong("date"), p.getDouble("weight").toFloat(), p.getInt("reps"), p.getDouble("bodyweightKg").toFloat())
        RewindRecord(ex, record, if (p.isNull("gain")) null else p.getDouble("gain").toFloat())
    } } }
    val steps = o.getJSONArray("steps").let { a -> (0 until a.length()).map { if (a.isNull(it)) null else a.getInt(it) } }
    return MonthlyRewindData(YearMonth.parse(o.getString("month")), LocalDate.parse(o.getString("through")), ints(o.getJSONArray("days")).toSet(),
        o.getInt("sets"), o.getLong("reps"), o.getDouble("volume"), o.getDouble("previousVolume"), o.getInt("previousDays"), o.getInt("exerciseCount"),
        categories, records, steps, if (o.isNull("averageSteps")) null else o.getInt("averageSteps"), if (o.optString("calorieKind") != CalorieKind.ACTIVE.name || o.isNull("averageCalories")) null else o.getInt("averageCalories"),
        o.getInt("stepDays"), if (o.optString("calorieKind") == CalorieKind.ACTIVE.name) o.getInt("calorieDays") else 0, o.getInt("streak"),
        o.optJSONArray("observedStepDays")?.let(::ints)?.toSet() ?: emptySet())
}
