package com.example.gymtracker

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import java.time.YearMonth
import kotlin.random.Random
import android.graphics.Canvas as BitmapCanvas
import android.graphics.Path as TextPath

/** Ce qui est gravé sur le disque du mois. */
internal data class PlateText(val value: String, val unit: String, val top: String, val bottom: String)

/**
 * Le disque du mois, en fonte gravée. Dessiné une seule fois dans une image (à appeler hors du fil principal) :
 * la faire rouler ne coûte ensuite qu'une rotation, sans refaire les reflets à chaque image.
 */
internal fun ironPlate(side: Int, text: PlateText): ImageBitmap {
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = BitmapCanvas(bitmap)
    val c = side / 2f
    val r = c * .95f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    // La lumière vient d'en haut à gauche ; [stops] va du bord éclairé au bord opposé.
    fun disc(radius: Float, vararg stops: Pair<Float, Long>) {
        paint.shader = LinearGradient(c - r * .7f, c - r, c + r * .7f, c + r, stops.map { it.second.toInt() }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
        canvas.drawCircle(c, c, radius, paint)
    }
    fun face(radius: Float) {
        paint.shader = RadialGradient(c - r * .36f, c - r * .6f, r * 1.9f, intArrayOf(0xFF4B4E56.toInt(), 0xFF2A2C31.toInt(), 0xFF151619.toInt()), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(c, c, radius, paint)
    }
    disc(r, 0f to 0xFF8B8F98, .3f to 0xFF3A3D44, .7f to 0xFF1B1C20, 1f to 0xFF4A4D55)
    face(r * .955f)
    disc(r * .9f, 0f to 0xFF121316, .55f to 0xFF26282D, 1f to 0xFF5A5D66)
    face(r * .885f)
    // Grain de la fonte.
    val random = Random(3)
    val grain = Bitmap.createBitmap(IntArray(128 * 128) { (random.nextInt(22) shl 24) or if (random.nextBoolean()) 0xFFFFFF else 0 }, 128, 128, Bitmap.Config.ARGB_8888)
    paint.shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    canvas.drawCircle(c, c, r * .97f, paint)
    paint.shader = null

    val heavy = if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 800, false) else Typeface.DEFAULT_BOLD
    val lettering = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = heavy; textAlign = Paint.Align.CENTER }
    /** Lettres en relief : une ombre en bas à droite, une arête claire en haut à gauche. */
    fun raised(size: Float, spacing: Float, room: Float, content: String, draw: (Float, Float) -> Unit) {
        lettering.textSize = size
        lettering.letterSpacing = spacing
        val width = lettering.measureText(content)
        if (width > room) lettering.textSize = size * room / width
        val k = r / 184f
        for ((color, dx, dy) in listOf(Triple(0xA6000000, 1.6f, 2.2f), Triple(0x8CFFFFFF, -.8f, -1f), Triple(0xFFC3C7CF, 0f, 0f))) {
            lettering.color = color.toInt()
            draw(dx * k, dy * k)
        }
    }
    fun arc(content: String, radius: Float, size: Float, spacing: Float, sweep: Float) {
        val path = TextPath().apply { arcTo(RectF(c - radius, c - radius, c + radius, c + radius), 180f, sweep) }
        raised(size, spacing, radius * 2.7f, content) { dx, dy -> canvas.save(); canvas.translate(dx, dy); canvas.drawTextOnPath(content, path, 0f, 0f, lettering); canvas.restore() }
    }
    arc(text.top, r * .7f, r * .15f, .2f, 180f)
    arc(text.bottom, r * .785f, r * .115f, .18f, -180f)
    raised(r * .38f, 0f, r * .52f, text.value) { dx, dy -> canvas.drawText(text.value, c - r * .49f + dx, c + r * .13f + dy, lettering) }
    raised(r * .16f, 0f, r * .5f, text.unit) { dx, dy -> canvas.drawText(text.unit, c + r * .5f + dx, c + r * .058f + dy, lettering) }

    disc(r * .2f, 0f to 0xFF8B8F98, .3f to 0xFF3A3D44, 1f to 0xFF1B1C20)
    disc(r * .165f, .35f to 0xFFF3F5F8, .5f to 0xFF878B95, .65f to 0xFFD5D8DE)
    paint.shader = null
    paint.color = 0xFF050506.toInt()
    canvas.drawCircle(c, c, r * .12f, paint)
    return bitmap.asImageBitmap()
}

/** Le temps qu'il fait derrière la fenêtre. */
internal enum class Weather { Clear, Rain, Stars }

/** Le ciel d'un mois : du zénith à l'horizon, et l'astre (position dans la fenêtre, de 0 à 1). */
internal class MonthSky(val top: Color, val middle: Color, val horizon: Color, val light: Color, val sunX: Float, val sunY: Float, val weather: Weather = Weather.Clear)

