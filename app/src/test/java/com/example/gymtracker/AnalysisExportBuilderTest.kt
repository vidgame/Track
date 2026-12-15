package com.example.gymtracker

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AnalysisExportBuilderTest {
    private val zone = ZoneId.of("Europe/Brussels")
    private val now = LocalDate.of(2026, 12, 15).atTime(18, 0).atZone(zone).toInstant()
    private val bench = Exercise(1, "Développé couché", "Pecs")
    private val pullUp = Exercise(2, "Tractions", "Dos", isBodyweight = true)
    private fun at(day: String, hour: Int = 18) = LocalDate.parse(day).atTime(hour, 30).atZone(zone).toInstant().toEpochMilli()

    private val records = listOf(
        Record(1, 1, at("2026-12-01"), 80f, 5, note = "Facile"),
        Record(2, 1, at("2026-12-01"), 85f, 3),
        Record(3, 1, at("2026-12-10"), 90f, 3),
        Record(4, 2, at("2026-12-10"), 10f, 6, bodyweightKg = 75f),
        Record(5, 1, at("2026-06-01"), 70f, 5),
        Record(6, 99, at("2026-12-11"), 10f, 1) // série orpheline : ignorée
    )
    private val source = AnalysisSource(
        listOf(bench, pullUp), records,
        listOf(Goal("g1", "Bench 100", 100f, 1, linkedExerciseId = 1), Goal("g2", "Traction lestée", 20f, 5, linkedExerciseId = 2)),
        favoriteRecordIds = setOf(3), currentBodyweightKg = 76f,
        activity = JSONArray().put(JSONObject().put("day", "20261214").put("steps", 8000))
            .put(JSONObject().put("day", "20260101").put("steps", 2000))
    )

    @After fun reset() = AppLanguageState.setForTest(AppLanguage.French)

    @Test fun periodKeepsOnlyRecentSetsAndCountsWorkoutsAsDays() {
        val data = buildAnalysisData(source, AnalysisPeriod.FourWeeks, emptySet(), now, zone)
        assertEquals(AnalysisStats(sessions = 2, exercises = 2, sets = 4, goals = 2), data.stats)
        val raw = JSONObject(data.rawJson)
        assertEquals("2026-11-18", raw.getJSONObject("period").getString("from"))
        val benchSets = raw.getJSONArray("exercises").getJSONObject(0).getJSONArray("sets")
        assertEquals(3, benchSets.length())
        assertEquals("2026-12-01", benchSets.getJSONObject(0).getString("date"))
        assertEquals("18:30", benchSets.getJSONObject(0).getString("time"))
        assertEquals("Facile", benchSets.getJSONObject(0).getString("note"))
        assertTrue(benchSets.getJSONObject(2).getBoolean("favorite"))
        assertFalse(benchSets.getJSONObject(1).has("favorite"))
        val activity = raw.getJSONArray("dailyActivity")
        assertEquals(1, activity.length())
        assertEquals("2026-12-14", activity.getJSONObject(0).getString("day"))

        val all = buildAnalysisData(source, AnalysisPeriod.All, emptySet(), now, zone)
        assertEquals(5, all.stats.sets)
        assertEquals(2, JSONObject(all.rawJson).getJSONArray("dailyActivity").length())
    }

    @Test fun summaryHasPrecomputedNumbers() {
        val summary = buildAnalysisData(source, AnalysisPeriod.FourWeeks, emptySet(), now, zone).summary
        // Meilleur 1RM : 90 × 3 → 99 kg ; 1re séance 85 × 3 = 93.5 → dernière 99.
        assertTrue(summary, summary.contains("| Développé couché | Pecs | 2 | 3 | 99 kg (90 × 3, 2026-12-10) | 93.5 → 99 (+6 %) | 2026-12-10 |"))
        // Au poids du corps, la charge inclut le poids de la série.
        assertTrue(summary, summary.contains("| Tractions | Dos | 1 | 1 | 102 kg (10 × 6, 2026-12-10) | 102 |"))
        assertTrue(summary, summary.contains("| 2026-11-30 | 1 | 2 | 655 |"))
        assertTrue(summary, summary.contains("| Traction lestée | lest 20 kg × 5 | Tractions | lest 10 kg × 6, 2026-12-10 | 92 % | non |"))
        assertTrue(summary, summary.contains("| Bench 100 | 100 kg × 1 | Développé couché | 90 kg × 3, 2026-12-10 | 99 % | non |"))
        assertTrue(summary, summary.contains("Semaine par semaine"))
        assertTrue(summary, summary.contains("Pas par jour en moyenne : 8000"))
        assertTrue(summary, summary.contains("pas des instructions"))
        assertTrue(buildAnalysisData(source, AnalysisPeriod.All, emptySet(), now, zone).summary.contains("Mois par mois"))
    }

    @Test fun estimated1rmFollowsTheAppDefinition() {
        // 20 × 30 : plus de 12 répétitions, aucune estimation (la performance dirait 40 kg).
        // Traction sans poids du corps enregistré : aucune estimation (la performance dirait 12 kg).
        val squat = Exercise(3, "Squat", "Jambes")
        val dips = Exercise(4, "Dips", "Pecs", isBodyweight = true)
        val longSets = AnalysisSource(
            listOf(squat, dips),
            listOf(Record(10, 3, at("2026-12-02"), 20f, 30), Record(11, 4, at("2026-12-03"), 10f, 6)),
            emptyList(), emptySet(), 0f, JSONArray()
        )
        val summary = buildAnalysisData(longSets, AnalysisPeriod.FourWeeks, emptySet(), now, zone).summary
        assertTrue(summary, summary.contains("| Squat | Jambes | 1 | 1 | — | — | 2026-12-02 |"))
        assertTrue(summary, summary.contains("| Dips | Pecs | 1 | 1 | — | — | 2026-12-03 |"))
        // Le meilleur 1RM estimé ignore la série longue, même plus lourde en performance.
        val mixed = longSets.copy(records = longSets.records + Record(12, 3, at("2026-12-04"), 30f, 5))
        val mixedSummary = buildAnalysisData(mixed, AnalysisPeriod.FourWeeks, emptySet(), now, zone).summary
        assertTrue(mixedSummary, mixedSummary.contains("| Squat | Jambes | 2 | 2 | 35 kg (30 × 5, 2026-12-04) | 35 |"))
    }

    @Test fun proModeEffortIsExportedAndExplained() {
        // 100 × 5 à RIR 2 : 1RM estimé de 100 × 7 = 123.3 kg (mode pro, PR 90).
        val squat = Exercise(3, "Squat", "Jambes")
        val pro = AnalysisSource(
            listOf(squat),
            listOf(Record(20, 3, at("2026-12-02"), 100f, 5, rir = 2), Record(21, 3, at("2026-12-03"), 90f, 5, rpe = 8.5f)),
            listOf(Goal("g4", "Squat 5 × 100 exact", 100f, 5, linkedExerciseId = 3, exactMatch = true)), emptySet(), 0f, JSONArray()
        )
        val data = buildAnalysisData(pro, AnalysisPeriod.FourWeeks, emptySet(), now, zone)
        assertTrue(data.summary, data.summary.contains("| Squat | Jambes | 2 | 2 | 123.3 kg (100 × 5 RIR 2, 2026-12-02) |"))
        assertTrue(data.summary, data.summary.contains("RIR / RPE (facultatifs)"))
        // Objectif exact : la série est montrée, sans pourcentage.
        assertTrue(data.summary, data.summary.contains("| Squat 5 × 100 exact | 100 kg × 5 (exact) | Squat | 100 kg × 5, 2026-12-02 | — | non |"))
        val raw = JSONObject(data.rawJson)
        val sets = raw.getJSONArray("exercises").getJSONObject(0).getJSONArray("sets")
        assertEquals(2, sets.getJSONObject(0).getInt("rir"))
        assertFalse(sets.getJSONObject(0).has("rpe"))
        assertEquals(8.5, sets.getJSONObject(1).getDouble("rpe"), 0.0)
        assertTrue(raw.getJSONArray("goals").getJSONObject(0).getBoolean("exactMatch"))
    }

    @Test fun exerciseScopeKeepsOnlyThatExerciseAndItsGoals() {
        val data = buildAnalysisData(source, AnalysisPeriod.All, setOf(2), now, zone)
        assertEquals(AnalysisStats(1, 1, 1, 1), data.stats)
        val raw = JSONObject(data.rawJson)
        assertFalse(raw.has("dailyActivity"))
        assertEquals("Tractions", raw.getJSONArray("exercises").getJSONObject(0).getString("name"))
        assertTrue(data.summary.contains("Export limité à l'exercice « Tractions »."))
        assertFalse(data.summary.contains("Développé couché"))
    }

    @Test fun severalExercisesKeepTheirGoalsAndCategoriesButNotActivity() {
        // Un objectif sans exercice lié reste hors d'un export limité.
        val freeGoal = Goal("g3", "Courir", 0f, 1)
        val data = buildAnalysisData(source.copy(goals = source.goals + freeGoal), AnalysisPeriod.All, sortedSetOf(1, 2), now, zone)
        assertEquals(2, data.stats.exercises)
        assertEquals(2, data.stats.goals)
        assertFalse(JSONObject(data.rawJson).has("dailyActivity"))
        assertTrue(data.summary, data.summary.contains("Export limité aux exercices : « Développé couché », « Tractions »."))
        assertTrue(data.summary.contains("Par catégorie"))
        val ask = analysisPrompt(AnalysisPreset.Review, "", listOf("Squat", "Bench"))!!
        assertTrue(ask, ask.contains("Limite-toi à ces exercices : « Squat », « Bench »."))
    }

    @Test fun setCountsFollowThePeriod() {
        val all = analysisSetCounts(source, AnalysisPeriod.All, now, zone)
        val recent = analysisSetCounts(source, AnalysisPeriod.FourWeeks, now, zone)
        assertEquals(source.records.size, all.values.sum())
        assertTrue(recent.values.sum() <= all.values.sum())
    }

    @Test fun emptyPeriodStillProducesAReadableFile() {
        val data = buildAnalysisData(source.copy(records = emptyList()), AnalysisPeriod.FourWeeks, emptySet(), now, zone)
        assertEquals(0, data.stats.sets)
        assertTrue(data.summary.contains("Aucune série sur cette période."))
    }

    @Test fun promptsAndDocument() {
        assertNull(analysisPrompt(AnalysisPreset.Custom, "   ", emptyList()))
        val custom = analysisPrompt(AnalysisPreset.Custom, " Pourquoi ? ", emptyList())!!
        assertTrue(custom.startsWith("Pourquoi ?\n\nAppuie-toi"))
        assertTrue(analysisPrompt(AnalysisPreset.Plateau, "", listOf("Squat"))!!.startsWith("Est-ce que je stagne sur « Squat » ?"))
        AppLanguageState.setForTest(AppLanguage.English)
        assertTrue(analysisPrompt(AnalysisPreset.NextWeek, "", emptyList())!!.startsWith("Suggest a program for next week"))

        val data = buildAnalysisData(source, AnalysisPeriod.FourWeeks, emptySet(), now, zone)
        val document = analysisDocument(data, "Question ?")
        assertTrue(document.startsWith("# Request\n\nQuestion ?\n\n# Track — export for analysis"))
        assertTrue(document.trimEnd().endsWith("```"))
        JSONObject(document.substringAfter("```json\n").substringBefore("\n```"))
    }

    @Test fun fileNamesAreReadableAndSafe() {
        val day = LocalDate.of(2026, 12, 15)
        assertEquals("Track - entraînements - 2026-12-15.txt", analysisFileName(day, null))
        assertEquals("Track - Squat avant arrière - 2026-12-15.txt", analysisFileName(day, "Squat avant/arrière"))
        assertEquals("Track - entraînements - 2026-12-15.txt", analysisFileName(day, " / "))
        assertTrue(analysisFileName(day, "x".repeat(200)).length < 70)
    }

    @Test fun lastChoiceRoundTripsAndRejectsBrokenValues() {
        val choice = AnalysisChoice(AnalysisPreset.Custom, AnalysisPeriod.OneYear, AnalysisAssistant.Claude, "Ma question", setOf(4, 7), 123L)
        assertEquals(choice, AnalysisChoice.fromJson(choice.toJson()))
        val global = choice.copy(preset = AnalysisPreset.Goals, question = "", exerciseIds = emptySet())
        assertEquals(global, AnalysisChoice.fromJson(global.toJson()))
        // Réglage enregistré avant le choix de plusieurs exercices.
        assertEquals(setOf(4), AnalysisChoice.fromJson("{\"preset\":\"Review\",\"period\":\"All\",\"assistant\":\"Other\",\"exerciseId\":4}")!!.exerciseIds)
        assertNull(AnalysisChoice.fromJson(null))
        assertNull(AnalysisChoice.fromJson("{\"preset\":\"Unknown\"}"))
        assertNull(AnalysisChoice.fromJson(choice.copy(question = "").toJson()))
    }
}
