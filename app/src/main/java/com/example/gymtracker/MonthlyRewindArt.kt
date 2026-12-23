package com.example.gymtracker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
    // Le disque rétrécit jusqu'à la taille d'un jour du calendrier : sans versions réduites, il scintillerait.
    bitmap.setHasMipMap(true)
    return bitmap.asImageBitmap()
}

/**
 * Décors des pages, rendus en 3D (voir tools/rewind-art). Leur repère fait [SCENE_WIDTH] × [SCENE_HEIGHT] :
 * plus large qu'un téléphone, pour que l'objet reste entier sur un écran court.
 */
internal enum class RewindScene(val file: String) { Pegboard("pegboard"), Barbell("bar"), Kettlebell("kettlebell"), Stopwatch("stopwatch") }
internal const val SCENE_WIDTH = 540f
internal const val SCENE_HEIGHT = 860f

/** Ce qui est écrit sur l'objet d'un décor. */
internal data class Engraving(val value: String, val unit: String, val caption: String = "")

/** Face avant du disque or dans le décor : les coins du carré qui l'entoure, en perspective. */
private val BarbellFace = floatArrayOf(85.1f, 151.7f, 450f, 163.8f, 442.5f, 541.7f, 94f, 589.9f)
private const val KETTLEBELL_Y = 512.6f

private fun rewindBitmap(context: Context, name: String): Bitmap = context.assets.open("rewind/$name.webp").use {
    checkNotNull(BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inMutable = true })) { name }
}
internal fun rewindSprite(context: Context, name: String): ImageBitmap = rewindBitmap(context, name).asImageBitmap()

/** Le décor, ses chiffres gravés une fois pour toutes dans l'image. À appeler hors du fil principal. */
internal fun rewindScene(context: Context, scene: RewindScene, engraving: Engraving?): ImageBitmap {
    val bitmap = rewindBitmap(context, scene.file)
    if (engraving != null) {
        val canvas = BitmapCanvas(bitmap)
        canvas.scale(bitmap.width / SCENE_WIDTH, bitmap.height / SCENE_HEIGHT)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = context.resources.getFont(R.font.rewind_display); textAlign = Paint.Align.CENTER }
        if (scene == RewindScene.Barbell) paint.engraveBarbell(canvas, engraving) else paint.castKettlebell(canvas, engraving)
    }
    return bitmap.asImageBitmap()
}

/** Taille du texte, réduite s'il dépasse [room]. */
private fun TextPaint.fit(text: String, size: Float, room: Float) {
    textSize = size
    val width = measureText(text)
    if (width > room) textSize = size * room / width
}

/** Texte en creux dans le disque : le noir de la gravure, et la lumière qui accroche son arête basse. */
private fun TextPaint.engraveBarbell(canvas: BitmapCanvas, text: Engraving) {
    canvas.concat(Matrix().apply { setPolyToPoly(floatArrayOf(0f, 0f, 400f, 0f, 400f, 400f, 0f, 400f), 0, BarbellFace, 0, 4) })
    fun cut(draw: () -> Unit) {
        canvas.save(); canvas.translate(1.3f, 1.7f); color = 0xB8FFF3C4.toInt(); draw(); canvas.restore()
        color = 0xED1D1200.toInt(); draw()
    }
    fit(text.value, 82f, 150f)
    cut { canvas.drawText(text.value, 200f, 124f, this) }
    fit(text.unit, 40f, 82f)
    cut { canvas.drawText(text.unit, 93f, 214f, this) }
    letterSpacing = .06f
    fit(text.caption, 25f, 318f)
    textSize = textSize.coerceAtLeast(16f)
    val caption = TextUtils.ellipsize(text.caption, this, 318f, TextUtils.TruncateAt.END).toString()
    val arc = TextPath().apply { arcTo(RectF(82f, 82f, 318f, 318f), 180f, -180f) }
    cut { canvas.drawTextOnPath(caption, arc, 0f, 0f, this) }
}

/** Lettres coulées en relief sur la face plate de la kettlebell. */
private fun TextPaint.castKettlebell(canvas: BitmapCanvas, text: Engraving) {
    fun cast(content: String, y: Float) {
        for ((tone, dx, dy) in listOf(Triple(0xD9000000, 1.5f, 2.5f), Triple(0x8CFFFFFF, -.8f, -1f), Triple(0xFFE6E2EE, 0f, 0f))) {
            color = tone.toInt()
            canvas.drawText(content, SCENE_WIDTH / 2 + dx, y + dy, this)
        }
    }
    fit(text.value, 94f, 196f)
    cast(text.value, KETTLEBELL_Y + 6f)
    letterSpacing = .06f
    fit(text.unit, 27f, 150f)
    cast(text.unit, KETTLEBELL_Y + 58f)
}

/** Disques de chaque côté de la barre d'une carte : un par tranche de quatre jours d'entraînement, cinq au plus. */
internal fun tilePlates(days: Int): Int = if (days <= 0) 0 else ((days + 3) / 4).coerceAtMost(5)
/** L'icône d'un mois : son ciel, et la barre chargée selon les jours d'entraînement. */
internal fun monthIconName(month: YearMonth, trainingDays: Int): String = "month-%02d-%d".format(java.util.Locale.ROOT, month.monthValue, tilePlates(trainingDays))
/** Les icônes déjà lues, pour ne pas clignoter quand la liste défile. */
internal val monthIcons = LruCache<String, ImageBitmap>(24)