/** Une lumière par mois : l'hiver bleu et bas, l'été haut et clair, l'automne en feu. */
private val MonthSkies = listOf(
    MonthSky(Color(0xFF141B33), Color(0xFF3A4F7D), Color(0xFF9DB2D0), Color(0xFFE8EEF8), .86f, .16f, Weather.Stars),
    MonthSky(Color(0xFF2A2746), Color(0xFF7C5A86), Color(0xFFE6A7A0), Color(0xFFFFDCC8), .4f, .54f),
    MonthSky(Color(0xFF3F5F86), Color(0xFF7E9AAE), Color(0xFFD5D3C4), Color(0xFFF4EFDD), .61f, .42f, Weather.Rain),
    MonthSky(Color(0xFF4F86A8), Color(0xFFA3C9CC), Color(0xFFF3DDB4), Color(0xFFFFF1CC), .4f, .46f),
    MonthSky(Color(0xFF3E857C), Color(0xFF8FBE95), Color(0xFFE4E3A4), Color(0xFFFFF8CF), .61f, .4f),
    MonthSky(Color(0xFF2382A3), Color(0xFF79BFC0), Color(0xFFD9EBC6), Color(0xFFFFFCE0), .4f, .24f),
    MonthSky(Color(0xFF156FA3), Color(0xFF4CA6CC), Color(0xFFA9DEE4), Color(0xFFFFFBE6), .61f, .2f),
    MonthSky(Color(0xFF1B6479), Color(0xFF5FAFA6), Color(0xFFF7D993), Color(0xFFFFEDB0), .4f, .4f),
    MonthSky(Color(0xFF46506B), Color(0xFFB98A7C), Color(0xFFF3C98F), Color(0xFFFFE9BE), .61f, .46f),
    MonthSky(Color(0xFF3B1D3F), Color(0xFF9C3B46), Color(0xFFF59B52), Color(0xFFFFE0A0), .4f, .5f),
    MonthSky(Color(0xFF23283A), Color(0xFF4B566E), Color(0xFF98A0AC), Color(0xFFC9CED6), .61f, .4f, Weather.Rain),
    MonthSky(Color(0xFF0D1230), Color(0xFF2B2F5C), Color(0xFF75608E), Color(0xFFF2EBFA), .13f, .18f, Weather.Stars)
)
internal fun monthSky(month: YearMonth): MonthSky = MonthSkies[month.monthValue - 1]

/** Disques de chaque côté de la barre d'une carte : un par tranche de quatre jours d'entraînement, cinq au plus. */
internal fun tilePlates(days: Int): Int = if (days <= 0) 0 else ((days + 3) / 4).coerceAtMost(5)

