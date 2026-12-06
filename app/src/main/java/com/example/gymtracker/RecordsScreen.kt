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
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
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


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordsTab(vm: GymViewModel, onSearchModeChanged: (Boolean) -> Unit = {}) {
    val exerciseRecords by vm.exerciseRecords.collectAsState()
    var selectedFilter by remember { mutableStateOf<String?>(null) }
    var selectedPR by rememberSaveable(stateSaver = MediaPersonalRecordSaver) { mutableStateOf<Triple<Exercise, Record?, Int>?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    var showMethods by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var recordSearchFocused by remember { mutableStateOf(false) }
    val searchGeometry = remember { DashboardSearchGeometry() }
    val artwork = rememberDashboardArtwork(includeLogo = false)
    val listState = rememberLazyListState()
    val recordSearchRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val imeVisible = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var recordSearchBackStage by remember { mutableStateOf(0) }
    val filteredRecords by remember(exerciseRecords, selectedFilter, searchQuery) {
        derivedStateOf {
            val query = searchQuery.trim()
            val base = if (showSearch || selectedFilter == null) exerciseRecords else exerciseRecords.filter { it.first.category == selectedFilter }
            if (query.isBlank()) base else base.filter { it.first.name.contains(query, ignoreCase = true) }
        }
    }
    val visibleRecords by remember(filteredRecords) {
        derivedStateOf { filteredRecords.filter { it.second != null } }
    }
    val groupedRecords by remember(visibleRecords) {
        derivedStateOf {
            visibleRecords
                .groupBy { it.first.category }
                .entries
                .sortedBy { entry ->
                    CATEGORIES.indexOfFirst { it.name == entry.key }.let { index ->
                        if (index == -1) Int.MAX_VALUE else index
                    }
                }
                .map { entry ->
                    entry.key to entry.value.sortedByDescending { (exercise, pr, _) ->
                        calculatePerformance(exercise, pr!!)
                    }
                }
        }
    }
    val isSearchMode = showSearch
    if (showMethods) EstimationMethodsDialog(onDismiss = { showMethods = false })

    BackHandler(enabled = showSearch) {
        if (imeVisible && recordSearchBackStage == 0) {
            keyboardController?.hide()
            focusManager.clearFocus()
            recordSearchFocused = false
            recordSearchBackStage = 1
        } else {
            focusManager.clearFocus()
            recordSearchFocused = false
            showSearch = false
            searchQuery = ""
            recordSearchBackStage = 0
        }
    }

    LaunchedEffect(showSearch) {
        onSearchModeChanged(showSearch)
        if (!showSearch) {
            recordSearchBackStage = 0
        }
    }

    LaunchedEffect(showSearch) {
        if (showSearch) {
            listState.animateScrollToItem(0)
            withFrameNanos { }
            recordSearchRequester.requestFocus()
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .onGloballyPositioned { searchGeometry.list = it }
            .pointerInput(showSearch) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    if (!showSearch) return@awaitEachGesture
                    val bounds = searchGeometry.field?.takeIf { it.isAttached }?.boundsInRoot()
                    val buttonBounds = searchGeometry.button?.takeIf { it.isAttached }?.boundsInRoot()
                    val rootPos = searchGeometry.list?.takeIf { it.isAttached }?.localToRoot(down.position) ?: return@awaitEachGesture
                    val isInField = bounds?.contains(rootPos) == true
                    val isInButton = buttonBounds?.contains(rootPos) == true
                    if (!isInField && !isInButton) {
                        waitForUpOrCancellation() ?: return@awaitEachGesture
                        focusManager.clearFocus()
                        showSearch = false
                        searchQuery = ""
                    }
                }
            },
        contentPadding = PaddingValues(bottom = if (isSearchMode) 24.dp else 24.dp)
    ) {
        item(key = "records-controls", contentType = "controls") {
            Spacer(Modifier.height(24.dp))
            if (!isSearchMode) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Meilleures séries", color = TextWhite, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                        Text(pluralStringResource(R.plurals.records_by_muscle_group, visibleRecords.size, visibleRecords.size),
                            color = TextGray, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
                    }
                    IconButton(onClick = { showMethods = true }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Info, "Comment Track calcule les records", tint = TextGray, modifier = Modifier.size(21.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = { showSearch = true }, modifier = Modifier.size(44.dp)
                        .background(CardBg, RoundedCornerShape(14.dp)).onGloballyPositioned { searchGeometry.button = it }) {
                        Icon(Icons.Rounded.Search, "Rechercher", tint = TextGray, modifier = Modifier.size(21.dp))
                    }
                }
                Spacer(Modifier.height(18.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { RecordsCategoryChip("Tout", selectedFilter == null, NeonPurple) { selectedFilter = null } }
                    items(CATEGORIES, key = { it.name }) { category ->
                        RecordsCategoryChip(category.name, selectedFilter == category.name, category.color) {
                            selectedFilter = if (selectedFilter == category.name) null else category.name
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            recordSearchFocused = false
                            showSearch = false
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(CardBg)
                            .onGloballyPositioned { searchGeometry.button = it }
                    ) { Icon(Icons.Default.Search, contentDescription = "Rechercher", tint = NeonPurple, modifier = Modifier.size(20.dp)) }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 6.dp)
                            .onFocusChanged {
                                recordSearchFocused = it.isFocused
                                if (it.isFocused) {
                                    recordSearchBackStage = 0
                                }
                            }
                            .onGloballyPositioned { searchGeometry.field = it }
                            .focusRequester(recordSearchRequester),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            recordSearchFocused = false
                        }),
                        placeholder = { Text("Rechercher un record", fontSize = 14.sp, color = TextGray) },
                        leadingIcon = { Icon(Icons.Default.FilterAlt, null, tint = if (searchQuery.isNotEmpty()) NeonBlue else TextGray, modifier = Modifier.size(20.dp)) },
                        trailingIcon = {
                            IconButton(onClick = {
                                if (searchQuery.isNotEmpty()) searchQuery = ""
                                else showSearch = false
                            }) {
                                Icon(Icons.Default.Close, if (searchQuery.isNotEmpty()) "Effacer la recherche" else "Fermer la recherche", tint = NeonRed.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextWhite,
                            unfocusedTextColor = TextWhite,
                            focusedBorderColor = NeonPurple,
                            unfocusedBorderColor = CardBgElevated,
                            focusedContainerColor = NeonPurple.copy(alpha = 0.05f),
                            unfocusedContainerColor = CardBg
                        )
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            if (showSearch) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    if (searchQuery.isBlank()) "Tous les records" else "${visibleRecords.size} résultat(s)",
                    color = TextGray,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            } else {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
        groupedRecords.forEach { (categoryName, recordsInCategory) ->
            val categoryInfo = CATEGORIES.find { it.name == categoryName }
            item(key = "group_$categoryName", contentType = "category-heading") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(categoryInfo?.color ?: TextGray, CircleShape))
                    Text(categoryName, color = TextWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).padding(start = 9.dp))
                    Text("${recordsInCategory.size}", color = TextDarkGray, fontSize = 12.sp)
                }
            }
            items(recordsInCategory, key = { item -> item.second?.id ?: item.first.id }, contentType = { "personal-record" }) { (exercise, pr, count) ->
                if (pr != null) {
                    PRCard(exercise, pr, isFavorite = vm.favorites[pr.id] ?: false, onClick = { selectedPR = Triple(exercise, pr, count) },
                        iconBitmap = artwork[(CATEGORIES.find { it.name == exercise.category } ?: CATEGORIES.first()).iconRes])
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
        if (visibleRecords.isEmpty()) { item(key = "no-records", contentType = "empty") {
            RecordsEmptyState("Aucun record enregistré.", "Tes meilleures séries apparaîtront ici. Tu peux aussi essayer un autre filtre.")
        } }
    }
    selectedPR?.let { (exo, pr, _) ->
        if (pr != null) PRDetailsDialog(exercise = exo, record = pr, isFavorite = vm.favorites[pr.id] ?: false, onToggleFavorite = { vm.toggleFavorite(pr.id) }, onDismiss = { selectedPR = null }, mediaOwner = vm.mediaAccountOwner)
    }
}
