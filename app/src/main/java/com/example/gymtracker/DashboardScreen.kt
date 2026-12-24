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


@Composable
private fun rememberProfilePicturePrefs(prefs: SharedPreferences): Pair<String?, Uri?> {
    var storedPath by remember(prefs) { mutableStateOf(prefs.getString("local_pfp_path", null)) }
    var storedUriString by remember(prefs) { mutableStateOf(prefs.getString("local_pfp_uri", null)) }

    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { updatedPrefs, key ->
            when (key) {
                "local_pfp_path" -> storedPath = updatedPrefs.getString("local_pfp_path", null)
                "local_pfp_uri" -> storedUriString = updatedPrefs.getString("local_pfp_uri", null)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    return storedPath to storedUriString?.let(Uri::parse)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(vm: GymViewModel, onSearchModeChanged: (Boolean) -> Unit = {}) {
    var showAddExoDialog by rememberSaveable { mutableStateOf(false) }
    var isAddingExercise by remember { mutableStateOf(false) }
    var addExerciseError by remember { mutableStateOf<String?>(null) }
    var showProfileDialog by rememberSaveable { mutableStateOf(false) }
    var showTrackAnalysis by rememberSaveable { mutableStateOf(false) }
    val dataExport = rememberDataExportAction(vm)
    var showMediaLibrary by rememberSaveable { mutableStateOf(false) }
    var showRewindLibrary by rememberSaveable { mutableStateOf(false) }
    var selectedExercise by rememberSaveable(stateSaver = MediaExerciseSaver) { mutableStateOf<Exercise?>(null) }
    var selectedFilter by remember { mutableStateOf<String?>(null) }
    var showExerciseSearch by remember { mutableStateOf(false) }
    var exerciseSearch by remember { mutableStateOf("") }
    var exerciseSearchFocused by remember { mutableStateOf(false) }
    val searchGeometry = remember { DashboardSearchGeometry() }
    val artwork = rememberDashboardArtwork()
    val listState = rememberLazyListState()
    val exerciseSearchRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val imeVisible = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var exerciseSearchBackStage by remember { mutableStateOf(0) }
    val progressData by vm.categoryProgress.collectAsState()
    val homeExercises by remember(vm) {
        combine(vm.allExercises, vm.allRecords) { exercises, records ->
            buildDashboardExerciseRows(exercises, records)
        }.flowOn(Dispatchers.Default)
    }.collectAsState(initial = emptyList())
    val filteredExercises = remember(homeExercises, selectedFilter, exerciseSearch, showExerciseSearch) {
        val query = exerciseSearch.trim()
        homeExercises.filter { row ->
            (showExerciseSearch || selectedFilter == null || row.exercise.category == selectedFilter) &&
                (query.isBlank() || row.exercise.name.contains(query, ignoreCase = true))
        }
    }
    val context = LocalContext.current
    val googleSignIn = rememberGoogleAccountSignIn()
    val signInScope = rememberCoroutineScope()
    val prefs = remember { context.appPrefs() }
    val (storedProfilePath, storedProfileUri) = rememberProfilePicturePrefs(prefs)
    val profileAvatar by produceState<Bitmap?>(initialValue = null, storedProfilePath, storedProfileUri) {
        value = loadProfileBitmap(
            context = context,
            storedPath = storedProfilePath,
            storedUri = storedProfileUri
        )
    }
    fun signInWithGoogle() {
        signInScope.launch {
            when (val outcome = googleSignIn.signIn()) {
                is GoogleSignInOutcome.SignedIn -> { vm.loginUser(LoginRequest.Google(outcome.idToken, outcome.email)); showProfileDialog = false }
                GoogleSignInOutcome.Cancelled -> Unit // L'utilisateur a fermé le sélecteur : pas une erreur.
                is GoogleSignInOutcome.Failed -> android.widget.Toast.makeText(context, outcome.message, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    // Suppression du compte : l'utilisateur confirme son identité avec le verrouillage de l'appareil.
    var pendingDeletion by remember { mutableStateOf<((String?) -> Unit)?>(null) }
    fun deleteAfterIdentityCheck(done: (String?) -> Unit) {
        // Jeton Google obtenu sans écran (compte déjà autorisé) : il rafraîchit la connexion
        // Firebase pour que le compte de connexion puisse lui aussi être supprimé.
        val email = vm.userEmail
        signInScope.launch {
            val idToken = googleSignIn.authorizedIdToken()
            vm.deleteAccount(idToken) { outcome ->
                outcome.onSuccess {
                    // Retire aussi l'autorisation Google accordée à Track (Drive compris).
                    revokeGoogleAccess(context, email)
                    signInScope.launch { googleSignIn.signOut() }
                    showProfileDialog = false
                    done(null)
                }.onFailure { done(userMessage(it, tr("Suppression impossible. Réessaie plus tard."))) }
            }
        }
    }
    val deviceLockLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val done = pendingDeletion ?: return@rememberLauncherForActivityResult
        pendingDeletion = null
        if (identityConfirmedByDeviceLock(result.resultCode)) deleteAfterIdentityCheck(done)
        else done(tr("Suppression annulée : identité non confirmée."))
    }
    fun confirmIdentityThenDelete(done: (String?) -> Unit) {
        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java)
        @Suppress("DEPRECATION")
        val lockIntent = keyguard?.takeIf { it.isDeviceSecure }?.createConfirmDeviceCredentialIntent(
            tr("Supprimer mon compte"), tr("Confirme ton identité pour supprimer ton compte Track."))
        if (lockIntent == null) { deleteAfterIdentityCheck(done); return }
        pendingDeletion = done
        deviceLockLauncher.launch(lockIntent)
    }
    val isExerciseSearchMode = showExerciseSearch

    BackHandler(enabled = showExerciseSearch) {
        if (imeVisible && exerciseSearchBackStage == 0) {
            keyboardController?.hide()
            focusManager.clearFocus()
            exerciseSearchFocused = false
            exerciseSearchBackStage = 1
        } else {
            focusManager.clearFocus()
            exerciseSearchFocused = false
            showExerciseSearch = false
            exerciseSearch = ""
            exerciseSearchBackStage = 0
        }
    }

    LaunchedEffect(showExerciseSearch) {
        onSearchModeChanged(showExerciseSearch)
        if (!showExerciseSearch) {
            exerciseSearchBackStage = 0
        }
        if (showExerciseSearch) {
            listState.animateScrollToItem(0)
            withFrameNanos { }
            exerciseSearchRequester.requestFocus()
        }
    }

    Scaffold(
        floatingActionButton = {
            if (!isExerciseSearchMode) {
                FloatingActionButton(onClick = { showAddExoDialog = true }, containerColor = NeonBlue, contentColor = Color.Black, shape = RoundedCornerShape(16.dp)) { Icon(Icons.Default.Add, tr("Ajouter")) }
            }
        },
        containerColor = DarkBg
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .onGloballyPositioned { searchGeometry.list = it }
                .pointerInput(showExerciseSearch) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        if (!showExerciseSearch) return@awaitEachGesture
                        val bounds = searchGeometry.field?.takeIf { it.isAttached }?.boundsInRoot()
                        val buttonBounds = searchGeometry.button?.takeIf { it.isAttached }?.boundsInRoot()
                        val rootPos = searchGeometry.list?.takeIf { it.isAttached }?.localToRoot(down.position) ?: return@awaitEachGesture
                        val isInField = bounds?.contains(rootPos) == true
                        val isInButton = buttonBounds?.contains(rootPos) == true
                        if (!isInField && !isInButton) {
                            waitForUpOrCancellation() ?: return@awaitEachGesture
                            focusManager.clearFocus()
                            showExerciseSearch = false
                            exerciseSearch = ""
                        }
                    }
                },
            contentPadding = PaddingValues(bottom = if (isExerciseSearchMode) 24.dp else 100.dp)
            ) {
            if (!isExerciseSearchMode) {
                item(key = "home-profile", contentType = "profile") {
                    TopBarWithProfile(onProfileClick = { showProfileDialog = true }, avatarBitmap = profileAvatar, logoBitmap = artwork[R.drawable.logo])
                }
            }
            if (!isExerciseSearchMode) {
                item(key = "home-progress", contentType = "progress") {
                    Text(tr("Progression 30 jours"), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(CATEGORIES, key = { it.name }, contentType = { "category-stat" }) { cat ->
                            PremiumStatCard(
                                category = cat,
                                progress = progressData[cat.name],
                                iconBitmap = artwork[cat.iconRes],
                                onClick = { selectedFilter = if (selectedFilter == cat.name) null else cat.name }
                            )
                        }
                    }
                }
            }
            item(key = "home-exercise-controls", contentType = "controls") {
                Spacer(modifier = Modifier.height(if (isExerciseSearchMode) 16.dp else 24.dp))
                Row(modifier = Modifier.padding(horizontal = 24.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text(tr("Mes exercices"), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(pluralStringResource(R.plurals.exercise_count, filteredExercises.size, filteredExercises.size), color = TextGray, fontSize = 13.sp)
                    }
                    IconButton(
                        onClick = { showExerciseSearch = !showExerciseSearch; if (!showExerciseSearch) exerciseSearch = "" },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(CardBg)
                            .onGloballyPositioned { searchGeometry.button = it }
                    ) { Icon(Icons.Default.Search, contentDescription = tr("Rechercher"), tint = if (showExerciseSearch) NeonBlue else TextGray, modifier = Modifier.size(18.dp)) }
                }
                Spacer(modifier = Modifier.height(12.dp))
                androidx.compose.animation.AnimatedVisibility(
                    visible = showExerciseSearch,
                    enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()
                ) {
                    OutlinedTextField(
                        value = exerciseSearch,
                        onValueChange = { exerciseSearch = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 8.dp)
                            .focusRequester(exerciseSearchRequester)
                            .onFocusChanged { exerciseSearchFocused = it.isFocused }
                            .onGloballyPositioned { searchGeometry.field = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        placeholder = { Text(tr("Rechercher un exercice"), fontSize = 14.sp, color = TextGray) },
                        leadingIcon = { Icon(Icons.Default.FilterAlt, null, tint = if (exerciseSearch.isNotEmpty()) NeonBlue else TextGray, modifier = Modifier.size(20.dp)) },
                        trailingIcon = {
                            IconButton(onClick = {
                                if (exerciseSearch.isNotEmpty()) exerciseSearch = ""
                                else showExerciseSearch = false
                            }) {
                                Icon(Icons.Default.Close, if (exerciseSearch.isNotEmpty()) tr("Effacer la recherche") else tr("Fermer la recherche"), tint = NeonRed.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextWhite,
                            unfocusedTextColor = TextWhite,
                            focusedBorderColor = NeonBlue,
                            unfocusedBorderColor = CardBgElevated,
                            focusedContainerColor = NeonBlue.copy(alpha = 0.05f),
                            unfocusedContainerColor = CardBg
                        )
                    )
                }
                if (!showExerciseSearch) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { FilterChip(selected = selectedFilter == null, onClick = { selectedFilter = null }, label = { Text(tr("Tout")) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = NeonBlue, selectedLabelColor = Color.Black, containerColor = CardBgElevated, labelColor = TextWhite)) }
                        items(CATEGORIES) { cat -> FilterChip(selected = selectedFilter == cat.name, onClick = { selectedFilter = if (selectedFilter == cat.name) null else cat.name }, label = { Text(cat.label) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = cat.color, selectedLabelColor = Color.White, containerColor = CardBgElevated, labelColor = TextGray)) }
                    }
                } else {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        if (exerciseSearch.isBlank()) tr("Tous les exercices") else tr("%s résultat(s)", filteredExercises.size),
                        color = TextGray,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
            }
            item(key = "home-list-spacing", contentType = "spacing") { Spacer(modifier = Modifier.height(if (isExerciseSearchMode) 8.dp else 16.dp)) }
            if (filteredExercises.isEmpty()) { item(key = "home-empty", contentType = "empty") { Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { Text(tr("Aucun exercice trouvé."), color = TextGray) } } }
            else {
                items(filteredExercises, key = { it.exercise.id }, contentType = { "exercise" }) { row ->
                    val exo = row.exercise
                    val iconRes = (CATEGORIES.find { it.name == exo.category } ?: CATEGORIES[0]).iconRes
                    ExerciseCard(exo, row.progress, onClick = { selectedExercise = exo }, iconBitmap = artwork[iconRes])
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    if (showAddExoDialog) PremiumAddExerciseDialog(
        onDismiss = { showAddExoDialog = false; addExerciseError = null },
        isSaving = isAddingExercise,
        errorMessage = addExerciseError,
        existingNames = remember(homeExercises) { homeExercises.mapTo(HashSet()) { it.exercise.name } },
        onConfirm = { n, c, isBw, bw ->
            isAddingExercise = true
            addExerciseError = null
            vm.addExercise(n, c, isBw, bw) { result ->
                isAddingExercise = false
                result.onSuccess { exercise ->
                    selectedFilter = null
                    exerciseSearch = ""
                    showExerciseSearch = false
                    focusManager.clearFocus()
                    keyboardController?.hide()
                    showAddExoDialog = false
                    selectedExercise = exercise
                }.onFailure {
                    addExerciseError = tr("Impossible d'enregistrer l'exercice. Réessaie.")
                }
            }
        }
    )
    selectedExercise?.let { exo -> ExerciseDetailScreen(exercise = exo, viewModel = vm, onDismiss = { selectedExercise = null }) }
    if (showProfileDialog) ProfileDialog(
        userEmail = vm.userEmail,
        isRealAccount = vm.isRealAccount,
        isAutoSync = vm.isAutoSync.value,
        lastBackup = vm.lastBackupDate.value,
        syncStatus = vm.syncState.value,
        currentBodyweightKg = vm.bodyweightKg.value,
        onDismiss = { showProfileDialog = false },
        onLoginClick = { signInWithGoogle() },
        onLogoutClick = {
            signInScope.launch { googleSignIn.signOut() }
            vm.logout()
            showProfileDialog = false
        },
        onToggleSync = { enabled -> vm.toggleAutoSync(enabled) },
        onManualSync = { vm.triggerSync() },
        onRestore = { vm.restoreFromCloud() },
        loadRestoreCopies = vm::restoreCopies,
        onRestoreCopy = { at ->
            // L'écran est reconstruit pendant le remplacement : le résultat s'affiche donc hors de la fiche profil.
            val app = context.applicationContext
            vm.restoreCopy(at) { result ->
                val message = result.fold({ tr("Copie récupérée.") }, { userMessage(it, tr("Récupération impossible. Réessaie plus tard.")) })
                android.widget.Toast.makeText(app, message, android.widget.Toast.LENGTH_LONG).show()
            }
        },
        onUpdateBodyweight = { vm.updateBodyweightKg(it) },
        onMediaClick = { showProfileDialog = false; showMediaLibrary = true },
        onRewindClick = { showProfileDialog = false; showRewindLibrary = true },
        onAnalysisClick = { showProfileDialog = false; showTrackAnalysis = true },
        onExportClick = dataExport.launch,
        exportBusy = dataExport.busy,
        onDeleteAccount = { done -> confirmIdentityThenDelete(done) }
    )
    DataExportFeedback(dataExport)
    if (showRewindLibrary) key(vm.mediaAccountOwner) {
        val owner = vm.mediaAccountOwner
        MonthlyRewindLibrary(owner, onRecalculate = { month ->
            val workouts = vm.rewindWorkouts(owner)
            val activity = PedometerManager.history.toList()
            val recalculated = withContext(Dispatchers.Default) { buildMonthlyRewind(workouts.first, workouts.second, activity, month) }
            check(vm.mediaAccountOwner == owner) { tr("Le compte a changé.") }
            recalculated
        }, loadWorkouts = { vm.rewindWorkouts(owner) }) { showRewindLibrary = false; showProfileDialog = true }
    }
    if (showTrackAnalysis) key(vm.mediaAccountOwner) {
        TrackAnalysisDialog(vm, onBack = { showTrackAnalysis = false; showProfileDialog = true })
    }
    if (showMediaLibrary) {
        val exercises by vm.allExercises.collectAsState(initial = emptyList())
        val records by vm.allRecords.collectAsState(initial = emptyList())
        key(vm.mediaAccountOwner) {
            SetMediaLibraryDialog(vm.mediaAccountOwner, exercises, records, vm.favorites,
                vm::toggleFavorite, { showMediaLibrary = false; showProfileDialog = true })
        }
    }
}
