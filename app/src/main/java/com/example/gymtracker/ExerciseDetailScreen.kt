package com.example.gymtracker

import android.graphics.drawable.Icon
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseDetailScreen(exercise: Exercise, viewModel: GymViewModel, onDismiss: () -> Unit) {
    var mediaRecord by rememberSaveable(stateSaver = MediaRecordSaver) { mutableStateOf<Record?>(null) }
    var recordToShare by remember { mutableStateOf<Record?>(null) }
    val records by remember(viewModel, exercise.id) { viewModel.getRecords(exercise.id) }.collectAsState(initial = emptyList())
    var showLogDialog by rememberSaveable { mutableStateOf(false) }; var showAnalysis by remember { mutableStateOf(false) }; var showEditDialog by rememberSaveable { mutableStateOf(false) }; var showDeleteConfirm by remember { mutableStateOf(false) }
    var recordToEdit by rememberSaveable(stateSaver = MediaRecordSaver) { mutableStateOf<Record?>(null) }; var recordToDelete by remember { mutableStateOf<Record?>(null) }; var showRecordOptions by remember { mutableStateOf<Record?>(null) }
    var chartMode by remember { mutableStateOf(ChartMode.PROGRESSION) }
    var selectedChartRange by remember(exercise.id) { mutableStateOf<ChartRange?>(null) }
    val chartRange = remember(records, selectedChartRange) { chartRangeForHistory(records, selectedChartRange) }
    var oneRmBasis by remember { mutableStateOf(OneRmBasis.MAX) }
    val historyDays = remember(records) { groupWorkoutHistoryByDay(records) }
    val performanceById = remember(records, exercise) { records.associate { it.id to calculatePerformance(exercise, it) } }
    val uniqueMaxes by remember(performanceById) { derivedStateOf { performanceById.values.distinct().sortedDescending() } }
    val firstMax = uniqueMaxes.getOrNull(0); val secondMax = uniqueMaxes.getOrNull(1); val thirdMax = uniqueMaxes.getOrNull(2)
    val oldestFirstId by remember(records, performanceById, firstMax) { derivedStateOf { records.filter { performanceById[it.id] == firstMax }.minByOrNull { it.date }?.id } }
    val chartRecords by remember(records, chartRange) {
        derivedStateOf {
            val start = getRangeStart(System.currentTimeMillis(), chartRange)
            if (start == Long.MIN_VALUE) records else records.filter { it.date >= start }
        }
    }
    val chartPoints by remember(chartRecords, performanceById) {
        derivedStateOf {
            chartRecords.groupBy { startOfDay(it.date) }
                .mapNotNull { (day, dayRecords) ->
                    val bestRecord = dayRecords.maxByOrNull { performanceById[it.id] ?: 0f } ?: return@mapNotNull null
                    val bestValue = performanceById[bestRecord.id] ?: 0f
                    ChartPoint(day, bestValue, bestRecord)
                }
                .sortedBy { it.date }
        }
    }
    val baseOneRm by remember(chartRecords, performanceById, oneRmBasis) {
        derivedStateOf {
            if (chartRecords.isEmpty()) null
            else {
                val record = when (oneRmBasis) {
                    OneRmBasis.MAX -> chartRecords.maxByOrNull { performanceById[it.id] ?: 0f }
                    OneRmBasis.RECENT -> chartRecords.maxByOrNull { it.date }
                }
                record?.let { performanceById[it.id] ?: 0f }
            }
        }
    }
    val repEstimates by remember(baseOneRm) {
        derivedStateOf {
            val base = baseOneRm ?: return@derivedStateOf emptyList()
            (1..20).map { reps -> RepPoint(reps, estimatedWeightForReps(base, reps)) }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            containerColor = DarkBg,
            topBar = { CenterAlignedTopAppBar(title = { Text(exercise.name, color = TextWhite, fontWeight = FontWeight.Bold) }, navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, tr("Fermer"), tint = TextWhite) } }, actions = { IconButton(onClick = { showAnalysis = true }) { Icon(Icons.Rounded.Insights, tr("Analyser avec une IA"), tint = NeonBlue) }; IconButton(onClick = { showEditDialog = true }) { Icon(Icons.Default.Edit, tr("Modifier l’exercice"), tint = NeonBlue) }; IconButton(onClick = { showDeleteConfirm = true }) { Icon(Icons.Rounded.Delete, tr("Supprimer l’exercice"), tint = NeonRed) } }, colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = DarkBg)) },
            floatingActionButton = { FloatingActionButton(onClick = { showLogDialog = true }, containerColor = NeonBlue, shape = RoundedCornerShape(16.dp)) { Icon(Icons.Default.Add, tr("Ajouter une série"), tint = Color.Black) } }
        ) { padding ->
            LazyColumn(modifier = Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(24.dp)) {
                item {
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(tr("Graphique"), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ChartModeChip(label = tr("Progression"), selected = chartMode == ChartMode.PROGRESSION) { chartMode = ChartMode.PROGRESSION }
                                ChartModeChip(label = tr("Rep Max"), selected = chartMode == ChartMode.REP_ESTIMATE) { chartMode = ChartMode.REP_ESTIMATE }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        if (chartMode == ChartMode.PROGRESSION) {
                            ChartRangeSelector(selected = chartRange, onSelect = { selectedChartRange = it })
                            Spacer(modifier = Modifier.height(12.dp))
                            if (chartPoints.isNotEmpty()) {
                                ChartComponentPro(points = chartPoints, onPointClick = { showRecordOptions = it })
                            } else {
                                EmptyWorkoutChart(hasHistory = records.isNotEmpty(), onShowAll = { selectedChartRange = ChartRange.ALL })
                            }
                        } else {
                            OneRmBasisSelector(selected = oneRmBasis, onSelect = { oneRmBasis = it })
                            Spacer(modifier = Modifier.height(8.dp))
                            if (repEstimates.isNotEmpty()) {
                                RepMaxChart(points = repEstimates)
                            } else {
                                EmptyWorkoutChart(hasHistory = records.isNotEmpty(), onShowAll = { selectedChartRange = ChartRange.ALL })
                            }
                        }
                        Spacer(modifier = Modifier.height(32.dp))
                        Text(tr("Historique"), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
                items(historyDays, key = { it.day }) { historyDay ->
                    val isMostRecent = historyDay.day == historyDays.first().day
                    fun medalFor(record: Record): Pair<String?, Color?> {
                        val recordPerf = performanceById[record.id] ?: 0f
                        return when {
                            recordPerf == firstMax && record.id == oldestFirstId -> Pair("PR 🏆", Gold)
                            recordPerf == firstMax -> Pair("🏆", Gold)
                            recordPerf == secondMax -> Pair("🥈", Silver)
                            recordPerf == thirdMax -> Pair("🥉", Bronze)
                            else -> Pair(null, null)
                        }
                    }
                    if (historyDay.records.size == 1) {
                        val record = historyDay.records.single()
                        val (medalText, medalColor) = medalFor(record)
                        LogItem(
                            record = record,
                            performance = performanceById[record.id] ?: 0f,
                            weightDisplay = formatWeightDisplay(exercise, record),
                            medalText = medalText,
                            medalColor = medalColor,
                            isFavorite = viewModel.favorites[record.id] ?: false,
                            isMostRecent = isMostRecent,
                            onClick = { showRecordOptions = record }
                        )
                    } else {
                        var expanded by rememberSaveable { mutableStateOf(false) }
                        val best = historyDay.records.maxByOrNull { performanceById[it.id] ?: 0f }!!
                        val (bestMedalText, bestMedalColor) = medalFor(best)
                        val accent = bestMedalColor ?: NeonBlue
                        val latestDate = historyDay.records.first().date
                        val dateLabel = remember(latestDate) {
                            getRelativeTime(latestDate)
                        }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.06f).compositeOver(CardBgElevated)),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.3f)),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .semantics { stateDescription = if (expanded) tr("Séries affichées") else tr("Séries masquées") }
                                    .clickable(role = Role.Button, onClickLabel = if (expanded) tr("Masquer les séries") else tr("Afficher les séries")) { expanded = !expanded }
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(dateLabel, color = if (isMostRecent) TextWhite else TextGray, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                        Text(
                                            trPlural(historyDay.records.size, "%s série", "%s séries"),
                                            color = accent,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                                .background(accent.copy(alpha = 0.12f))
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(tr("MEILLEURE SÉRIE"), color = TextGray, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Row(verticalAlignment = Alignment.Bottom) {
                                        Text(formatWeightDisplay(exercise, best), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                        Text(" x ${best.reps}", color = TextGray, fontSize = 16.sp)
                                        best.effortLabel()?.let {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(it, color = TextGray, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                        }
                                        if (bestMedalText != null && bestMedalColor != null) {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(bestMedalText, color = bestMedalColor, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = accent)
                            }
                            if (expanded) {
                                historyDay.records.forEach { record ->
                                    val (medalText, medalColor) = medalFor(record)
                                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = TextWhite.copy(alpha = 0.08f))
                                    HistorySetRow(
                                        record = record,
                                        performance = performanceById[record.id] ?: 0f,
                                        weightDisplay = formatWeightDisplay(exercise, record),
                                        medalText = medalText,
                                        medalColor = medalColor,
                                        isFavorite = viewModel.favorites[record.id] ?: false,
                                        onClick = { showRecordOptions = record }
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
    if (showAnalysis) TrackAnalysisDialog(viewModel, exercise, onBack = { showAnalysis = false })
    if (showLogDialog) PremiumLogDialog(exercise = exercise, existingRecord = recordToEdit, defaultBodyweightKg = viewModel.bodyweightKg.value, onDismiss = { showLogDialog = false; recordToEdit = null }, onSave = { r -> if(recordToEdit!=null) viewModel.updateRecord(r) else viewModel.addRecord(r); showLogDialog = false; recordToEdit = null })
    if (showEditDialog) EditExerciseDialog(currentName = exercise.name, currentCategory = exercise.category, currentIsBodyweight = exercise.isBodyweight, currentBodyweightKg = exercise.bodyweightKg, onDismiss = { showEditDialog = false }, onConfirm = { n, c, isBw, bw -> viewModel.editExercise(exercise, n, c, isBw, bw); showEditDialog = false; onDismiss() } )
    if (showDeleteConfirm) DeleteConfirmationDialog(tr("Supprimer l'exercice ?"), tr("Cette action effacera tout l'historique associé."), { viewModel.deleteExercise(exercise); showDeleteConfirm = false; onDismiss() }, { showDeleteConfirm = false })
    recordToDelete?.let { rec -> DeleteConfirmationDialog(tr("Supprimer ce record ?"), tr("Voulez-vous vraiment effacer cette performance ?"), { viewModel.deleteRecord(rec); recordToDelete = null }, { recordToDelete = null }) }
    showRecordOptions?.let { rec ->
        RecordActionDialog(
            record = rec,
            weightDisplay = formatWeightDisplay(exercise, rec),
            isFavorite = viewModel.favorites[rec.id] ?: false,
            onToggleFavorite = { viewModel.toggleFavorite(rec.id) },
            onEdit = { recordToEdit = rec; showLogDialog = true; showRecordOptions = null },
            onDelete = { recordToDelete = rec; showRecordOptions = null },
            onAddMedia = { mediaRecord = rec; showRecordOptions = null },
            onShare = { recordToShare = rec; showRecordOptions = null },
            onDismiss = { showRecordOptions = null }
        )
    }
    mediaRecord?.let { selected ->
        val current = records.firstOrNull { it.id == selected.id } ?: selected
        SetMediaLibraryDialog(viewModel.mediaAccountOwner, listOf(exercise), records, viewModel.favorites,
            viewModel::toggleFavorite, { mediaRecord = null }, target = current)
    }
    recordToShare?.let { rec ->
        LiftShareDialog(exercise, rec, isPersonalRecord = performanceById[rec.id] == firstMax,
            onDismiss = { recordToShare = null })
    }
}

@Composable
private fun HistorySetRow(
    record: Record,
    performance: Float,
    weightDisplay: String,
    medalText: String?,
    medalColor: Color?,
    isFavorite: Boolean,
    onClick: () -> Unit
) {
    val time = remember(record.date) { SimpleDateFormat("HH:mm", uiLocale()).format(Date(record.date)) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(time, color = TextGray, fontSize = 12.sp)
                if (record.note != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(Icons.Default.StickyNote2, contentDescription = tr("Note"), tint = TextGray, modifier = Modifier.size(12.dp))
                }
                if (isFavorite) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(Icons.Default.Favorite, contentDescription = tr("Favori"), tint = NeonRed, modifier = Modifier.size(12.dp))
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$weightDisplay x ${record.reps}", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f, fill = false))
                record.effortLabel()?.let {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(it, color = TextGray, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                if (medalText != null && medalColor != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(medalText, color = medalColor, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
            Text(tr("Performance : %s kg", formatPerformance(performance)), color = NeonBlue, fontSize = 12.sp)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextGray, modifier = Modifier.size(20.dp))
    }
}

private data class ChartPoint(val date: Long, val value: Float, val record: Record)
private data class RepPoint(val reps: Int, val weight: Float)

private enum class ChartMode { PROGRESSION, REP_ESTIMATE }
private enum class OneRmBasis { MAX, RECENT }
@Composable
private fun ChartModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
        shape = RoundedCornerShape(12.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = NeonBlue.copy(alpha = 0.14f),
            selectedLabelColor = NeonBlue,
            containerColor = CardBg,
            labelColor = TextGray
        ),
        border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selected,
            borderColor = TextWhite.copy(alpha = 0.06f), selectedBorderColor = NeonBlue.copy(alpha = 0.35f))
    )
}

@Composable
private fun EmptyWorkoutChart(hasHistory: Boolean, onShowAll: () -> Unit) {
    Box(
        Modifier.height(220.dp).fillMaxWidth().background(CardBg, RoundedCornerShape(22.dp))
            .border(1.dp, TextWhite.copy(alpha = 0.07f), RoundedCornerShape(22.dp)).padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (hasHistory) tr("Aucune série sur cette période") else tr("Aucune série enregistrée"), color = TextGray)
            if (hasHistory) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onShowAll) { Text(tr("Voir tout l'historique"), color = NeonBlue) }
            }
        }
    }
}

@Composable
private fun ChartRangeSelector(selected: ChartRange, onSelect: (ChartRange) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(selected) {
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == selected.ordinal }
        if (item == null || item.offset + item.size > state.layoutInfo.viewportEndOffset) {
            state.animateScrollToItem((selected.ordinal - 3).coerceAtLeast(0))
        }
    }
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ChartRange.values()) { range ->
            FilterChip(
                selected = range == selected,
                onClick = { onSelect(range) },
                label = { Text(range.label, fontSize = 12.sp, fontWeight = if (range == selected) FontWeight.SemiBold else FontWeight.Normal) },
                shape = RoundedCornerShape(12.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = NeonBlue.copy(alpha = 0.13f),
                    selectedLabelColor = NeonBlue,
                    containerColor = Color.Transparent,
                    labelColor = TextGray
                ),
                border = FilterChipDefaults.filterChipBorder(enabled = true, selected = range == selected,
                    borderColor = TextWhite.copy(alpha = 0.06f), selectedBorderColor = NeonBlue.copy(alpha = 0.3f))
            )
        }
    }
}

@Composable
private fun OneRmBasisSelector(selected: OneRmBasis, onSelect: (OneRmBasis) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = selected == OneRmBasis.MAX,
            onClick = { onSelect(OneRmBasis.MAX) },
            label = { Text("PR", fontSize = 12.sp) },
            shape = RoundedCornerShape(12.dp),
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = NeonGreen.copy(alpha = 0.14f),
                selectedLabelColor = NeonGreen,
                containerColor = CardBg,
                labelColor = TextGray
            ),
            border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selected == OneRmBasis.MAX,
                borderColor = Color.Transparent, selectedBorderColor = NeonGreen.copy(alpha = 0.35f))
        )
        FilterChip(
            selected = selected == OneRmBasis.RECENT,
            onClick = { onSelect(OneRmBasis.RECENT) },
            label = { Text(tr("plus récent"), fontSize = 12.sp) },
            shape = RoundedCornerShape(12.dp),
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = NeonGreen.copy(alpha = 0.14f),
                selectedLabelColor = NeonGreen,
                containerColor = CardBg,
                labelColor = TextGray
            ),
            border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selected == OneRmBasis.RECENT,
                borderColor = Color.Transparent, selectedBorderColor = NeonGreen.copy(alpha = 0.35f))
        )
    }
}

