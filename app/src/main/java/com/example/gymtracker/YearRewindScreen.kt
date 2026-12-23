package com.example.gymtracker

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocalMovies
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import kotlin.math.PI
import kotlin.math.sin

// Crépuscule d'hiver : tout l'inverse des stories mensuelles (fond noir, accents néon).
private val WinterNight = Color(0xFF13234F)
private val WinterDusk = Color(0xFF4C6AA8)
private val WinterHorizon = Color(0xFFF5B9A2)
private val WinterSnow = Color(0xFFF3F7FC)
private val WinterShade = Color(0xFFD3E1F0)
private val WinterInk = Color(0xFF16264A)
private val WinterInkSoft = Color(0xFF53648A)
private val Cranberry = Color(0xFFB4233C)
private val Pine = Color(0xFF1C5C49)
private val WinterGold = Color(0xFFF0B94D)
private val Ice = Color(0xFFBFDDF2)
private val Carrot = Color(0xFFE8792B)
private val WinterSky = Brush.verticalGradient(0f to WinterNight, .6f to WinterDusk, 1f to WinterHorizon)

/** Couleur de fond et couleur du texte posé dessus. */
private class WinterPaint(val fill: Color, val ink: Color)
private val DoorPaints = listOf(WinterPaint(Cranberry, WinterSnow), WinterPaint(Pine, WinterSnow), WinterPaint(WinterGold, WinterInk), WinterPaint(Ice, WinterInk), WinterPaint(WinterNight, WinterSnow))

private fun winterNumber(value: Number, decimals: Int = 0): String =
    NumberFormat.getNumberInstance(uiLocale()).apply { maximumFractionDigits = decimals }.format(value)
private fun winterDate(day: LocalDate): String = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(uiLocale()))

internal data class YearRewindLaunchState(val ready: Boolean, val data: YearRewindData?, val dismiss: () -> Unit)

/** Crée le bilan de l'année au premier lancement de la saison (25 décembre – 30 janvier), une seule fois. */
@Composable
internal fun rememberYearRewindLaunch(vm: GymViewModel): YearRewindLaunchState {
    val context = LocalContext.current
    val owner = vm.mediaAccountOwner
    val archive = remember(context, owner) { MonthlyRewindArchive(context.getSharedPreferences("monthly_rewinds", Context.MODE_PRIVATE), owner) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val activityReady = PedometerManager.initialHistoryLoadFinished.value
    var data by remember(owner) { mutableStateOf<YearRewindData?>(null) }
    var checked by remember(owner) { mutableStateOf(false) }
    LaunchedEffect(owner, lifecycle, activityReady) {
        if (data != null || !activityReady || !lifecycle.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        try {
            data = withContext(Dispatchers.IO) { archive.pendingYear() } ?: run {
                val year = yearRewindSeason(LocalDate.now()) ?: return@run null
                if (withContext(Dispatchers.IO) { archive.readYear(year) } != null) return@run null
                val (exercises, records) = vm.rewindWorkouts(owner)
                val activity = PedometerManager.history.toList()
                val built = withContext(Dispatchers.Default) { buildYearRewind(exercises, records, activity, year) }
                withContext(Dispatchers.IO) { built.takeIf { it.isEligible(archive.firstObserved()) && archive.saveYear(it, pendingLaunch = true) } }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { /* Compte en cours de chargement : nouvel essai au prochain retour dans l'app. */ }
        checked = true
    }
    return YearRewindLaunchState(checked, data) {
        archive.acknowledgeYear()
        data = null
    }
}

/** Carte du rewind des fêtes dans « Mes rewinds » : [featured] pour le plus récent, bien plus grande que les mois. */
@Composable
internal fun YearRewindCard(data: YearRewindData, featured: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(24.dp), color = WinterNight, modifier = Modifier.fillMaxWidth().testTag("year-rewind-${data.year}"),
        border = androidx.compose.foundation.BorderStroke(if (featured) 2.dp else 1.dp, WinterGold)) {
        Box(Modifier.fillMaxWidth().heightIn(min = if (featured) 226.dp else 92.dp).background(WinterSky)) {
            WinterScene(Modifier.matchParentSize(), figure = featured, groundFraction = if (featured) .15f else .16f, figureX = .8f)
            Column(Modifier.fillMaxWidth(if (featured) .68f else 1f).padding(start = 18.dp, end = 18.dp, top = if (featured) 34.dp else 16.dp, bottom = 16.dp)) {
                if (featured) Text(tr("ÉDITION SPÉCIALE"), color = WinterInk, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 10.dp).clip(CircleShape).background(WinterGold).padding(horizontal = 10.dp, vertical = 4.dp))
                Text(tr("Rewind des fêtes"), color = WinterSnow, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("${data.year}", color = WinterSnow, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = if (featured) 60.sp else 26.sp, lineHeight = if (featured) 62.sp else 30.sp)
            }
        }
    }
}

@Composable
internal fun YearRewindScreen(data: YearRewindData, onRecalculate: (() -> Unit)? = null, onClose: () -> Unit) {
    val windows = remember(data) { yearWindows(data) }
    var opened by rememberSaveable(data.year) { mutableStateOf(emptyList<String>()) }
    var detail by rememberSaveable(data.year) { mutableStateOf<String?>(null) }
    // La fenêtre pivote d'abord, puis son contenu prend tout l'écran.
    var opening by remember { mutableStateOf<YearWindow?>(null) }
    fun show(window: YearWindow) {
        if (window.name in opened) detail = window.name else { opened = opened + window.name; opening = window }
    }
    LaunchedEffect(opening) {
        val window = opening ?: return@LaunchedEffect
        kotlinx.coroutines.delay(DOOR_MS + 120L)
        detail = window.name
        opening = null
    }
    val current = windows.firstOrNull { it.name == detail }
    val scroll = rememberScrollState()
    Dialog(onDismissRequest = { if (current != null) detail = null else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val coverPx = with(LocalDensity.current) { COVER_HEIGHT.toPx() }
        // La neige commence un peu avant le bas de la couverture.
        val onSnow by remember(coverPx) { derivedStateOf { scroll.value > coverPx * .72f } }
        val darkIcons = current?.let { pagePaint(it, windows.indexOf(it)).ink == WinterInk }
        RewindSystemBars(darkStatusIcons = darkIcons ?: onSnow, darkNavigationIcons = darkIcons ?: true)
        Box(Modifier.fillMaxSize().background(WinterSnow)) {
            YearCalendar(data, windows, opened, scroll, onOpen = ::show, onRecalculate = onRecalculate, onClose = onClose)
            AnimatedContent(current, transitionSpec = {
                (fadeIn(tween(260)) + slideInVertically(tween(420, easing = FastOutSlowInEasing)) { it / 6 }) togetherWith (fadeOut(tween(200)) + slideOutVertically(tween(260)) { it / 8 })
            }, label = "winter window") { window ->
                if (window == null) Spacer(Modifier.fillMaxSize()) else {
                    val next = windows.drop(windows.indexOf(window) + 1).firstOrNull()
                    YearWindowPage(data, window, windows.indexOf(window), hasNext = next != null,
                        onNext = {
                            if (next == null) onClose() else { if (next.name !in opened) opened = opened + next.name; detail = next.name }
                        }, onBack = { detail = null })
                }
            }
        }
    }
}

private const val DOOR_MS = 620
private val COVER_HEIGHT = 560.dp

@Composable
private fun YearCalendar(data: YearRewindData, windows: List<YearWindow>, opened: List<String>, scroll: ScrollState, onOpen: (YearWindow) -> Unit, onRecalculate: (() -> Unit)?, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box(Modifier.fillMaxWidth().height(COVER_HEIGHT).background(WinterSky)) {
                WinterScene(Modifier.matchParentSize(), figure = true, groundFraction = .16f, figureX = .5f)
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("Le rewind des fêtes"), color = WinterSnow, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                    Text("${data.year}", color = WinterSnow, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = 104.sp, lineHeight = 108.sp, letterSpacing = (-3).sp)
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Ton année, une fenêtre à la fois."), color = WinterInk, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 25.sp, lineHeight = 30.sp)
                Text(tr("Un vrai bilan et quelques calculs dont personne n’avait besoin."), color = WinterInkSoft, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(bottom = 10.dp))
                windows.dropLast(1).chunked(3).forEachIndexed { row, group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        group.forEachIndexed { column, window ->
                            val index = row * 3 + column
                            WinterDoor(data, window, index, window.name in opened, Modifier.weight(1f)) { onOpen(window) }
                        }
                    }
                }
                WinterDoor(data, windows.last(), windows.lastIndex, windows.last().name in opened, Modifier.fillMaxWidth()) { onOpen(windows.last()) }
                Text(if (data.isPartial) tr("Du 1er janvier au %s. Les derniers jours de l’année s’ajouteront ensuite.", winterDate(data.through)) else tr("Du 1er janvier au 31 décembre. Pas et calories : activité de cet appareil."),
                    color = WinterInkSoft, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
                onRecalculate?.let { TextButton(onClick = it, contentPadding = PaddingValues(0.dp)) { Text(tr("Recalculer"), color = Cranberry, fontWeight = FontWeight.Bold) } }
            }
            Spacer(Modifier.height(28.dp).navigationBarsPadding())
        }
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp).clip(CircleShape).background(WinterNight.copy(alpha = .55f))) {
            Icon(Icons.Rounded.Close, tr("Fermer le rewind"), tint = WinterSnow)
        }
    }
}

