package com.example.gymtracker

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordsPageHeading(selected: Int, state: TopAppBarState, onSelect: (Int) -> Unit) {
    Layout(modifier = Modifier.fillMaxWidth().background(DarkBg).padding(horizontal = 24.dp).clipToBounds(), content = {
        Column(Modifier.fillMaxWidth().graphicsLayer { alpha = 1f - state.collapsedFraction }) {
        Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Records"), color = TextWhite, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                letterSpacing = (-0.8).sp, modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.EmojiEvents, null, tint = NeonPurple.copy(alpha = 0.75f), modifier = Modifier.size(25.dp))
        }
        Text(tr("Tes objectifs et tes meilleures séries"), color = TextGray, fontSize = 12.sp)
        Spacer(Modifier.height(16.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            listOf(tr("Objectifs"), tr("Mes records"), tr("Amis")).forEachIndexed { index, label ->
                Column(Modifier.selectable(selected = selected == index, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, color = if (selected == index) TextWhite else TextGray, fontSize = 14.sp,
                        fontWeight = if (selected == index) FontWeight.SemiBold else FontWeight.Medium,
                        modifier = Modifier.padding(bottom = 14.dp))
                    Box(Modifier.width(when (index) { 0 -> 62.dp; 1 -> 82.dp; else -> 38.dp }).height(3.dp)
                        .background(if (selected == index) NeonPurple else Color.Transparent, RoundedCornerShape(3.dp)))
                }
            }
        }
        HorizontalDivider(color = TextWhite.copy(alpha = 0.06f))
    }) { measurables, constraints ->
        val childConstraints = constraints.copy(minHeight = 0)
        val title = measurables[0].measure(childConstraints)
        val tabs = measurables[1].measure(childConstraints)
        val divider = measurables[2].measure(childConstraints)
        state.heightOffsetLimit = -title.height.toFloat()
        val offset = state.heightOffset.roundToInt().coerceIn(-title.height, 0)
        val visibleTitle = title.height + offset
        layout(constraints.maxWidth, visibleTitle + tabs.height + divider.height) {
            title.placeRelative(0, offset)
            tabs.placeRelative(0, visibleTitle)
            divider.placeRelative(0, visibleTitle + tabs.height)
        }
    }
}

@Composable
internal fun RecordsLevelCard(score: ProgressionScore, progress: Float, onLevels: () -> Unit) {
    Surface(color = CardBg, shape = RoundedCornerShape(24.dp), border = BorderStroke(1.dp, NeonPurple.copy(alpha = 0.18f))) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).background(NeonPurple.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.TrendingUp, null, tint = NeonPurple, modifier = Modifier.size(23.dp))
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(tr("TA PROGRESSION"), color = TextGray, fontSize = 10.sp, letterSpacing = 1.sp)
                    Text(score.level.title, color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onLevels, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(tr("Détails"), color = NeonPurple, fontSize = 12.sp)
                    Icon(Icons.Rounded.ChevronRight, tr("Voir les détails de la progression"), tint = NeonPurple, modifier = Modifier.size(18.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 22.dp), verticalAlignment = Alignment.Bottom) {
                Text("${score.points}", color = TextWhite, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(tr(" points"), color = TextGray, fontSize = 13.sp, modifier = Modifier.padding(bottom = 5.dp))
                Spacer(Modifier.weight(1f))
                Text(score.nextLevel?.let { tr("Prochain : %s", it.title) } ?: tr("Dernier niveau atteint"),
                    color = TextGray, fontSize = 11.sp, modifier = Modifier.padding(bottom = 6.dp))
            }
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 9.dp).height(6.dp).clip(CircleShape),
                color = NeonPurple, trackColor = CardBgElevated)
            Text(score.progressScale, color = TextGray, fontSize = 11.sp, modifier = Modifier.padding(top = 9.dp))
            Text(score.progressLabel,
                color = TextGray, fontSize = 11.sp, modifier = Modifier.padding(top = 9.dp))
            Text(if (score.exercises.isEmpty()) tr("Enregistre un exercice sur deux jours pour mesurer tes progrès.")
                else tr("Basé sur tes meilleures performances · ") + pluralStringResource(R.plurals.compared_exercise_count, score.exercises.size, score.exercises.size),
                color = TextGray, fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
internal fun RecordsSectionHeading(title: String, count: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, modifier = Modifier.weight(1f))
        Text(count, color = TextGray, fontSize = 11.sp)
    }
}

