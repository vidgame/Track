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
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.ui.res.pluralStringResource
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
fun RecordActionDialog(
    record: Record,
    weightDisplay: String,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onAddMedia: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(24.dp)) {
            Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$weightDisplay x ${record.reps}", color = TextWhite, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                record.effortLabel()?.let { Text(it, color = NeonBlue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                Text(SimpleDateFormat("dd MMMM yyyy", uiLocale()).format(Date(record.date)), color = TextGray, fontSize = 14.sp)
                if (!record.note.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(record.note!!, color = TextGray, fontSize = 12.sp, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                Spacer(modifier = Modifier.height(20.dp))

                Button(onClick = onToggleFavorite, colors = ButtonDefaults.buttonColors(containerColor = if(isFavorite) NeonRed.copy(alpha=0.2f) else CardBgElevated), modifier = Modifier.fillMaxWidth()) { Icon(if(isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if(isFavorite) NeonRed else TextGray); Spacer(modifier = Modifier.width(8.dp)); Text(if(isFavorite) tr("Retirer des Favoris") else tr("Ajouter aux Favoris"), color = if(isFavorite) NeonRed else TextGray) }
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = onEdit, colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated), modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Edit, null, tint = NeonBlue); Spacer(modifier = Modifier.width(8.dp)); Text(tr("Modifier"), color = TextWhite) }
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = onDelete, colors = ButtonDefaults.buttonColors(containerColor = NeonRed.copy(alpha = 0.15f)), modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Delete, null, tint = NeonRed); Spacer(modifier = Modifier.width(8.dp)); Text(tr("Supprimer"), color = NeonRed) }
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onAddMedia, colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated), modifier = Modifier.weight(1f)) { Icon(Icons.Default.AddPhotoAlternate, null, tint = TextWhite); Spacer(modifier = Modifier.width(6.dp)); Text(tr("Média"), color = TextWhite, fontSize = 12.sp) }
                    Button(onClick = onShare, colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated), modifier = Modifier.weight(1f)) { Icon(Icons.Default.Share, null, tint = TextWhite); Spacer(modifier = Modifier.width(6.dp)); Text(tr("Partager"), color = TextWhite, fontSize = 12.sp) }
                }
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(onClick = onDismiss) { Text(tr("Fermer"), color = TextGray) }
            }
        }
    }
}

@Composable
fun DeleteConfirmationDialog(title: String, message: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title, fontWeight = FontWeight.Bold, color = TextWhite) }, text = { Text(message, color = TextGray) }, containerColor = CardBgElevated, confirmButton = { Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = NeonRed)) { Text(tr("Supprimer"), color = TextWhite) } }, dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler"), color = TextGray) } })
}

/**
 * Fenêtre qui se réduit au-dessus du clavier. Une [Dialog] ordinaire est seulement décalée jusqu'au
 * champ en cours de saisie : ce qui se trouve plus bas, comme le bouton de validation, reste caché.
 *
 * [content] reçoit `true` sur un écran trop bas (téléphone en paysage) pour garder le bouton fixe
 * au-dessus du clavier : tout le contenu doit alors défiler. Ce choix ne dépend pas du clavier :
 * changer de zone de défilement à son ouverture ferait perdre de vue le champ en cours de saisie.
 */
@Composable
internal fun KeyboardAwareDialog(onDismissRequest: () -> Unit, content: @Composable (compact: Boolean) -> Unit) {
    val dismiss by rememberUpdatedState(onDismissRequest)
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    // Largeurs d'une fenêtre Android ordinaire, sur téléphone et sur tablette.
    val maxWidth = if (configuration.smallestScreenWidthDp >= 600) 440.dp else 320.dp
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                // La fenêtre couvre l'écran : toucher à côté de la carte la ferme, comme une fenêtre ordinaire.
                .pointerInput(Unit) { detectTapGestures { dismiss() } }
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center
        ) {
            Box(modifier = Modifier.widthIn(max = maxWidth).pointerInput(Unit) { detectTapGestures { } }) { content(configuration.screenHeightDp < 480) }
        }
    }
}