/** Une case du calendrier : le battant pivote sur sa gauche et laisse voir le chiffre. */
@Composable
private fun WinterDoor(data: YearRewindData, window: YearWindow, index: Int, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val paint = DoorPaints[index % DoorPaints.size]
    val turn by animateFloatAsState(if (open) 1f else 0f, tween(DOOR_MS, easing = FastOutSlowInEasing), label = "door")
    val last = window == YearWindow.Verdict
    val label = if (open) windowTitle(window) else tr("Fenêtre %s, à ouvrir", index + 1)
    Surface(onClick = onClick, shape = RoundedCornerShape(12.dp), color = WinterShade, modifier = modifier.height(if (last) 112.dp else 124.dp)
        .testTag("winter-door-$index").semantics { contentDescription = label }) {
        Box(Modifier.fillMaxSize()) {
            if (turn > 0f) {
                val (value, unit) = windowFigure(window, data)
                Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(value, color = WinterInk, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = figureSize(value, last), textAlign = TextAlign.Center, maxLines = 2)
                    Text(unit, color = WinterInkSoft, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (turn < 1f) Box(Modifier.fillMaxSize().graphicsLayer {
                rotationY = -100f * turn
                transformOrigin = TransformOrigin(0f, .5f)
                cameraDistance = 14f * density
                alpha = if (turn > .85f) (1f - turn) / .15f else 1f
            }.clip(RoundedCornerShape(12.dp)).background(paint.fill), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    // Pointillés prédécoupés et liseré de neige, comme sur un calendrier en carton.
                    val inset = 7.dp.toPx()
                    drawRoundRect(paint.ink.copy(alpha = .45f), Offset(inset, inset), Size(size.width - inset * 2, size.height - inset * 2), CornerRadius(7.dp.toPx()),
                        style = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
                    val snow = Path().apply {
                        moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width, 9.dp.toPx())
                        val bumps = (size.width / 22.dp.toPx()).toInt().coerceAtLeast(3)
                        val step = size.width / bumps
                        for (i in bumps downTo 1) quadraticTo(step * (i - .5f), (if ((i + index) % 2 == 0) 19 else 12).dp.toPx(), step * (i - 1), 8.dp.toPx())
                        close()
                    }
                    drawPath(snow, WinterSnow)
                    drawCircle(paint.ink.copy(alpha = .8f), 3.dp.toPx(), Offset(size.width - 15.dp.toPx(), size.height / 2))
                }
                if (last) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Star, null, tint = if (paint.fill == WinterGold) WinterInk else WinterGold, modifier = Modifier.size(34.dp))
                    Text(tr("Le verdict"), color = paint.ink, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = 28.sp)
                } else Text("${index + 1}", color = paint.ink, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = 40.sp)
            }
        }
    }
}

