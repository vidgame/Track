package com.example.gymtracker

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.graphics.asImageBitmap
import android.app.DatePickerDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.AlarmManager
import android.app.TimePickerDialog
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.ActivityNotFoundException
import android.net.Uri
import android.media.RingtoneManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.graphics.drawable.Icon
import org.json.JSONArray
import org.json.JSONObject
import android.view.ViewTreeObserver
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.zIndex
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.core.content.FileProvider
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlin.math.round
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// Au format de la langue (« 12,5 ») comme le reste de l'app, et non « 12.5 ».
private fun formatGoalNumber(value: Float): String = formatKgNumber(value)

private fun goalTargetLabel(goal: Goal, exercise: Exercise?): String {
    val repsLabel = if (goal.targetReps <= 1) tr("1 rep") else tr("%s reps", goal.targetReps)
    return if (exercise?.isBodyweight == true) {
        tr("%s • Leste +%s kg", repsLabel, formatGoalNumber(goal.targetWeight))
    } else {
        "$repsLabel • ${formatGoalNumber(goal.targetWeight)} kg"
    }
}



private fun goalModeLabel(goal: Goal): String = buildString {
    append(if (goal.autoValidate) tr("Auto") else tr("Manuel"))
    append(" • ")
    append(if (goal.exactMatch) tr("Précise") else tr("Équivalente"))
}

private fun goalSummary(goal: Goal, exercise: Exercise?): String = buildString {
    if (exercise != null) {
        append(exercise.name)
        append(" • ")
    }
    append(goalTargetLabel(goal, exercise))
    append(" • ")
    append(goalModeLabel(goal))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PerformanceScreen(
    vm: GymViewModel,
    onSearchModeChanged: (Boolean) -> Unit = {},
    openPedometerScreenRequest: Int = 0
) {
    var showLevelsDialog by remember { mutableStateOf(false) }
    val progression by vm.progressionScore.collectAsState()
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var recordsSearchMode by remember { mutableStateOf(false) }
    val headerState = rememberTopAppBarState()
    val headerScroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = headerState, canScroll = { !recordsSearchMode })
    LaunchedEffect(openPedometerScreenRequest) {
        if (openPedometerScreenRequest > 0) {
            selectedTab = 0
            recordsSearchMode = false
            onSearchModeChanged(false)
        }
    }
    LaunchedEffect(selectedTab) {
        if (selectedTab != 1) {
            recordsSearchMode = false
            onSearchModeChanged(false)
        }
    }
    Scaffold(
        modifier = Modifier.nestedScroll(headerScroll.nestedScrollConnection),
        topBar = {
            if (!(selectedTab == 1 && recordsSearchMode)) {
                RecordsPageHeading(selectedTab, headerState) { selectedTab = it }
            }
        },
        containerColor = DarkBg
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (selectedTab == 0) GoalsTab(
                vm,
                progression = progression,
                onShowLevels = { showLevelsDialog = true },
                openPedometerScreenRequest = openPedometerScreenRequest
            )
            else if (selectedTab == 2) FriendsTab(vm)
            else RecordsTab(vm, onSearchModeChanged = {
                recordsSearchMode = it
                onSearchModeChanged(it)
            })
        }
    }
    if (showLevelsDialog) LevelsDialog(progression, onDismiss = { showLevelsDialog = false })
}

