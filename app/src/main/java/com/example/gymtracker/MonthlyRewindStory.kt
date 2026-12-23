package com.example.gymtracker

import android.animation.ValueAnimator
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val Hairline = Color(0xFF232327)
internal val Quiet = Color(0xFFC9C9CF)

/** Pages du rewind d'un mois. Une page sans donnée est sautée : le bilan se regarde d'une traite. */
internal enum class RewindStoryPage { Cover, Records, Volume, Steps, Recap }
internal fun rewindPages(d: MonthlyRewindData): List<RewindStoryPage> = RewindStoryPage.entries.filter {
    when (it) {
        RewindStoryPage.Cover, RewindStoryPage.Recap -> true
        RewindStoryPage.Records -> d.records.isNotEmpty()
        RewindStoryPage.Volume -> d.volumeKg > 0
        RewindStoryPage.Steps -> d.stepDays > 0
    }
}

/** Nombre gravé sur le disque du mois : les séances, ou les jours de marche d'un mois sans séance. */
internal fun MonthlyRewindData.plateDays(): Int = if (trainingDays.isNotEmpty()) trainingDays.size else stepDays

internal fun rewindMonthName(month: YearMonth): String =
    month.format(DateTimeFormatter.ofPattern("LLLL", uiLocale())).replaceFirstChar { it.titlecase(uiLocale()) }
private fun daysLabel(d: MonthlyRewindData): String =
    if (d.trainingDays.isNotEmpty()) trPlural(d.trainingDays.size, "%s jour d’entraînement", "%s jours d’entraînement") else trPlural(d.stepDays, "%s jour de marche", "%s jours de marche")
internal fun percent(value: Float): String = tr("+ %s %%", rewindDecimal(value))
private fun comparison(d: MonthlyRewindData): String? {
    val gap = d.trainingDays.size - d.previousTrainingDays
    return when {
        d.previousTrainingDays == 0 || d.trainingDays.isEmpty() -> null
        gap > 0 -> trPlural(gap, "%s jour de plus que le mois précédent.", "%s jours de plus que le mois précédent.")
        gap < 0 -> trPlural(-gap, "%s jour de moins que le mois précédent.", "%s jours de moins que le mois précédent.")
        else -> tr("Autant de jours que le mois précédent.")
    }
}

private const val PAGE_MS = 7_000f
/** Hauteur des barres de progression et des boutons, sous la barre d'état. */
internal val STORY_HEADER = 63.dp