@Composable
internal fun RecordsCategoryChip(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    val background = if (selected) accent.copy(alpha = 0.08f) else CardBg
    val outline = if (selected) accent.copy(alpha = 0.3f) else TextWhite.copy(alpha = 0.055f)
    Box(Modifier.minimumInteractiveComponentSize(), contentAlignment = Alignment.Center) {
        Row(
            Modifier.heightIn(min = 32.dp)
                .drawBehind {
                    // Keep the antialiased fringe inside the bounds; a shape clip can
                    // otherwise cut off the partially covered pixels at rounded edges.
                    val inset = 1f
                    val bounds = Size((size.width - 2 * inset).coerceAtLeast(0f),
                        (size.height - 2 * inset).coerceAtLeast(0f))
                    val radius = (12.dp.toPx() - inset).coerceAtLeast(0f)
                    drawRoundRect(background, Offset(inset, inset), bounds, CornerRadius(radius))
                    val stroke = 1.dp.toPx()
                    val borderInset = inset + stroke / 2f
                    drawRoundRect(outline, Offset(borderInset, borderInset),
                        Size((size.width - 2 * borderInset).coerceAtLeast(0f),
                            (size.height - 2 * borderInset).coerceAtLeast(0f)),
                        CornerRadius((radius - stroke / 2f).coerceAtLeast(0f)), style = Stroke(stroke))
                }
                .clip(RoundedCornerShape(12.dp))
                .selectable(selected = selected, role = Role.Checkbox, onClick = onClick)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                color = if (selected) TextWhite else TextGray)
        }
    }
}