@Composable
internal fun GoalsTab(vm: GymViewModel, progression: ProgressionScore, onShowLevels: () -> Unit, openPedometerScreenRequest: Int = 0) {
    val goals by vm.goals; val allExercises by vm.allExercises.collectAsState(initial = emptyList())
    // Fenêtres gardées à la rotation de l'écran : l'objectif modifié est retrouvé par son identifiant.
    var showAddGoalDialog by rememberSaveable { mutableStateOf(false) }
    var editingGoalId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingGoal = editingGoalId?.let { id -> goals.firstOrNull { it.id == id } }
    var showPedometerDetails by remember { mutableStateOf(false) }
    LaunchedEffect(openPedometerScreenRequest) {
        if (openPedometerScreenRequest > 0) showPedometerDetails = true
    }
    val exercisesById = remember(allExercises) { allExercises.associateBy { it.id } }
    var previousCompletion by remember { mutableStateOf(goals.associate { it.id to it.isCompleted }) }
    var completingIds by remember { mutableStateOf(emptySet<String>()) }
    val newlyCompleted = goals.filter { it.isCompleted && previousCompletion[it.id] == false }.map { it.id }.toSet()
    val celebratingIds = (completingIds + newlyCompleted).intersect(goals.filter { it.isCompleted }.map { it.id }.toSet())
    LaunchedEffect(goals) {
        previousCompletion = goals.associate { it.id to it.isCompleted }
        completingIds = celebratingIds
        if (celebratingIds.isNotEmpty()) {
            delay(650)
            completingIds = emptySet()
        }
    }
    // Keep a just-completed card in place long enough to show its success animation.
    // Completion is saved immediately; only the visual regrouping waits.
    val activeGoals = goals.filter { !it.isCompleted || it.id in celebratingIds }
    val completedGoals = goals.filter { it.isCompleted && it.id !in celebratingIds }
    val completedCount = goals.count { it.isCompleted }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp).imePadding(),
            contentPadding = PaddingValues(top = 20.dp, bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "progression", contentType = "level") { GamificationCard(progression, onShowLevels) }
            item(key = "daily-activity", contentType = "activity") {
                PedometerCard(compact = true, onDetailsClick = { showPedometerDetails = true })
            }
            item(key = "goal-overview", contentType = "heading") {
                Column(Modifier.padding(top = 16.dp, bottom = 8.dp)) {
                    RecordsSectionHeading(tr("Mes objectifs"), tr("%s / %s atteints", completedCount, goals.size))
                    Text(if (completedCount == goals.size) tr("Chaque objectif compte.") else pluralStringResource(R.plurals.goals_in_progress, goals.size - completedCount, goals.size - completedCount),
                        color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
            if (goals.isEmpty()) item(key = "no-goals", contentType = "empty") {
                RecordsEmptyState(tr("Aucun objectif pour le moment"), tr("Ajoute un objectif de poids ou de répétitions pour fixer ton prochain cap."))
            }
            items(activeGoals, key = { it.id }, contentType = { "goal" }) { goal ->
                Box(Modifier.animateItem()) {
                    GoalItem(goal, linkedExercise = exercisesById[goal.linkedExerciseId],
                        onToggle = { vm.toggleGoalCompletion(goal) }, onEdit = { editingGoalId = goal.id }, onDelete = { vm.deleteGoal(goal) })
                }
            }
            if (completedGoals.isNotEmpty()) {
                item(key = "completed-heading", contentType = "heading") {
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = NeonGreen.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                        Text(tr("Objectifs atteints"), color = TextGray, fontWeight = FontWeight.Medium, fontSize = 13.sp,
                            modifier = Modifier.padding(start = 8.dp))
                    }
                }
                items(completedGoals, key = { it.id }, contentType = { "goal" }) { goal ->
                    Box(Modifier.animateItem()) {
                        GoalItem(goal, linkedExercise = exercisesById[goal.linkedExerciseId],
                            onToggle = { vm.toggleGoalCompletion(goal) }, onEdit = { editingGoalId = goal.id }, onDelete = { vm.deleteGoal(goal) })
                    }
                }
            }
        }
        ExtendedFloatingActionButton(onClick = { showAddGoalDialog = true }, containerColor = NeonPurple,
            contentColor = TextWhite, shape = RoundedCornerShape(18.dp),
            modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp),
            icon = { Icon(Icons.Default.Add, tr("Ajouter Objectif")) },
            text = { Text(tr("Nouvel objectif"), fontWeight = FontWeight.SemiBold, fontSize = 13.sp) })
    }
    if (showAddGoalDialog) PremiumGoalDialog(
        exercises = allExercises,
        onDismiss = { showAddGoalDialog = false },
        onConfirm = { n, t, reps, id, autoValidate, exactMatch ->
            vm.addGoal(n, t, reps, id, autoValidate, exactMatch)
            showAddGoalDialog = false
        }
    )
    if (editingGoal != null) {
        PremiumGoalDialog(
            exercises = allExercises,
            initialGoal = editingGoal,
            onDismiss = { editingGoalId = null },
            onConfirm = { n, t, reps, id, autoValidate, exactMatch ->
                editingGoal?.let { goal -> vm.updateGoal(goal.id, n, t, reps, id, autoValidate, exactMatch) }
                editingGoalId = null
            }
        )
    }
    if (showPedometerDetails) PedometerDetailScreen(onDismiss = { showPedometerDetails = false })
}

