package com.example.gymtracker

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
import androidx.compose.ui.text.drawText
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
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val Hairline = Color(0xFF232327)
private val Rest = Color(0xFF2C2C31)
private val Before = Color(0xFF45454D)
private val Quiet = Color(0xFFC9C9CF)

/** Pages du rewind d'un mois. Une page sans donnée est sautée : le bilan se regarde d'une traite. */
internal enum class RewindStoryPage { Cover, Consistency, Records, Volume, Steps, Recap }
internal fun rewindPages(d: MonthlyRewindData): List<RewindStoryPage> = RewindStoryPage.entries.filter {
    when (it) {
        RewindStoryPage.Cover, RewindStoryPage.Recap -> true
        RewindStoryPage.Consistency -> d.trainingDays.isNotEmpty()
        RewindStoryPage.Records -> d.records.isNotEmpty()
        RewindStoryPage.Volume -> d.volumeKg > 0
        RewindStoryPage.Steps -> d.stepDays > 0
    }
}

/** Nombre gravé sur le disque du mois : les séances, ou les jours de marche d'un mois sans séance. */
internal fun MonthlyRewindData.plateDays(): Int = if (trainingDays.isNotEmpty()) trainingDays.size else stepDays

/** Jours du mois où au moins un des PR du bilan est tombé. */
internal fun MonthlyRewindData.recordDays(zone: ZoneId = ZoneId.systemDefault()): Set<Int> =
    records.mapTo(HashSet()) { java.time.Instant.ofEpochMilli(it.record.date).atZone(zone).dayOfMonth }.apply { retainAll(trainingDays) }

internal fun rewindMonthName(month: YearMonth): String =
    month.format(DateTimeFormatter.ofPattern("LLLL", uiLocale())).replaceFirstChar { it.titlecase(uiLocale()) }
private fun daysLabel(d: MonthlyRewindData): String =
    if (d.trainingDays.isNotEmpty()) trPlural(d.trainingDays.size, "%s jour d’entraînement", "%s jours d’entraînement") else trPlural(d.stepDays, "%s jour de marche", "%s jours de marche")
private fun percent(value: Float): String = "+ ${rewindDecimal(value)} %"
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

@Composable
internal fun MonthlyRewindScreen(data: MonthlyRewindData, activityComplete: Boolean = true, onRecalculate: (() -> Unit)? = null, onClose: () -> Unit) {
    val pages = remember(data) { rewindPages(data) }
    val pager = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Avec TalkBack, la page ne doit pas changer pendant sa lecture.
    var paused by rememberSaveable { mutableStateOf((context.getSystemService(AccessibilityManager::class.java))?.isTouchExplorationEnabled == true) }
    var holding by remember { mutableStateOf(false) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    var progress by remember { mutableFloatStateOf(0f) }
    val page = pager.settledPage.coerceAtMost(pages.lastIndex)
    val last = page == pages.lastIndex
    fun goTo(target: Int): Boolean { if (target !in pages.indices) return false; scope.launch { pager.animateScrollToPage(target) }; return true }
    LaunchedEffect(page) { progress = 0f }
    LaunchedEffect(page, paused, holding, lifecycle, pager.isScrollInProgress) {
        if (paused || holding || !lifecycle.isAtLeast(Lifecycle.State.RESUMED) || pager.isScrollInProgress || last) return@LaunchedEffect
        // Compté sur l'horloge et non avec une animation : animations système coupées, tout défilerait d'un coup.
        var before = -1L
        while (progress < 1f) withFrameMillis { now ->
            if (before >= 0) progress = (progress + (now - before) / PAGE_MS).coerceAtMost(1f)
            before = now
        }
        // Dans une autre tâche : le défilement relance cet effet et annulerait la transition.
        goTo(page + 1)
    }
    val turn by rememberUpdatedState { back: Boolean -> goTo(if (back) page - 1 else page + 1); Unit }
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
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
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
                HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { index ->
                    StoryPage(data, pages[index], index, pager, plate, activityComplete, onRecalculate, onClose)
                }
            }
        }
    }
}