@Composable
fun PremiumLogDialog(exercise: Exercise, existingRecord: Record?, defaultBodyweightKg: Float, onDismiss: () -> Unit, onSave: (Record) -> Unit) {
    val isBodyweight = exercise.isBodyweight
    var weight by rememberSaveable { mutableStateOf(existingRecord?.weight?.let(::formatWeightInput) ?: "") }
    var reps by rememberSaveable { mutableStateOf(existingRecord?.reps?.toString() ?: "") }
    var note by rememberSaveable { mutableStateOf(existingRecord?.note ?: "") }
    val context = LocalContext.current
    val hasSavedEffort = existingRecord?.rir != null || existingRecord?.rpe != null
    // Mode pro mémorisé sur l'appareil ; affiché aussi pour modifier une série qui a déjà un RIR / RPE.
    // Dans ce cas, l'interrupteur et l'échelle viennent de la série : ils ne changent pas les préférences.
    var proMode by rememberSaveable { mutableStateOf(EffortPreferences.proMode(context) || hasSavedEffort) }
    var effortScale by rememberSaveable {
        mutableStateOf(when {
            existingRecord?.rpe != null -> EffortScale.RPE
            existingRecord?.rir != null -> EffortScale.RIR
            else -> EffortPreferences.scale(context)
        })
    }
    var effortInput by rememberSaveable { mutableStateOf(existingRecord?.rir?.toString() ?: existingRecord?.rpe?.let(::formatRpe) ?: "") }
    var showEffortInfo by rememberSaveable { mutableStateOf(false) }
    var validationError by rememberSaveable { mutableStateOf(false) }
    var effortError by rememberSaveable { mutableStateOf(false) }
    var date by rememberSaveable { mutableStateOf(existingRecord?.date ?: System.currentTimeMillis()) }
    var bodyweightInput by rememberSaveable {
        mutableStateOf(
            when {
                existingRecord != null && existingRecord.bodyweightKg > 0f -> formatWeightInput(existingRecord.bodyweightKg)
                defaultBodyweightKg > 0f -> formatWeightInput(defaultBodyweightKg)
                exercise.bodyweightKg > 0f -> formatWeightInput(exercise.bodyweightKg)
                else -> ""
            }
        )
    }
    // Le calendrier s'ouvre sur la date de la série (et non sur aujourd'hui) et garde son heure.
    fun showDatePicker() {
        val current = Calendar.getInstance().apply { timeInMillis = date }
        DatePickerDialog(context, { _, y, m, d ->
            date = Calendar.getInstance().apply { timeInMillis = date; set(y, m, d) }.timeInMillis
        }, current.get(Calendar.YEAR), current.get(Calendar.MONTH), current.get(Calendar.DAY_OF_MONTH)).apply {
            // Pas de série dans le futur : le compagnon PC les refuse à l'import.
            datePicker.maxDate = maxOf(System.currentTimeMillis(), date)
        }.show()
    }
    val effortRequester = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    KeyboardAwareDialog(onDismissRequest = onDismiss) { compact ->
        Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Brush.verticalGradient(listOf(CardBgElevated, CardBg))).border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(32.dp))) {
            Column(modifier = if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
            Column(modifier = (if (compact) Modifier else Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())).padding(start = 24.dp, top = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(modifier = Modifier.size(64.dp).clip(CircleShape).background(NeonBlue.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) { Icon(if (existingRecord != null) Icons.Default.Edit else Icons.Default.Add, null, tint = NeonBlue, modifier = Modifier.size(32.dp)) }; Spacer(modifier = Modifier.height(16.dp)); Text(if(existingRecord!=null) tr("Modifier la série") else tr("Nouvelle Série"), color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold); Spacer(modifier = Modifier.height(24.dp))
                Card(modifier = Modifier.fillMaxWidth().clickable { showDatePicker() }, colors = CardDefaults.cardColors(containerColor = DarkBg), shape = RoundedCornerShape(16.dp)) { Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.CalendarToday, null, tint = NeonBlue); Spacer(modifier = Modifier.width(12.dp)); Text(SimpleDateFormat("dd MMMM yyyy", uiLocale()).format(Date(date)), color = TextWhite, fontWeight = FontWeight.Medium) } }; Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = weight,
                        onValueChange = { weight = it; validationError = false },
                        label = { Text(if (isBodyweight) tr("Leste") else tr("Poids")) },
                        placeholder = if (isBodyweight) ({ Text("0") }) else null,
                        suffix = { Text("kg") },
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = DarkBg, unfocusedContainerColor = DarkBg, focusedContainerColor = DarkBg, focusedLabelColor = NeonBlue, unfocusedLabelColor = TextGray, focusedSuffixColor = TextWhite, unfocusedSuffixColor = TextGray)
                    )
                    OutlinedTextField(value = reps, onValueChange = { reps = it; validationError = false }, label = { Text(tr("Reps")) }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), shape = RoundedCornerShape(16.dp), colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = DarkBg, unfocusedContainerColor = DarkBg, focusedContainerColor = DarkBg, focusedLabelColor = NeonBlue, unfocusedLabelColor = TextGray))
                }
                if (isBodyweight) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = bodyweightInput,
                        onValueChange = { bodyweightInput = it; validationError = false },
                        label = { Text(tr("Poids du corps")) },
                        suffix = { Text("kg") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextWhite,
                            unfocusedTextColor = TextWhite,
                            focusedBorderColor = NeonBlue,
                            unfocusedBorderColor = DarkBg,
                            unfocusedContainerColor = DarkBg,
                            focusedContainerColor = DarkBg,
                            focusedLabelColor = NeonBlue,
                            unfocusedLabelColor = TextGray,
                            focusedSuffixColor = TextWhite,
                            unfocusedSuffixColor = TextGray
                        )
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Box(modifier = Modifier.bringIntoViewRequester(effortRequester)) { SetEffortSection(
                    proMode = proMode,
                    onProModeChange = { enabled ->
                        proMode = enabled
                        effortError = false
                        if (!hasSavedEffort) EffortPreferences.setProMode(context, enabled)
                    },
                    scale = effortScale,
                    onScaleChange = { scale ->
                        if (scale != effortScale) {
                            effortScale = scale; effortInput = ""; effortError = false
                            if (!hasSavedEffort) EffortPreferences.setScale(context, scale)
                        }
                    },
                    input = effortInput,
                    onInputChange = { effortInput = it; effortError = false },
                    isError = effortError,
                    onShowInfo = { showEffortInfo = true }
                ) }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(tr("Notes")) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextWhite,
                        unfocusedTextColor = TextWhite,
                        focusedBorderColor = NeonBlue,
                        unfocusedBorderColor = DarkBg,
                        unfocusedContainerColor = DarkBg,
                        focusedContainerColor = DarkBg,
                        focusedLabelColor = NeonBlue,
                        unfocusedLabelColor = TextGray
                    )
                )
            }
            // Hors de la zone qui défile : l'erreur et le bouton restent visibles au-dessus du clavier.
            Column(modifier = Modifier.padding(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 24.dp)) {
                if (validationError) {
                    Text(tr("Saisis un poids valide (%s kg au plus) et de 1 à %s répétitions. En poids de corps, renseigne aussi ton poids (supérieur à 0).", formatKgNumber(MAX_WEIGHT_KG), formatKgNumber(MAX_REPS.toFloat())), color = NeonRed, fontSize = 12.sp)
                    Spacer(modifier = Modifier.height(12.dp))
                }
                Button(onClick = {
                    // Au poids du corps, le lest peut être négatif (assistance) : sinon une série assistée
                    // venue d'un autre appareil ne pourrait plus être modifiée ici.
                    val w = if (isBodyweight) parseBodyweightLoad(weight) else parseWeight(weight)
                    val r = reps.toIntOrNull()
                    val finalWeight = if (isBodyweight && weight.isBlank()) 0f else w
                    val recordBodyweight = if (isBodyweight) {
                        parseWeight(bodyweightInput)
                    } else 0f
                    // Mode normal : aucun RIR / RPE. Une série qui en a un s'ouvre en mode pro,
                    // donc le couper ici retire la valeur, comme le montre l'écran.
                    val effort = if (proMode) parseSetEffort(effortScale, effortInput) else SetEffort()
                    effortError = effort == null
                    // Une image plus tard : le message d'erreur ci-dessous réduit d'abord la zone qui défile.
                    if (effortError) scope.launch { withFrameNanos { }; effortRequester.bringIntoView() }
                    validationError = !(finalWeight != null && r != null && r in 1..MAX_REPS && recordBodyweight != null &&
                        (!isBodyweight || (recordBodyweight > 0f && recordBodyweight + finalWeight >= 0f)))
                    if (!validationError && effort != null && finalWeight != null && r != null && recordBodyweight != null) {
                        val cleanNote = note.trim().ifBlank { null }
                        onSave(existingRecord?.copy(weight = finalWeight, reps = r, date = date, note = cleanNote, bodyweightKg = recordBodyweight, rir = effort.rir, rpe = effort.rpe) ?: Record(exerciseId = exercise.id, weight = finalWeight, reps = r, date = date, bodyweightKg = recordBodyweight, note = cleanNote, rir = effort.rir, rpe = effort.rpe))
                    }
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), colors = ButtonDefaults.buttonColors(containerColor = NeonBlue), shape = RoundedCornerShape(20.dp)) { Text(if (existingRecord != null) tr("Valider") else tr("Enregistrer"), color = Color.Black, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold) }
            }
            }
        }
    }
    if (showEffortInfo) SetEffortInfoDialog(onDismiss = { showEffortInfo = false })
}

