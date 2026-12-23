package com.example.gymtracker

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Police étroite et massive des titres et des grands chiffres du rewind. */
internal val RewindDisplay = FontFamily(Font(R.font.rewind_display, FontWeight.Black))

/** Hauteur, dans le décor, où commencent le disque et la kettlebell. */
private const val OBJECT_TOP = 152f

// Une couleur de lampe par page.
private val LampGreen = Color(0xFF2FE39B)
private val LampGold = Color(0xFFFFC21F)
private val LampViolet = Color(0xFFB689FF)
private val LampOrange = Color(0xFFFF8A3A)

private fun monthInSentence(month: YearMonth): String = month.format(DateTimeFormatter.ofPattern("LLLL", uiLocale()))

/** Une valeur qui arrive à son tour, le [index]-ième sur [count], pendant que [reveal] va de 0 à 1. */
private fun turn(reveal: Float, index: Int, count: Int): Float = (reveal * 1.6f - .6f * index / count).coerceIn(0f, 1f)

/**
 * Une page posée sur son décor. [unit] est la taille à l'écran d'une unité du décor : le texte de [content]
 * commence à [textAt] unités du haut, sous l'objet. Trop long (petit écran, grande police), tout défile ensemble.
 */
@Composable
private fun ScenePage(
    scene: RewindScene, engraving: Engraving?, description: String?, width: Dp, height: Dp, travel: () -> Float, reveal: () -> Float,
    title: String?, textAt: Float, shade: Float, scroll: ScrollState = rememberScrollState(), onScene: @Composable BoxScope.(unit: Dp) -> Unit = {}, content: @Composable ColumnScope.(unit: Dp) -> Unit
) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, scene, engraving) { value = withContext(Dispatchers.Default) { rewindScene(context, scene, engraving) } }
    val natural = minOf(height / SCENE_HEIGHT, width / 375f).coerceAtLeast(minOf(width, 600.dp) / SCENE_WIDTH)
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val header = insets.calculateTopPadding() + STORY_HEADER
    val titleSize = 35.dp * natural.value.coerceIn(.8f, 1.2f)
    val titleEnd = header + titleSize * 1.12f
    // Écran court : le décor descend sous le titre et rétrécit d'autant, sans repousser le texte du bas.
    val crowded = title != null && titleEnd > natural * OBJECT_TOP
    val unit = if (crowded) ((natural * textAt - titleEnd) / (textAt - OBJECT_TOP)).coerceAtLeast(minOf(width, 600.dp) / SCENE_WIDTH) else natural
    val drop = if (crowded) titleEnd - unit * OBJECT_TOP else 0.dp
    Box(Modifier.fillMaxSize().clipToBounds().verticalScroll(scroll)) {
        Box(Modifier.fillMaxWidth().heightIn(min = height)) {
            Box(Modifier.align(Alignment.TopCenter).offset(y = drop).requiredSize(unit * SCENE_WIDTH, unit * SCENE_HEIGHT).then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    // Le décor glisse un peu moins vite que la page, et s'approche à l'arrivée.
                    val margin = ((size.width - width.toPx()) / 2).coerceAtLeast(0f)
                    translationX = travel() * margin * .5f
                    val near = 1f + .04f * (1f - reveal())
                    scaleX = near; scaleY = near
                }) {
                    Canvas(Modifier.fillMaxSize()) { image?.let { drawImage(it, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium) } }
                    if (image != null) onScene(unit)
                }
                Canvas(Modifier.fillMaxSize()) {
                    val from = size.height * (textAt - 40) / SCENE_HEIGHT
                    // Le noir va jusqu'au bout : la page peut continuer sous le décor.
                    drawRect(Brush.verticalGradient(0f to DarkBg.copy(alpha = 0f), .35f to DarkBg.copy(alpha = shade), .8f to DarkBg.copy(alpha = shade), 1f to DarkBg, startY = from, endY = size.height), Offset(0f, from), Size(size.width, size.height - from))
                    if (drop > 0.dp) drawRect(Brush.verticalGradient(listOf(DarkBg, DarkBg.copy(alpha = 0f)), endY = size.height * .2f), size = Size(size.width, size.height * .2f))
                    if (size.width < width.toPx()) drawRect(Brush.horizontalGradient(0f to DarkBg, .15f to DarkBg.copy(alpha = 0f), .85f to DarkBg.copy(alpha = 0f), 1f to DarkBg))
                }
            }
            title?.let { FittedText(it, titleSize, TextWhite, FontWeight.Black, Modifier.align(Alignment.TopCenter).widthIn(max = 520.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = header - 2.dp), heading = true, font = RewindDisplay) }
            Column(Modifier.align(Alignment.TopCenter).widthIn(max = 520.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = drop + unit * textAt, bottom = insets.calculateBottomPadding() + 14.dp)) { content(unit) }
        }
    }
}