private fun figureSize(value: String, wide: Boolean): TextUnit = when {
    wide -> 24.sp
    value.length <= 4 -> 30.sp
    value.length <= 6 -> 23.sp
    else -> 17.sp
}

private fun windowTitle(window: YearWindow): String = when (window) {
    YearWindow.Consistency -> tr("Tu as tenu la cadence.")
    YearWindow.Reindeer -> tr("Tu as soulevé un troupeau.")
    YearWindow.Volume -> tr("Une année bien chargée.")
    YearWindow.Trees -> tr("Une rép, une boule de Noël.")
    YearWindow.Records -> tr("Tes records de l’année.")
    YearWindow.NorthPole -> tr("À pied chez le Père Noël.")
    YearWindow.Favorites -> tr("Tes exercices fétiches.")
    YearWindow.PartyDays -> tr("Tout le monde fêtait. Toi, tu poussais.")
    YearWindow.Weeks -> tr("Semaine après semaine.")
    YearWindow.Movies -> tr("Des films de Noël entiers sous la barre.")
    YearWindow.Steps -> tr("L’année à pied.")
    YearWindow.Garland -> tr("Tu éclaires la maison.")
    YearWindow.Verdict -> tr("Le verdict du Père Noël")
}

/** Chiffre et unité montrés dans la case ouverte et en grand sur la page. */
private fun windowFigure(window: YearWindow, d: YearRewindData): Pair<String, String> = when (window) {
    YearWindow.Consistency -> winterNumber(d.trainingDays) to trPlural(d.trainingDays, "jour d’entraînement", "jours d’entraînement")
    YearWindow.Reindeer -> winterNumber(d.reindeer) to trPlural(d.reindeer, "renne soulevé", "rennes soulevés")
    YearWindow.Volume -> winterNumber(d.volumeKg / 1000, 1) to tr("tonnes de volume")
    YearWindow.Trees -> winterNumber(d.trees) to trPlural(d.trees, "sapin décoré", "sapins décorés")
    YearWindow.Records -> winterNumber(d.recordCount) to trPlural(d.recordCount, "exercice avec un nouveau PR", "exercices avec un nouveau PR")
    YearWindow.NorthPole -> percentLabel(winterNumber(d.walkedKm / NORTH_POLE_KM * 100, 1)) to tr("du trajet Paris – pôle Nord")
    YearWindow.Favorites -> winterNumber(d.exerciseCount) to trPlural(d.exerciseCount, "exercice pratiqué", "exercices pratiqués")
    YearWindow.PartyDays -> winterNumber(d.partyDays.size) to trPlural(d.partyDays.size, "séance un jour spécial", "séances un jour spécial")
    YearWindow.Weeks -> winterNumber(d.longestWeekStreak) to trPlural(d.longestWeekStreak, "semaine d’affilée", "semaines d’affilée")
    YearWindow.Movies -> winterNumber(d.movies, 1) to tr("films de Noël")
    YearWindow.Steps -> winterNumber(d.averageSteps) to tr("pas par jour en moyenne")
    YearWindow.Garland -> winterNumber(d.garlandDays) to trPlural(d.garlandDays, "jour de guirlande", "jours de guirlande")
    YearWindow.Verdict -> tr(yearTitle(d).label) to tr("ton titre officiel %s", "${d.year}")
}

/** Les vraies statistiques sur la neige, les loufoques sur papier cadeau. */
private fun pagePaint(window: YearWindow, index: Int): WinterPaint = when {
    window == YearWindow.Verdict -> WinterPaint(WinterNight, WinterSnow)
    window.silly -> DoorPaints[index % DoorPaints.size].let { if (it.fill == WinterNight) DoorPaints[0] else it }
    else -> WinterPaint(WinterSnow, WinterInk)
}

/** Icônes système lisibles sur le fond d'un rewind : sombres sur fond clair, claires sinon. */
@Composable
internal fun RewindSystemBars(darkStatusIcons: Boolean, darkNavigationIcons: Boolean) {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = darkStatusIcons
            isAppearanceLightNavigationBars = darkNavigationIcons
        }
    }
}