@Composable
internal fun MonthlyRewindScreen(data: MonthlyRewindData, activityComplete: Boolean = true, onRecalculate: (() -> Unit)? = null, onClose: () -> Unit) {
    val pages = remember(data) { rewindPages(data) }
    val pager = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Avec TalkBack, la page ne doit pas changer pendant sa lecture ; le calendrier du mois est montré tout de suite.
    val spoken = remember { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
    val animated = remember { ValueAnimator.areAnimatorsEnabled() }
    var paused by rememberSaveable { mutableStateOf(spoken) }
    var holding by remember { mutableStateOf(false) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val page = pager.settledPage.coerceAtMost(pages.lastIndex)
    var progress by remember(page) { mutableFloatStateOf(0f) }
    // La première page enchaîne le disque et le calendrier : elle dure un peu plus que les autres.
    val opening = page == 0 && data.trainingDays.isNotEmpty()
    val duration = if (opening) OPENING_SECONDS * 1000f else PAGE_MS
    val openingTime = {
        val t = if (opening) progress * OPENING_SECONDS else 0f
        // Animations coupées dans le téléphone : le disque, puis directement le calendrier.
        if (spoken || (!animated && t >= OPENING_ROLL)) OPENING_SECONDS else t
    }
    val last = page == pages.lastIndex
    fun goTo(target: Int): Boolean { if (target !in pages.indices) return false; scope.launch { pager.animateScrollToPage(target) }; return true }
    LaunchedEffect(page, paused, holding, lifecycle, pager.isScrollInProgress) {
        if (paused || holding || !lifecycle.isAtLeast(Lifecycle.State.RESUMED) || pager.isScrollInProgress || last) return@LaunchedEffect
        // Compté sur l'horloge et non avec une animation : animations système coupées, tout défilerait d'un coup.
        var before = -1L
        while (progress < 1f) withFrameMillis { now ->
            if (before >= 0) progress = (progress + (now - before) / duration).coerceAtMost(1f)
            before = now
        }
        // Dans une autre tâche : le défilement relance cet effet et annulerait la transition.
        goTo(page + 1)
    }
    val turn by rememberUpdatedState { back: Boolean ->
        // Un appui pendant que le disque attend le fait rouler ; en pause, le calendrier arrive d'un coup.
        if (!back && opening && openingTime() < OPENING_ROLL) progress = (if (paused) OPENING_DONE else OPENING_ROLL) / OPENING_SECONDS
        else goTo(if (back) page - 1 else page + 1)
        Unit
    }
    val plate by produceState<ImageBitmap?>(null, data) {
        val text = PlateText("${data.plateDays()}", trPlural(data.plateDays(), "jour", "jours").uppercase(uiLocale()), "TRACK",
            "${rewindMonthName(data.month)} ${data.month.year}".uppercase(uiLocale()))
        value = withContext(Dispatchers.Default) { ironPlate(1000, text) }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        RewindSystemBars(darkStatusIcons = false, darkNavigationIcons = false)
        val next = tr("Page suivante")
        val previous = tr("Page précédente")
        Box(Modifier.fillMaxSize().background(DarkBg).drawBehind {
            // Une lampe bleue derrière le disque ; elle s'éteint sur les pages de chiffres.
            val position = pager.currentPage + pager.currentPageOffsetFraction
            val lit = maxOf(1f - position, position - (pages.lastIndex - 1)).coerceIn(0f, 1f)
            if (lit > 0f) {
                val lamp = Offset(size.width * .24f, size.height * .36f)
                drawRect(Brush.radialGradient(listOf(NeonBlue.copy(alpha = .3f * lit), Color.Transparent), lamp, size.width * .8f))
            }
        }.semantics {
            customActions = listOf(CustomAccessibilityAction(next) { goTo(page + 1) }, CustomAccessibilityAction(previous) { goTo(page - 1) })
        }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val onControl = down.isConsumed
                holding = true
                val up = try { waitForUpOrCancellation() } finally { holding = false }
                // Appui bref : page suivante (ou précédente au bord gauche). Appui long : pause.
                if (!onControl && up != null && up.uptimeMillis - down.uptimeMillis < 260) { turn(up.position.x < size.width * .3f) }
            }
        }) {
            // Les décors vont de bord à bord, sous l'en-tête ; la page suivante est prête avant d'arriver.
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { index ->
                StoryPage(data, pages[index], index, pager, plate, openingTime, activityComplete, onRecalculate, onClose)
            }
            Column(Modifier.fillMaxWidth().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    repeat(pages.size) { index ->
                        Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(TextWhite.copy(alpha = .22f)).drawBehind {
                            val fill = when { index < page || (index == page && last) -> 1f; index == page -> progress; else -> 0f }
                            drawRect(TextWhite, size = Size(size.width * fill, size.height))
                        })
                    }
                }
                Row(Modifier.fillMaxWidth().padding(end = 12.dp), horizontalArrangement = Arrangement.End) {
                    IconButton(onClick = { paused = !paused }) {
                        Icon(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (paused) tr("Reprendre le défilement") else tr("Mettre en pause"), tint = Quiet)
                    }
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, tr("Fermer le rewind"), tint = TextWhite) }
                }
            }
        }
    }
}