/** Le mois accroché au mur de la salle : un disque par jour d'entraînement, une broche vide sinon. [time] est celui de l'[OpeningPage]. */
@Composable
internal fun MonthCalendar(d: MonthlyRewindData, width: Dp, height: Dp, sprites: Pair<ImageBitmap, ImageBitmap>?, scroll: ScrollState, travel: () -> Float, time: () -> Float, onFirstPeg: (PegSpot) -> Unit) {
    val header = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() + STORY_HEADER
    val bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding() + 14.dp
    val largeText = LocalDensity.current.fontScale > 1.15f
    fun Modifier.appearing(from: Float) = graphicsLayer { alpha = span(time(), OPENING_ROLL + from, OPENING_ROLL + from + .6f) }
    ScenePage(RewindScene.Pegboard, null, null, width, height, travel, { span(time(), OPENING_ROLL, OPENING_HUNG) }, title = null, textAt = 0f, shade = .3f, scroll = scroll) { unit ->
        Column(Modifier.fillMaxWidth().heightIn(min = height - bottom), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                Row(Modifier.padding(top = (header - 26.dp).coerceAtLeast(0.dp)).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FittedText("${d.trainingDays.size}", unit * 180, TextWhite, FontWeight.Black, Modifier.alignByBaseline().appearing(.55f), font = RewindDisplay)
                    Column(Modifier.weight(1f).alignBy(androidx.compose.ui.layout.LastBaseline).appearing(.75f).padding(top = 18.dp)) { // Sous le nom du mois, même en grande police.
                        WholeWords(trPlural(d.trainingDays.size, "jour d’entraînement", "jours d’entraînement"), 24.sp)
                        monthGap(d)?.let { Text(it, color = LampGreen, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp)) }
                    }
                }
                Spacer(Modifier.height(unit * 18))
                PegCalendar(d, unit, sprites, time, onFirstPeg)
            }
            val streak: (@Composable (Modifier) -> Unit)? = if (d.longestStreak > 1) { modifier -> WallStat("${d.longestStreak}", tr("jours d’affilée, au mieux"), unit, largeText, modifier) } else null
            Row(Modifier.fillMaxWidth().padding(top = 16.dp).graphicsLayer {
                alpha = statsShown(time(), d.trainingDays.size)
                translationY = 7.dp.toPx() * (1f - alpha)
            }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                streak?.invoke(Modifier.weight(1f))
                WallStat(rewindNumber(d.setCount), trPlural(d.setCount, "série en tout", "séries en tout"), unit, largeText, Modifier.weight(1f))
            }
        }
    }
}

private fun monthGap(d: MonthlyRewindData): String? {
    if (d.previousTrainingDays == 0) return null
    val gap = d.trainingDays.size - d.previousTrainingDays
    val before = monthInSentence(d.month.minusMonths(1))
    return when { gap > 0 -> tr("%s de plus qu’en %s", gap, before); gap < 0 -> tr("%s de moins qu’en %s", -gap, before); else -> tr("Autant qu’en %s", before) }
}

