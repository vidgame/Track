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
                Text(SimpleDateFormat("dd MMMM yyyy", Locale.FRANCE).format(Date(record.date)), color = TextGray, fontSize = 14.sp)
                if (!record.note.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(record.note!!, color = TextGray, fontSize = 12.sp, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                Spacer(modifier = Modifier.height(20.dp))

                Button(onClick = onToggleFavorite, colors = ButtonDefaults.buttonColors(containerColor = if(isFavorite) NeonRed.copy(alpha=0.2f) else CardBgElevated), modifier = Modifier.fillMaxWidth()) { Icon(if(isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if(isFavorite) NeonRed else TextGray); Spacer(modifier = Modifier.width(8.dp)); Text(if(isFavorite) "Retirer des Favoris" else "Ajouter aux Favoris", color = if(isFavorite) NeonRed else TextGray) }
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = onEdit, colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated), modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Edit, null, tint = NeonBlue); Spacer(modifier = Modifier.width(8.dp)); Text("Modifier", color = TextWhite) }
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = onDelete, colors = ButtonDefaults.buttonColors(containerColor = NeonRed.copy(alpha = 0.15f)), modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Delete, null, tint = NeonRed); Spacer(modifier = Modifier.width(8.dp)); Text("Supprimer", color = NeonRed) }
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onAddMedia, colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated), modifier = Modifier.weight(1f)) { Icon(Icons.Default.AddPhotoAlternate, null, tint = TextWhite); Spacer(modifier = Modifier.width(6.dp)); Text("Média", color = TextWhite, fontSize = 12.sp) }
                    Button(onClick = onShare, colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated), modifier = Modifier.weight(1f)) { Icon(Icons.Default.Share, null, tint = TextWhite); Spacer(modifier = Modifier.width(6.dp)); Text("Partager", color = TextWhite, fontSize = 12.sp) }
                }
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(onClick = onDismiss) { Text("Fermer", color = TextGray) }
            }
        }
    }
}

@Composable
fun DeleteConfirmationDialog(title: String, message: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title, fontWeight = FontWeight.Bold, color = TextWhite) }, text = { Text(message, color = TextGray) }, containerColor = CardBgElevated, confirmButton = { Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = NeonRed)) { Text("Supprimer", color = TextWhite) } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = TextGray) } })
}

@Composable
fun PremiumLogDialog(exercise: Exercise, existingRecord: Record?, defaultBodyweightKg: Float, onDismiss: () -> Unit, onSave: (Record) -> Unit) {
    val isBodyweight = exercise.isBodyweight
    var weight by remember { mutableStateOf(existingRecord?.weight?.toString() ?: "") }
    var reps by remember { mutableStateOf(existingRecord?.reps?.toString() ?: "") }
    var note by remember { mutableStateOf(existingRecord?.note ?: "") }
    var validationError by remember { mutableStateOf(false) }
    var date by remember { mutableStateOf(existingRecord?.date ?: System.currentTimeMillis()) }
    var bodyweightInput by remember {
        mutableStateOf(
            when {
                existingRecord != null && existingRecord.bodyweightKg > 0f -> existingRecord.bodyweightKg.toString()
                defaultBodyweightKg > 0f -> defaultBodyweightKg.toString()
                exercise.bodyweightKg > 0f -> exercise.bodyweightKg.toString()
                else -> ""
            }
        )
    }
    val context = LocalContext.current
    val datePicker = DatePickerDialog(context, { _, y, m, d -> val c = Calendar.getInstance(); c.set(y, m, d); date = c.timeInMillis }, Calendar.getInstance().get(Calendar.YEAR), Calendar.getInstance().get(Calendar.MONTH), Calendar.getInstance().get(Calendar.DAY_OF_MONTH))
    Dialog(onDismissRequest = onDismiss) {
        Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Brush.verticalGradient(listOf(CardBgElevated, CardBg))).border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(32.dp))) {
            Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(modifier = Modifier.size(64.dp).clip(CircleShape).background(NeonBlue.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) { Icon(if (existingRecord != null) Icons.Default.Edit else Icons.Default.Add, null, tint = NeonBlue, modifier = Modifier.size(32.dp)) }; Spacer(modifier = Modifier.height(16.dp)); Text(if(existingRecord!=null) "Modifier la série" else "Nouvelle Série", color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold); Spacer(modifier = Modifier.height(24.dp))
                Card(modifier = Modifier.fillMaxWidth().clickable { datePicker.show() }, colors = CardDefaults.cardColors(containerColor = DarkBg), shape = RoundedCornerShape(16.dp)) { Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.CalendarToday, null, tint = NeonBlue); Spacer(modifier = Modifier.width(12.dp)); Text(SimpleDateFormat("dd MMMM yyyy", Locale.FRANCE).format(Date(date)), color = TextWhite, fontWeight = FontWeight.Medium) } }; Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = weight,
                        onValueChange = { weight = it },
                        label = { Text(if (isBodyweight) "Leste" else "Poids") },
                        placeholder = if (isBodyweight) ({ Text("0") }) else null,
                        suffix = { Text("kg") },
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = DarkBg, unfocusedContainerColor = DarkBg, focusedContainerColor = DarkBg, focusedLabelColor = NeonBlue, unfocusedLabelColor = TextGray, focusedSuffixColor = TextWhite, unfocusedSuffixColor = TextGray)
                    )
                    OutlinedTextField(value = reps, onValueChange = { reps = it }, label = { Text("Reps") }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), shape = RoundedCornerShape(16.dp), colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = DarkBg, unfocusedContainerColor = DarkBg, focusedContainerColor = DarkBg, focusedLabelColor = NeonBlue, unfocusedLabelColor = TextGray))
                }
                if (isBodyweight) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = bodyweightInput,
                        onValueChange = { bodyweightInput = it },
                        label = { Text("Poids du corps") },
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
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Notes") },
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
                if (validationError) {
                    Text("Saisis un poids valide et au moins 1 répétition. En poids de corps, renseigne aussi ton poids (supérieur à 0).", color = NeonRed, fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.height(24.dp))
                Button(onClick = {
                    val w = parseWeight(weight)
                    val r = reps.toIntOrNull()
                    val finalWeight = if (isBodyweight && weight.isBlank()) 0f else w
                    val recordBodyweight = if (isBodyweight) {
                        parseWeight(bodyweightInput)
                    } else 0f
                    if (finalWeight != null && r != null && r > 0 && recordBodyweight != null && (!isBodyweight || recordBodyweight > 0f)) {
                        val cleanNote = note.trim().ifBlank { null }
                        onSave(existingRecord?.copy(weight = finalWeight, reps = r, date = date, note = cleanNote, bodyweightKg = recordBodyweight) ?: Record(exerciseId = exercise.id, weight = finalWeight, reps = r, date = date, bodyweightKg = recordBodyweight, note = cleanNote))
                    } else validationError = true
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), colors = ButtonDefaults.buttonColors(containerColor = NeonBlue), shape = RoundedCornerShape(20.dp)) { Text(if (existingRecord != null) "Valider" else "Enregistrer", color = Color.Black, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold) }
            }
        }
    }
}