@Composable
private fun YearWindowPage(data: YearRewindData, window: YearWindow, index: Int, hasNext: Boolean, onNext: () -> Unit, onBack: () -> Unit) {
    val paint = pagePaint(window, index)
    val accent = if (window.silly || window == YearWindow.Verdict) paint.ink else Cranberry
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(1100, 150, FastOutSlowInEasing)) }
    Column(Modifier.fillMaxSize().background(paint.fill).safeDrawingPadding().testTag("winter-page-${window.name}")) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(when { window == YearWindow.Verdict -> tr("Dernière fenêtre"); window.silly -> tr("Statistique loufoque"); else -> tr("Statistique sérieuse") },
                color = if (window.silly) paint.fill else WinterInk, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).background(if (window == YearWindow.Verdict) WinterGold else if (window.silly) paint.ink else WinterShade).padding(horizontal = 12.dp, vertical = 6.dp))
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onBack) { Icon(Icons.Rounded.Close, tr("Revenir au calendrier"), tint = paint.ink) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(windowTitle(window), color = paint.ink, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = 33.sp, lineHeight = 38.sp, modifier = Modifier.semantics { heading() })
            val (value, unit) = windowFigure(window, data)
            if (window != YearWindow.Verdict) Column {
                Text(value, color = accent, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = if (value.length > 7) 54.sp else 72.sp, lineHeight = 78.sp, letterSpacing = (-2).sp)
                Text(unit, color = paint.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            YearWindowBody(data, window, paint, accent, reveal.value)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(tr("Calendrier"), color = paint.ink, fontWeight = FontWeight.Bold) }
            val button = if (window.silly) paint.ink to paint.fill else if (window == YearWindow.Verdict) WinterGold to WinterInk else Cranberry to WinterSnow
            Button(onClick = onNext, modifier = Modifier.weight(1f).heightIn(min = 54.dp), shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = button.first, contentColor = button.second)) {
                Text(if (hasNext) tr("Fenêtre suivante") else tr("Bonne année !"), Modifier.weight(1f, fill = false), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                if (hasNext) Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.padding(start = 10.dp).size(18.dp))
            }
        }
    }
}

@Composable
private fun YearWindowBody(d: YearRewindData, window: YearWindow, paint: WinterPaint, accent: Color, reveal: Float) {
    @Composable fun lead(text: String) = Text(text, color = paint.ink, fontSize = 17.sp, lineHeight = 25.sp)
    @Composable fun note(text: String) = Text(text, color = paint.ink.copy(alpha = .8f), fontSize = 13.sp, lineHeight = 19.sp)
    when (window) {
        YearWindow.Consistency -> {
            val names = Month.entries.map { it.getDisplayName(TextStyle.NARROW_STANDALONE, uiLocale()) }
            CandleChart(d.monthlyDays, names, reveal, tr("Jours d’entraînement par mois"))
            val best = d.monthlyDays.max()
            val month = Month.of(d.monthlyDays.indexOf(best) + 1).getDisplayName(TextStyle.FULL_STANDALONE, uiLocale())
            lead(tr("Ton mois le plus actif : %s.", month))
        }
        YearWindow.Reindeer -> {
            Herd(d.reindeer, reveal)
            lead(tr("Un par un, à la main, sans en vexer aucun."))
            note(tr("1 renne = %s kg. Volume de l’année : %s kg.", REINDEER_KG, winterNumber(d.volumeKg)))
        }
        YearWindow.Volume -> {
            if (d.previousVolumeKg > 0) {
                val change = (d.volumeKg / d.previousVolumeKg - 1) * 100
                VolumeBars(d, reveal)
                lead(tr("%s%s %% par rapport à %s, à la même date.", if (change >= 0) "+" else "", winterNumber(change), "${d.year - 1}"))
            }
            WinterStats(winterNumber(d.setCount) to trPlural(d.setCount, "série enregistrée", "séries enregistrées"), winterNumber(d.reps) to trPlural(d.reps, "répétition", "répétitions"))
            note(tr("Volume = charge × répétitions, poids du corps inclus s’il est renseigné."))
        }
        YearWindow.Trees -> {
            Forest(d.trees, paint, reveal)
            lead(tr("À ce rythme, c’est toi qui décores la forêt."))
            note(tr("1 répétition = 1 boule, %s boules par sapin. Tu as fait %s répétitions.", BAUBLES_PER_TREE, winterNumber(d.reps)))
        }
        YearWindow.Records -> {
            d.records.forEachIndexed { index, pr ->
                WinterRow(index, pr.exercise.name,
                    if (pr.exercise.isBodyweight) "${formatWeightDisplay(pr.exercise, pr.record)} × ${pr.record.reps}" else tr("%s kg × %s reps", winterNumber(pr.record.weight, 2), pr.record.reps),
                    pr.gainPercent?.let { "+" + percentLabel(winterNumber(it, 1)) } ?: "PR")
            }
            note(tr("Meilleure performance de l’année (Epley) comparée à tout ce que tu avais fait avant."))
        }
        YearWindow.NorthPole -> {
            PoleRoute((d.walkedKm / NORTH_POLE_KM).toFloat(), paint, reveal)
            lead(if (d.walkedKm >= NORTH_POLE_KM) tr("Tu y es. Le Père Noël a mis de l’eau à chauffer.") else tr("Plus que %s km. Prends une écharpe.", winterNumber(NORTH_POLE_KM - d.walkedKm)))
            note(tr("%s pas de 75 cm, soit %s km. Paris – pôle Nord : %s km à vol d’oiseau.", winterNumber(d.totalSteps), winterNumber(d.walkedKm), winterNumber(NORTH_POLE_KM)))
        }
        YearWindow.Favorites -> {
            d.topExercises.forEachIndexed { index, (name, sets) -> WinterRow(index, name, trPlural(sets, "%s série", "%s séries"), percentLabel(winterNumber(sets * 100.0 / d.setCount))) }
            Text(tr("Ta répartition"), color = paint.ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            SplitBars(d, reveal)
        }
        YearWindow.PartyDays -> {
            d.partyDays.forEach { day ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Star, null, tint = paint.ink, modifier = Modifier.size(18.dp))
                    Text(tr(partyDayLabel(day) ?: ""), color = paint.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(day.format(DateTimeFormatter.ofPattern(dayMonthPattern("MMM"), uiLocale())), color = paint.ink, fontSize = 15.sp)
                }
            }
            lead(tr("La salle devait être très calme."))
        }
        YearWindow.Weeks -> {
            val names = DayOfWeek.entries.map { it.getDisplayName(TextStyle.NARROW_STANDALONE, uiLocale()) }
            CandleChart(d.weekdayDays, names, reveal, tr("Jours d’entraînement par jour de la semaine"))
            val favorite = DayOfWeek.of(d.weekdayDays.indexOf(d.weekdayDays.max()) + 1).getDisplayName(TextStyle.FULL_STANDALONE, uiLocale())
            lead(tr("Ton jour préféré : %s.", favorite))
            note(tr("Une semaine compte dès qu’elle contient au moins une séance."))
        }
        YearWindow.Movies -> {
            val tickets = d.movies.toInt().coerceIn(1, 18)
            tickets.let { count ->
                (0 until count).chunked(6).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { row.forEach { Icon(Icons.Rounded.LocalMovies, null, tint = paint.ink, modifier = Modifier.size(38.dp).graphicsLayer { alpha = ((reveal * count) - it).coerceIn(0f, 1f) }) } }
                }
            }
            lead(tr("Même intrigue à chaque fois : ça descend, ça remonte, et tout finit bien."))
            note(tr("%s répétitions × %s s d’effort, pour un film de %s min.", winterNumber(d.reps), SECONDS_PER_REP, MOVIE_MINUTES))
        }
        YearWindow.Steps -> {
            WinterStats(winterNumber(d.totalSteps) to tr("pas au total"), winterNumber(d.walkedKm) to tr("kilomètres environ"))
            d.bestStepDay?.let { lead(tr("Ta plus grosse journée : %s pas, le %s.", winterNumber(d.bestSteps), winterDate(it))) }
            note(trPlural(d.stepDays, "Moyenne sur %s jour avec des pas enregistrés.", "Moyenne sur %s jours avec des pas enregistrés."))
        }
        YearWindow.Garland -> {
            GarlandGraphic(paint, reveal)
            lead(tr("Branche-toi au salon, on économise une prise."))
            note(tr("%s kcal actives converties en électricité pour une guirlande LED de %s W.", winterNumber(d.activeCalories), LED_WATTS))
        }
        YearWindow.Verdict -> {
            val title = yearTitle(d)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(WinterGold).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Star, null, tint = Cranberry, modifier = Modifier.size(56.dp).graphicsLayer { rotationZ = (1f - reveal) * -160f; scaleX = .4f + reveal * .6f; scaleY = .4f + reveal * .6f })
                Text(tr(title.label), color = WinterInk, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = 30.sp, lineHeight = 34.sp, textAlign = TextAlign.Center)
                Text(titleReason(title, d), color = WinterInk, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
            }
            if (d.setCount > 0) {
                WinterStats(winterNumber(d.trainingDays) to trPlural(d.trainingDays, "jour d’entraînement", "jours d’entraînement"), winterNumber(d.volumeKg / 1000, 1) to tr("tonnes de volume"), dark = true)
                WinterStats(winterNumber(d.recordCount) to trPlural(d.recordCount, "nouveau PR", "nouveaux PR"), winterNumber(d.longestWeekStreak) to trPlural(d.longestWeekStreak, "semaine d’affilée", "semaines d’affilée"), dark = true)
            }
            lead(tr("Repose-toi, mange une clémentine, et rendez-vous en %s.", "${d.year + 1}"))
        }
    }
}

