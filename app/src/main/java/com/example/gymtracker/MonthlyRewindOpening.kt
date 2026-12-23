package com.example.gymtracker

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ln
import kotlin.math.roundToInt

// Première page d'un mois avec séances, en secondes : le disque se lit, puis rétrécit en roulant vers le bord,
// revient le long de la semaine et se pose sur la broche du premier jour. Les autres jours le suivent.
internal const val OPENING_SECONDS = 11f
internal const val OPENING_ROLL = 2.3f
private const val SHRUNK = OPENING_ROLL + .95f
internal const val OPENING_HUNG = OPENING_ROLL + 2f
/** Tout est en place, même un mois de 31 séances. */
internal const val OPENING_DONE = 6.2f

/** Taille du nom du mois une fois rangé dans l'en-tête. */
private const val SMALL_TITLE = .42f
/** Rayon du disque dessiné par [ironPlate], par rapport à la moitié de son image. */
private const val PLATE_RADIUS = .95f

internal fun span(t: Float, from: Float, to: Float): Float = ((t - from) / (to - from)).coerceIn(0f, 1f)
private fun smooth(p: Float): Float = p * p * (3f - 2f * p)
private fun easeInOut(p: Float): Float = if (p < .5f) 4f * p * p * p else 1f - (2f - 2f * p).let { it * it * it } / 2f

/** Le [index]-ième jour d'entraînement sur [count] : 0 = pas encore là, 1 = accroché. Le premier est le grand disque lui-même. */
internal fun dayHung(t: Float, index: Int, count: Int): Float {
    if (index == 0) return if (t >= OPENING_HUNG) 1f else 0f
    val start = OPENING_HUNG + .12f + hangTime(count) * index / (count - 1)
    val left = 1f - span(t, start, start + .42f)
    return 1f - left * left * left
}
/** Durée entre le premier et le dernier jour accrochés : bornée, pour qu'un mois chargé ne s'éternise pas. */
private fun hangTime(count: Int): Float = (.11f * (count - 1)).coerceIn(0f, 1.1f)
internal fun statsShown(t: Float, count: Int): Float = (OPENING_HUNG + .15f + hangTime(count)).let { smooth(span(t, it, it + .5f)) }

internal data class PlatePose(val center: Offset, val radius: Float, val degrees: Float)

/** Le disque entre sa place de départ et la broche [peg], en passant par [turn]. Il roule sans glisser, même en rétrécissant. */
internal fun platePose(t: Float, rest: Offset, restRadius: Float, turn: Offset, peg: Offset, pegRadius: Float): PlatePose {
    val p = easeInOut(span(t, OPENING_ROLL, SHRUNK))
    val q = easeInOut(span(t, SHRUNK, OPENING_HUNG))
    val radius = lerp(restRadius, pegRadius, p)
    // Somme des dx / rayon, le rayon changeant au même rythme que la position.
    val angle = (turn.x - rest.x) / (pegRadius - restRadius) * ln(radius / restRadius) + (peg.x - turn.x) * q / pegRadius
    return PlatePose(if (q > 0f) lerp(turn, peg, q) else lerp(rest, turn, p), radius, Math.toDegrees(angle.toDouble()).toFloat())
}