@Composable
fun PremiumAddExerciseDialog(
    onDismiss: () -> Unit, onConfirm: (String, String, Boolean, Float) -> Unit,
    isSaving: Boolean = false, errorMessage: String? = null
) {
    var name by remember { mutableStateOf("") }
    var selectedCat by remember { mutableStateOf(CATEGORIES[0]) }
    var isBodyweight by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = { if (!isSaving) onDismiss() }) {
        Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(24.dp)) {
            Column(modifier = Modifier.padding(24.dp).verticalScroll(rememberScrollState())) {
                Text("Nouvel Exercice", color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold); Spacer(modifier = Modifier.height(16.dp)); OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nom") }, modifier = Modifier.fillMaxWidth(), singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = TextDarkGray)); Spacer(modifier = Modifier.height(16.dp)); Text("Catégorie", color = TextGray); Spacer(modifier = Modifier.height(8.dp))
                LazyVerticalGrid(columns = GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(150.dp)) { items(CATEGORIES) { cat -> Box(modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (cat == selectedCat) cat.color else CardBgElevated).clickable { selectedCat = cat }.padding(8.dp), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Image(painter = painterResource(id = cat.iconRes), contentDescription = null, modifier = Modifier.size(24.dp)); Text(cat.name, fontSize = 10.sp, color = if (cat == selectedCat) Color.White else TextGray) } } } }
                Spacer(modifier = Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Poids de corps", color = TextWhite, fontWeight = FontWeight.Medium)
                    Switch(checked = isBodyweight, onCheckedChange = { isBodyweight = it }, colors = SwitchDefaults.colors(checkedThumbColor = NeonBlue, checkedTrackColor = NeonBlue.copy(alpha = 0.3f), uncheckedThumbColor = TextGray, uncheckedTrackColor = DarkBg))
                }
                if (isBodyweight) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Le poids du corps se définit dans le profil.", color = TextGray, fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.height(24.dp))
                errorMessage?.let { Text(it, color = NeonRed, fontSize = 12.sp) }
                Button(enabled = !isSaving && name.isNotBlank(), onClick = {
                    if (name.isNotBlank()) {
                        onConfirm(name, selectedCat.name, isBodyweight, 0f)
                    }
                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = NeonBlue)) { Text(if (isSaving) "Enregistrement…" else "Créer", color = Color.Black) }
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditExerciseDialog(currentName: String, currentCategory: String, currentIsBodyweight: Boolean, currentBodyweightKg: Float, onDismiss: () -> Unit, onConfirm: (String, String, Boolean, Float) -> Unit) {
    var name by remember { mutableStateOf(currentName) }
    var selectedCat by remember { mutableStateOf(CATEGORIES.find { it.name == currentCategory } ?: CATEGORIES[0]) }
    var isBodyweight by remember { mutableStateOf(currentIsBodyweight) }
    Dialog(onDismissRequest = onDismiss) {
        Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(24.dp)) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text("Modifier", color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold); Spacer(modifier = Modifier.height(16.dp)); OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nom") }, modifier = Modifier.fillMaxWidth(), colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = TextDarkGray)); Spacer(modifier = Modifier.height(16.dp)); Text("Catégorie", color = TextGray)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) { items(CATEGORIES) { cat -> FilterChip(selected = cat == selectedCat, onClick = { selectedCat = cat }, label = { Text(cat.name) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = cat.color)) } }
                Spacer(modifier = Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Poids de corps", color = TextWhite, fontWeight = FontWeight.Medium)
                    Switch(checked = isBodyweight, onCheckedChange = { isBodyweight = it }, colors = SwitchDefaults.colors(checkedThumbColor = NeonBlue, checkedTrackColor = NeonBlue.copy(alpha = 0.3f), uncheckedThumbColor = TextGray, uncheckedTrackColor = DarkBg))
                }
                if (isBodyweight) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Le poids du corps se définit dans le profil.", color = TextGray, fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.height(24.dp))
                Button(onClick = {
                    if (name.isNotBlank()) {
                        val bw = if (isBodyweight) currentBodyweightKg else 0f
                        onConfirm(name, selectedCat.name, isBodyweight, bw)
                    }
                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = NeonBlue)) { Text("Mettre à jour", color = Color.Black) }
            }
        }
    }
}