/** Texte réduit s'il le faut pour qu'aucun mot ne soit coupé en deux. */
@Composable
private fun WholeWords(text: String, size: TextUnit) = BoxWithConstraints {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val available = constraints.maxWidth
    val style = TextStyle(color = TextWhite, fontWeight = FontWeight.Bold)
    val fitted = remember(text, size, available, density) {
        val widest = text.split(' ').maxOf { measurer.measure(it, style.copy(fontSize = size), softWrap = false).size.width }
        // En pixels : avec une grande police, Android n'agrandit pas les petits et les grands textes autant.
        if (widest > available) with(density) { (size.toPx() * available * .97f / widest).toSp() } else size
    }
    Text(text, style = style.copy(fontSize = fitted, lineHeight = fitted * 1.12f, letterSpacing = 0.sp))
}

@Composable
private fun WallStat(value: String, label: String, unit: Dp, stacked: Boolean, modifier: Modifier) {
    @Composable fun number(m: Modifier = Modifier) = FittedText(value, unit * 70, LampGreen, FontWeight.Black, m, font = RewindDisplay)
    @Composable fun text(m: Modifier = Modifier) = Text(label, m, color = TextWhite, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    if (stacked) Column(modifier.semantics(mergeDescendants = true) {}) { number(); text() }
    else Row(modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { number(); text(Modifier.weight(1f)) }
}

/** Où le grand disque doit se poser : le premier jour d'entraînement dans la grille, et le bord ([turn]) d'où il y revient en roulant. */
internal class PegSpot(val grid: LayoutCoordinates, val center: Offset, val turn: Offset, val side: Float, val number: TextLayoutResult)

/** Un jour d'entraînement : son disque et sa date. */
internal fun DrawScope.hungDisc(disc: ImageBitmap, number: TextLayoutResult, center: Offset, side: Float, alpha: Float) {
    sprite(disc, center, side, alpha)
    drawText(number, topLeft = center - Offset(number.size.width / 2f, number.size.height / 2f), alpha = alpha)
}

private fun DrawScope.sprite(image: ImageBitmap, center: Offset, side: Float, alpha: Float) {
    // L'image déborde de l'objet pour contenir son ombre.
    val box = side * 1.5f
    drawImage(image, dstOffset = IntOffset((center.x - box / 2).roundToInt(), (center.y - box / 2).roundToInt()), dstSize = IntSize(box.roundToInt(), box.roundToInt()), alpha = alpha, filterQuality = FilterQuality.Medium)
}

@Composable
private fun PegCalendar(d: MonthlyRewindData, unit: Dp, sprites: Pair<ImageBitmap, ImageBitmap>?, time: () -> Float, onFirstPeg: (PegSpot) -> Unit) {
    val measurer = rememberTextMeasurer(cacheSize = 1)
    val density = LocalDensity.current
    val days = d.month.lengthOfMonth()
    val offset = d.month.atDay(1).dayOfWeek.value - 1
    val rows = (offset + days + 6) / 7
    val summary = tr("Jours d’entraînement : %s.", d.trainingDays.sorted().joinToString())
    BoxWithConstraints(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summary }) {
        // Six semaines tiennent dans la même hauteur que cinq, un peu plus serrées.
        val cell = maxWidth / 7
        val row = minOf(cell * 1.14f, unit * (if (rows > 5) 53 else 60))
        val side = minOf(cell, row * .92f)
        val numbers = remember(d, side, density) {
            val style = TextStyle(color = Color(0xFFF3F6F5), fontFamily = RewindDisplay, fontWeight = FontWeight.Black, fontSize = with(density) { (side * .48f).toSp() }, shadow = with(density) { Shadow(Color.Black, Offset(0f, 1.5.dp.toPx()), 2.dp.toPx()) })
            d.trainingDays.associateWith { measurer.measure("$it", style) }
        }
        fun slot(day: Int) = day - 1 + offset
        fun center(slot: Int, width: Float, row: Float) = Offset((slot % 7 + .5f) * width / 7, (slot / 7 + .5f) * row)
        val place = Modifier.onGloballyPositioned { grid ->
            val first = d.trainingDays.minOrNull() ?: return@onGloballyPositioned
            val number = numbers[first] ?: return@onGloballyPositioned
            with(density) {
                val slot = slot(first)
                // Le bord le plus loin, pour avoir de quoi rouler.
                val far = slot - slot % 7 + if (slot % 7 >= 3) 0 else 6
                onFirstPeg(PegSpot(grid, center(slot, grid.size.width.toFloat(), row.toPx()), center(far, grid.size.width.toFloat(), row.toPx()), side.toPx(), number))
            }
        }
        Column {
            Row(Modifier.fillMaxWidth()) {
                DayOfWeek.entries.forEach { Text(it.getDisplayName(java.time.format.TextStyle.NARROW, uiLocale()), Modifier.weight(1f), color = Color(0xFFB9C4BF), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
            }
            Canvas(Modifier.fillMaxWidth().padding(top = 6.dp).height(row * rows).then(place)) {
                val (disc, peg) = sprites ?: return@Canvas
                val t = time()
                var hung = 0
                for (day in 1..days) {
                    val center = center(slot(day), size.width, row.toPx())
                    val arrived = if (day in d.trainingDays) dayHung(t, hung++, d.trainingDays.size) else 0f
                    if (arrived < 1f) sprite(peg, center, side.toPx() * 1.16f, 1f)
                    // Le disque vient de devant et se pose sur sa broche.
                    val number = numbers[day]
                    if (arrived > 0f && number != null) scale(1.5f - .5f * arrived, center) { hungDisc(disc, number, center, side.toPx(), arrived) }
                }
            }
        }
    }
}

/** Le record du mois, gravé sur la barre chargée. */
@Composable
internal fun RecordsPage(d: MonthlyRewindData, width: Dp, height: Dp, travel: () -> Float, reveal: () -> Float) {
    val top = d.records.first()
    val loaded = top.record.weight != 0f
    val engraving = Engraving(
        if (loaded) (if (top.exercise.isBodyweight && top.record.weight > 0) "+" else "") + formatKgNumber(top.record.weight) else "${top.record.reps}",
        if (loaded) "KG" else tr("reps").uppercase(uiLocale()), top.exercise.name.uppercase(uiLocale()))
    ScenePage(RewindScene.Barbell, engraving, "${top.exercise.name}, ${recordLoad(top)}", width, height, travel, reveal, tr("Tes limites ont bougé"), textAt = 598f, shade = .8f) { unit ->
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FittedText(top.gainPercent?.let(::percent) ?: "PR", unit * 76, LampGold, FontWeight.Black, Modifier.weight(1f), font = RewindDisplay)
            Column(Modifier.widthIn(max = 150.dp), horizontalAlignment = Alignment.End) {
                Text(recordLoad(top), color = TextWhite, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
                Text(tr("ton nouveau record"), color = Quiet, fontSize = 15.sp, lineHeight = 19.sp, textAlign = TextAlign.End)
            }
        }
        d.records.drop(1).take(2).forEach { pr ->
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.drawBehind { drawRect(TextWhite.copy(alpha = .16f), size = Size(size.width, 1.dp.toPx())) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(pr.exercise.name, color = TextWhite, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
                    Text(recordLoad(pr), color = Quiet, fontSize = 15.sp, lineHeight = 19.sp)
                }
                Text(pr.gainPercent?.let(::percent) ?: "PR", color = LampGold, fontSize = 31.sp, fontFamily = RewindDisplay, fontWeight = FontWeight.Black)
            }
        }
        val others = d.records.size - 3
        if (others > 0) Text(trPlural(others, "Et %s autre PR ce mois-ci", "Et %s autres PR ce mois-ci"), color = Quiet, fontSize = 14.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Le tonnage du mois, coulé dans la kettlebell ; plus un muscle a travaillé, plus son nom est gros. */
@Composable
internal fun VolumePage(d: MonthlyRewindData, width: Dp, height: Dp, travel: () -> Float, reveal: () -> Float) {
    val tonnes = rewindDecimal(d.volumeKg / 1000)
    ScenePage(RewindScene.Kettlebell, Engraving(tonnes, tr("tonnes").uppercase(uiLocale())), "$tonnes ${tr("tonnes")}", width, height, travel, reveal, tr("Du travail, du concret"), textAt = 622f, shade = .72f) { unit ->
        val shares = d.categories.take(4).map { (name, sets) -> categoryLabel(name) to sets * 100f / d.setCount }
        shares.forEachIndexed { index, (name, share) ->
            val size = unit * (14f + share * .85f).coerceAtMost(56f)
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.graphicsLayer { translationX = -(1f - turn(reveal(), index, shares.size)) * 40.dp.toPx() }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FittedText(name, size, TextWhite, FontWeight.Black, Modifier.weight(1f), font = RewindDisplay)
                FittedText(percentLabel(rewindNumber(share)), size, LampViolet, FontWeight.Black, font = RewindDisplay)
            }
        }
        if (d.previousVolumeKg > 0) {
            val change = ((d.volumeKg / d.previousVolumeKg - 1) * 100).roundToInt()
            val before = monthInSentence(d.month.minusMonths(1))
            Text(when { change > 0 -> tr("%s %% de plus qu’en %s", rewindNumber(change), before); change < 0 -> tr("%s %% de moins qu’en %s", rewindNumber(abs(change)), before); else -> tr("Autant qu’en %s", before) },
                color = TextWhite, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
        }
        Text(tr("Part des séries. %s, %s.", tr("%s répétitions", rewindNumber(d.reps)), trPlural(d.exerciseCount, "%s exercice", "%s exercices")), color = Quiet, fontSize = 14.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Les pas du mois autour du cadran : un trait par jour, le plus grand en blanc. */
@Composable
internal fun StepsPage(d: MonthlyRewindData, width: Dp, height: Dp, activityComplete: Boolean, travel: () -> Float, reveal: () -> Float) {
    val most = d.dailySteps.maxOf { it ?: 0 }.coerceAtLeast(1)
    val best = d.dailySteps.indexOf(most)
    val summary = trPlural(d.stepDays, "Pas quotidiens du mois. %s jour renseigné.", "Pas quotidiens du mois. %s jours renseignés.")
    ScenePage(RewindScene.Stopwatch, null, summary, width, height, travel, reveal, title = null, textAt = 634f, shade = .6f, onScene = { unit ->
        Canvas(Modifier.fillMaxSize()) {
            val u = unit.toPx()
            val dial = Offset(270 * u, 440 * u)
            val count = d.dailySteps.size
            d.dailySteps.forEachIndexed { index, steps ->
                val angle = -PI / 2 + index * 2 * PI / count
                val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                // Un jour sans donnée reste un simple repère, jamais une valeur inventée.
                val length = if (steps == null) .5f else 36f * steps / most * turn(reveal(), index, count) + .5f
                drawLine(when { steps == null -> Color(0xFF5A5551); index == best -> TextWhite; else -> LampOrange }, dial + direction * 84f * u, dial + direction * ((84f + length) * u), 8.2f * u, StrokeCap.Round)
            }
        }
        Column(Modifier.align(Alignment.TopCenter).padding(top = unit * 406).width(unit * 146), horizontalAlignment = Alignment.CenterHorizontally) {
            FittedText(d.averageSteps?.let(::rewindNumber) ?: "—", unit * 52, TextWhite, FontWeight.Black, font = RewindDisplay)
            FittedText(tr("pas par jour"), unit * 16, Quiet, FontWeight.Normal)
        }
    }) { unit ->
        FittedText(tr("Et entre les séances ?"), unit * 34, TextWhite, FontWeight.Black, heading = true, font = RewindDisplay)
        if (best >= 0) Column(Modifier.semantics(mergeDescendants = true) {}) {
            FittedText(rewindNumber(most), unit * 90, LampOrange, FontWeight.Black, font = RewindDisplay)
            Text(tr("pas le %s, ton plus grand jour", d.month.atDay(best + 1).format(DateTimeFormatter.ofPattern(dayMonthPattern("MMMM"), uiLocale()))), color = TextWhite, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
        }
        d.averageCalories?.let { Text(tr("%s kcal actives par jour en moyenne", rewindNumber(it)), color = Quiet, fontSize = 15.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp)) }
        if (!activityComplete) Text(tr("Activité de cet appareil · données partielles"), color = Quiet, fontSize = 14.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
    }
}
