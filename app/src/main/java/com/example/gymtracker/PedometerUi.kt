package com.example.gymtracker

import android.graphics.drawable.Icon
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.*

@Composable
fun PedometerCard(compact: Boolean = false, onDetailsClick: () -> Unit = {}) {
    val context = LocalContext.current
    val steps = PedometerManager.stepsToday.intValue
    val caloriesToday = PedometerManager.caloriesToday.intValue
    val available = PedometerManager.isAvailable.value
    val caloriesAvailable = PedometerManager.caloriesAvailable.value
    val sourceLabel = tr(PedometerManager.statusMessage.value)
    val showConnectButton = PedometerManager.missingPermissions.value.isNotEmpty()
    Card(colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(CardBg, Color(0xFF13131A))), RoundedCornerShape(24.dp)).border(1.dp, NeonBlue.copy(alpha = 0.3f), RoundedCornerShape(24.dp))) {
        Row(modifier = Modifier.padding(if (compact) 16.dp else 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(if (compact) 44.dp else 56.dp).clip(RoundedCornerShape(16.dp)).background(NeonBlue.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) { Icon(Icons.Default.DirectionsWalk, null, tint = NeonBlue, modifier = Modifier.size(if (compact) 24.dp else 32.dp)) }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(tr("Activité Journalière"), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = if (compact) 14.sp else 16.sp)
                Text(if (available || PedometerManager.healthConnectSynced.value) tr("%s pas aujourd'hui", formatStepCount(steps)) else tr("Données podomètre indisponibles"), color = TextGray, fontSize = if (compact) 12.sp else 14.sp)
                Text(if (caloriesAvailable) tr("%s kcal", formatCaloriesKcal(caloriesToday)) else tr("Aucune donnée de calories dans Santé Connect"), color = TextGray, fontSize = if (compact) 11.sp else 13.sp)
                Text(sourceLabel, color = if (available || PedometerManager.healthConnectSynced.value) NeonGreen else NeonOrange, fontSize = if (compact) 10.sp else 12.sp)
                if (showConnectButton) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { (context as? MainActivity)?.triggerHealthConnectPermissionRequest() },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, NeonBlue.copy(alpha = 0.4f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(connectLabel(), color = NeonBlue, fontSize = if (compact) 10.sp else 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Button(onClick = onDetailsClick, colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated), shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) { Text(tr("Détails"), color = NeonBlue, fontSize = if (compact) 10.sp else 12.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PedometerDetailScreen(onDismiss: () -> Unit) {
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            today = LocalDate.now()
            delay(60_000L)
        }
    }
    PedometerDetailContent(today, onDismiss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PedometerDetailContent(today: LocalDate, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val stepsToday = PedometerManager.stepsToday.intValue
    val caloriesToday = PedometerManager.caloriesToday.intValue
    val available = PedometerManager.isAvailable.value
    val caloriesAvailable = PedometerManager.caloriesAvailable.value
    val sourceLabel = tr(PedometerManager.statusMessage.value)
    val showConnectButton = PedometerManager.missingPermissions.value.isNotEmpty()
    var selectedWeekOffset by remember { mutableIntStateOf(0) }
    val historySnapshot by remember {
        derivedStateOf { PedometerManager.history.toList() }
    }

    val weekPoints by remember(selectedWeekOffset, historySnapshot, today) {
        derivedStateOf { buildWeekSeries(historySnapshot, selectedWeekOffset, today) }
    }
    val weekSummary = remember(selectedWeekOffset, historySnapshot, today) {
        summarizePedometerWeek(historySnapshot, selectedWeekOffset, today)
    }
    val selectedWeekStart by remember(selectedWeekOffset, today) {
        derivedStateOf { weekStartForOffset(selectedWeekOffset, today) }
    }
    val selectedWeekEnd by remember(selectedWeekStart) {
        derivedStateOf { addDays(selectedWeekStart, 6) }
    }
    val earliestWeekStart by remember(historySnapshot, selectedWeekStart) {
        derivedStateOf {
            historySnapshot.minOfOrNull { weekStartForDayKey(it.dayKey) } ?: selectedWeekStart
        }
    }
    val canGoBack = selectedWeekStart > earliestWeekStart
    val canGoForward = selectedWeekOffset > 0
    val bestDay by remember(weekPoints) {
        derivedStateOf { weekPoints.filter { it.steps > 0 }.maxByOrNull { it.steps } }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            containerColor = DarkBg,
            topBar = {
                CenterAlignedTopAppBar(
                    title = { Text(tr("Podomètre"), color = TextWhite, fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, tr("Fermer"), tint = TextWhite)
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = DarkBg)
                )
            }
        ) { padding ->
            BoxWithConstraints(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)
            ) {
                // Tout tient sur un écran tant que le graphique garde une hauteur lisible ; sinon
                // (petit écran, paysage, grande police) la page défile et le graphique garde sa hauteur minimale.
                var headerHeightPx by remember { mutableIntStateOf(0) }
                val chartSpace = maxHeight - with(LocalDensity.current) { headerHeightPx.toDp() } - 10.dp
                val scrollPage = chartSpace < PedometerChartMinHeight
                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (scrollPage) Modifier.verticalScroll(scrollState) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                Column(
                    modifier = Modifier.onSizeChanged { headerHeightPx = it.height },
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBg),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, NeonBlue.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(NeonBlue.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.DirectionsWalk,
                                null,
                                tint = NeonBlue,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tr("Aujourd'hui"), color = TextGray, fontSize = 12.sp)
                            Text(
                                tr("%s pas", formatStepCount(stepsToday)),
                                color = TextWhite,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 24.sp
                            )
                            Text(
                                sourceLabel,
                                color = if (available || PedometerManager.healthConnectSynced.value) NeonGreen else NeonOrange,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                if (caloriesAvailable) tr("%s kcal", formatCaloriesKcal(caloriesToday)) else tr("Aucune donnée de calories dans Santé Connect"),
                                color = TextGray,
                                fontSize = 11.sp
                            )
                            if (showConnectButton) {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = { (context as? MainActivity)?.triggerHealthConnectPermissionRequest() },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, NeonBlue.copy(alpha = 0.4f)),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text(connectLabel(), color = NeonBlue, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { selectedWeekOffset += 1 },
                        enabled = canGoBack,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(CardBgElevated)
                    ) {
                        Icon(
                            Icons.Rounded.ChevronLeft,
                            tr("Semaine précédente"),
                            tint = if (canGoBack) TextWhite else TextGray
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBgElevated),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                tr("Semaine du %s au %s", formatShortDate(selectedWeekStart), formatShortDate(selectedWeekEnd)),
                                color = TextWhite,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Text(
                                when (selectedWeekOffset) {
                                    0 -> tr("Semaine en cours")
                                    1 -> tr("Semaine précédente")
                                    else -> tr("%s semaines en arrière", selectedWeekOffset)
                                },
                                color = TextGray,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    IconButton(
                        onClick = { selectedWeekOffset -= 1 },
                        enabled = canGoForward,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(CardBgElevated)
                    ) {
                        Icon(
                            Icons.Rounded.ChevronRight,
                            tr("Semaine suivante"),
                            tint = if (canGoForward) TextWhite else TextGray
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    PedometerStatCard(
                        label = tr("Moyenne"),
                        value = weekSummary.averageSteps?.let(::formatStepCount) ?: "—",
                        subtitle = tr("%s jours renseignés", weekSummary.stepDays),
                        icon = Icons.Default.Timeline,
                        tint = NeonPurple,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    PedometerStatCard(
                        label = tr("Meilleur jour"),
                        value = formatStepCount(bestDay?.steps ?: 0),
                        subtitle = bestDay?.let { formatDayLabel(it.date) } ?: tr("Aucune donnée"),
                        icon = Icons.Default.EmojiEvents,
                        tint = NeonGreen,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    PedometerStatCard(
                        label = tr("Calories actives"),
                        value = weekSummary.averageActiveCalories?.let { tr("%s kcal/j", formatCaloriesKcal(it)) } ?: "—",
                        subtitle = if (weekSummary.activeCalorieDays > 0) tr("%s jours renseignés · hors repos", weekSummary.activeCalorieDays) else tr("Données indisponibles"),
                        icon = Icons.Default.LocalFireDepartment,
                        tint = NeonOrange,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }

                Text(tr("Évolution"), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                val chartModifier = if (scrollPage) Modifier.height(PedometerChartMinHeight) else Modifier.weight(1f)
                if (weekPoints.isNotEmpty()) {
                    PedometerWeeklyBarChart(
                        points = weekPoints,
                        selectedWeekOffset = selectedWeekOffset,
                        modifier = chartModifier
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(chartModifier)
                            .clip(RoundedCornerShape(16.dp))
                            .background(CardBgElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(tr("Pas encore de données"), color = TextGray)
                    }
                }
                }
            }
        }
    }
}

/** Hauteur en dessous de laquelle le graphique devient illisible : la page défile alors. */
private val PedometerChartMinHeight = 200.dp

@Composable
private fun PedometerStatCard(
    label: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBgElevated),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.border(1.dp, tint.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(14.dp))
                Text(label, color = TextGray, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(value, color = TextWhite, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = TextGray, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Les pas récents arrivent déjà : il ne manque que l'accès au passé, à accorder à part dans Santé Connect. */
private fun connectLabel(): String = if (PedometerManager.historyLocked.value) tr("Récupérer l’historique") else tr("Connecter")

internal fun formatStepCount(steps: Int): String = NumberFormat.getInstance(uiLocale()).format(steps)

private fun formatCaloriesKcal(calories: Int): String = NumberFormat.getInstance(uiLocale()).format(calories)

private fun formatDayLabel(millis: Long): String = SimpleDateFormat("EEE d MMM", uiLocale()).format(Date(millis))

private fun addDays(millis: Long, days: Int): Long {
    val calendar = Calendar.getInstance().apply {
        timeInMillis = millis
        add(Calendar.DAY_OF_YEAR, days)
    }
    return startOfDay(calendar.timeInMillis)
}

private fun startOfWeek(millis: Long): Long {
    val calendar = Calendar.getInstance(uiLocale()).apply {
        firstDayOfWeek = Calendar.MONDAY
        timeInMillis = startOfDay(millis)
        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
    }
    return startOfDay(calendar.timeInMillis)
}

private fun weekStartForOffset(offset: Int, today: LocalDate): Long =
    pedometerWeekStart(today, offset).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun weekStartForDayKey(dayKey: String): Long = startOfWeek(dayKeyToMillis(dayKey))

private fun formatShortDate(millis: Long): String = SimpleDateFormat(shortDayMonthPattern(), uiLocale()).format(Date(millis))

private fun buildWeekSeries(history: List<StepHistoryEntry>, weekOffset: Int, today: LocalDate): List<StepChartPoint> {
    val byDay = history.associate { it.dayKey to it.steps }
    val weekStart = weekStartForOffset(weekOffset, today)
    return (0 until 7).map { dayIndex ->
        val date = addDays(weekStart, dayIndex)
        StepChartPoint(date = date, steps = byDay[dayKey(date)] ?: 0)
    }
}