@Composable
fun PRCard(exercise: Exercise, record: Record, isFavorite: Boolean, onClick: () -> Unit, iconBitmap: ImageBitmap? = null) {
    val relativeTime = remember(record.date) { getRelativeTime(record.date) }
    val weightDisplay = remember(exercise, record) { formatWeightDisplay(exercise, record) }
    PersonalRecordCard(exercise, record, weightDisplay, relativeTime, isFavorite, iconBitmap, onClick)
}

@Composable
fun PRDetailsDialog(exercise: Exercise, record: Record, isFavorite: Boolean, onToggleFavorite: () -> Unit, onDismiss: () -> Unit, mediaOwner: String = GUEST_ACCOUNT) {
    var showMedia by rememberSaveable { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        PersonalRecordSheet(exercise, record, formatWeightDisplay(exercise, record),
            "${formatPerformance(calculatePerformance(exercise, record))} kg",
            SimpleDateFormat("dd MMMM yyyy", uiLocale()).format(Date(record.date)), isFavorite,
            onFavorite = onToggleFavorite, onMedia = { showMedia = true }, onShare = { showShare = true }, onBack = onDismiss)
    }
    if (showMedia) SetMediaLibraryDialog(mediaOwner, listOf(exercise), listOf(record),
        mapOf(record.id to isFavorite), { onToggleFavorite() }, { showMedia = false }, target = record)
    if (showShare) LiftShareDialog(exercise, record, isPersonalRecord = true, onDismiss = { showShare = false })

}

@Composable
fun DetailItem(label: String, value: String) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(value, color = TextWhite, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp); Text(label, color = TextGray, fontSize = 12.sp) } }

@Composable
internal fun GamificationCard(score: ProgressionScore, onShowLevels: () -> Unit) {
    val animatedProgress by animateFloatAsState(targetValue = score.progress, label = "progression", animationSpec = tween(700))
    RecordsLevelCard(score, animatedProgress, onShowLevels)
}

