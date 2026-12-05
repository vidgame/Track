package com.example.gymtracker

import android.graphics.drawable.Icon
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
    val sourceLabel = PedometerManager.statusMessage.value
    val showConnectButton = PedometerManager.missingPermissions.value.isNotEmpty()
    Card(colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(CardBg, Color(0xFF13131A))), RoundedCornerShape(24.dp)).border(1.dp, NeonBlue.copy(alpha = 0.3f), RoundedCornerShape(24.dp))) {
        Row(modifier = Modifier.padding(if (compact) 16.dp else 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(if (compact) 44.dp else 56.dp).clip(RoundedCornerShape(16.dp)).background(NeonBlue.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) { Icon(Icons.Default.DirectionsWalk, null, tint = NeonBlue, modifier = Modifier.size(if (compact) 24.dp else 32.dp)) }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Activité Journalière", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = if (compact) 14.sp else 16.sp)
                Text(if (available || PedometerManager.healthConnectSynced.value) "${formatStepCount(steps)} pas aujourd'hui" else "Données podomètre indisponibles", color = TextGray, fontSize = if (compact) 12.sp else 14.sp)
                Text(if (caloriesAvailable) "${formatCaloriesKcal(caloriesToday)} kcal" else "Aucune donnée de calories dans Santé Connect", color = TextGray, fontSize = if (compact) 11.sp else 13.sp)
                Text(sourceLabel, color = if (available || PedometerManager.healthConnectSynced.value) NeonGreen else NeonOrange, fontSize = if (compact) 10.sp else 12.sp)
                if (showConnectButton) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { (context as? MainActivity)?.triggerHealthConnectPermissionRequest() },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, NeonBlue.copy(alpha = 0.4f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Connecter", color = NeonBlue, fontSize = if (compact) 10.sp else 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Button(onClick = onDetailsClick, colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated), shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) { Text("Détails", color = NeonBlue, fontSize = if (compact) 10.sp else 12.sp, fontWeight = FontWeight.Bold) }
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
    val sourceLabel = PedometerManager.statusMessage.value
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
                    title = { Text("Podomètre", color = TextWhite, fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, "Fermer", tint = TextWhite)
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = DarkBg)
                )
            }
        ) { padding ->
            LazyColumn(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentPadding = PaddingValues(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBg),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, NeonBlue.copy(alpha = 0.18f), RoundedCornerShape(24.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(NeonBlue.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.DirectionsWalk,
                                    null,
                                    tint = NeonBlue,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Aujourd'hui", color = TextGray, fontSize = 13.sp)
                                Text(
                                    "${formatStepCount(stepsToday)} pas",
                                    color = TextWhite,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 28.sp
                                )
                                Text(
                                    sourceLabel,
                                    color = if (available || PedometerManager.healthConnectSynced.value) NeonGreen else NeonOrange,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    if (caloriesAvailable) "${formatCaloriesKcal(caloriesToday)} kcal" else "Aucune donnée de calories dans Santé Connect",
                                    color = TextGray,
                                    fontSize = 12.sp
                                )
                                if (showConnectButton) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    OutlinedButton(
                                        onClick = { (context as? MainActivity)?.triggerHealthConnectPermissionRequest() },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, NeonBlue.copy(alpha = 0.4f))
                                    ) {
                                        Text("Connecter", color = NeonBlue, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                item {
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
                                "Semaine précédente",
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
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    "Semaine du ${formatShortDate(selectedWeekStart)} au ${formatShortDate(selectedWeekEnd)}",
                                    color = TextWhite,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    when (selectedWeekOffset) {
                                        0 -> "Semaine en cours"
                                        1 -> "Semaine précédente"
                                        else -> "${selectedWeekOffset} semaines en arrière"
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
                                "Semaine suivante",
                                tint = if (canGoForward) TextWhite else TextGray
                            )
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Aperçu", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text(
                                "Moyenne : ${weekSummary.averageSteps?.let(::formatStepCount) ?: "—"}",
                                color = TextGray,
                                fontSize = 12.sp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            PedometerStatCard(
                                label = "Moyenne",
                                value = weekSummary.averageSteps?.let(::formatStepCount) ?: "—",
                                subtitle = "${weekSummary.stepDays} jours renseignés",
                                icon = Icons.Default.Timeline,
                                tint = NeonPurple,
                                modifier = Modifier.weight(1f)
                            )
                            PedometerStatCard(
                                label = "Meilleur jour",
                                value = formatStepCount(bestDay?.steps ?: 0),
                                subtitle = bestDay?.let { formatDayLabel(it.date) } ?: "Aucune donnée",
                                icon = Icons.Default.EmojiEvents,
                                tint = NeonGreen,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            PedometerStatCard(
                                label = "Calories actives",
                                value = weekSummary.averageActiveCalories?.let { "${formatCaloriesKcal(it)} kcal/j" } ?: "—",
                                subtitle = if (weekSummary.activeCalorieDays > 0) "${weekSummary.activeCalorieDays} jours renseignés · hors repos" else "Données indisponibles",
                                icon = Icons.Default.LocalFireDepartment,
                                tint = NeonOrange,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                item {
                    Text("Évolution", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    if (weekPoints.isNotEmpty()) {
                        PedometerWeeklyBarChart(
                            points = weekPoints,
                            selectedWeekOffset = selectedWeekOffset
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(240.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(CardBgElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Pas encore de données", color = TextGray)
                        }
                    }
                }
            }
        }
    }
}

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
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                Text(label, color = TextGray, fontSize = 12.sp)
            }
            Text(value, color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text(subtitle, color = TextGray, fontSize = 11.sp)
        }
    }
}

internal fun formatStepCount(steps: Int): String = NumberFormat.getInstance(Locale.FRANCE).format(steps)

private fun formatCaloriesKcal(calories: Int): String = NumberFormat.getInstance(Locale.FRANCE).format(calories)

private fun formatDayLabel(millis: Long): String = SimpleDateFormat("EEE d MMM", Locale.FRANCE).format(Date(millis))

private fun addDays(millis: Long, days: Int): Long {
    val calendar = Calendar.getInstance().apply {
        timeInMillis = millis
        add(Calendar.DAY_OF_YEAR, days)
    }
    return startOfDay(calendar.timeInMillis)
}

private fun startOfWeek(millis: Long): Long {
    val calendar = Calendar.getInstance(Locale.FRANCE).apply {
        firstDayOfWeek = Calendar.MONDAY
        timeInMillis = startOfDay(millis)
        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
    }
    return startOfDay(calendar.timeInMillis)
}

private fun weekStartForOffset(offset: Int, today: LocalDate): Long =
    pedometerWeekStart(today, offset).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun weekStartForDayKey(dayKey: String): Long = startOfWeek(dayKeyToMillis(dayKey))

private fun formatShortDate(millis: Long): String = SimpleDateFormat("dd/MM", Locale.FRANCE).format(Date(millis))

private fun buildWeekSeries(history: List<StepHistoryEntry>, weekOffset: Int, today: LocalDate): List<StepChartPoint> {
    val byDay = history.associate { it.dayKey to it.steps }
    val weekStart = weekStartForOffset(weekOffset, today)
    return (0 until 7).map { dayIndex ->
        val date = addDays(weekStart, dayIndex)
        StepChartPoint(date = date, steps = byDay[dayKey(date)] ?: 0)
    }
}
