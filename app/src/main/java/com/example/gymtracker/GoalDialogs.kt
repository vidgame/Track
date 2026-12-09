package com.example.gymtracker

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PremiumGoalDialog(
    exercises: List<Exercise>,
    initialGoal: Goal? = null,
    onDismiss: () -> Unit,
    onConfirm: (String, Float, Int, Int?, Boolean, Boolean) -> Unit
) {
    val dialogTitle = if (initialGoal == null) tr("Nouvel Objectif") else tr("Modifier l'objectif")
    val confirmLabel = if (initialGoal == null) tr("Créer") else tr("Mettre à jour")
    val scrollState = rememberScrollState()
    val goalDialogImeVisible = rememberDialogKeyboardVisible() ||
        androidx.compose.foundation.layout.WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val nameFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var name by remember(initialGoal?.id) { mutableStateOf(initialGoal?.name.orEmpty()) }
    var targetWeight by remember(initialGoal?.id) { mutableStateOf(initialGoal?.targetWeight?.toString().orEmpty()) }
    var targetReps by remember(initialGoal?.id) { mutableStateOf(initialGoal?.targetReps?.toString().orEmpty()) }
    var selectedExo by remember(initialGoal?.id) { mutableStateOf(exercises.find { it.id == initialGoal?.linkedExerciseId }) }
    var exerciseQuery by remember(initialGoal?.id) { mutableStateOf(selectedExo?.name.orEmpty()) }
    var autoValidate by remember(initialGoal?.id) { mutableStateOf(initialGoal?.autoValidate ?: false) }
    var exactMatch by remember(initialGoal?.id) { mutableStateOf(initialGoal?.exactMatch ?: false) }
    var showLinkedExerciseWarning by remember(initialGoal?.id) { mutableStateOf(false) }
    var showExerciseSearchPage by remember(initialGoal?.id) { mutableStateOf(false) }
    var attemptedSubmit by remember(initialGoal?.id) { mutableStateOf(false) }
    var lastLinkedExerciseId by remember(initialGoal?.id) { mutableStateOf(initialGoal?.linkedExerciseId) }

    LaunchedEffect(exercises, initialGoal?.linkedExerciseId) {
        if (selectedExo == null && initialGoal?.linkedExerciseId != null) {
            selectedExo = exercises.find { it.id == initialGoal.linkedExerciseId }
            if (exerciseQuery.isBlank()) {
                exerciseQuery = selectedExo?.name.orEmpty()
            }
        }
    }

    LaunchedEffect(selectedExo?.id) {
        val linkedExerciseId = selectedExo?.id
        if (linkedExerciseId != null && linkedExerciseId != lastLinkedExerciseId) {
            autoValidate = true
            showLinkedExerciseWarning = false
        }
        lastLinkedExerciseId = linkedExerciseId
    }

    LaunchedEffect(initialGoal?.id) {
        withFrameNanos { }
        nameFocusRequester.requestFocus()
        withFrameNanos { }
        keyboardController?.show()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val dialogCardPadding = if (goalDialogImeVisible) 14.dp else 20.dp
        val dialogContentHorizontalPadding = if (goalDialogImeVisible) 10.dp else 22.dp
        val dialogContentTopPadding = if (goalDialogImeVisible) 10.dp else 22.dp
        val dialogFooterBottomPadding = if (goalDialogImeVisible) 0.dp else 22.dp
        val isCompactDialogLayout = goalDialogImeVisible
        val showGoalHeader = !isCompactDialogLayout
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.88f))
                .imePadding()
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(
                        start = dialogCardPadding + 2.dp,
                        top = if (goalDialogImeVisible) 12.dp else dialogCardPadding + 4.dp
                    )
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(CardBgElevated.copy(alpha = 0.96f))
                    .clickable { onDismiss() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.ArrowBack, contentDescription = tr("Retour"), tint = TextWhite, modifier = Modifier.size(16.dp))
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = if (goalDialogImeVisible) RoundedCornerShape(30.dp) else RoundedCornerShape(28.dp),
                modifier = Modifier
                    .fillMaxWidth(if (goalDialogImeVisible) 0.96f else 1f)
                    .padding(
                        start = dialogCardPadding,
                        top = if (goalDialogImeVisible) 8.dp else dialogCardPadding,
                        end = dialogCardPadding,
                        bottom = if (goalDialogImeVisible) 0.dp else dialogCardPadding
                    )
                    .align(Alignment.TopCenter)
                    .fillMaxHeight(if (goalDialogImeVisible) 0.74f else 0.92f)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(28.dp))
            ) {
                Column(
                    modifier = Modifier.fillMaxSize()
                ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(
                            start = dialogContentHorizontalPadding,
                            top = dialogContentTopPadding,
                            end = dialogContentHorizontalPadding
                        )
                        .verticalScroll(scrollState)
                ) {
                if (showGoalHeader) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(NeonPurple.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.EmojiEvents, null, tint = NeonPurple)
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(dialogTitle, color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }

                    Spacer(modifier = Modifier.height(20.dp))
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                    },
                    label = { Text(tr("Nom de l'objectif")) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(nameFocusRequester),
                    singleLine = true,
                    isError = attemptedSubmit && name.isBlank(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextWhite,
                        unfocusedTextColor = TextWhite,
                        focusedBorderColor = NeonPurple,
                        errorBorderColor = NeonRed,
                        errorLabelColor = NeonRed,
                        unfocusedBorderColor = CardBgElevated,
                        focusedLabelColor = NeonPurple
                    )
                )

                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = targetWeight,
                        onValueChange = {
                            targetWeight = it
                        },
                        label = { Text(if (selectedExo?.isBodyweight == true) tr("Leste cible") else tr("Poids cible")) },
                        suffix = { Text("kg") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        isError = attemptedSubmit && parseWeight(targetWeight) == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextWhite,
                            unfocusedTextColor = TextWhite,
                            focusedBorderColor = NeonPurple,
                            errorBorderColor = NeonRed,
                            errorLabelColor = NeonRed,
                            unfocusedBorderColor = CardBgElevated,
                            focusedLabelColor = NeonPurple,
                            focusedSuffixColor = TextWhite
                        )
                    )
                    OutlinedTextField(
                        value = targetReps,
                        onValueChange = {
                            targetReps = it
                        },
                        label = { Text(tr("Répétitions")) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        isError = attemptedSubmit && ((targetReps.toIntOrNull() ?: 0) <= 0),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextWhite,
                            unfocusedTextColor = TextWhite,
                            focusedBorderColor = NeonPurple,
                            errorBorderColor = NeonRed,
                            errorLabelColor = NeonRed,
                            unfocusedBorderColor = CardBgElevated,
                            focusedLabelColor = NeonPurple
                        )
                    )
                }

                if (selectedExo?.isBodyweight == true) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(tr("Pour un exercice au poids du corps, ce champ représente le leste."), color = TextGray, fontSize = 12.sp)
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text(tr("Lier un exo (facultatif)"), color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBgElevated.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, if (showLinkedExerciseWarning && selectedExo == null) NeonOrange.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.06f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showExerciseSearchPage = true }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                selectedExo?.name ?: tr("Aucun exercice lié"),
                                color = TextWhite,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                selectedExo?.category?.let(::categoryLabel) ?: "",
                                color = TextGray,
                                fontSize = 11.sp
                            )
                        }
                        IconButton(onClick = { showExerciseSearchPage = true }) {
                            Icon(Icons.Default.Search, contentDescription = tr("Rechercher"), tint = NeonBlue)
                        }
                        if (selectedExo != null) {
                            TextButton(
                                onClick = {
                                    selectedExo = null
                                    showLinkedExerciseWarning = false
                                    exerciseQuery = ""
                                },
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text(tr("Retirer"), color = NeonRed)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                val canAutoValidate = selectedExo != null
                val compactAutoLayout = isCompactDialogLayout
                val showAutoValidateWarning = showLinkedExerciseWarning && !canAutoValidate
                val autoValidateSectionModifier = Modifier.fillMaxWidth()
                val toggleAutoValidate = {
                    if (canAutoValidate) autoValidate = !autoValidate
                    else showLinkedExerciseWarning = true
                }
                val updateAutoValidate: (Boolean) -> Unit = { enabled ->
                    if (canAutoValidate) autoValidate = enabled
                    else showLinkedExerciseWarning = true
                }
                val validationHint = when {
                    !canAutoValidate -> tr("Ajoute un exercice pour activer la validation auto.")
                    !autoValidate -> tr("Active la validation auto pour ne pas devoir valider toi même.")
                    exactMatch -> tr("Même charge et même nombre de répétitions.")
                    else -> tr("Valide si la performance est au moins équivalente.")
                }
                val hintBg = androidx.compose.animation.animateColorAsState(
                    targetValue = when {
                        !canAutoValidate -> CardBgElevated.copy(alpha = 0.28f)
                        !autoValidate -> CardBgElevated.copy(alpha = 0.18f)
                        exactMatch -> NeonPurple.copy(alpha = 0.18f)
                        else -> NeonBlue.copy(alpha = 0.18f)
                    },
                    label = "goalHintBg"
                ).value
                Column(
                    modifier = autoValidateSectionModifier,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                if (compactAutoLayout) {
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!canAutoValidate || !autoValidate) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (canAutoValidate) CardBgElevated else CardBgElevated.copy(alpha = 0.28f))
                                    .clickable { toggleAutoValidate() }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        tr("Validation auto"),
                                        color = if (canAutoValidate) TextWhite else TextGray.copy(alpha = 0.9f),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    Text(
                                        if (canAutoValidate) if (autoValidate) tr("Active") else tr("Désactivée") else tr("Exercice requis"),
                                        color = if (canAutoValidate) TextGray else TextGray.copy(alpha = 0.9f),
                                        fontSize = 11.sp
                                    )
                                }
                                Switch(
                                    checked = if (canAutoValidate) autoValidate else false,
                                    enabled = true,
                                    onCheckedChange = updateAutoValidate,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = NeonPurple,
                                        checkedTrackColor = NeonPurple.copy(alpha = 0.3f),
                                        uncheckedThumbColor = TextGray,
                                        uncheckedTrackColor = DarkBg,
                                        disabledCheckedThumbColor = TextGray,
                                        disabledCheckedTrackColor = CardBgElevated,
                                        disabledUncheckedThumbColor = TextGray,
                                        disabledUncheckedTrackColor = DarkBg
                                    )
                                )
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(CardBgElevated)
                                        .clickable { toggleAutoValidate() }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            tr("Validation auto"),
                                            color = TextWhite,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp
                                        )
                                        Text(
                                            tr("Active"),
                                            color = TextGray,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Switch(
                                        checked = true,
                                        enabled = true,
                                        onCheckedChange = updateAutoValidate,
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = NeonPurple,
                                            checkedTrackColor = NeonPurple.copy(alpha = 0.3f),
                                            uncheckedThumbColor = TextGray,
                                            uncheckedTrackColor = DarkBg,
                                            disabledCheckedThumbColor = TextGray,
                                            disabledCheckedTrackColor = CardBgElevated,
                                            disabledUncheckedThumbColor = TextGray,
                                            disabledUncheckedTrackColor = DarkBg
                                        )
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilterChip(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp),
                                        selected = !exactMatch,
                                        onClick = { exactMatch = false },
                                        label = { Text(tr("Équivalente"), maxLines = 1) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = NeonBlue.copy(alpha = 0.25f),
                                            selectedLabelColor = TextWhite,
                                            containerColor = CardBgElevated,
                                            labelColor = TextGray
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(enabled = true, selected = !exactMatch, borderColor = Color.Transparent)
                                    )
                                    FilterChip(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp),
                                        selected = exactMatch,
                                        onClick = { exactMatch = true },
                                        label = { Text(tr("Précise"), maxLines = 1) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = NeonPurple.copy(alpha = 0.25f),
                                            selectedLabelColor = TextWhite,
                                            containerColor = CardBgElevated,
                                            labelColor = TextGray
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(enabled = true, selected = exactMatch, borderColor = Color.Transparent)
                                    )
                                }
                            }
                        }
                    }
                } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (canAutoValidate) CardBgElevated else CardBgElevated.copy(alpha = 0.28f))
                        .clickable { toggleAutoValidate() }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            tr("Validation auto"),
                            color = if (canAutoValidate) TextWhite else TextGray.copy(alpha = 0.9f),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            if (canAutoValidate) if (autoValidate) tr("Active") else tr("Désactivée") else tr("Exercice requis"),
                            color = if (canAutoValidate) TextGray else TextGray.copy(alpha = 0.9f),
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = if (canAutoValidate) autoValidate else false,
                        enabled = true,
                        onCheckedChange = updateAutoValidate,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = NeonPurple,
                            checkedTrackColor = NeonPurple.copy(alpha = 0.3f),
                            uncheckedThumbColor = TextGray,
                            uncheckedTrackColor = DarkBg,
                            disabledCheckedThumbColor = TextGray,
                            disabledCheckedTrackColor = CardBgElevated,
                            disabledUncheckedThumbColor = TextGray,
                            disabledUncheckedTrackColor = DarkBg
                        )
                    )
                }
                androidx.compose.animation.AnimatedVisibility(visible = canAutoValidate && autoValidate) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        Text(tr("Mode"), color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !exactMatch,
                                onClick = { exactMatch = false },
                                label = { Text(tr("Équivalente")) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = NeonBlue.copy(alpha = 0.25f),
                                    selectedLabelColor = TextWhite,
                                    containerColor = CardBgElevated,
                                    labelColor = TextGray
                                ),
                                border = FilterChipDefaults.filterChipBorder(enabled = true, selected = !exactMatch, borderColor = Color.Transparent)
                            )
                            FilterChip(
                                selected = exactMatch,
                                onClick = { exactMatch = true },
                                label = { Text(tr("Précise")) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = NeonPurple.copy(alpha = 0.25f),
                                    selectedLabelColor = TextWhite,
                                    containerColor = CardBgElevated,
                                    labelColor = TextGray
                                ),
                                border = FilterChipDefaults.filterChipBorder(enabled = true, selected = exactMatch, borderColor = Color.Transparent)
                            )
                        }
                    }
                }
                }
                if (!isCompactDialogLayout && canAutoValidate && !autoValidate) {
                    Spacer(modifier = Modifier.height(60.dp))
                }
                if (showAutoValidateWarning) {
                    Text(tr("Ajoute un exercice pour activer la validation auto."), color = NeonOrange, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
                }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = dialogContentHorizontalPadding,
                            top = if (isCompactDialogLayout) 6.dp else 0.dp,
                            end = dialogContentHorizontalPadding,
                            bottom = dialogFooterBottomPadding
                        )
                ) {
                Spacer(modifier = Modifier.height(if (isCompactDialogLayout) 4.dp else 14.dp))
                androidx.compose.animation.AnimatedContent(
                    targetState = validationHint,
                    label = "validationHint",
                    transitionSpec = {
                        (androidx.compose.animation.fadeIn(animationSpec = tween(160)) + androidx.compose.animation.scaleIn(initialScale = 0.96f)) togetherWith
                            (androidx.compose.animation.fadeOut(animationSpec = tween(110)) + androidx.compose.animation.scaleOut(targetScale = 0.96f))
                    }
                ) { hintText ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(hintBg)
                            .padding(
                                horizontal = 16.dp,
                                vertical = if (isCompactDialogLayout) 10.dp else 12.dp
                            )
                    ) {
                    Text(
                        hintText,
                        color = if (hintText == tr("Ajoute un exercice pour activer la validation auto.")) TextGray else TextWhite,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    }
                }
                Spacer(modifier = Modifier.height(if (isCompactDialogLayout) 8.dp else 12.dp))
                val isFormComplete = name.isNotBlank() &&
                    parseWeight(targetWeight) != null &&
                    ((targetReps.toIntOrNull() ?: 0) > 0)
                Button(
                    onClick = {
                        if (!isFormComplete) {
                            attemptedSubmit = true
                        } else {
                            val weight = parseWeight(targetWeight)
                            val reps = targetReps.toIntOrNull()
                            if (weight != null && reps != null) {
                                onConfirm(name, weight, reps, selectedExo?.id, autoValidate, exactMatch)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(if (isCompactDialogLayout) 50.dp else 56.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isFormComplete) NeonPurple else CardBgElevated,
                        contentColor = if (isFormComplete) TextWhite else TextGray
                    ),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(
                        confirmLabel,
                        color = if (isFormComplete) TextWhite else TextGray,
                        fontSize = if (isCompactDialogLayout) 15.sp else 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                }
                }
            }
        }
    }
    }
    if (showExerciseSearchPage) {
        ExerciseSearchDialog(
            exercises = exercises,
            initialQuery = exerciseQuery,
            selectedExerciseId = selectedExo?.id,
            onDismiss = { showExerciseSearchPage = false },
            onSelect = { exo ->
                selectedExo = exo
                showLinkedExerciseWarning = false
                exerciseQuery = exo?.name.orEmpty()
                autoValidate = exo != null
                showExerciseSearchPage = false
            },
            onClear = {
                selectedExo = null
                showLinkedExerciseWarning = false
                exerciseQuery = ""
                autoValidate = false
                showExerciseSearchPage = false
            }
        )
    }
}

@Composable
private fun rememberDialogKeyboardVisible(): Boolean {
    val view = LocalView.current
    var keyboardVisible by remember(view) { mutableStateOf(false) }

    DisposableEffect(view) {
        val visibleFrame = android.graphics.Rect()
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            view.getWindowVisibleDisplayFrame(visibleFrame)
            val rootHeight = view.rootView.height
            val keypadHeight = (rootHeight - visibleFrame.height()).coerceAtLeast(0)
            keyboardVisible = rootHeight > 0 && keypadHeight > rootHeight * 0.15f
        }

        view.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        onDispose {
            view.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
        }
    }

    return keyboardVisible
}