private enum class AddExerciseMode { Catalog, Custom }

// Choix gardés à la rotation de l'écran (catégorie et exercice du catalogue, par leur nom).
private val CategorySaver = androidx.compose.runtime.saveable.Saver<GymCategory, String>(
    save = { it.name }, restore = { name -> CATEGORIES.firstOrNull { it.name == name } ?: CATEGORIES[0] }
)
private val CatalogEntrySaver = androidx.compose.runtime.saveable.Saver<CatalogExercise?, String>(
    save = { entry -> entry?.let { "${it.category}|${it.name}" } },
    restore = { key -> EXERCISE_CATALOG.firstOrNull { "${it.category}|${it.name}" == key } }
)

/** Nom d'exercice avec les lettres trouvées par la recherche surlignées en bleu fluo. */
private fun highlightCatalogMatch(label: String, query: String): androidx.compose.ui.text.AnnotatedString =
    androidx.compose.ui.text.buildAnnotatedString {
        append(label)
        catalogMatchRanges(label, query).forEach { range ->
            addStyle(
                androidx.compose.ui.text.SpanStyle(color = NeonBlue, background = NeonBlue.copy(alpha = 0.22f), fontWeight = FontWeight.ExtraBold),
                range.first,
                range.last + 1
            )
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PremiumAddExerciseDialog(
    onDismiss: () -> Unit, onConfirm: (String, String, Boolean, Float) -> Unit,
    isSaving: Boolean = false, errorMessage: String? = null,
    existingNames: Set<String> = emptySet()
) {
    var mode by rememberSaveable { mutableStateOf(AddExerciseMode.Catalog) }
    var name by rememberSaveable { mutableStateOf("") }
    var selectedCat by rememberSaveable(stateSaver = CategorySaver) { mutableStateOf(CATEGORIES[0]) }
    var isBodyweight by rememberSaveable { mutableStateOf(false) }
    var catalogQuery by rememberSaveable { mutableStateOf("") }
    var expandedMuscle by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedEntry by rememberSaveable(stateSaver = CatalogEntrySaver) { mutableStateOf<CatalogExercise?>(null) }
    val existingKeys = remember(existingNames) { existingNames.map(::catalogSearchKey).toSet() }
    val isAlreadyAdded = { entry: CatalogExercise -> catalogSearchKey(entry.label) in existingKeys || catalogSearchKey(entry.name) in existingKeys }
    val catalogByMuscle = remember(catalogQuery, AppLanguageState.current) { filterExerciseCatalog(catalogQuery, null).groupBy { it.category } }
    // Seul un exercice encore affiché et pas déjà ajouté peut être créé : une recherche qui le masque annule le choix.
    val catalogSelection = selectedEntry?.takeIf { entry -> catalogByMuscle[entry.category]?.contains(entry) == true && !isAlreadyAdded(entry) }
    val isSearching = catalogQuery.isNotBlank()
    val catalogListState = rememberLazyListState()
    LaunchedEffect(expandedMuscle) {
        // Le muscle ouvert remonte en haut de la liste pour que ses exercices soient visibles.
        val index = CATEGORIES.filter { it.name in catalogByMuscle }.indexOfFirst { it.name == expandedMuscle }
        if (index >= 0) catalogListState.animateScrollToItem(index)
    }
    val fieldColors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = TextDarkGray)
    val canCreate = !isSaving && when (mode) {
        AddExerciseMode.Catalog -> catalogSelection != null
        AddExerciseMode.Custom -> name.isNotBlank()
    }
    KeyboardAwareDialog(onDismissRequest = { if (!isSaving) onDismiss() }) { compact ->
        Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(24.dp)) {
            Column(modifier = (if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(24.dp)) {
                Text(tr("Nouvel Exercice"), color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(16.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    AddExerciseMode.entries.forEachIndexed { index, m ->
                        SegmentedButton(
                            selected = mode == m,
                            onClick = { mode = m },
                            shape = SegmentedButtonDefaults.itemShape(index, AddExerciseMode.entries.size),
                            colors = SegmentedButtonDefaults.colors(activeContainerColor = NeonBlue.copy(alpha = 0.2f), activeContentColor = NeonBlue, activeBorderColor = NeonBlue, inactiveContainerColor = CardBgElevated, inactiveContentColor = TextGray, inactiveBorderColor = TextDarkGray),
                            icon = {}
                        ) { Text(if (m == AddExerciseMode.Catalog) tr("Catalogue") else tr("Saisie libre"), fontSize = 13.sp) }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                if (mode == AddExerciseMode.Catalog) {
                    OutlinedTextField(
                        value = catalogQuery,
                        onValueChange = { query ->
                            catalogQuery = query
                            selectedEntry?.let { entry -> if (entry !in filterExerciseCatalog(query, entry.category)) selectedEntry = null }
                        },
                        label = { Text(tr("Rechercher un exercice")) },
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = TextGray) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        colors = fieldColors
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(if (isSearching) tr("Résultats par muscle") else tr("Choisis un muscle"), color = TextGray, fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(state = catalogListState, modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (catalogByMuscle.isEmpty()) item {
                            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(tr("Aucun exercice trouvé."), color = TextGray, fontSize = 13.sp)
                                TextButton(onClick = { name = catalogQuery.trim(); mode = AddExerciseMode.Custom }) { Text(tr("Créer un exercice personnalisé"), color = NeonBlue) }
                            }
                        }
                        CATEGORIES.forEach { cat ->
                            val entries = catalogByMuscle[cat.name] ?: return@forEach
                            val expanded = isSearching || expandedMuscle == cat.name
                            val hasSelection = catalogSelection?.category == cat.name
                            item(key = "muscle-${cat.name}") {
                                val arrowRotation by animateFloatAsState(if (expanded) 180f else 0f, label = "muscle-arrow")
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                        .background(if (expanded) cat.color.copy(alpha = 0.18f) else CardBgElevated)
                                        .border(1.dp, if (expanded || hasSelection) cat.color else Color.Transparent, RoundedCornerShape(14.dp))
                                        .clickable(enabled = !isSearching) {
                                            expandedMuscle = if (expandedMuscle == cat.name) null else cat.name
                                            // Un exercice d'un muscle refermé n'est plus visible : on ne le garde pas sélectionné.
                                            if (selectedEntry?.category != expandedMuscle) selectedEntry = null
                                        }
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(modifier = Modifier.size(40.dp).clip(CircleShape).background(cat.color.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                                        Image(painter = painterResource(id = cat.iconRes), contentDescription = null, modifier = Modifier.size(28.dp))
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(cat.label, color = TextWhite, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                        Text(pluralStringResource(R.plurals.exercise_count, entries.size, entries.size), color = TextGray, fontSize = 12.sp)
                                    }
                                    Icon(Icons.Default.ExpandMore, null, tint = if (expanded) cat.color else TextGray, modifier = Modifier.graphicsLayer { rotationZ = arrowRotation })
                                }
                            }
                            if (expanded) items(entries, key = { it.name }) { entry ->
                                val selected = entry == catalogSelection
                                val alreadyAdded = isAlreadyAdded(entry)
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp).clip(RoundedCornerShape(12.dp))
                                        .background(if (selected) cat.color.copy(alpha = 0.25f) else DarkBg)
                                        .border(1.dp, if (selected) cat.color else Color.Transparent, RoundedCornerShape(12.dp))
                                        .clickable(enabled = !alreadyAdded) { selectedEntry = if (selected) null else entry }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(highlightCatalogMatch(entry.label, catalogQuery), color = if (alreadyAdded) TextGray else TextWhite, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                        val details = buildList { if (entry.isBodyweight) add(tr("Poids de corps")); if (alreadyAdded) add(tr("Déjà ajouté")) }
                                        if (details.isNotEmpty()) Text(details.joinToString(" · "), color = TextGray, fontSize = 11.sp)
                                    }
                                    if (selected) Icon(Icons.Default.CheckCircle, null, tint = cat.color)
                                }
                            }
                        }
                    }
                } else {
                    Column(modifier = if (compact) Modifier else Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(tr("Nom")) }, modifier = Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors)
                        Spacer(modifier = Modifier.height(16.dp)); Text(tr("Catégorie"), color = TextGray); Spacer(modifier = Modifier.height(8.dp))
                        LazyVerticalGrid(columns = GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(150.dp)) { items(CATEGORIES) { cat -> Box(modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (cat == selectedCat) cat.color else CardBgElevated).clickable { selectedCat = cat }.padding(8.dp), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Image(painter = painterResource(id = cat.iconRes), contentDescription = null, modifier = Modifier.size(24.dp)); Text(cat.label, fontSize = 10.sp, color = if (cat == selectedCat) Color.White else TextGray) } } } }
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(tr("Poids de corps"), color = TextWhite, fontWeight = FontWeight.Medium)
                            Switch(checked = isBodyweight, onCheckedChange = { isBodyweight = it }, colors = SwitchDefaults.colors(checkedThumbColor = NeonBlue, checkedTrackColor = NeonBlue.copy(alpha = 0.3f), uncheckedThumbColor = TextGray, uncheckedTrackColor = DarkBg))
                        }
                        if (isBodyweight) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(tr("Le poids du corps se définit dans le profil."), color = TextGray, fontSize = 12.sp)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                errorMessage?.let { Text(it, color = NeonRed, fontSize = 12.sp); Spacer(modifier = Modifier.height(8.dp)) }
                Button(enabled = canCreate, onClick = {
                    when (mode) {
                        AddExerciseMode.Catalog -> catalogSelection?.let { onConfirm(it.label, it.category, it.isBodyweight, 0f) }
                        AddExerciseMode.Custom -> if (name.isNotBlank()) onConfirm(name, selectedCat.name, isBodyweight, 0f)
                    }
                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = NeonBlue)) { Text(if (isSaving) tr("Enregistrement…") else tr("Créer"), color = Color.Black) }
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditExerciseDialog(currentName: String, currentCategory: String, currentIsBodyweight: Boolean, currentBodyweightKg: Float, onDismiss: () -> Unit, onConfirm: (String, String, Boolean, Float) -> Unit) {
    var name by rememberSaveable { mutableStateOf(currentName) }
    // Catégorie enregistrée gardée telle quelle, même hors des six de l'app (ancienne version, PC) :
    // sinon renommer l'exercice le basculait sans prévenir dans « Pecs », la première puce.
    var selectedCategory by rememberSaveable { mutableStateOf(currentCategory) }
    var isBodyweight by rememberSaveable { mutableStateOf(currentIsBodyweight) }
    Dialog(onDismissRequest = onDismiss) {
        Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(24.dp)) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(tr("Modifier"), color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold); Spacer(modifier = Modifier.height(16.dp)); OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(tr("Nom")) }, modifier = Modifier.fillMaxWidth(), colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = TextDarkGray)); Spacer(modifier = Modifier.height(16.dp)); Text(tr("Catégorie"), color = TextGray)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) { items(CATEGORIES) { cat -> FilterChip(selected = cat.name == selectedCategory, onClick = { selectedCategory = cat.name }, label = { Text(cat.label) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = cat.color)) } }
                Spacer(modifier = Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(tr("Poids de corps"), color = TextWhite, fontWeight = FontWeight.Medium)
                    Switch(checked = isBodyweight, onCheckedChange = { isBodyweight = it }, colors = SwitchDefaults.colors(checkedThumbColor = NeonBlue, checkedTrackColor = NeonBlue.copy(alpha = 0.3f), uncheckedThumbColor = TextGray, uncheckedTrackColor = DarkBg))
                }
                if (isBodyweight) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(tr("Le poids du corps se définit dans le profil."), color = TextGray, fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.height(24.dp))
                Button(onClick = {
                    if (name.isNotBlank()) {
                        val bw = if (isBodyweight) currentBodyweightKg else 0f
                        onConfirm(name, selectedCategory, isBodyweight, bw)
                    }
                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = NeonBlue)) { Text(tr("Mettre à jour"), color = Color.Black) }
            }
        }
    }
}
