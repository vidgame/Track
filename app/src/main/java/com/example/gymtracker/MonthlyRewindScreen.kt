package com.example.gymtracker

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

private val RewindInk = Color(0xFF0B0E14)
private val RewindWhite = Color(0xFFF6F4ED)
private val RewindMuted = Color(0xFFA3A8B5)
private val RewindAccents = listOf(Color(0xFFC3FF74), Color(0xFFB5A0FF), Color(0xFFFFC56E), Color(0xFF76D9FF), Color(0xFFFF96BF), Color(0xFFC3FF74))
private fun rewindNumber(value: Number): String = NumberFormat.getNumberInstance(uiLocale()).apply { maximumFractionDigits = 0 }.format(value)
private fun rewindDecimal(value: Number): String = NumberFormat.getNumberInstance(uiLocale()).apply { maximumFractionDigits = 1 }.format(value)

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
    var months by remember(archive) { mutableStateOf(emptyList<YearMonth>()) }
    var years by remember(archive) { mutableStateOf(emptyList<YearRewindData>()) }
    var restoring by remember(archive) { mutableStateOf(loadWorkouts != null) }
    LaunchedEffect(archive) {
        suspend fun reload() {
            val (savedMonths, savedYears) = withContext(Dispatchers.IO) { archive.months().filter { archive.read(it)?.hasActivity() == true } to archive.years() }
            months = savedMonths
            years = savedYears
        }
        reload()
        try {
            if (loadWorkouts != null) {
                restoreMissingRewinds(archive, months.toSet(), years, loadWorkouts)
                reload()
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { /* Les bilans archivés restent affichés ; nouvel essai à la prochaine ouverture. */ }
        finally { restoring = false }
    }
    var selectedYear by rememberSaveable(owner) { mutableStateOf<Int?>(null) }
    var selected by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var revision by remember(owner) { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    if (selected == null && selectedYear == null) Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxWidth().padding(20.dp).clip(RoundedCornerShape(28.dp)).background(RewindInk).padding(24.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Mes rewinds"), Modifier.weight(1f), color = RewindWhite, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                IconButton(onClick = onBack) { Icon(Icons.Rounded.Close, tr("Fermer mes rewinds"), tint = RewindWhite) }
            }
            Text(tr("Tes bilans, mois après mois."), color = RewindMuted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 20.dp))
            if (months.isEmpty() && years.isEmpty()) {
                Text(if (restoring) tr("Recherche de tes anciens rewinds…") else tr("Ton premier rewind apparaîtra ici après sa découverte."), color = RewindMuted, modifier = Modifier.padding(vertical = 20.dp))
            } else {
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(years, key = { _, year -> year.year }) { index, year -> YearRewindCard(year, featured = index == 0) { selectedYear = year.year } }
                    items(months) { month ->
                        Surface(onClick = { selected = month.toString() }, shape = RoundedCornerShape(18.dp), color = RewindWhite.copy(alpha = .06f)) {
                            Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = RewindAccents[0])
                                Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", uiLocale())).replaceFirstChar { it.titlecase(uiLocale()) }, Modifier.weight(1f).padding(start = 14.dp), color = RewindWhite, fontWeight = FontWeight.Bold)
                                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = RewindMuted)
                            }
                        }
                    }
                }
            }
        }
    }
    val summary = remember(selected, revision) { selected?.let { archive.read(YearMonth.parse(it)) } }
    summary?.let { data ->
        MonthlyRewindScreen(data, activityComplete = archive.isActivityComplete(data.month),
            onRecalculate = if (onRecalculate == null || busy) null else ({
                busy = true
                scope.launch {
                    try {
                        val updated = onRecalculate(data.month)
                        val complete = PedometerManager.activityCovers(data.month)
                        check(withContext(Dispatchers.IO) { archive.save(updated, complete) }) { tr("Enregistrement impossible.") }
                        revision++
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
    check(withContext(Dispatchers.IO) { archive.restore(restored, PedometerManager::activityCovers) })
}

@Composable
internal fun MonthlyRewindScreen(data: MonthlyRewindData, activityComplete: Boolean = true, onRecalculate: (() -> Unit)? = null, onClose: () -> Unit) {
    val pager = rememberPagerState(pageCount = { 6 })
    val scope = rememberCoroutineScope()
    var paused by rememberSaveable { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val progress = remember { Animatable(0f) }
    val page = pager.settledPage
    val accent = RewindAccents[page]
    LaunchedEffect(page) { progress.snapTo(0f) }
    LaunchedEffect(page, paused, holding, lifecycle, pager.isScrollInProgress) {
        if (!paused && !holding && lifecycle.isAtLeast(Lifecycle.State.RESUMED) && !pager.isScrollInProgress && page < 5) {
            progress.animateTo(1f, tween(((1f - progress.value) * 10000).toInt(), easing = LinearEasing))
            // Scrolling changes isScrollInProgress, which cancels this timer effect.
            // Keep the page transition in its own job so it can finish.
            scope.launch { pager.animateScrollToPage(page + 1) }
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(RewindInk).pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                holding = true
                try { waitForUpOrCancellation() } finally { holding = false }
            }
        }) {
            RewindAtmosphere(accent)
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    repeat(6) { index ->
                        Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(RewindWhite.copy(alpha = .16f))) {
                            val fill = when { index < page -> 1f; index == page -> if (page == 5) 1f else progress.value; else -> 0f }
                            Box(Modifier.fillMaxWidth(fill).fillMaxHeight().background(accent))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("TRACK", color = RewindWhite, fontSize = 14.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
                    Text(" / REWIND", color = accent, fontSize = 11.sp, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = { paused = !paused }) {
                        Icon(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (paused) tr("Reprendre le défilement") else tr("Mettre en pause"), tint = RewindWhite)
                    }
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, tr("Fermer le rewind"), tint = RewindWhite) }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (activityComplete) tr("Activité de cet appareil") else tr("Activité de cet appareil · données partielles"),
                        color = RewindMuted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    onRecalculate?.let { action -> TextButton(onClick = action) { Text(tr("Recalculer"), color = accent, fontSize = 11.sp) } }
                }
                HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { index ->
                    RewindPage(data, index, pager.settledPage == index)
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (page > 0) {
                        OutlinedIconButton(onClick = { scope.launch { pager.animateScrollToPage(page - 1) } }, border = androidx.compose.foundation.BorderStroke(1.dp, RewindWhite.copy(alpha = .25f))) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Page précédente"), tint = RewindWhite)
                        }
                    }
                    Button(
                        onClick = { if (page == 5) onClose() else scope.launch { pager.animateScrollToPage(page + 1) } },
                        modifier = Modifier.weight(1f).heightIn(min = 54.dp), shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = RewindInk)
                    ) {
                        Text(if (page == 5) tr("C’est parti pour la suite") else if (page == 0) tr("Voir mon mois") else tr("La suite"), fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(12.dp))
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp))
                    }
                    Text("${page + 1} / 6", color = RewindMuted, fontSize = 10.sp, maxLines = 1, modifier = Modifier.width(34.dp))
                }
            }
        }
    }
}