@Composable
private fun StoryPage(d: MonthlyRewindData, page: RewindStoryPage, index: Int, pager: PagerState, plate: ImageBitmap?, openingTime: () -> Float, activityComplete: Boolean, onRecalculate: (() -> Unit)?, onClose: () -> Unit) {
    val active = pager.settledPage == index
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(active) { if (active) reveal.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) else reveal.snapTo(0f) }
    val travel = { (pager.currentPage - index + pager.currentPageOffsetFraction).coerceIn(-1f, 1f) }
    val opening = page == RewindStoryPage.Cover && d.trainingDays.isNotEmpty()
    val framed = (page == RewindStoryPage.Cover && !opening) || page == RewindStoryPage.Recap
    // La couverture et le récapitulatif commencent sous l'en-tête ; les décors passent derrière.
    BoxWithConstraints(Modifier.fillMaxSize().testTag("rewind-page-${page.name}").then(if (framed) Modifier.safeDrawingPadding().padding(top = STORY_HEADER) else Modifier)) {
        when (page) {
            RewindStoryPage.Cover -> return@BoxWithConstraints if (opening) OpeningPage(d, plate, maxWidth, maxHeight, active, openingTime, travel) { reveal.value }
                else CoverColumn(d, maxWidth, maxHeight) { side, modifier -> IronPlate(plate, side, pager, index, { reveal.value }, modifier) }
            RewindStoryPage.Records -> return@BoxWithConstraints RecordsPage(d, maxWidth, maxHeight, travel) { reveal.value }
            RewindStoryPage.Volume -> return@BoxWithConstraints VolumePage(d, maxWidth, maxHeight, travel) { reveal.value }
            RewindStoryPage.Steps -> return@BoxWithConstraints StepsPage(d, maxWidth, maxHeight, activityComplete, travel) { reveal.value }
            RewindStoryPage.Recap -> Unit
        }
        val room = maxHeight
        val width = maxWidth
        // Sur un grand écran, les blocs respirent ; sur un petit, ils se resserrent.
        val air = ((room - 580.dp) / 4).coerceIn(0.dp, 30.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            Title(tr("%s, c’est plié.", rewindMonthName(d.month)))
            Spacer(Modifier.height(24.dp))
            IronPlate(plate, minOf(230.dp, (room * .34f).coerceAtLeast(170.dp)), pager, index, { reveal.value }, Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(20.dp + air))
            if (d.volumeKg > 0) Line(tr("Volume soulevé"), null, tr("%s t", rewindDecimal(d.volumeKg / 1000)))
            if (d.setCount > 0) Line(tr("Séries"), null, rewindNumber(d.setCount))
            if (d.records.isNotEmpty()) Line(trPlural(d.records.size, "Nouveau PR", "Nouveaux PR"), null, "${d.records.size}", NeonBlue)
            d.averageSteps?.let { Line(tr("Pas par jour"), null, rewindNumber(it)) }
            if (d.stepDays == 0) Note(tr("Connecte Santé Connect depuis le podomètre pour ajouter tes pas au prochain rewind."))
            else if (!activityComplete) Note(tr("Activité de cet appareil · données partielles"))
            Spacer(Modifier.height(20.dp + air))
            Button(onClick = onClose, Modifier.fillMaxWidth().heightIn(min = 54.dp), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = TextWhite, contentColor = DarkBg)) {
                Text(tr("C’est parti pour la suite"), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            onRecalculate?.let { TextButton(onClick = it, Modifier.align(Alignment.CenterHorizontally)) { Text(tr("Recalculer"), color = TextGray) } }
        }
    }
}

/** La couverture : le mois, son disque ([plate], à la taille donnée) et le nombre de jours. */
@Composable
internal fun CoverColumn(d: MonthlyRewindData, width: Dp, room: Dp, titleModifier: Modifier = Modifier, yearModifier: Modifier = Modifier, textModifier: Modifier = Modifier, plate: @Composable (Dp, Modifier) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
        FittedText(rewindMonthName(d.month), 62.dp, TextWhite, FontWeight.Bold, titleModifier, heading = true)
        Text("${d.month.year}", yearModifier, color = TextGray, fontSize = 22.sp, fontWeight = FontWeight.Medium)
        val side = minOf(width - 48.dp, (room - 230.dp).coerceAtLeast(240.dp))
        Spacer(Modifier.height(((room - side - 210.dp) / 2).coerceIn(12.dp, 72.dp)))
        plate(side, Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(((room - side - 210.dp) / 2).coerceIn(16.dp, 72.dp)))
        Column(textModifier) {
            Text(daysLabel(d), color = TextWhite, fontSize = 28.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.02).em)
            comparison(d)?.let { Detail(it) }
        }
    }
}

