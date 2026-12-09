package com.example.gymtracker

import android.content.SharedPreferences
import android.graphics.drawable.Icon
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.*
import kotlin.math.roundToInt

private const val TIMER_BUBBLE_X_KEY = "timer_bubble_x"
private const val TIMER_BUBBLE_Y_KEY = "timer_bubble_y"

private data class NormalizedBubblePosition(val x: Float, val y: Float)

private fun loadTimerBubblePosition(prefs: SharedPreferences): NormalizedBubblePosition {
    return NormalizedBubblePosition(
        x = prefs.getFloat(TIMER_BUBBLE_X_KEY, 0f),
        y = prefs.getFloat(TIMER_BUBBLE_Y_KEY, 1f)
    )
}

private fun saveTimerBubblePosition(prefs: SharedPreferences, position: NormalizedBubblePosition) {
    prefs.edit {
        putFloat(TIMER_BUBBLE_X_KEY, position.x.coerceIn(0f, 1f))
        putFloat(TIMER_BUBBLE_Y_KEY, position.y.coerceIn(0f, 1f))
    }
}


@Composable
internal fun DraggableTimerBubble(
    currentScreen: MainTab,
    timerRemaining: Int,
    timerTotal: Int,
    isTimerRunning: Boolean,
    prefs: SharedPreferences,
    onOpenTimer: () -> Unit
) {
    if (currentScreen == MainTab.Timer) return
    if (!(timerRemaining > 0 || (timerRemaining == 0 && timerTotal > 0))) return

    val context = LocalContext.current
    val density = LocalDensity.current
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val bubblePosition = remember { mutableStateOf(loadTimerBubblePosition(prefs)) }
    var bubbleOffsetPx by remember { mutableStateOf<Offset?>(null) }
    var bubbleSize by remember { mutableStateOf(IntSize.Zero) }

    fun normalizedToOffset(position: NormalizedBubblePosition): Offset {
        val marginPx = with(density) { 12.dp.toPx() }
        val usableWidth = (containerSize.width - bubbleSize.width - marginPx * 2f).coerceAtLeast(0f)
        val usableHeight = (containerSize.height - bubbleSize.height - marginPx * 2f).coerceAtLeast(0f)
        val x = marginPx + position.x.coerceIn(0f, 1f) * usableWidth
        val y = marginPx + position.y.coerceIn(0f, 1f) * usableHeight
        return Offset(x, y)
    }

    fun offsetToNormalized(offset: Offset): NormalizedBubblePosition {
        val marginPx = with(density) { 12.dp.toPx() }
        val usableWidth = (containerSize.width - bubbleSize.width - marginPx * 2f).coerceAtLeast(0f)
        val usableHeight = (containerSize.height - bubbleSize.height - marginPx * 2f).coerceAtLeast(0f)
        val x = if (usableWidth > 0f) ((offset.x - marginPx) / usableWidth).coerceIn(0f, 1f) else 0f
        val y = if (usableHeight > 0f) ((offset.y - marginPx) / usableHeight).coerceIn(0f, 1f) else 1f
        return NormalizedBubblePosition(x, y)
    }

    val bubbleOffset = bubbleOffsetPx ?: normalizedToOffset(bubblePosition.value)
    val currentBubbleOffset by rememberUpdatedState(bubbleOffset)
    val timeText = if (timerRemaining == 0 && timerTotal > 0) tr("Terminé") else String.format(Locale.ROOT, "%02d:%02d", timerRemaining / 60, timerRemaining % 60)
    val stateText = if (timerRemaining == 0 && timerTotal > 0) tr("Repos fini") else if (isTimerRunning) tr("En cours") else tr("Pause@@état du minuteur")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(20f)
            .onSizeChanged { containerSize = it }
            .pointerInput(containerSize, bubbleSize) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val bubbleBounds = Rect(
                        currentBubbleOffset.x,
                        currentBubbleOffset.y,
                        currentBubbleOffset.x + bubbleSize.width,
                        currentBubbleOffset.y + bubbleSize.height
                    )
                    if (!bubbleBounds.contains(down.position)) return@awaitEachGesture
                    val pointerId = down.id

                    val tapResult = withTimeoutOrNull(500L) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: continue
                            if (change.changedToUpIgnoreConsumed()) {
                                return@withTimeoutOrNull !change.isConsumed
                            }
                        }
                    }

                    if (tapResult == true) {
                        onOpenTimer()
                        return@awaitEachGesture
                    }
                    if (tapResult != null) return@awaitEachGesture

                    bubbleOffsetPx = currentBubbleOffset
                    var lastPosition = down.position
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: continue
                        val currentPosition = change.position
                        val delta = currentPosition - lastPosition
                        if (delta != Offset.Zero) {
                            val currentOffset = bubbleOffsetPx ?: bubbleOffset
                            val marginPx = with(density) { 12.dp.toPx() }
                            val maxX = (containerSize.width - bubbleSize.width - marginPx * 2f).coerceAtLeast(0f)
                            val maxY = (containerSize.height - bubbleSize.height - marginPx * 2f).coerceAtLeast(0f)
                            val nextX = (currentOffset.x + delta.x).coerceIn(marginPx, marginPx + maxX)
                            val nextY = (currentOffset.y + delta.y).coerceIn(marginPx, marginPx + maxY)
                            bubbleOffsetPx = Offset(nextX, nextY)
                            lastPosition = currentPosition
                        }
                        if (change.changedToUpIgnoreConsumed()) {
                            val finalOffset = bubbleOffsetPx ?: bubbleOffset
                            bubblePosition.value = offsetToNormalized(finalOffset)
                            saveTimerBubblePosition(prefs, bubblePosition.value)
                            bubbleOffsetPx = null
                            break
                        }
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset(bubbleOffset.x.roundToInt(), bubbleOffset.y.roundToInt()) }
                .onSizeChanged { bubbleSize = it }
                // Le glisser n'est pas accessible avec TalkBack : mêmes possibilités par actions.
                .semantics(mergeDescendants = false) {
                    contentDescription = tr("Minuteur de repos : %s, %s", timeText, stateText)
                    onClick(label = tr("Ouvrir le minuteur")) { onOpenTimer(); true }
                    fun move(dx: Float, dy: Float): Boolean {
                        val current = bubblePosition.value
                        bubblePosition.value = NormalizedBubblePosition((current.x + dx).coerceIn(0f, 1f), (current.y + dy).coerceIn(0f, 1f))
                        saveTimerBubblePosition(prefs, bubblePosition.value)
                        return true
                    }
                    customActions = listOf(
                        CustomAccessibilityAction(tr("Déplacer vers le haut")) { move(0f, -0.25f) },
                        CustomAccessibilityAction(tr("Déplacer vers le bas")) { move(0f, 0.25f) },
                        CustomAccessibilityAction(tr("Déplacer vers la gauche")) { move(-1f, 0f) },
                        CustomAccessibilityAction(tr("Déplacer vers la droite")) { move(1f, 0f) }
                    )
                }
                .clip(RoundedCornerShape(999.dp))
                .background(CardBgElevated.copy(alpha = 0.9f))
                .border(1.dp, NeonOrange.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Timer, null, tint = if (timerRemaining == 0) NeonGreen else NeonOrange, modifier = Modifier.size(16.dp))
                Text(timeText, color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(stateText, color = TextGray, fontSize = 11.sp)
                Spacer(modifier = Modifier.width(6.dp))
                if (timerRemaining == 0 && timerTotal > 0) {
                    IconButton(onClick = { TimerManager.setTimer(context, timerTotal); TimerManager.resumeTimer(context) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Refresh, tr("Relancer le minuteur"), tint = NeonGreen, modifier = Modifier.size(14.dp))
                    }
                    IconButton(onClick = { TimerManager.resetTimer(context) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Close, tr("Fermer le minuteur"), tint = TextGray, modifier = Modifier.size(14.dp))
                    }
                } else {
                    IconButton(onClick = { if (isTimerRunning) TimerManager.pauseTimer(context) else TimerManager.resumeTimer(context) }, modifier = Modifier.size(48.dp)) {
                        Icon(if (isTimerRunning) Icons.Default.Pause else Icons.Default.PlayArrow, if (isTimerRunning) tr("Mettre le minuteur en pause") else tr("Reprendre le minuteur"), tint = NeonOrange, modifier = Modifier.size(14.dp))
                    }
                    IconButton(onClick = { TimerManager.resetTimer(context) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Stop, tr("Arrêter le minuteur"), tint = TextGray, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
    }
}