@Composable
private fun RewindAtmosphere(accent: Color) {
    val transition = rememberInfiniteTransition(label = "rewind atmosphere")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Reverse), label = "glow")
    Canvas(Modifier.fillMaxSize()) {
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = .14f), Color.Transparent), center = Offset(size.width * (.8f - phase * .25f), size.height * .3f), radius = size.width * .85f), radius = size.width * 1.5f)
        for (i in 0..45) {
            val x = ((i * 73 % 101) / 100f) * size.width
            val y = ((i * 47 % 103) / 102f) * size.height
            drawCircle(RewindWhite.copy(alpha = .12f), if (i % 7 == 0) 2f else 1f, Offset(x, y))
        }
    }
}

@Composable
private fun RewindPage(data: MonthlyRewindData, page: Int, active: Boolean) {
    val accent = RewindAccents[page]
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) { reveal.snapTo(0f); reveal.animateTo(1f, tween(850, easing = FastOutSlowInEasing)) }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp).padding(top = 20.dp, bottom = 16.dp)
            .graphicsLayer { alpha = reveal.value; translationY = (1f - reveal.value) * 35f },
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        val monthName = data.month.format(DateTimeFormatter.ofPattern("MMMM yyyy", uiLocale()))
        Text(when (page) { 0 -> monthName.uppercase(uiLocale()); 1 -> tr("01 / LA RÉGULARITÉ"); 2 -> tr("02 / LES RECORDS"); 3 -> tr("03 / LE TRAVAIL ACCOMPLI"); 4 -> tr("04 / AU QUOTIDIEN"); else -> tr("05 / TON EMPREINTE") }, color = accent, fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
        when (page) {
            0 -> {
                RewindTitle(tr("Un mois.\nTa progression."))
                Box(Modifier.fillMaxWidth().height(255.dp), contentAlignment = Alignment.Center) {
                    OrbitGraphic(accent, reveal.value)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("RE", color = RewindWhite, fontSize = 70.sp, fontWeight = FontWeight.Black, letterSpacing = (-5).sp, lineHeight = 68.sp)
                        Text("WIND", color = accent, fontSize = 70.sp, fontWeight = FontWeight.Black, letterSpacing = (-5).sp, lineHeight = 68.sp)
                    }
                }
                Text(tr("Chaque série compte.\nVoici ce que tu as construit."), color = RewindWhite, fontSize = 19.sp, lineHeight = 27.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RewindPill(trPlural(data.trainingDays.size, "%s jour d’entraînement", "%s jours d’entraînement"), accent)
                    RewindPill("${data.records.size} PR", accent)
                }
                RewindNote(tr("Ton bilan mensuel"))
            }
            1 -> {
                RewindTitle(if (data.trainingDays.isEmpty()) tr("Tout commence\npar une séance.") else tr("Tu as répondu\nprésent."))
                RewindBigNumber(rewindNumber(data.trainingDays.size), trPlural(data.trainingDays.size, "jour d’entraînement", "jours d’entraînement"), accent)
                CalendarGraphic(data, accent)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RewindStat("${data.setCount}", trPlural(data.setCount, "série enregistrée", "séries enregistrées"), accent, Modifier.weight(1f))
                    RewindStat("${data.longestStreak}", trPlural(data.longestStreak, "jour consécutif max.", "jours consécutifs max."), accent, Modifier.weight(1f))
                }
                RewindNote(trPlural(data.previousTrainingDays, "Un jour coloré = au moins une série. %s jour d’entraînement le mois précédent.", "Un jour coloré = au moins une série. %s jours d’entraînement le mois précédent."))
            }
            2 -> {
                RewindTitle(if (data.records.isEmpty()) tr("Les bases\nde tes futurs PR.") else tr("Tes limites ont\nbougé."))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Box(Modifier.size(125.dp), contentAlignment = Alignment.Center) {
                        OrbitGraphic(accent, reveal.value)
                        Icon(Icons.Rounded.EmojiEvents, null, Modifier.size(64.dp), tint = accent)
                    }
                    Column(Modifier.weight(1f)) {
                        RewindBigNumber("${data.records.size}", trPlural(data.records.size, "exercice avec un nouveau PR", "exercices avec un nouveau PR"), accent)
                    }
                }
                if (data.records.isEmpty()) {
                    RewindNote(tr("Les PR comparent ta meilleure performance du mois (Epley) à tout ton historique précédent. Les premiers résultats posent ta référence."))
                } else {
                    data.records.take(3).forEach { pr ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(accent.copy(alpha = .09f)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(pr.exercise.name, color = RewindWhite, fontWeight = FontWeight.Bold)
                                // Même libellé que l'historique : « PDC 82,5 kg − 10 kg » pour une série assistée (et non « + -10 kg »).
                                Text(if (pr.exercise.isBodyweight) "${formatWeightDisplay(pr.exercise, pr.record)} × ${pr.record.reps}" else tr("%s kg × %s reps", rewindDecimal(pr.record.weight), pr.record.reps), color = RewindMuted, fontSize = 12.sp)
                            }
                            Text(pr.gainPercent?.let { "+${String.format(uiLocale(), "%.1f", it)} %" } ?: "PR", color = accent, fontWeight = FontWeight.Black, fontSize = 21.sp)
                        }
                    }
                    RewindNote(if (data.records.size == 1) tr("Progression de la performance · la plus forte hausse.") else tr("Progression de la performance · les %s plus fortes hausses%s.", minOf(3, data.records.size), if (data.records.size > 3) tr(" sur %s exercices", data.records.size) else ""))
                }
            }
            3 -> {
                RewindTitle(tr("Du travail.\nDu concret."))
                RewindBigNumber(rewindDecimal(data.volumeKg / 1000), tr("tonnes de volume cumulé"), accent)
                VolumeGraphic(data, accent, reveal.value)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RewindStat(rewindNumber(data.reps), trPlural(data.reps, "répétition", "répétitions"), accent, Modifier.weight(1f))
                    RewindStat("${data.exerciseCount}", trPlural(data.exerciseCount, "exercice pratiqué", "exercices pratiqués"), accent, Modifier.weight(1f))
                }
                if (data.previousVolumeKg > 0) {
                    val change = (data.volumeKg / data.previousVolumeKg - 1) * 100
                    RewindPill(tr("%s%s %% de volume vs mois précédent", if (change >= 0) "+" else "", rewindNumber(change)), accent)
                }
                RewindNote(tr("Volume = charge × répétitions, poids du corps inclus s’il est renseigné. Comparaison avec le mois précédent."))
            }
            4 -> {
                RewindTitle(tr("Le mouvement\ncontinue."))
                RewindBigNumber(data.averageSteps?.let(::rewindNumber) ?: "—", tr("pas par jour en moyenne"), accent)
                StepsGraphic(data, accent, reveal.value)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RewindStat(data.averageCalories?.let(::rewindNumber) ?: "—", tr("kcal actives / jour"), accent, Modifier.weight(1f))
                    RewindStat("${data.stepDays}", trPlural(data.stepDays, "jour de pas renseigné", "jours de pas renseignés"), accent, Modifier.weight(1f))
                }
                RewindNote(if (data.stepDays == 0 && data.calorieDays == 0) tr("Pas de données d’activité pour ce mois. Connecte Santé Connect depuis le podomètre pour enrichir ton prochain rewind.") else tr("Moyennes sur les jours avec une valeur positive : %s pour les pas, %s pour les calories. Calories actives issues de Santé Connect, en kcal, hors dépense de repos. Les calories totales et les anciennes valeurs de type inconnu sont exclues.", data.stepDays, data.calorieDays))
            }
            else -> {
                RewindTitle(tr("C’est ton mois.\nSois-en fier."))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RewindStat("${data.trainingDays.size}", trPlural(data.trainingDays.size, "jour actif en salle", "jours actifs en salle"), accent, Modifier.weight(1f))
                    RewindStat("${data.records.size}", trPlural(data.records.size, "nouveau PR", "nouveaux PR"), accent, Modifier.weight(1f))
                }
                Text(tr("TA RÉPARTITION"), color = RewindMuted, fontSize = 10.sp, letterSpacing = 2.sp)
                if (data.categories.isEmpty()) {
                    RewindNote(tr("Ton premier entraînement donnera ses couleurs à ce graphique."))
                } else {
                    CategoryGraphic(data, accent)
                }
                Text(if (data.setCount == 0) tr("La prochaine page\ns’écrit à la salle.") else tr("La suite s’écrit\nune série à la fois."), color = accent, fontSize = 28.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold)
                RewindNote("TRACK REWIND · ${monthName.uppercase(uiLocale())}")
            }
        }
    }
}