private fun titleReason(title: YearTitle, d: YearRewindData): String = when (title) {
    YearTitle.ChristmasGuard -> tr("Une séance le 25 décembre. Même les rennes étaient couchés.")
    YearTitle.Metronome -> trPlural(d.longestWeekStreak, "%s semaine sans en sauter une.", "%s semaines sans en sauter une.")
    YearTitle.Foreman -> trPlural(d.trainingDays, "%s jour d’entraînement. L’atelier tourne grâce à toi.", "%s jours d’entraînement. L’atelier tourne grâce à toi.")
    YearTitle.Snowplow -> trPlural(d.recordCount, "Un nouveau record sur %s exercice. La route est dégagée.", "Un nouveau record sur %s exercices. La route est dégagée.")
    YearTitle.SleighEngine -> tr("%s tonnes déplacées. Les rennes demandent ton programme.", winterNumber(d.volumeKg / 1000))
    YearTitle.Scout -> tr("%s pas par jour. Le traîneau te suit.", winterNumber(d.averageSteps))
    YearTitle.Snowflake -> tr("Toutes les avalanches commencent par un flocon.")
}

@Composable
private fun WinterStats(first: Pair<String, String>, second: Pair<String, String>, dark: Boolean = false) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(first, second).forEach { (value, label) ->
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(if (dark) WinterDusk.copy(alpha = .45f) else WinterShade).padding(16.dp)) {
                Text(value, color = if (dark) WinterSnow else WinterInk, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = 26.sp)
                Text(label, color = if (dark) WinterShade else WinterInkSoft, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }
    }
}

/** Ligne de podium : boule d'or, de canneberge puis de sapin. */
@Composable
private fun WinterRow(rank: Int, title: String, subtitle: String, value: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(WinterShade).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val paint = listOf(DoorPaints[2], DoorPaints[0], DoorPaints[1])[rank % 3]
        Box(Modifier.size(34.dp).clip(CircleShape).background(paint.fill), contentAlignment = Alignment.Center) { Text("${rank + 1}", color = paint.ink, fontWeight = FontWeight.Black) }
        Column(Modifier.weight(1f)) {
            Text(title, color = WinterInk, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(subtitle, color = WinterInkSoft, fontSize = 13.sp)
        }
        Text(value, color = Cranberry, fontWeight = FontWeight.Black, fontSize = 18.sp)
    }
}

