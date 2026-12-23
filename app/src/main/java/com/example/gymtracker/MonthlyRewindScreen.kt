package com.example.gymtracker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth

internal fun rewindNumber(value: Number): String = NumberFormat.getNumberInstance(uiLocale()).apply { maximumFractionDigits = 0 }.format(value)
internal fun rewindDecimal(value: Number): String = NumberFormat.getNumberInstance(uiLocale()).apply { maximumFractionDigits = 1 }.format(value)

internal data class MonthlyRewindLaunchState(
    val ready: Boolean, val summary: MonthlyRewindData?, val activityComplete: Boolean,
    val error: Boolean, val dismiss: () -> Unit
)

/** Prepare without opening a window; the app's startup queue grants the display slot. */
@Composable
internal fun rememberMonthlyRewindLaunch(vm: GymViewModel): MonthlyRewindLaunchState {
    val context = androidx.compose.ui.platform.LocalContext.current
    val owner = vm.mediaAccountOwner
    val archive = remember(context, owner) { MonthlyRewindArchive(context.getSharedPreferences("monthly_rewinds", android.content.Context.MODE_PRIVATE), owner) }
    // SharedPreferences reads and commits stay off the main thread and out of composition.
    val firstObserved by produceState<LocalDate?>(null, archive) {
        value = withContext(Dispatchers.IO) { archive.firstObserved() }
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    var activeMonth by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    var pendingChecked by remember(owner) { mutableStateOf(false) }
    var error by remember(owner) { mutableStateOf(false) }
    var checked by remember(owner) { mutableStateOf(false) }
    val activityReady = PedometerManager.initialHistoryLoadFinished.value
    LaunchedEffect(owner, firstObserved) {
        if (firstObserved == null || pendingChecked) return@LaunchedEffect
        if (activeMonth == null) activeMonth = withContext(Dispatchers.IO) { archive.pendingLaunch()?.toString() }
        pendingChecked = true
    }
    LaunchedEffect(owner, lifecycle, activityReady, firstObserved, pendingChecked) {
        val observedSince = firstObserved ?: return@LaunchedEffect
        if (!pendingChecked) return@LaunchedEffect
        if (activeMonth != null) checked = true
        if (activityReady && lifecycle.isAtLeast(Lifecycle.State.RESUMED) && activeMonth == null) {
            val nonEmptyMonths = withContext(Dispatchers.IO) { archive.months().filter { archive.read(it)?.hasActivity() == true }.toSet() }
            val month = pendingRewindMonth(LocalDate.now(), nonEmptyMonths)
            if (month != null) {
                try {
                val workouts = vm.rewindWorkouts(owner)
                val activity = PedometerManager.history.toList()
                val data = withContext(Dispatchers.Default) { buildMonthlyRewind(workouts.first, workouts.second, activity, month) }
                val complete = PedometerManager.activityCovers(month)
                if (data.isEligible(observedSince)) {
                    if (withContext(Dispatchers.IO) { archive.save(data, complete, pendingLaunch = true) }) activeMonth = month.toString() else error = true
                }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { error = true }
            }
            checked = true
        }
    }
    val loaded by produceState<Triple<String, MonthlyRewindData?, Boolean>?>(null, archive, activeMonth, firstObserved) {
        val month = activeMonth
        val since = firstObserved
        value = if (month == null || since == null) null else withContext(Dispatchers.IO) {
            val data = runCatchingCancellable { archive.read(YearMonth.parse(month)) }.getOrNull()?.takeIf { it.isEligible(since) }
            Triple(month, data, data?.let { archive.isActivityComplete(it.month) } ?: false)
        }
    }
    val current = loaded?.takeIf { it.first == activeMonth }
    val ready = checked && (activeMonth == null || current != null)
    return MonthlyRewindLaunchState(ready, current?.second, current?.third ?: false, error) {
        archive.acknowledgeLaunch()
        activeMonth = null
        error = false
    }
}

@Composable
internal fun MonthlyRewindLaunch(state: MonthlyRewindLaunchState) {
    if (state.error) {
        AlertDialog(onDismissRequest = state.dismiss, title = { Text(tr("Rewind indisponible")) }, text = { Text(tr("Impossible d’enregistrer ton bilan sur cet appareil. Il sera proposé à nouveau au prochain lancement.")) }, confirmButton = { TextButton(onClick = state.dismiss) { Text(tr("Compris")) } })
    } else state.summary?.takeIf { it.hasActivity() }?.let { MonthlyRewindScreen(it, activityComplete = state.activityComplete, onClose = state.dismiss) }
}

@Composable
internal fun MonthlyRewindLibrary(
    owner: String, onRecalculate: (suspend (YearMonth) -> MonthlyRewindData)? = null,
    loadWorkouts: (suspend () -> Pair<List<Exercise>, List<Record>>)? = null, onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val archive = remember(context, owner) { MonthlyRewindArchive(context.getSharedPreferences("monthly_rewinds", android.content.Context.MODE_PRIVATE), owner) }
    /** Bilans affichables, avec leur activité complète ou non. */
    var months by remember(archive) { mutableStateOf(emptyList<Pair<MonthlyRewindData, Boolean>>()) }
    var years by remember(archive) { mutableStateOf(emptyList<YearRewindData>()) }
    var restoring by remember(archive) { mutableStateOf(loadWorkouts != null) }
    LaunchedEffect(archive) {
        suspend fun reload() {
            val (savedMonths, savedYears) = withContext(Dispatchers.IO) { archive.months().mapNotNull { month -> archive.read(month)?.takeIf { it.hasActivity() }?.let { it to archive.isActivityComplete(month) } } to archive.years() }
            months = savedMonths
            years = savedYears
        }
        reload()
        try {
            if (loadWorkouts != null) {
                restoreMissingRewinds(archive, months.mapTo(HashSet()) { it.first.month }, years, loadWorkouts)
                reload()
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { /* Les bilans archivés restent affichés ; nouvel essai à la prochaine ouverture. */ }
        finally { restoring = false }
    }
    var selectedYear by rememberSaveable(owner) { mutableStateOf<Int?>(null) }
    var selected by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    if (selected == null && selectedYear == null) Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        RewindSystemBars(darkStatusIcons = false, darkNavigationIcons = false)
        Column(Modifier.fillMaxSize().background(DarkBg).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Mes rewinds"), Modifier.weight(1f).semantics { heading() }, color = TextWhite, fontSize = 34.sp, lineHeight = 40.sp, fontFamily = RewindDisplay)
                IconButton(onClick = onBack) { Icon(Icons.Rounded.Close, tr("Fermer mes rewinds"), tint = TextWhite) }
            }
            if (months.isEmpty() && years.isEmpty()) {
                Text(if (restoring) tr("Recherche de tes anciens rewinds…") else tr("Ton premier rewind apparaîtra ici après sa découverte."), color = TextWhite, fontSize = 16.sp, modifier = Modifier.padding(20.dp))
            } else LazyVerticalGrid(if (LocalConfiguration.current.screenWidthDp < 600) GridCells.Fixed(3) else GridCells.Adaptive(130.dp), Modifier.weight(1f).testTag("rewind-collection"), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                fun fullWidth(): LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                itemsIndexed(years, key = { _, year -> "year-${year.year}" }, span = { _, _ -> GridItemSpan(maxLineSpan) }) { index, year -> YearRewindCard(year, featured = index == 0) { selectedYear = year.year } }
                months.groupBy { it.first.month.year }.forEach { (year, posters) ->
                    item(key = "heading-$year", span = fullWidth()) {
                        Text("$year", color = TextWhite, fontSize = 23.sp, fontFamily = RewindDisplay, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
                    }
                    items(posters, key = { "${it.first.month}" }) { (data, _) -> MonthRewindTile(data) { selected = data.month.toString() } }
                }
            }
        }
    }
    months.firstOrNull { it.first.month.toString() == selected }?.let { (data, activityComplete) ->
        MonthlyRewindScreen(data, activityComplete = activityComplete,
            onRecalculate = if (onRecalculate == null || busy) null else ({
                busy = true
                scope.launch {
                    try {
                        val updated = onRecalculate(data.month)
                        val complete = PedometerManager.activityCovers(data.month)
                        check(withContext(Dispatchers.IO) { archive.save(updated, complete) }) { tr("Enregistrement impossible.") }
                        months = months.map { if (it.first.month == updated.month) updated to complete else it }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { error = tr("Recalcul impossible. Le bilan précédent est conservé.") }
                    finally { busy = false }
                }
            })) { selected = null }
    }
    years.firstOrNull { it.year == selectedYear }?.let { data ->
        YearRewindScreen(data, onRecalculate = if (loadWorkouts == null || busy) null else ({
            busy = true
            scope.launch {
                try {
                    val (exercises, records) = loadWorkouts()
                    val activity = PedometerManager.history.toList()
                    val updated = withContext(Dispatchers.Default) { buildYearRewind(exercises, records, activity, data.year) }
                    check(withContext(Dispatchers.IO) { archive.saveYear(updated) }) { tr("Enregistrement impossible.") }
                    years = years.map { if (it.year == updated.year) updated else it }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { error = tr("Recalcul impossible. Le bilan précédent est conservé.") }
                finally { busy = false }
            }
        })) { selectedYear = null }
    }
    error?.let { AlertDialog(onDismissRequest = { error = null }, title = { Text(tr("Rewind")) }, text = { Text(it) },
        confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } }) }
}

/** Recalcule sans notification les bilans perdus avec l'app, à partir des séries du compte. */
private suspend fun restoreMissingRewinds(
    archive: MonthlyRewindArchive, months: Set<YearMonth>, years: List<YearRewindData>,
    loadWorkouts: suspend () -> Pair<List<Exercise>, List<Record>>
) {
    // Les pas de l'appareil arrivent de Santé Connect après l'ouverture : les attendre un peu, sans bloquer.
    withTimeoutOrNull(5_000) { snapshotFlow { PedometerManager.initialHistoryLoadFinished.value }.first { it } }
    val (exercises, records) = loadWorkouts()
    val activity = PedometerManager.history.toList()
    val firstObserved = withContext(Dispatchers.IO) { archive.firstObserved() }
    val restored = withContext(Dispatchers.Default) { restorableRewinds(exercises, records, activity, months, years.associateBy { it.year }, firstObserved) }
    // Bilans recréés avant que Santé Connect ait rendu l'historique des pas : ils les reçoivent maintenant.
    val completed = withContext(Dispatchers.IO) { archive.months().filter(PedometerManager::activityCovers).mapNotNull { archive.read(it)?.withFoundActivity(activity) } }
    check(withContext(Dispatchers.IO) { archive.restore(restored.copy(months = restored.months + completed), PedometerManager::activityCovers) })
}
