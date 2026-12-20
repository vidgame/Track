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
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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


// --- Actions des notifications du minuteur ---
class TimerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TimerManager.restore(context, resume = false)
        when (intent.action) {
            "PAUSE_TIMER" -> TimerManager.pauseTimer(context)
            "RESUME_TIMER" -> TimerManager.resumeTimer(context)
            "STOP_TIMER" -> TimerManager.resetTimer(context)
            "FINISH_TIMER" -> TimerManager.finishTimer(context)
            "RESTART_TIMER" -> {
                TimerManager.setTimer(context, TimerManager.timerTotal.intValue)
                TimerManager.resumeTimer(context)
            }
        }
    }
}

// --- Écran du minuteur ---
/** Without the exact-alarm permission (default on Android 14+), the end of rest can ring late. */
@Composable
private fun ExactAlarmNotice() {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var canRingOnTime by remember { mutableStateOf(TimerManager.canRingOnTime(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) canRingOnTime = TimerManager.canRingOnTime(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    if (canRingOnTime) return
    Card(
        colors = CardDefaults.cardColors(containerColor = NeonOrange.copy(alpha = 0.12f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(tr("La fin du repos peut sonner en retard quand l’app est en arrière-plan."), color = TextWhite, fontSize = 13.sp)
            TextButton(onClick = { openExactAlarmSettings(context) }) {
                Text(tr("Autoriser les alarmes exactes"), color = NeonOrange, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimerScreen() {
    val context = LocalContext.current
    var showManualDialog by remember { mutableStateOf(false) }

    val timerRemaining = TimerManager.timerRemaining.intValue
    val timerTotal = TimerManager.timerTotal.intValue
    val isTimerRunning = TimerManager.isTimerRunning.value
    val isTimerMuted = TimerManager.isTimerMuted.value

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(tr("Minuteur"), fontWeight = FontWeight.Bold, color = TextWhite) },
                actions = { IconButton(onClick = { TimerManager.setMuted(context, !isTimerMuted) }) { Icon(if (isTimerMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp, if (isTimerMuted) tr("Réactiver le son") else tr("Couper le son"), tint = if (isTimerMuted) TextGray else NeonOrange) } },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = DarkBg)
            )
        },
        containerColor = DarkBg
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(modifier = Modifier.height(12.dp))
            ExactAlarmNotice()
            Spacer(modifier = Modifier.weight(0.6f))

            val progress = if (timerTotal > 0) timerRemaining.toFloat() / timerTotal else 0f
            var smoothProgress by remember { mutableStateOf(progress) }
            LaunchedEffect(timerTotal, isTimerRunning, timerRemaining) {
                if (timerTotal <= 0) {
                    smoothProgress = 0f
                    return@LaunchedEffect
                }
                if (!isTimerRunning) {
                    smoothProgress = progress
                    return@LaunchedEffect
                }
                while (isTimerRunning && timerRemaining > 0) {
                    withFrameNanos {
                        val now = System.currentTimeMillis()
                        val remainingMs = (TimerManager.targetEndTimeMs.longValue - now).coerceAtLeast(0L)
                        val p = remainingMs.toFloat() / (timerTotal * 1000f)
                        smoothProgress = p.coerceIn(0f, 1f)
                    }
                }
            }
            val animatedProgress by animateFloatAsState(
                targetValue = smoothProgress,
                animationSpec = tween(120, easing = LinearEasing),
                label = "timerProgress"
            )
            val ringColor = if (timerRemaining == 0 && timerTotal > 0) NeonGreen else NeonOrange
            val stateLabel = when {
                timerTotal == 0 -> tr("Choisis un temps")
                timerRemaining == 0 -> tr("Terminé")
                isTimerRunning -> tr("En cours")
                else -> tr("En pause")
            }
            val mainIcon = if (timerRemaining == 0 && timerTotal > 0) Icons.Default.Refresh else if (isTimerRunning) Icons.Default.Pause else Icons.Default.PlayArrow
            val mainLabel = if (timerRemaining == 0 && timerTotal > 0) tr("Relancer") else if (isTimerRunning) tr("Pause@@bouton du minuteur") else tr("Démarrer")

            val quickSet: (Int) -> Unit = { seconds ->
                TimerManager.setTimer(context, seconds)
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = CardBgElevated),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().padding(20.dp).clickable { showManualDialog = true }
                ) {
                    Canvas(modifier = Modifier.size(240.dp)) {
                        drawArc(color = DarkBg, startAngle = -90f, sweepAngle = 360f, useCenter = false, style = Stroke(14.dp.toPx(), cap = StrokeCap.Round))
                        drawArc(color = ringColor, startAngle = -90f, sweepAngle = 360f * animatedProgress, useCenter = false, style = Stroke(14.dp.toPx(), cap = StrokeCap.Round))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val min = timerRemaining / 60
                        val sec = timerRemaining % 60
                        Text(text = String.format(Locale.ROOT, "%02d:%02d", min, sec), color = TextWhite, fontSize = 68.sp, fontWeight = FontWeight.ExtraBold)
                        Text(stateLabel, color = if (timerRemaining == 0 && timerTotal > 0) NeonGreen else TextGray, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Column(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        QuickAdjustButtonIcon(
                            icon = Icons.Rounded.FastRewind,
                            label = tr("Retirer 10 secondes"),
                            doubleTapLabel = tr("Retirer 30 secondes"),
                            onTap = { TimerManager.addTimeToTimer(context, -10) },
                            onDoubleTap = { TimerManager.addTimeToTimer(context, -30) }
                        )
                    }
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        CenterActionButton(
                            icon = mainIcon,
                            label = mainLabel,
                            onClick = {
                                if (timerRemaining == 0 && timerTotal > 0) {
                                    TimerManager.setTimer(context, timerTotal)
                                    TimerManager.resumeTimer(context)
                                } else if (isTimerRunning) {
                                    TimerManager.pauseTimer(context)
                                } else {
                                    TimerManager.resumeTimer(context)
                                }
                            },
                            color = ringColor
                        )
                    }
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        QuickAdjustButtonIcon(
                            icon = Icons.Rounded.FastForward,
                            label = tr("Ajouter 10 secondes"),
                            doubleTapLabel = tr("Ajouter 30 secondes"),
                            onTap = { TimerManager.addTimeToTimer(context, 10) },
                            onDoubleTap = { TimerManager.addTimeToTimer(context, 30) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text("-10s / -30s", color = TextDarkGray, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    }
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) { }
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text("+10s / +30s", color = TextDarkGray, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(40.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PresetButton("1m 30s") { quickSet(90) }
                PresetButton("2 min") { quickSet(120) }
                PresetButton("3 min") { quickSet(180) }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = { TimerManager.resetTimer(context) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = CardBgElevated.copy(alpha = 0.25f))
            ) { Text(tr("Réinitialiser"), color = TextGray, fontSize = 12.sp) }
            Spacer(modifier = Modifier.weight(1f))
        }
    }

    if (showManualDialog) ManualTimeDialog(onDismiss = { showManualDialog = false }, onConfirm = { seconds -> TimerManager.setTimer(context, seconds); showManualDialog = false })
}

@Composable
fun RowScope.PresetButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
        colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        Text(label, color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
fun QuickAdjustButtonIcon(icon: ImageVector, label: String, doubleTapLabel: String, onTap: () -> Unit, onDoubleTap: () -> Unit) {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(CardBgElevated, NeonOrange.copy(alpha = 0.18f))))
            .border(1.dp, NeonOrange.copy(alpha = 0.35f), CircleShape)
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onDoubleTap() }, onTap = { onTap() }) }
            // Le double appui est un geste : TalkBack l'expose comme action personnalisée.
            .semantics {
                role = Role.Button
                contentDescription = label
                onClick(label) { onTap(); true }
                customActions = listOf(CustomAccessibilityAction(doubleTapLabel) { onDoubleTap(); true })
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = TextWhite, modifier = Modifier.size(26.dp))
    }
}

@Composable
fun CenterActionButton(icon: ImageVector, label: String, onClick: () -> Unit, color: Color) {
    Button(
        onClick = onClick,
        modifier = Modifier.size(72.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = color)
    ) { Icon(icon, label, tint = Color.Black, modifier = Modifier.size(34.dp)) }
}

@Composable
fun ManualTimeDialog(onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var min by remember { mutableStateOf("") }; var sec by remember { mutableStateOf("") }
    var invalidDuration by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(24.dp)) {
            Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("Temps Personnalisé"), color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    OutlinedTextField(value = min, onValueChange = { min = it }, label = { Text(tr("Min")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f), shape = RoundedCornerShape(16.dp), colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonOrange))
                    OutlinedTextField(value = sec, onValueChange = { sec = it }, label = { Text(tr("Sec")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f), shape = RoundedCornerShape(16.dp), colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonOrange))
                }
                Spacer(modifier = Modifier.height(32.dp))
                if (invalidDuration) {
                    Text(tr("Saisis une durée valide supérieure à zéro."), color = NeonRed, fontSize = 12.sp)
                    Spacer(Modifier.height(12.dp))
                }
                Button(onClick = {
                    val duration = parseTimerDuration(min, sec)
                    if (duration == null) invalidDuration = true else onConfirm(duration)
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp), colors = ButtonDefaults.buttonColors(containerColor = NeonOrange), shape = RoundedCornerShape(16.dp)) { Text(tr("Appliquer"), color = Color.Black, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