@Composable
private fun RewindTitle(text: String) { Text(text, color = RewindWhite, fontSize = 36.sp, lineHeight = 39.sp, letterSpacing = (-1.5).sp, fontWeight = FontWeight.Black) }

@Composable
private fun RewindBigNumber(value: String, label: String, accent: Color) {
    Column {
        Text(value, color = accent, fontSize = 64.sp, lineHeight = 70.sp, fontWeight = FontWeight.Black, letterSpacing = (-3).sp)
        Text(label, color = RewindWhite, fontSize = 16.sp)
    }
}

@Composable
private fun RewindNote(text: String) { Text(text, color = RewindMuted, fontSize = 12.sp, lineHeight = 18.sp) }

@Composable
private fun RewindPill(text: String, accent: Color) {
    Text(text, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(CircleShape).background(accent.copy(alpha = .1f)).padding(horizontal = 12.dp, vertical = 9.dp))
}

@Composable
private fun RewindStat(value: String, label: String, accent: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(RewindWhite.copy(alpha = .05f)).border(1.dp, RewindWhite.copy(alpha = .09f), RoundedCornerShape(20.dp)).padding(16.dp)) {
        Text(value, color = accent, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(label, color = RewindMuted, fontSize = 11.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun OrbitGraphic(accent: Color, reveal: Float) {
    val transition = rememberInfiniteTransition(label = "orbit")
    val rotation by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(30000, easing = LinearEasing)), label = "rotation")
    Canvas(Modifier.fillMaxSize()) {
        val radius = size.minDimension * .45f * (.8f + reveal * .2f)
        drawCircle(accent.copy(alpha = .06f), radius, center)
        drawCircle(accent.copy(alpha = .3f), radius, center, style = Stroke(1.dp.toPx()))
        drawCircle(accent.copy(alpha = .14f), radius * .77f, center, style = Stroke(1.dp.toPx()))
        repeat(36) { index ->
            val angle = Math.toRadians(index * 10.0 + rotation)
            val point = center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius
            drawCircle(accent.copy(alpha = if (index % 3 == 0) .8f else .25f), if (index % 3 == 0) 3.dp.toPx() else 1.dp.toPx(), point)
        }
        val angle = Math.toRadians(-rotation * 2.0)
        drawCircle(RewindWhite, 6.dp.toPx(), center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius)
    }
}

@Composable
private fun CalendarGraphic(data: MonthlyRewindData, accent: Color) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(accent.copy(alpha = .06f)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth()) { listOf("L", "M", "M", "J", "V", "S", "D").forEach { Text(it, color = RewindMuted, fontSize = 10.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
        val offset = data.month.atDay(1).dayOfWeek.value - 1
        repeat((offset + data.month.lengthOfMonth() + 6) / 7) { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                repeat(7) { weekday ->
                    val day = week * 7 + weekday - offset + 1
                    val exists = day in 1..data.month.lengthOfMonth()
                    val trained = day in data.trainingDays
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(7.dp)).background(if (trained) accent else if (exists) RewindWhite.copy(alpha = .06f) else Color.Transparent), contentAlignment = Alignment.Center) {
                        if (exists) Text("$day", color = if (trained) RewindInk else RewindMuted.copy(alpha = if (data.month.atDay(day) > data.through) .3f else 1f), fontSize = 11.sp, fontWeight = if (trained) FontWeight.Black else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

@Composable
private fun VolumeGraphic(data: MonthlyRewindData, accent: Color, reveal: Float) {
    val max = maxOf(data.previousVolumeKg, data.volumeKg, 1.0)
    Row(Modifier.fillMaxWidth().height(175.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Bottom) {
        listOf(data.previousVolumeKg to tr("MOIS PRÉCÉDENT"), data.volumeKg to tr("CE BILAN")).forEachIndexed { index, (volume, label) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Text("${rewindNumber(volume)} kg", color = if (index == 1) accent else RewindMuted, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height((110f * (volume / max).toFloat() * reveal + 3f).dp).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(Brush.verticalGradient(listOf(if (index == 1) accent else Color(0xFF525C70), if (index == 1) accent.copy(alpha = .2f) else Color(0xFF252C39)))))
                Text(label, color = RewindMuted, fontSize = 9.sp, modifier = Modifier.padding(top = 10.dp))
            }
        }
    }
}

@Composable
private fun StepsGraphic(data: MonthlyRewindData, accent: Color, reveal: Float) {
    Column {
        Canvas(Modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = trPlural(data.stepDays, "Pas quotidiens du mois. %s jour renseigné.", "Pas quotidiens du mois. %s jours renseignés.") }) {
            val max = (data.dailySteps.filterNotNull().maxOrNull() ?: 1).coerceAtLeast(1)
            val slot = size.width / data.dailySteps.size
            repeat(4) { row ->
                val y = size.height * row / 3
                drawLine(RewindWhite.copy(alpha = .07f), Offset(0f, y), Offset(size.width, y))
            }
            data.dailySteps.forEachIndexed { index, steps ->
                val height = if (steps == null) 3.dp.toPx() else (steps.toFloat() / max * (size.height - 8.dp.toPx()) * reveal).coerceAtLeast(3.dp.toPx())
                drawRoundRect(if (steps == null) RewindWhite.copy(alpha = .13f) else accent.copy(alpha = .4f + .6f * steps / max), Offset(index * slot + 1.dp.toPx(), size.height - height), Size((slot - 3.dp.toPx()).coerceAtLeast(1f), height), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("01", color = RewindMuted, fontSize = 10.sp)
            Text("${data.month.lengthOfMonth()} ${data.month.format(DateTimeFormatter.ofPattern("MMM", uiLocale()))}", color = RewindMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun CategoryGraphic(data: MonthlyRewindData, accent: Color) {
    val colors = listOf(accent, Color(0xFFB5A0FF), Color(0xFF76D9FF), Color(0xFFFF96BF), Color(0xFFFFC56E))
    Row(Modifier.fillMaxWidth().height(28.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        data.categories.forEachIndexed { index, item -> Box(Modifier.weight(item.second.toFloat()).fillMaxHeight().background(colors[index % colors.size])) }
    }
    data.categories.forEachIndexed { index, (name, count) ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(colors[index % colors.size]))
            Text(categoryLabel(name), color = RewindWhite, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 10.dp))
            Text("${rewindNumber(count.toDouble() / data.setCount * 100)} %", color = RewindMuted, fontSize = 13.sp)
        }
    }
}