@Composable
internal fun GoalCardContent(
    goal: Goal, exerciseName: String?, target: String, mode: String,
    onToggle: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val successScale = remember(goal.id) { Animatable(1f) }
    val successFlash = remember(goal.id) { Animatable(0f) }
    var previouslyCompleted by remember(goal.id) { mutableStateOf(goal.isCompleted) }
    LaunchedEffect(goal.isCompleted) {
        val celebrate = goal.isCompleted && !previouslyCompleted
        previouslyCompleted = goal.isCompleted
        if (celebrate) coroutineScope {
            launch {
                successScale.animateTo(1.22f, tween(130))
                successScale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 650f))
            }
            launch {
                successFlash.snapTo(1f)
                successFlash.animateTo(0f, tween(650))
            }
        } else {
            successScale.snapTo(1f)
            successFlash.snapTo(0f)
        }
    }
    val statusBackground by animateColorAsState(
        if (goal.isCompleted) NeonGreen.copy(alpha = 0.07f) else Color.Transparent,
        animationSpec = tween(180), label = "goal-status-background")
    Surface(color = CardBg, shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, lerp(TextWhite.copy(alpha = 0.055f), NeonGreen.copy(alpha = 0.3f), successFlash.value))) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconToggleButton(checked = goal.isCompleted, onCheckedChange = { onToggle() },
                    modifier = Modifier.size(44.dp).background(statusBackground, CircleShape)) {
                    Crossfade(targetState = goal.isCompleted, animationSpec = tween(180), label = "goal-check") { completed ->
                        Icon(if (completed) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            if (completed) tr("Marquer l’objectif comme non atteint") else tr("Marquer l’objectif comme atteint"),
                            tint = if (completed) NeonGreen else TextGray, modifier = Modifier.size(24.dp).graphicsLayer {
                                scaleX = successScale.value
                                scaleY = successScale.value
                            })
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(goal.name, color = if (goal.isCompleted) TextGray else TextWhite,
                        fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                    Text(exerciseName ?: tr("Objectif personnel"), color = TextGray, fontSize = 11.sp,
                        modifier = Modifier.padding(top = 3.dp))
                }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.MoreHoriz, tr("Options de l’objectif"), tint = TextGray, modifier = Modifier.size(21.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(CardBg)) {
                        DropdownMenuItem(text = { Text(tr("Modifier"), color = TextWhite) },
                            leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = NeonBlue) }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(text = { Text(tr("Supprimer"), color = NeonRed) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = NeonRed) }, onClick = { menu = false; onDelete() })
                    }
                }
            }
            HorizontalDivider(color = TextWhite.copy(alpha = 0.045f), modifier = Modifier.padding(top = 16.dp, bottom = 13.dp))
            Text(target, color = if (goal.isCompleted) TextGray else TextWhite, fontSize = 18.sp,
                lineHeight = 25.sp, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(mode, color = TextGray, fontSize = 11.sp, modifier = Modifier.weight(1f))
                AnimatedVisibility(visible = goal.isCompleted, enter = fadeIn(tween(180)) + expandHorizontally(tween(180))) {
                    Text(tr("Atteint"), color = NeonGreen.copy(alpha = 0.85f), fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
internal fun PersonalRecordCard(
    exercise: Exercise, record: Record, weight: String, relativeTime: String, favorite: Boolean,
    icon: ImageBitmap?, onClick: () -> Unit
) {
    val category = CATEGORIES.find { it.name == exercise.category } ?: CATEGORIES.first()
    Surface(onClick = onClick, color = CardBg, shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.06f)),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).background(category.color.copy(alpha = 0.07f), RoundedCornerShape(13.dp)),
                    contentAlignment = Alignment.Center) {
                    if (icon != null) Image(icon, null, Modifier.size(29.dp))
                    else Icon(Icons.Rounded.FitnessCenter, null, tint = category.color, modifier = Modifier.size(24.dp))
                }
                Text(exercise.name, color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                    lineHeight = 22.sp, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                if (favorite) Icon(Icons.Rounded.Favorite, tr("Série favorite"), tint = NeonRed.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
                else Icon(Icons.Rounded.EmojiEvents, null, tint = Gold.copy(alpha = 0.6f), modifier = Modifier.size(18.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(weight, color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 25.sp, lineHeight = 31.sp)
                    Text(pluralStringResource(R.plurals.reps_times, record.reps, record.reps), color = TextGray,
                        fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = TextDarkGray, modifier = Modifier.size(20.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(relativeTime, color = TextGray, fontSize = 11.sp, modifier = Modifier.weight(1f))
                if (record.note != null) {
                    Icon(Icons.AutoMirrored.Rounded.Notes, null, tint = TextDarkGray, modifier = Modifier.size(14.dp))
                    Text(tr("Note"), color = TextGray, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
internal fun RecordsEmptyState(title: String, description: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).background(NeonPurple.copy(alpha = 0.07f), RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Flag, null, tint = NeonPurple.copy(alpha = 0.65f), modifier = Modifier.size(28.dp))
        }
        Text(title, color = TextWhite, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
        Text(description, color = TextGray, fontSize = 12.sp, lineHeight = 19.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
internal fun PersonalRecordSheet(
    exercise: Exercise, record: Record, weight: String, performance: String, date: String,
    favorite: Boolean, onFavorite: () -> Unit, onMedia: () -> Unit, onShare: () -> Unit, onBack: () -> Unit
) {
    Surface(color = CardBg, shape = RoundedCornerShape(28.dp), border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.07f)),
        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(0.94f)
            .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.86f)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconButton(onClick = onBack, modifier = Modifier.size(42.dp).background(CardBgElevated.copy(alpha = 0.5f), CircleShape)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Retour aux records"), tint = TextWhite, modifier = Modifier.size(20.dp))
                }
                Text(tr("RECORD PERSONNEL"), color = TextGray, fontSize = 10.sp, letterSpacing = 1.4.sp)
            }
            Spacer(Modifier.height(26.dp))
            Text(exercise.name, color = TextWhite, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
            Text(categoryLabel(exercise.category), color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
            Text(weight, color = TextWhite, fontSize = 30.sp, lineHeight = 37.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 24.dp))
            Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Répétitions"), color = TextGray, fontSize = 11.sp)
                    Text("${record.reps}", color = TextWhite, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 5.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(tr("Performance"), color = TextGray, fontSize = 11.sp)
                    Text(performance, color = NeonPurple, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 5.dp))
                }
            }
            HorizontalDivider(color = TextWhite.copy(alpha = 0.06f))
            Text(tr("Date: %s", date), color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(vertical = 16.dp))
            if (!record.note.isNullOrBlank()) {
                Surface(color = CardBgElevated.copy(alpha = 0.4f), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(tr("Notes"), color = TextWhite, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text(record.note, color = TextGray, fontSize = 12.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            OutlinedButton(onClick = onFavorite, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.09f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = if (favorite) NeonRed else TextGray)) {
                Icon(if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (favorite) tr("Retirer des Favoris") else tr("Ajouter aux Favoris"), fontSize = 12.sp)
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onMedia, modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated.copy(alpha = 0.65f), contentColor = TextWhite)) {
                    Icon(Icons.Rounded.PhotoLibrary, null, tint = NeonBlue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(tr("Média"), fontSize = 12.sp)
                }
                Button(onClick = onShare, modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonPurple.copy(alpha = 0.1f), contentColor = TextWhite)) {
                    Icon(Icons.Rounded.Share, null, tint = NeonPurple, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(tr("Partager"), fontSize = 12.sp)
                }
            }
        }
    }
}