/** La même salle chaque mois, à contre-jour : seuls changent le ciel, le temps et la charge de la barre. */
internal fun DrawScope.gymWindow(sky: MonthSky, plates: Int, seed: Int) {
    val u = size.width / 172f
    val shade = Color(0xFF0B0A0E)
    val frame = Color(0xFF141217)
    drawRect(Color(0xFF17151B))
    val window = Offset(10 * u, 10 * u)
    val pane = Size(size.width - 20 * u, size.height * .7f)
    val bottom = window.y + pane.height
    val random = Random(seed)
    clipRect(window.x, window.y, window.x + pane.width, bottom) {
        drawRect(Brush.verticalGradient(listOf(sky.top, sky.middle, sky.horizon), window.y, bottom), window, pane)
        if (sky.weather == Weather.Stars) repeat(34) { drawCircle(Color.White.copy(alpha = .35f + random.nextFloat() * .5f), (.35f + random.nextFloat() * .5f) * u, Offset(window.x + random.nextFloat() * pane.width, window.y + random.nextFloat() * pane.height * .6f)) }
        if (sky.weather != Weather.Rain) {
            val sun = Offset(window.x + sky.sunX * pane.width, window.y + sky.sunY * pane.height)
            val radius = (if (sky.weather == Weather.Stars) 7f else 13f) * u
            drawCircle(sky.light.copy(alpha = .1f), radius * 2.6f, sun)
            drawCircle(sky.light.copy(alpha = .16f), radius * 1.7f, sun)
            drawCircle(sky.light, radius, sun)
        }
        // La ville, en deux plans.
        for ((tone, tall) in listOf(.35f to .36f, .68f to .24f)) {
            val color = lerp(sky.horizon, shade, tone)
            var x = window.x
            while (x < window.x + pane.width) {
                val width = (7 + random.nextFloat() * 11) * u
                val height = pane.height * tall * (.45f + random.nextFloat() * .55f)
                drawRect(color, Offset(x, bottom - height), Size(width + .5f, height))
                if (sky.weather != Weather.Clear && tone > .5f) repeat(3) {
                    if (random.nextFloat() < .6f) drawRect(Color(0xFFFFD489).copy(alpha = .8f), Offset(x + width * (.2f + random.nextFloat() * .5f), bottom - height * (.25f + random.nextFloat() * .55f)), Size(1.5f * u, 2 * u))
                }
                x += width
            }
        }
        if (sky.weather == Weather.Rain) repeat(46) {
            val start = Offset(window.x + random.nextFloat() * pane.width, window.y + random.nextFloat() * pane.height)
            drawLine(Color.White.copy(alpha = .26f), start, start + Offset(-2 * u, 8 * u), .7f * u)
        }
    }
    for (i in 0..4) drawRect(frame, Offset(window.x + pane.width * i / 4 - 1.5f * u, window.y), Size(3 * u, pane.height))
    for (i in 0..2) drawRect(frame, Offset(window.x, window.y + pane.height * i / 2 - 1.5f * u), Size(pane.width, 3 * u))

    // Le sol, éclairé par la fenêtre.
    val floor = size.height * .83f
    drawRect(Color(0xFF201D24), Offset(0f, floor), Size(size.width, size.height - floor))
    val glow = Brush.verticalGradient(listOf(sky.horizon.copy(alpha = .5f), sky.horizon.copy(alpha = .06f)), floor, size.height)
    val beams = Path()
    fun spread(x: Float) = center.x + (x - center.x) * 1.45f
    for (i in 0..3) {
        val left = window.x + pane.width * i / 4 + 2.5f * u
        val right = window.x + pane.width * (i + 1) / 4 - 2.5f * u
        beams.moveTo(left, floor); beams.lineTo(right, floor); beams.lineTo(spread(right), size.height); beams.lineTo(spread(left), size.height); beams.close()
    }
    drawPath(beams, glow)

    // La cage et sa barre, en ombre chinoise, avec un liseré de lumière.
    val rim = lerp(sky.horizon, sky.light, .5f)
    val bar = size.height * .5f
    val rackTop = size.height * .3f
    val foot = floor + 7 * u
    for (side in listOf(-1f, 1f)) {
        val x = center.x + side * 33 * u
        drawRect(shade, Offset(x - 2.6f * u, rackTop), Size(5.2f * u, foot - rackTop))
        drawRect(rim.copy(alpha = .55f), Offset(x - side * 2.6f * u - .45f * u, rackTop), Size(.9f * u, floor - rackTop))
        drawRoundRect(shade, Offset(x - 9 * u, foot - 1.5f * u), Size(18 * u, 3 * u), CornerRadius(u))
    }
    drawRect(shade, Offset(center.x - 35.6f * u, rackTop - 1.5f * u), Size(71.2f * u, 5 * u))
    drawRoundRect(shade, Offset(center.x - 78 * u, bar - 1.4f * u), Size(156 * u, 2.8f * u), CornerRadius(1.4f * u))
    val heights = listOf(52f, 52f, 44f, 34f, 26f)
    for (side in listOf(-1f, 1f)) {
        drawRect(shade, Offset(center.x + side * 40 * u - 1.5f * u, bar - 5 * u), Size(3 * u, 10 * u))
        repeat(plates) { i ->
            val x = center.x + side * (45.5f + i * 6.4f) * u
            val height = heights[i] * u
            drawRoundRect(shade, Offset(x - 2.8f * u, bar - height / 2), Size(5.6f * u, height), CornerRadius(1.6f * u))
            drawRoundRect(rim, Offset(x - 2.3f * u, bar - height / 2), Size(4.6f * u, 1.1f * u), CornerRadius(.5f * u))
        }
    }
    // Un banc et une kettlebell posés dans la lumière.
    translate(center.x - 13 * u, floor - 11 * u) {
        drawRoundRect(shade, Offset(0f, 0f), Size(26 * u, 5 * u), CornerRadius(1.8f * u))
        for (x in listOf(3f, 20f)) drawRect(shade, Offset(x * u, 4 * u), Size(3 * u, 15 * u))
    }
    val bell = Offset(size.width - 25 * u, floor + 6 * u)
    drawCircle(shade, 6.2f * u, bell)
    drawPath(Path().apply { moveTo(bell.x - 4 * u, bell.y - 3 * u); quadraticTo(bell.x - 6 * u, bell.y - 13 * u, bell.x, bell.y - 13 * u); quadraticTo(bell.x + 6 * u, bell.y - 13 * u, bell.x + 4 * u, bell.y - 3 * u) }, shade, style = Stroke(2.2f * u))
}