/** Histogramme en bougies : la plus haute est allumée. */
@Composable
private fun CandleChart(values: List<Int>, names: List<String>, reveal: Float, description: String) {
    val max = values.max().coerceAtLeast(1)
    val best = values.indexOf(values.max())
    val summary = description + " : " + values.indices.joinToString { "${names[it]} ${values[it]}" }
    // Hauteur minimale seulement : une grande police ne doit pas couper les initiales.
    Row(Modifier.fillMaxWidth().heightIn(min = 190.dp).semantics(mergeDescendants = true) { contentDescription = summary }, horizontalArrangement = Arrangement.spacedBy(if (values.size > 7) 5.dp else 12.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { index, value ->
            val lit = index == best
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (lit) Canvas(Modifier.size(12.dp, 20.dp).graphicsLayer { alpha = ((reveal - .7f) / .3f).coerceIn(0f, 1f) }) {
                    drawCircle(Brush.radialGradient(listOf(WinterGold.copy(alpha = .5f), Color.Transparent), center, size.height), size.height)
                    drawPath(Path().apply { moveTo(size.width / 2, 0f); quadraticTo(size.width * 1.1f, size.height * .65f, size.width / 2, size.height * .85f); quadraticTo(-size.width * .1f, size.height * .65f, size.width / 2, 0f) }, Carrot)
                }
                Text("$value", color = WinterInkSoft, fontSize = 11.sp, maxLines = 1, softWrap = false)
                Box(Modifier.fillMaxWidth().height((110f * value / max * reveal + 3f).dp).clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)).background(if (lit) Cranberry else WinterDusk.copy(alpha = .55f)))
                Text(names[index].uppercase(uiLocale()), color = WinterInk, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun VolumeBars(d: YearRewindData, reveal: Float) {
    val max = maxOf(d.volumeKg, d.previousVolumeKg)
    listOf(Triple(d.year - 1, d.previousVolumeKg, WinterDusk.copy(alpha = .55f)), Triple(d.year, d.volumeKg, Cranberry)).forEach { (year, volume, color) ->
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row { Text("$year", color = WinterInk, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); Text("${winterNumber(volume)} kg", color = WinterInkSoft, fontSize = 14.sp) }
            Box(Modifier.fillMaxWidth((volume / max).toFloat() * reveal.coerceAtLeast(.02f)).height(22.dp).clip(RoundedCornerShape(6.dp)).background(color))
        }
    }
}

@Composable
private fun SplitBars(d: YearRewindData, reveal: Float) {
    val max = d.categories.maxOf { it.second }
    d.categories.forEachIndexed { index, (name, sets) ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row { Text(categoryLabel(name), color = WinterInk, fontSize = 14.sp, modifier = Modifier.weight(1f)); Text(percentLabel(winterNumber(sets * 100.0 / d.setCount)), color = WinterInkSoft, fontSize = 14.sp) }
            Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(WinterShade)) {
                Box(Modifier.fillMaxWidth(sets.toFloat() / max * reveal).fillMaxHeight().clip(CircleShape).background(if (index == 0) Cranberry else Pine))
            }
        }
    }
}

@Composable
private fun Herd(count: Long, reveal: Float) {
    val shown = count.coerceAtMost(12).toInt()
    Canvas(Modifier.fillMaxWidth().height(if (shown > 6) 150.dp else 80.dp)) {
        val cell = size.width / 6
        repeat(shown) { index ->
            val show = (reveal * shown - index).coerceIn(0f, 1f)
            if (show > 0f) reindeer(Offset(cell * (index % 6 + .5f), 46.dp.toPx() + 72.dp.toPx() * (index / 6) - (1f - show) * 24.dp.toPx()), cell * .34f, red = index == 0)
        }
    }
}

private fun DrawScope.reindeer(at: Offset, u: Float, red: Boolean) {
    val fur = Color(0xFF7A4A2B)
    val antler = Color(0xFFF7E3C4)
    for (side in listOf(-1f, 1f)) {
        val base = at + Offset(side * u * .35f, -u * .7f)
        val tip = base + Offset(side * u * .55f, -u * .75f)
        drawLine(antler, base, tip, u * .13f, StrokeCap.Round)
        drawLine(antler, base + Offset(side * u * .28f, -u * .38f), base + Offset(side * u * .72f, -u * .3f), u * .11f, StrokeCap.Round)
        drawOval(fur, at + Offset(side * u * .72f - u * .28f, -u * .72f), Size(u * .56f, u * .32f))
    }
    drawOval(fur, at + Offset(-u * .55f, -u * .85f), Size(u * 1.1f, u * 1.75f))
    drawOval(Color(0xFFD9B48F), at + Offset(-u * .42f, u * .15f), Size(u * .84f, u * .72f))
    for (side in listOf(-1f, 1f)) drawCircle(WinterInk, u * .1f, at + Offset(side * u * .26f, -u * .22f))
    drawCircle(if (red) Color(0xFFFF4B4B) else WinterInk, u * if (red) .22f else .16f, at + Offset(0f, u * .35f))
}

@Composable
private fun Forest(count: Long, paint: WinterPaint, reveal: Float) {
    val shown = count.coerceAtMost(14).toInt()
    // Sapins clairs sur papier vert, verts sur le reste.
    val leaf = if (paint.fill == Pine) Color(0xFF8FC9A8) else Pine
    Canvas(Modifier.fillMaxWidth().height(if (shown > 7) 170.dp else 95.dp)) {
        val cell = size.width / 7
        repeat(shown) { index ->
            val show = (reveal * shown - index).coerceIn(0f, 1f)
            val base = Offset(cell * (index % 7 + .5f), 88.dp.toPx() + 76.dp.toPx() * (index / 7))
            pine(base, cell * .8f * show, leaf, baubles = true)
        }
    }
}