// Même libellé que l'historique : « PDC 82,5 kg − 10 kg » pour une série assistée (et non « + -10 kg »).
internal fun recordLoad(pr: RewindRecord): String =
    if (pr.exercise.isBodyweight) "${formatWeightDisplay(pr.exercise, pr.record)} × ${pr.record.reps}" else tr("%s kg × %s reps", formatKgNumber(pr.record.weight), pr.record.reps)

@Composable
private fun Title(text: String) = Text(text, color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 35.sp, letterSpacing = (-.02).em, modifier = Modifier.semantics { heading() })
@Composable
private fun Detail(text: String) = Text(text, color = Quiet, fontSize = 17.sp, lineHeight = 23.sp, modifier = Modifier.padding(top = 5.dp))
@Composable
private fun Note(text: String) = Text(text, color = TextGray, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 14.dp))

/** Texte d'une ligne en taille d'affiche : fixe quelle que soit la police du téléphone, réduit s'il ne tient pas. */
@Composable
internal fun FittedText(text: String, size: Dp, color: Color, weight: FontWeight, modifier: Modifier = Modifier, heading: Boolean = false, font: FontFamily? = null) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = TextStyle(fontWeight = weight, letterSpacing = when { font != null -> (-.01).em; size > 30.dp -> (-.045).em; else -> 0.em }, fontFamily = font)
    BoxWithConstraints(modifier) {
        val available = constraints.maxWidth
        val fitted = remember(text, size, available, density, style) {
            val wide = measurer.measure(text, style.copy(fontSize = with(density) { size.toSp() }), softWrap = false).size.width
            if (wide > available) size * (available * .98f / wide) else size
        }
        with(density) {
            Text(text, color = color, style = style.copy(fontSize = fitted.toSp(), lineHeight = (fitted * 1.08f).toSp()), maxLines = 1, softWrap = false, modifier = if (heading) Modifier.semantics { heading() } else Modifier)
        }
    }
}

/** Une ligne de relevé, séparée de la suivante par un filet. */
@Composable
private fun Line(label: String, detail: String?, value: String, color: Color = TextWhite) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.drawBehind { drawRect(Hairline, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }.padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, color = TextWhite, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
            detail?.let { Text(it, color = TextGray, fontSize = 14.sp, lineHeight = 18.sp) }
        }
        Text(value, color = color, fontSize = 21.sp, fontWeight = FontWeight.Bold)
    }
}

/** Le disque du mois, qui entre et sort de la page en roulant. */
@Composable
private fun IronPlate(plate: ImageBitmap?, side: Dp, pager: PagerState, index: Int, reveal: () -> Float, modifier: Modifier) {
    Box(modifier.size(side)) {
        if (plate != null) Canvas(Modifier.fillMaxSize().graphicsLayer {
            val travel = (pager.currentPage - index + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
            // Rouler sans glisser : l'angle suit la distance parcourue. À l'arrivée, un dernier élan.
            rotationZ = Math.toDegrees(-travel * pager.layoutInfo.pageSize / (this.size.width / 2.0)).toFloat() - (1f - reveal()) * 40f
        }) { drawImage(plate, dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium) }
    }
}

/** Un mois de la collection : la barre devant le ciel de la saison, chargée selon les jours d'entraînement. */
@Composable
internal fun MonthRewindTile(d: MonthlyRewindData, onClick: () -> Unit) {
    val context = LocalContext.current
    val name = monthIconName(d.month, d.trainingDays.size)
    val icon by produceState(monthIcons.get(name), name) {
        value = monthIcons.get(name) ?: withContext(Dispatchers.IO) { rewindSprite(context, name) }.also { monthIcons.put(name, it) }
    }
    val label = "${rewindMonthName(d.month)} ${d.month.year}"
    val days = d.trainingDays.size
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = label }) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(CardBg)) {
            icon?.let { drawImage(it, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium) }
        }
        FittedText(rewindMonthName(d.month), with(LocalDensity.current) { 16.sp.toDp() }, TextWhite, FontWeight.Bold, Modifier.padding(start = 2.dp, end = 2.dp, top = 8.dp).clearAndSetSemantics {})
        Text(if (days > 0) trPlural(days, "%s jour", "%s jours") else daysLabel(d), color = TextGray, fontSize = 14.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 2.dp, bottom = 6.dp))
    }
}