@Composable
private fun ChartComponentPro(points: List<ChartPoint>, onPointClick: (Record) -> Unit) {
    if (points.isEmpty()) return
    val dateFormat = remember { SimpleDateFormat(shortDayMonthPattern(), uiLocale()) }
    val numberFormat = remember { NumberFormat.getNumberInstance(uiLocale()).apply { maximumFractionDigits = 1 } }
    var selectedIndex by remember(points) { mutableStateOf<Int?>(null) }
    val labelIndices = if (points.size <= 3) points.indices.toList() else listOf(0, points.size / 2, points.lastIndex)
    val shownPoint = points[selectedIndex ?: points.lastIndex]
    val change = points.last().value - points.first().value
    WorkoutPlot(
        values = points.map { it.value },
        labels = labelIndices.associateWith { dateFormat.format(Date(points[it].date)) },
        accent = NeonBlue,
        header = if (selectedIndex == null) tr("Dernière séance · %s", dateFormat.format(Date(shownPoint.date)))
            else tr("Séance du %s", dateFormat.format(Date(shownPoint.date))),
        valueLabel = "${numberFormat.format(shownPoint.value)} kg",
        selectedIndex = selectedIndex,
        onPointSelected = { index ->
            selectedIndex = index
            if (index != null) {
                onPointClick(points[index].record)
            }
        },
        modifier = Modifier.testTag("workout-progression-chart"),
        summary = if (points.size > 1) tr("%s%s kg sur la période", if (change > 0f) "+" else "", numberFormat.format(change)) else null
    )
}

@Composable
private fun RepMaxChart(points: List<RepPoint>) {
    if (points.isEmpty()) return
    var selectedIndex by remember(points) { mutableStateOf<Int?>(null) }
    val shownPoint = points[selectedIndex ?: 0]
    WorkoutPlot(
        values = points.map { it.weight },
        labels = listOf(0, 4, 9, 14, 19).filter { it <= points.lastIndex }
            .associateWith { "${points[it].reps}" },
        accent = NeonGreen,
        header = if (selectedIndex == null) tr("1 répétition") else tr("%s reps", shownPoint.reps),
        valueLabel = "${String.format(uiLocale(), "%.1f", shownPoint.weight)} kg",
        selectedIndex = selectedIndex,
        onPointSelected = { selectedIndex = it },
        seriesLabel = tr("Poids estimé"),
        footer = tr("Répétitions · Touchez la courbe pour explorer"),
        defaultHighlightedIndex = 0
    )
}