@Composable
internal fun LevelsDialog(score: ProgressionScore, onDismiss: () -> Unit) {
    var showLevels by remember { mutableStateOf(false) }
    var showAllExercises by remember { mutableStateOf(false) }
    var showCalculation by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = CardBg, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().heightIn(max = 620.dp).padding(horizontal = 20.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 20.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Ta progression"), color = TextWhite, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            Text(tr("1 % de progrès = 1 point"), color = TextGray, fontSize = 12.sp,
                                modifier = Modifier.padding(top = 3.dp))
                        }
                        Icon(Icons.Rounded.EmojiEvents, null, tint = NeonPurple, modifier = Modifier.size(25.dp))
                    }
                    Column(Modifier.fillMaxWidth().padding(top = 18.dp)
                        .background(NeonPurple.copy(alpha = 0.09f), RoundedCornerShape(18.dp)).padding(16.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("TON NIVEAU"), color = TextGray, fontSize = 10.sp, letterSpacing = 1.sp)
                                Text(score.level.title, color = TextWhite, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            }
                            Text("${score.points} pts", color = NeonPurple, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        }
                        LinearProgressIndicator(progress = { score.progress }, modifier = Modifier.fillMaxWidth()
                            .padding(top = 14.dp).height(6.dp).clip(CircleShape), color = NeonPurple, trackColor = CardBgElevated)
                        Text(score.progressScale, color = TextGray, fontSize = 11.sp, modifier = Modifier.padding(top = 9.dp))
                        Text(score.progressLabel, color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(top = 9.dp))
                        Text(score.nextLevel?.let { tr("Encore %s pts pour %s", it.minimumPoints - score.points, it.title) }
                            ?: tr("Dernier niveau atteint"), color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(top = 9.dp))
                    }
                    Text(tr("TES EXERCICES"), color = TextGray, fontSize = 10.sp, letterSpacing = 1.sp,
                        modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
                    if (score.exercises.isEmpty()) {
                        Text(tr("Enregistre un exercice sur deux jours pour voir tes progrès."), color = TextGray,
                            fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 6.dp))
                    } else {
                        val visibleExercises = if (showAllExercises) score.exercises else score.exercises.take(3)
                        visibleExercises.forEach { item ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(item.exercise.name, color = TextWhite, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                Text(String.format(uiLocale(), "+%.1f pts", item.points), color = NeonPurple, fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold)
                            }
                        }
                        if (score.exercises.size > 3) {
                            TextButton(onClick = { showAllExercises = !showAllExercises }, contentPadding = PaddingValues(0.dp)) {
                                Text(if (showAllExercises) tr("Voir moins") else tr("Voir les %s exercices", score.exercises.size), color = NeonPurple, fontSize = 12.sp)
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(top = 12.dp), color = TextWhite.copy(alpha = 0.06f))
                    ProgressionDisclosure(tr("Tous les niveaux"), showLevels) { showLevels = !showLevels }
                    if (showLevels) {
                        PROGRESSION_LEVELS.forEach { level ->
                            val current = level == score.level
                            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(level.title + if (current) tr(" · actuel") else "", color = if (current) NeonPurple else TextGray,
                                    fontSize = 12.sp, modifier = Modifier.weight(1f))
                                Text("${level.minimumPoints} pts", color = if (current) NeonPurple else TextGray, fontSize = 12.sp)
                            }
                        }
                    }
                    HorizontalDivider(color = TextWhite.copy(alpha = 0.06f))
                    ProgressionDisclosure(tr("Comment ça marche ?"), showCalculation) { showCalculation = !showCalculation }
                    if (showCalculation) {
                        Text(tr("1 % de progrès en 1RM estimé = 1 point, jusqu’à 100 pts par exercice."),
                            color = TextGray, fontSize = 12.sp, lineHeight = 18.sp)
                        Text(tr("On compare ton meilleur résultat au meilleur du premier jour."),
                            color = TextGray, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
                        Text(tr("2 jours distincts · 1 à 12 reps · poids du corps renseigné si nécessaire."),
                            color = TextGray, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
                        Text(tr("Total arrondi à l’entier inférieur ; il change si tu modifies ton historique."),
                            color = TextGray, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(tr("Fermer"), color = NeonPurple)
                }
            }
        }
    }
}