@Composable
private fun StoryPage(d: MonthlyRewindData, page: RewindStoryPage, index: Int, pager: PagerState, plate: ImageBitmap?, activityComplete: Boolean, onRecalculate: (() -> Unit)?, onClose: () -> Unit) {
    val active = pager.settledPage == index
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(active) { if (active) reveal.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) else reveal.snapTo(0f) }
    val recordDays = remember(d) { d.recordDays() }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("rewind-page-${page.name}")) {
        val room = maxHeight
        val width = maxWidth
        // Sur un grand écran, les blocs respirent ; sur un petit, ils se resserrent.
        val air = ((room - 580.dp) / 4).coerceIn(0.dp, 30.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            when (page) {
                RewindStoryPage.Cover -> {
                    FittedText(rewindMonthName(d.month), 62.dp, TextWhite, FontWeight.Bold, heading = true)
                    Text("${d.month.year}", color = TextGray, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                    val side = minOf(width - 48.dp, (room - 230.dp).coerceAtLeast(240.dp))
                    Spacer(Modifier.height(((room - side - 210.dp) / 2).coerceIn(12.dp, 72.dp)))
                    IronPlate(plate, side, pager, index, { reveal.value }, Modifier.align(Alignment.CenterHorizontally))
                    Spacer(Modifier.height(((room - side - 210.dp) / 2).coerceIn(16.dp, 72.dp)))
                    Text(daysLabel(d), color = TextWhite, fontSize = 28.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.02).em)
                    comparison(d)?.let { Detail(it) }
                }
                RewindStoryPage.Consistency -> {
                    Title(tr("Tu as répondu présent."))
                    Spacer(Modifier.height(32.dp))
                    val summary = tr("Jours d’entraînement : %s.", d.trainingDays.sorted().joinToString())
                    DayBars(d.month.lengthOfMonth(), summary, reveal.value, (room * .46f).coerceIn(150.dp, 360.dp)) { day ->
                        when (day) { in recordDays -> 1f to NeonBlue; in d.trainingDays -> 1f to TextWhite; else -> .12f to Rest }
                    }
                    Spacer(Modifier.height(32.dp))
                    BigNumber("${d.trainingDays.size}", trPlural(d.trainingDays.size, "jour d’entraînement", "jours d’entraînement"), 64.dp)
                    comparison(d)?.let { Detail(it) }
                    if (d.longestStreak > 1) Detail(tr("Ta plus longue série : %s jours d’affilée.", d.longestStreak))
                    if (recordDays.isNotEmpty()) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(9.dp).background(NeonBlue))
                        Text(trPlural(recordDays.size, "%s jour avec un nouveau PR", "%s jours avec un nouveau PR"), color = Quiet, fontSize = 15.sp)
                    }
                }
                RewindStoryPage.Records -> {
                    val top = d.records.first()
                    val lift = top.record
                    Title(top.exercise.name)
                    Detail(if (d.records.size > 1) tr("Ta plus forte hausse du mois") else tr("Ton record du mois"))
                    Spacer(Modifier.height(20.dp + air))
                    val loaded = lift.weight != 0f
                    BigNumber(if (loaded) (if (top.exercise.isBodyweight && lift.weight > 0) "+" else "") + formatKgNumber(lift.weight) else "${lift.reps}", if (loaded) tr("kg × %s", lift.reps) else tr("reps"), 100.dp)
                    if (top.exercise.isBodyweight) Detail(recordLoad(top))
                    top.gainPercent?.let { gain ->
                        Spacer(Modifier.height(22.dp + air))
                        Versus(tr("Ton ancien record"), 1f / (1 + gain / 100), tr("Maintenant, %s", percent(gain)), 1f, reveal.value)
                    }
                    Spacer(Modifier.height(30.dp + air))
                    d.records.drop(1).take(3).forEach { pr -> Line(pr.exercise.name, recordLoad(pr), pr.gainPercent?.let(::percent) ?: "PR", NeonBlue) }
                    Note(if (d.records.size > 4) tr("Sur %s exercices avec un nouveau PR. Performances comparées avec la formule d’Epley.", d.records.size) else tr("Performances comparées à tout ton historique avec la formule d’Epley."))
                }
                RewindStoryPage.Volume -> {
                    Title(tr("Du travail. Du concret."))
                    Spacer(Modifier.height(20.dp + air))
                    BigNumber(rewindDecimal(d.volumeKg / 1000), tr("tonnes"), 100.dp)
                    if (d.previousVolumeKg > 0) {
                        val max = maxOf(d.volumeKg, d.previousVolumeKg)
                        val change = (d.volumeKg / d.previousVolumeKg - 1) * 100
                        Spacer(Modifier.height(22.dp + air))
                        Versus(rewindMonthName(d.month.minusMonths(1)), (d.previousVolumeKg / max).toFloat(),
                            "${rewindMonthName(d.month)}, ${if (change >= 0) "+" else "−"} ${rewindNumber(kotlin.math.abs(change))} %", (d.volumeKg / max).toFloat(), reveal.value)
                    }
                    Spacer(Modifier.height(30.dp + air))
                    val most = d.categories.maxOfOrNull { it.second } ?: 1
                    d.categories.forEach { (name, sets) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(categoryLabel(name), Modifier.weight(.36f), color = TextWhite, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            Box(Modifier.weight(.46f).height(6.dp).drawBehind { drawRect(TextWhite, size = Size(size.width * sets / most * reveal.value, size.height)) })
                            Text("${rewindNumber(sets * 100.0 / d.setCount)} %", Modifier.weight(.18f), color = Quiet, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                        }
                    }
                    Note(tr("Volume = charge × répétitions, poids du corps inclus s’il est renseigné. Répartition en nombre de séries."))
                }
                RewindStoryPage.Steps -> {
                    Title(tr("Et entre les séances ?"))
                    Spacer(Modifier.height(32.dp))
                    val max = d.dailySteps.maxOf { it ?: 0 }.coerceAtLeast(1)
                    val best = d.dailySteps.indexOf(max)
                    val summary = trPlural(d.stepDays, "Pas quotidiens du mois. %s jour renseigné.", "Pas quotidiens du mois. %s jours renseignés.")
                    // Un jour sans donnée reste un simple repère, jamais une valeur inventée.
                    DayBars(d.dailySteps.size, summary, reveal.value, (room * .44f).coerceIn(140.dp, 340.dp)) { day ->
                        d.dailySteps[day - 1]?.let { (it.toFloat() / max).coerceAtLeast(.04f) to if (day - 1 == best) NeonBlue else TextWhite } ?: (.012f to Before)
                    }
                    Spacer(Modifier.height(32.dp))
                    BigNumber(d.averageSteps?.let(::rewindNumber) ?: "—", tr("pas par jour"), 64.dp)
                    if (best >= 0) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(9.dp).background(NeonBlue))
                        Text(tr("Ton plus grand jour : %s pas, le %s.", rewindNumber(max), d.month.atDay(best + 1).format(DateTimeFormatter.ofPattern("d MMMM", uiLocale()))), color = Quiet, fontSize = 15.sp, lineHeight = 20.sp)
                    }
                    d.averageCalories?.let { Detail(tr("%s kcal actives par jour en moyenne.", rewindNumber(it))) }
                    Note(if (activityComplete) tr("Activité de cet appareil") else tr("Activité de cet appareil · données partielles"))
                }
                RewindStoryPage.Recap -> {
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
    }
}

