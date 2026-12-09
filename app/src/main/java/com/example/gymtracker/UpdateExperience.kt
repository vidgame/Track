package com.example.gymtracker

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

@Composable
internal fun UpdateAnnouncementDialog(
    version: String, title: String, subtitle: String, notes: String,
    primaryLabel: String, onPrimary: () -> Unit, onDismiss: () -> Unit,
    installed: Boolean = false, currentVersion: String? = null,
    primaryEnabled: Boolean = true, secondaryLabel: String? = null,
    status: @Composable () -> Unit = {}
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        UpdatePresentation(version, title, subtitle, notes, primaryLabel, onPrimary,
            Modifier.padding(horizontal = 18.dp, vertical = 24.dp), installed, currentVersion,
            primaryEnabled, onDismiss, secondaryLabel, status)
    }
}

/** Shared by installed release notes, recommended updates and the mandatory update screen. */
@Composable
internal fun UpdatePresentation(
    version: String, title: String, subtitle: String, notes: String,
    primaryLabel: String, onPrimary: () -> Unit,
    modifier: Modifier = Modifier, installed: Boolean = false,
    currentVersion: String? = null, primaryEnabled: Boolean = true,
    onDismiss: (() -> Unit)? = null, secondaryLabel: String? = null,
    status: @Composable () -> Unit = {}
) {
    val scroll = rememberScrollState()
    Surface(modifier.widthIn(max = 520.dp).fillMaxWidth(), color = CardBg,
        shape = RoundedCornerShape(28.dp), border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.09f))) {
        Column(Modifier.heightIn(max = 760.dp)) {
            Box(Modifier.weight(1f, fill = false)) {
            Column(Modifier.verticalScroll(scroll).padding(end = if (scroll.maxValue > 0) 20.dp else 0.dp)) {
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(NeonBlue.copy(alpha = 0.14f), CardBg))).padding(24.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("TRACK", color = TextWhite, fontSize = 12.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Black,
                            modifier = Modifier.weight(1f))
                        if (onDismiss != null) IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.Close, if (installed) tr("Fermer les nouveautés") else tr("Reporter la mise à jour"), tint = TextGray, modifier = Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.size(56.dp).background(NeonBlue.copy(alpha = 0.13f), RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                        Icon(if (installed) Icons.Default.Check else Icons.Default.SystemUpdate, null, tint = NeonBlue, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.height(20.dp))
                    Text(if (installed) tr("MISE À JOUR INSTALLÉE") else tr("NOUVELLE VERSION"), color = NeonBlue,
                        fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                    Text(title, color = TextWhite, fontSize = 28.sp, lineHeight = 33.sp, letterSpacing = (-0.7).sp,
                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                    Text(subtitle, color = TextGray, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 10.dp))
                    Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (currentVersion != null) {
                            Text(currentVersion, color = TextGray, fontSize = 12.sp)
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = TextGray, modifier = Modifier.size(14.dp))
                        }
                        Surface(color = NeonBlue.copy(alpha = 0.12f), shape = CircleShape) {
                            Text(version, color = NeonBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                        }
                    }
                }
                if (notes.isNotBlank()) Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HorizontalDivider(color = TextWhite.copy(alpha = 0.07f), modifier = Modifier.padding(bottom = 8.dp))
                    Text(if (installed) tr("À découvrir dans cette version") else tr("Dans cette mise à jour"), color = TextWhite,
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    val lines = notes.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
                    fun isBullet(line: String) = line.startsWith("- ") || line.startsWith("• ") || line.startsWith("* ")
                    lines.forEachIndexed { index, line ->
                        val heading = line.startsWith("#") || line.endsWith(":") ||
                            (!isBullet(line) && lines.getOrNull(index + 1)?.let(::isBullet) == true)
                        val text = line.removePrefix("- ").removePrefix("• ").removePrefix("* ").trimStart('#', ' ').trim('*')
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (!heading) Box(Modifier.padding(top = 8.dp).size(5.dp).background(NeonBlue, CircleShape))
                            Text(text, color = if (heading) TextWhite else TextGray, fontSize = 13.sp, lineHeight = 21.sp,
                                fontWeight = if (heading) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
                Column(Modifier.padding(horizontal = 24.dp)) { status() }
            }
            if (scroll.maxValue > 0) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                UpdateScrollSlider(scroll, Modifier.fillMaxHeight().width(32.dp))
            }
            }
            Column(Modifier.fillMaxWidth().background(CardBg).padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(onClick = onPrimary, enabled = primaryEnabled, shape = RoundedCornerShape(15.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = DarkBg,
                        disabledContainerColor = CardBgElevated, disabledContentColor = TextGray)) {
                    Text(primaryLabel, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, modifier = Modifier.size(18.dp))
                }
                if (secondaryLabel != null && onDismiss != null) TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(secondaryLabel, color = TextGray, fontSize = 13.sp)
                }
            }
        }
    }
}

/** A draggable vertical scroll control beside the release notes. */
@Composable
private fun UpdateScrollSlider(scroll: ScrollState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val progress = (scroll.value.toFloat() / scroll.maxValue.coerceAtLeast(1)).coerceIn(0f, 1f)
    fun setScroll(fraction: Float) {
        scope.launch { scroll.scrollTo((fraction.coerceIn(0f, 1f) * scroll.maxValue).toInt()) }
    }
    Canvas(modifier
        .semantics {
            contentDescription = tr("Progression du défilement")
            progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
            setProgress { setScroll(it); true }
        }
        .pointerInput(scroll.maxValue) {
            detectTapGestures { offset ->
                val inset = 12.dp.toPx()
                val thumbHeight = 40.dp.toPx().coerceAtMost((size.height - 2 * inset).coerceAtLeast(0f))
                val travel = (size.height - 2 * inset - thumbHeight).coerceAtLeast(1f)
                setScroll((offset.y - inset - thumbHeight / 2) / travel)
            }
        }
        .pointerInput(scroll.maxValue) {
            detectDragGestures(
                onDragStart = { offset ->
                    val inset = 12.dp.toPx()
                    val thumbHeight = 40.dp.toPx().coerceAtMost((size.height - 2 * inset).coerceAtLeast(0f))
                    val travel = (size.height - 2 * inset - thumbHeight).coerceAtLeast(1f)
                    setScroll((offset.y - inset - thumbHeight / 2) / travel)
                },
                onDrag = { change, _ ->
                    val inset = 12.dp.toPx()
                    val thumbHeight = 40.dp.toPx().coerceAtMost((size.height - 2 * inset).coerceAtLeast(0f))
                    val travel = (size.height - 2 * inset - thumbHeight).coerceAtLeast(1f)
                    setScroll((change.position.y - inset - thumbHeight / 2) / travel)
                    change.consume()
                }
            )
        }) {
        val inset = 12.dp.toPx()
        val trackHeight = (size.height - 2 * inset).coerceAtLeast(0f)
        val thumbHeight = 40.dp.toPx().coerceAtMost(trackHeight)
        val trackWidth = 4.dp.toPx()
        val thumbWidth = 6.dp.toPx()
        drawRoundRect(CardBgElevated, topLeft = Offset((size.width - trackWidth) / 2, inset),
            size = Size(trackWidth, trackHeight), cornerRadius = CornerRadius(trackWidth / 2))
        drawRoundRect(NeonBlue, topLeft = Offset((size.width - thumbWidth) / 2, inset + (trackHeight - thumbHeight) * progress),
            size = Size(thumbWidth, thumbHeight), cornerRadius = CornerRadius(thumbWidth / 2))
    }
}