@Composable
private fun ProgressionDisclosure(title: String, expanded: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = TextWhite, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
            tint = TextGray, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun ExerciseCard(exercise: Exercise, progress: Int, onClick: () -> Unit, iconBitmap: ImageBitmap? = null) {
    val catInfo = CATEGORIES.find { it.name == exercise.category } ?: CATEGORIES[0]
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = catInfo.color.copy(alpha = 0.012f).compositeOver(CardBg)),
        shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.045f)),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).background(catInfo.color.copy(alpha = 0.08f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center) {
                if (iconBitmap != null) Image(iconBitmap, null, Modifier.size(36.dp))
                else Icon(Icons.Rounded.FitnessCenter, null, tint = catInfo.color, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(exercise.name, color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(categoryLabel(exercise.category), color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
            }
            if (progress != 0) {
                val color = if (progress > 0) NeonGreen else NeonRed
                Row(Modifier.background(color.copy(alpha = 0.025f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 7.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (progress > 0) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                        null, tint = color.copy(alpha = 0.8f), modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("${if (progress > 0) "+" else ""}$progress%", color = color.copy(alpha = 0.85f), fontWeight = FontWeight.Medium, fontSize = 12.sp)
                }
            } else Icon(Icons.Rounded.ChevronRight, null, tint = TextDarkGray, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun GoalItem(goal: Goal, linkedExercise: Exercise?, onToggle: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    GoalCardContent(goal, linkedExercise?.name, goalTargetLabel(goal, linkedExercise), goalModeLabel(goal),
        onToggle = onToggle, onEdit = onEdit, onDelete = { showDeleteConfirm = true })
    if (showDeleteConfirm) DeleteConfirmationDialog(tr("Supprimer l'objectif ?"), tr("Voulez-vous vraiment supprimer cet objectif ?"), { onDelete(); showDeleteConfirm = false }, { showDeleteConfirm = false })
}

@Composable
fun PremiumStatCard(category: GymCategory, progress: Int?, onClick: () -> Unit, iconBitmap: ImageBitmap? = null) {
    Box(
        modifier = Modifier
            .size(110.dp, 130.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(CardBg)
            .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(22.dp))
            .clickable { onClick() } // <-- INTERACTION CLIC AJOUTÉE ICI
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { if (iconBitmap != null) Image(iconBitmap, null, Modifier.size(32.dp)) else Icon(Icons.Rounded.FitnessCenter, null, tint = category.color, modifier = Modifier.size(28.dp)); if (progress != null) Icon(if (progress > 0) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown, null, tint = if (progress > 0) NeonGreen else NeonRed, modifier = Modifier.size(16.dp)) }
            Column { Text(category.label, color = TextGray, fontSize = 12.sp); Text(text = if (progress == null) "--" else "${if(progress>0) "+" else ""}$progress%", color = if (progress != null && progress > 0) NeonGreen else if (progress != null && progress < 0) NeonRed else TextWhite, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp) }
        }
    }
}

@Composable
fun LogItem(record: Record, performance: Float, weightDisplay: String, medalText: String?, medalColor: Color?, isFavorite: Boolean, isMostRecent: Boolean = false, onClick: () -> Unit) {
    val relativeTime = remember(record.date) { getRelativeTime(record.date) }
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = CardBgElevated), shape = RoundedCornerShape(16.dp)) {
        Row(modifier = Modifier.padding(16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(relativeTime, color = if (isMostRecent) TextWhite else TextGray, fontSize = 14.sp)
                    if (record.note != null) { Spacer(modifier = Modifier.width(8.dp)); Icon(Icons.Default.StickyNote2, null, tint = TextGray, modifier = Modifier.size(12.dp)) }
                    if (isFavorite) { Spacer(modifier = Modifier.width(8.dp)); Icon(Icons.Default.Favorite, null, tint = NeonRed, modifier = Modifier.size(12.dp)) }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(weightDisplay, color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(" x ${record.reps}", color = TextGray, fontSize = 16.sp)
                    // RIR / RPE du mode pro, comme dans les séries d'une journée qui en compte plusieurs.
                    record.effortLabel()?.let { Spacer(modifier = Modifier.width(8.dp)); Text(it, color = TextGray, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
                    if (medalText != null && medalColor != null) { Spacer(modifier = Modifier.width(8.dp)); Text(medalText, color = medalColor, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                }
                Text(tr("Performance : %s kg", formatPerformance(performance)), color = NeonBlue, fontSize = 12.sp)
            }
        }
    }
}