// Même libellé que l'historique : « PDC 82,5 kg − 10 kg » pour une série assistée (et non « + -10 kg »).
private fun recordLoad(pr: RewindRecord): String =
    if (pr.exercise.isBodyweight) "${formatWeightDisplay(pr.exercise, pr.record)} × ${pr.record.reps}" else tr("%s kg × %s reps", formatKgNumber(pr.record.weight), pr.record.reps)

@Composable
private fun Title(text: String) = Text(text, color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 35.sp, letterSpacing = (-.02).em, modifier = Modifier.semantics { heading() })
@Composable
private fun Detail(text: String) = Text(text, color = Quiet, fontSize = 17.sp, lineHeight = 23.sp, modifier = Modifier.padding(top = 5.dp))
@Composable
private fun Note(text: String) = Text(text, color = TextGray, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 14.dp))

/** Un chiffre et son unité, sur la même ligne de base tant que la largeur le permet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BigNumber(value: String, unit: String, size: Dp) = FlowRow(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    FittedText(value, size, TextWhite, FontWeight.Bold, Modifier.alignByBaseline())
    Text(unit, color = Quiet, fontSize = if (size > 80.dp) 25.sp else 22.sp, fontWeight = FontWeight.Medium, modifier = Modifier.alignByBaseline())
}

/** Texte d'une ligne en taille d'affiche : fixe quelle que soit la police du téléphone, réduit s'il ne tient pas. */
@Composable
private fun FittedText(text: String, size: Dp, color: Color, weight: FontWeight, modifier: Modifier = Modifier, heading: Boolean = false) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val available = constraints.maxWidth
        val fitted = remember(text, size, available, density) {
            val wide = measurer.measure(text, TextStyle(fontWeight = weight, letterSpacing = (-.045).em, fontSize = with(density) { size.toSp() }), softWrap = false).size.width
            if (wide > available) size * (available * .98f / wide) else size
        }
        with(density) {
            Text(text, color = color, fontWeight = weight, letterSpacing = (-.045).em, fontSize = fitted.toSp(), lineHeight = (fitted * 1.08f).toSp(), maxLines = 1, softWrap = false, modifier = if (heading) Modifier.semantics { heading() } else Modifier)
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

/** Avant et maintenant, à la même échelle. */
@Composable
private fun Versus(before: String, beforeShare: Float, now: String, nowShare: Float, reveal: Float) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    @Composable fun bar(share: Float, color: Color) = Box(Modifier.fillMaxWidth().height(10.dp).drawBehind { drawRect(color, size = Size(size.width * share * reveal, size.height)) })
    Text(before, color = TextGray, fontSize = 14.sp)
    bar(beforeShare, Before)
    Text(now, color = NeonBlue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
    bar(nowShare, NeonBlue)
}

/** Le mois en barres, une par jour : [bar] donne la hauteur (de 0 à 1) et la couleur. */
@Composable
private fun DayBars(days: Int, summary: String, reveal: Float, height: Dp, bar: (Int) -> Pair<Float, Color>) {
    val measurer = rememberTextMeasurer()
    val label = TextStyle(color = TextGray, fontSize = 13.sp)
    Canvas(Modifier.fillMaxWidth().height(height + 26.dp).clearAndSetSemantics { contentDescription = summary }) {
        val slot = size.width / days
        val chart = height.toPx()
        for (day in 1..days) {
            val (share, color) = bar(day)
            // Les barres se lèvent dans l'ordre des jours.
            val risen = (reveal * 1.6f - .6f * day / days).coerceIn(0f, 1f)
            drawRect(color, Offset((day - 1) * slot + slot * .2f, chart * (1 - share * risen)), Size(slot * .6f, chart * share * risen))
        }
        for (day in listOf(1, 8, 15, 22, 29)) if (day <= days) {
            val text = measurer.measure("$day", label)
            drawText(text, topLeft = Offset(((day - .5f) * slot - text.size.width / 2).coerceIn(0f, size.width - text.size.width), chart + 8.dp.toPx()))
        }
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
        }) { drawImage(plate, dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium) }
    }
}

/** Un mois de la collection : la salle dans la lumière de la saison, la barre chargée selon les jours d'entraînement. */
@Composable
internal fun MonthRewindTile(d: MonthlyRewindData, onClick: () -> Unit) {
    val sky = monthSky(d.month)
    val label = "${rewindMonthName(d.month)} ${d.month.year}"
    val days = daysLabel(d)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = label }) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp))) { gymWindow(sky, tilePlates(d.trainingDays.size), d.month.hashCode()) }
        Text(rewindMonthName(d.month), color = TextWhite, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 10.dp).clearAndSetSemantics {})
        Text(days, color = TextGray, fontSize = 14.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
    }
}