/** Le disque du mois, qui devient le premier jour du calendrier. [time] va de 0 à [OPENING_SECONDS]. */
@Composable
internal fun OpeningPage(d: MonthlyRewindData, plate: ImageBitmap?, width: Dp, height: Dp, active: Boolean, time: () -> Float, travel: () -> Float, reveal: () -> Float) {
    val context = LocalContext.current
    val sprites by produceState<Pair<ImageBitmap, ImageBitmap>?>(null) { value = withContext(Dispatchers.IO) { rewindSprite(context, "disc") to rewindSprite(context, "peg") } }
    // À l'ouverture du rewind, le disque arrive en roulant ; ensuite, c'est le changement de page qui le fait rouler.
    var opening by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(active) { if (!active) opening = false }
    val hung by remember(time) { derivedStateOf { time() >= OPENING_HUNG } }
    var page by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    var rest by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    var title by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    var peg by remember { mutableStateOf<PegSpot?>(null, neverEqualPolicy()) }
    fun place(of: LayoutCoordinates?): Offset? = page?.takeIf { it.isAttached }?.let { root -> of?.takeIf { it.isAttached }?.let { root.localPositionOf(it, Offset.Zero) } }
    val scroll = rememberScrollState()
    val insets = WindowInsets.safeDrawing.asPaddingValues()

    Box(Modifier.fillMaxSize().onGloballyPositioned { page = it }) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = smooth(span(time(), OPENING_ROLL + .1f, OPENING_ROLL + .9f)) }) {
            MonthCalendar(d, width, height, sprites, scroll, travel, time) { peg = it }
        }
        if (!hung) BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(top = STORY_HEADER)) {
            CoverColumn(d, maxWidth, maxHeight,
                titleModifier = Modifier.onGloballyPositioned { title = it }.graphicsLayer { alpha = if (time() < OPENING_ROLL) 1f else 0f },
                yearModifier = Modifier.graphicsLayer { alpha = 1f - span(time(), OPENING_ROLL, OPENING_ROLL + .3f) },
                textModifier = Modifier.graphicsLayer {
                    val left = span(time(), OPENING_ROLL, OPENING_ROLL + .35f)
                    alpha = (1f - left) * if (opening) reveal() else 1f
                    translationY = 6.dp.toPx() * left
                }) { side, modifier -> Spacer(modifier.size(side).onGloballyPositioned { rest = it }) }
        }
        Canvas(Modifier.fillMaxSize()) {
            val t = time()
            if (plate == null || t >= OPENING_HUNG) return@Canvas
            val corner = place(rest) ?: return@Canvas
            val half = (rest ?: return@Canvas).size.width / 2f
            val home = corner + Offset(half, half)
            val radius = half * PLATE_RADIUS
            val spot = peg
            val grid = place(spot?.grid)
            val pose = if (t < OPENING_ROLL || spot == null || grid == null) {
                val away = if (opening) (1f - reveal()) * -(home.x + radius) else 0f
                val rolled = if (opening) away / radius else -travel() * size.width / radius
                PlatePose(home + Offset(away, 0f), radius, Math.toDegrees(rolled.toDouble()).toFloat() - if (opening) 0f else (1f - reveal()) * 40f)
            } else platePose(t, home, radius, grid + spot.turn, grid + spot.center, spot.side * .46f)
            val side = pose.radius * 2f / PLATE_RADIUS
            rotate(pose.degrees, pose.center) {
                drawImage(plate, dstOffset = IntOffset((pose.center.x - side / 2f).roundToInt(), (pose.center.y - side / 2f).roundToInt()), dstSize = IntSize(side.roundToInt(), side.roundToInt()), filterQuality = FilterQuality.Medium)
            }
            // En arrivant, la fonte prend la couleur des jours d'entraînement.
            val turned = smooth(span(t, OPENING_HUNG - .4f, OPENING_HUNG - .05f))
            val disc = sprites?.first
            if (turned > 0f && spot != null && disc != null) hungDisc(disc, spot.number, pose.center, spot.side, turned)
        }
        SmallTitle(d, width, insets.calculateTopPadding() + STORY_HEADER - 24.dp, hung, time, { place(title) }) { scroll.value }
    }
}

/** Le nom du mois, qui quitte la couverture pour l'en-tête, où l'année le rejoint. [middle] est le milieu des boutons. */
@Composable
private fun SmallTitle(d: MonthlyRewindData, width: Dp, middle: Dp, hung: Boolean, time: () -> Float, from: () -> Offset?, scrolled: () -> Int) {
    val left = (width - 520.dp).coerceAtLeast(0.dp) / 2 + 24.dp
    var titleWidth by remember { mutableIntStateOf(0) }
    var titleHeight by remember { mutableIntStateOf(0) }
    val semantics = if (hung) Modifier else Modifier.clearAndSetSemantics {}
    Box(Modifier.width(width - 48.dp)) {
        FittedText(rewindMonthName(d.month), 62.dp, TextWhite, FontWeight.Bold, semantics.onSizeChanged { titleWidth = it.width; titleHeight = it.height }.graphicsLayer {
            val p = easeInOut(span(time(), OPENING_ROLL, OPENING_ROLL + .9f))
            val to = Offset(left.toPx(), middle.toPx() - size.height * SMALL_TITLE / 2f - scrolled())
            val start = if (p < 1f) from() else to
            alpha = if (p <= 0f || start == null) 0f else 1f
            transformOrigin = TransformOrigin(0f, 0f)
            val place = lerp(start ?: to, to, p)
            translationX = place.x; translationY = place.y
            scaleX = lerp(1f, SMALL_TITLE, p); scaleY = scaleX
        }, heading = hung)
    }
    val yearSize = with(LocalDensity.current) { 19.dp.toSp() }
    Text("${d.month.year}", semantics.graphicsLayer {
        alpha = span(time(), OPENING_ROLL + .75f, OPENING_ROLL + .95f)
        translationX = left.toPx() + titleWidth * SMALL_TITLE + 8.dp.toPx()
        // Posée sur la même ligne que le mois, plus grand qu'elle.
        translationY = middle.toPx() - size.height / 2f + (titleHeight / 1.08f * SMALL_TITLE - yearSize.toPx()) * .355f - scrolled()
    }, color = TextGray, fontSize = yearSize, fontWeight = FontWeight.Medium, maxLines = 1)
}