private fun DrawScope.pine(base: Offset, width: Float, color: Color, baubles: Boolean = false, snow: Boolean = false) {
    if (width <= 0f) return
    val height = width * 1.45f
    drawRect(Color(0xFF6B4226), base + Offset(-width * .07f, -height * .12f), Size(width * .14f, height * .12f))
    repeat(3) { tier ->
        val bottom = base.y - height * (.1f + tier * .25f)
        val half = width * (.5f - tier * .11f)
        drawPath(Path().apply { moveTo(base.x - half, bottom); lineTo(base.x + half, bottom); lineTo(base.x, bottom - height * .4f); close() }, color)
        if (snow) drawPath(Path().apply { moveTo(base.x - half * .45f, bottom - height * .22f); lineTo(base.x + half * .45f, bottom - height * .22f); lineTo(base.x, bottom - height * .4f); close() }, WinterSnow)
        if (baubles) {
            drawCircle(WinterGold, width * .055f, Offset(base.x - half * .55f, bottom - height * .05f))
            drawCircle(if (tier % 2 == 0) Color(0xFFFF6B7D) else Ice, width * .055f, Offset(base.x + half * .35f, bottom - height * .07f))
        }
    }
}

@Composable
private fun PoleRoute(progress: Float, paint: WinterPaint, reveal: Float) {
    Column {
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val from = Offset(14.dp.toPx(), size.height * .85f)
            val to = Offset(size.width - 18.dp.toPx(), size.height * .55f)
            val control = Offset(size.width * .5f, -size.height * .35f)
            fun at(t: Float): Offset { val a = (1 - t) * (1 - t); val b = 2 * (1 - t) * t; val c = t * t; return Offset(from.x * a + control.x * b + to.x * c, from.y * a + control.y * b + to.y * c) }
            drawPath(Path().apply { moveTo(from.x, from.y); quadraticTo(control.x, control.y, to.x, to.y) }, paint.ink.copy(alpha = .55f),
                style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 9.dp.toPx()))))
            val reached = progress.coerceIn(0f, 1f) * reveal
            val steps = (reached * 60).toInt()
            for (i in 0 until steps) drawLine(paint.ink, at(i / 60f), at((i + 1) / 60f), 5.dp.toPx(), StrokeCap.Round)
            drawCircle(paint.ink, 7.dp.toPx(), from)
            // Le pôle : un mât rayé et sa boule.
            repeat(6) { i -> drawLine(if (i % 2 == 0) WinterSnow else Color(0xFFFF6B7D), to + Offset(0f, 22.dp.toPx() - i * 9.dp.toPx()), to + Offset(0f, 13.dp.toPx() - i * 9.dp.toPx()), 7.dp.toPx()) }
            drawCircle(WinterGold, 7.dp.toPx(), to + Offset(0f, -36.dp.toPx()))
            drawCircle(paint.ink, 9.dp.toPx(), at(reached)); drawCircle(paint.fill, 4.dp.toPx(), at(reached))
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text(tr("Paris"), color = paint.ink, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(tr("Pôle Nord"), color = paint.ink, fontSize = 13.sp)
        }
    }
}

@Composable
private fun GarlandGraphic(paint: WinterPaint, reveal: Float) {
    val blink by rememberInfiniteTransition(label = "garland").animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "blink")
    Canvas(Modifier.fillMaxWidth().height(130.dp)) {
        repeat(2) { row -> garland(Offset(0f, 14.dp.toPx() + row * 56.dp.toPx()), size.width, 34.dp.toPx(), 9, blink + row * .5f, paint.ink.copy(alpha = .7f), lit = reveal, bulb = 6.dp.toPx()) }
    }
}

private fun DrawScope.garland(start: Offset, width: Float, sag: Float, bulbs: Int, phase: Float, wire: Color, lit: Float, bulb: Float) {
    val end = Offset(start.x + width, start.y)
    val control = Offset(start.x + width / 2, start.y + sag * 2)
    drawPath(Path().apply { moveTo(start.x, start.y); quadraticTo(control.x, control.y, end.x, end.y) }, wire, style = Stroke(1.6.dp.toPx()))
    val colors = listOf(WinterGold, Color(0xFFFF6B7D), Ice, Color(0xFF8FC9A8))
    repeat(bulbs) { i ->
        val t = (i + .5f) / bulbs
        val y = start.y + 2 * (1 - t) * t * sag * 2 + bulb * 1.2f
        val at = Offset(start.x + width * t, y)
        val glow = lit * (.55f + .45f * sin((phase + i * .37f) * 2 * PI).toFloat())
        drawCircle(Brush.radialGradient(listOf(colors[i % 4].copy(alpha = .55f * glow.coerceIn(0f, 1f)), Color.Transparent), at, bulb * 3.6f), bulb * 3.6f, at)
        drawCircle(colors[i % 4].copy(alpha = .55f + .45f * glow.coerceIn(0f, 1f)), bulb, at)
    }
}

/** Décor commun à la couverture et à la carte : guirlande, sapins, neige et bonhomme de neige à l'entraînement. */
@Composable
private fun WinterScene(modifier: Modifier, figure: Boolean, groundFraction: Float, figureX: Float) {
    val transition = rememberInfiniteTransition(label = "winter")
    val fall by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(24000, easing = LinearEasing)), label = "snow")
    val press by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, 350, FastOutSlowInEasing), RepeatMode.Reverse), label = "press")
    Canvas(modifier) {
        val ground = size.height * (1f - groundFraction)
        for (i in 0..26) drawCircle(WinterSnow.copy(alpha = .35f + (i % 4) * .12f), (if (i % 6 == 0) 1.6f else 1f).dp.toPx(), Offset(size.width * ((i * 73 % 101) / 100f), ground * .55f * ((i * 47 % 103) / 102f)))
        // Montagnes au loin, puis colline boisée, puis la neige au premier plan.
        drawPath(Path().apply {
            moveTo(0f, ground); lineTo(0f, ground * .84f); lineTo(size.width * .22f, ground * .66f); lineTo(size.width * .42f, ground * .85f)
            lineTo(size.width * .66f, ground * .62f); lineTo(size.width, ground * .86f); lineTo(size.width, ground); close()
        }, WinterDusk.copy(alpha = .55f))
        drawPath(Path().apply { moveTo(0f, ground * .95f); quadraticTo(size.width * .3f, ground * .84f, size.width * .62f, ground * .95f); quadraticTo(size.width * .85f, ground * 1.01f, size.width, ground * .9f); lineTo(size.width, size.height); lineTo(0f, size.height); close() }, Ice)
        if (figure) listOf(.05f to 46, .16f to 66, .27f to 40, .74f to 44, .86f to 72, .97f to 50).forEach { (x, w) ->
            // Sur la carte, les sapins laissent la place à l'année écrite à gauche.
            if (kotlin.math.abs(x - figureX) > .15f && (figureX <= .5f || x > .5f)) pine(Offset(size.width * x, ground * .985f), w.dp.toPx() * (size.height / 470.dp.toPx()).coerceIn(.55f, 1f), Pine, snow = true)
        }
        drawPath(Path().apply { moveTo(0f, ground + 6.dp.toPx()); quadraticTo(size.width * .5f, ground - 16.dp.toPx(), size.width, ground + 10.dp.toPx()); lineTo(size.width, size.height); lineTo(0f, size.height); close() }, WinterSnow)
        if (figure) snowman(Offset(size.width * figureX, ground + 6.dp.toPx()), minOf(size.height * .078f, 38.dp.toPx()), press)
        if (figure) garland(Offset(-4.dp.toPx(), 2.dp.toPx()), size.width + 8.dp.toPx(), 16.dp.toPx(), 9, fall * 12, WinterSnow.copy(alpha = .5f), lit = 1f, bulb = 4.dp.toPx())
        for (i in 0..44) {
            val speed = 1 + i % 3
            val y = ((i * 47 % 103) / 102f + fall * speed * 2) % 1f
            val x = (i * 73 % 101) / 100f + .015f * sin((fall * speed * 2 + i) * 2 * PI).toFloat()
            // Les flocons s'effacent en touchant la neige.
            drawCircle(Color.White.copy(alpha = .85f * (1f - ((y - .75f) / .25f).coerceIn(0f, 1f))), (1.2f + i % 3 * .8f).dp.toPx(), Offset(x * size.width, y * size.height))
        }
    }
}

/** Développé militaire : la barre monte avec [press], ses disques sont des boules de Noël. */
private fun DrawScope.snowman(feet: Offset, u: Float, press: Float) {
    val body = feet + Offset(0f, -u * .95f)
    val chest = body + Offset(0f, -u * 1.45f)
    val head = chest + Offset(0f, -u * 1.1f)
    drawOval(WinterDusk.copy(alpha = .25f), feet + Offset(-u * 1.3f, -u * .15f), Size(u * 2.6f, u * .4f))
    fun ball(at: Offset, r: Float) = drawCircle(Brush.radialGradient(listOf(Color.White, WinterShade), at + Offset(-r * .35f, -r * .4f), r * 1.7f), r, at)
    ball(body, u); ball(chest, u * .74f)
    // La barre passe devant le cou en bas et au-dessus de la tête en haut.
    val bar = chest.y - u * (.45f + 1.95f * press)
    val grip = u * 1.15f
    val branch = Color(0xFF6B4226)
    for (side in listOf(-1f, 1f)) {
        val shoulder = chest + Offset(side * u * .6f, -u * .2f)
        val hand = Offset(chest.x + side * grip, bar)
        val elbow = Offset(chest.x + side * u * (1.5f - .25f * press), (shoulder.y + hand.y) / 2 + u * .4f * (1f - press))
        drawLine(branch, shoulder, elbow, u * .13f, StrokeCap.Round); drawLine(branch, elbow, hand, u * .13f, StrokeCap.Round)
    }
    ball(head, u * .56f)
    drawRect(Cranberry, head + Offset(-u * .53f, -u * .36f), Size(u * 1.06f, u * .18f)) // Bandeau de sport.
    for (side in listOf(-1f, 1f)) drawCircle(WinterInk, u * .065f, head + Offset(side * u * .2f, -u * .02f))
    drawPath(Path().apply { moveTo(head.x, head.y + u * .04f); lineTo(head.x + u * .55f, head.y + u * .16f); lineTo(head.x, head.y + u * .2f); close() }, Carrot)
    drawLine(Pine, head + Offset(-u * .5f, u * .52f), head + Offset(u * .5f, u * .52f), u * .24f, StrokeCap.Round)
    drawLine(Pine, head + Offset(u * .32f, u * .55f), head + Offset(u * .42f, u * 1.15f), u * .22f, StrokeCap.Round)
    repeat(2) { drawCircle(WinterInk, u * .07f, body + Offset(0f, -u * (.45f - it * .4f))) }
    drawLine(WinterInk, Offset(chest.x - u * 2.35f, bar), Offset(chest.x + u * 2.35f, bar), u * .11f, StrokeCap.Round)
    for (side in listOf(-1f, 1f)) {
        for ((distance, color, r) in listOf(Triple(1.75f, Cranberry, .52f), Triple(2.25f, WinterGold, .36f))) {
            val at = Offset(chest.x + side * u * distance, bar)
            drawCircle(color, u * r, at)
            drawCircle(Color.White.copy(alpha = .55f), u * r * .24f, at + Offset(-u * r * .35f, -u * r * .35f))
        }
        drawCircle(WinterShade, u * .16f, Offset(chest.x + side * grip, bar))
    }
}
