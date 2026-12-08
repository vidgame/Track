package com.example.gymtracker

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LiftShareDialog(exercise: Exercise, record: Record, isPersonalRecord: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data = remember(exercise, record, isPersonalRecord) { liftShareData(exercise, record, isPersonalRecord) }
    var showDate by rememberSaveable { mutableStateOf(true) }
    var showBadge by rememberSaveable { mutableStateOf(isPersonalRecord) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    var pendingSavePath by rememberSaveable { mutableStateOf<String?>(null) }
    val bitmap by produceState<Bitmap?>(null, data, showDate, showBadge) {
        value = null
        try {
            value = withContext(Dispatchers.Default) { renderLiftShareCard(context, data, showDate, showBadge) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = tr("Impossible de créer l’aperçu. Fermez puis réessayez.") }
    }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        val path = pendingSavePath
        pendingSavePath = null
        if (uri == null || path == null) {
            busy = false
        } else scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "w")?.use { output ->
                        File(path).inputStream().use { it.copyTo(output) }
                    } ?: error(tr("Destination indisponible"))
                }
                saved = true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = tr("L’image n’a pas pu être enregistrée. Réessayez.") }
            finally { busy = false }
        }
    }
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(DarkBg).safeDrawingPadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss, enabled = !busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour"), tint = TextWhite) }
                    Text(tr("Aperçu du partage"), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                }
                Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(24.dp))
                    .background(CardBg).border(1.dp, NeonBlue.copy(alpha = .35f), RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center) {
                    bitmap?.let { Image(it.asImageBitmap(), tr("Carte : %s, %s, %s", data.exerciseName, data.load, data.repetitions), Modifier.fillMaxSize()) }
                        ?: CircularProgressIndicator(color = NeonBlue)
                }
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CalendarToday, null, tint = TextGray)
                            Text(tr("Afficher la date"), color = TextWhite, modifier = Modifier.weight(1f).padding(12.dp))
                            Switch(showDate, { showDate = it; saved = false }, enabled = !busy,
                                colors = SwitchDefaults.colors(checkedTrackColor = NeonBlue))
                        }
                        if (isPersonalRecord) {
                            HorizontalDivider(color = CardBgElevated)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.EmojiEvents, null, tint = Gold)
                                Text(tr("Badge record perso"), color = TextWhite, modifier = Modifier.weight(1f).padding(12.dp))
                                Switch(showBadge, { showBadge = it; saved = false }, enabled = !busy,
                                    colors = SwitchDefaults.colors(checkedTrackColor = NeonBlue))
                            }
                        }
                    }
                }
                if (exercise.isBodyweight) Text(tr("Votre poids reste privé : seuls le lest (+) ou l’assistance (−) sont partagés."), color = TextGray, fontSize = 13.sp)
                error?.let { Text(it, color = NeonRed) }
                if (saved) Text(tr("Image enregistrée"), color = NeonGreen)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    enabled = bitmap != null && !busy,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                    onClick = {
                        val snapshot = bitmap ?: return@OutlinedButton
                        busy = true; error = null; saved = false
                        scope.launch {
                            try {
                                val file = withContext(Dispatchers.IO) { writeLiftShareJpeg(context, snapshot) }
                                pendingSavePath = file.absolutePath
                                saveLauncher.launch("Track-lift-${record.date}.jpg")
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { error = tr("Impossible d’enregistrer l’image."); busy = false }
                        }
                    }
                ) { Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Enregistrer"), color = TextWhite, fontSize = 12.sp) }
                Button(
                    enabled = bitmap != null && !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = Color.Black),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                    onClick = {
                        val snapshot = bitmap ?: return@Button
                        busy = true; error = null
                        scope.launch {
                            try {
                                val file = withContext(Dispatchers.IO) { writeLiftShareJpeg(context, snapshot) }
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/jpeg"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    clipData = ClipData.newRawUri("Performance Track", uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, tr("Partager ma performance")))
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { error = tr("Impossible d’ouvrir le partage. Réessayez.") }
                            finally { busy = false }
                        }
                    }
                ) { Icon(Icons.Default.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Partager"), fontSize = 12.sp) }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = NeonBlue)
        }
    }
}

/** The very same bitmap is previewed, saved and shared. Branding is always drawn. */
internal fun renderLiftShareCard(context: Context, data: LiftShareData, showDate: Boolean, showBadge: Boolean): Bitmap {
    val bitmap = Bitmap.createBitmap(1080, 810, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val category = CATEGORIES.find { it.name == data.category }
    val accent = (category?.color ?: NeonBlue).toArgb()
    paint.shader = LinearGradient(0f, 0f, 1080f, 810f, intArrayOf(0xFF19232C.toInt(), 0xFF09090B.toInt()), null, Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, 1080f, 810f, paint)
    paint.shader = null
    // Abstract rings evoke motion without pretending to illustrate a specific exercise.
    paint.color = accent; paint.alpha = 25; paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f
    for (radius in listOf(180f, 250f, 320f, 390f)) canvas.drawCircle(970f, 445f, radius, paint)
    paint.style = Paint.Style.FILL; paint.alpha = 255
    category?.let {
        val options = BitmapFactory.Options().apply { inSampleSize = 2; inScaled = false }
        val muscle = BitmapFactory.decodeResource(context.resources, it.iconRes, options)
        if (muscle != null) {
            paint.alpha = 45
            val scale = minOf(320f / muscle.width, 340f / muscle.height)
            val w = muscle.width * scale; val h = muscle.height * scale
            canvas.drawBitmap(muscle, null, RectF(865f - w / 2, 420f - h / 2, 865f + w / 2, 420f + h / 2), paint)
            muscle.recycle(); paint.alpha = 255
        }
    }
    paint.color = accent
    canvas.drawRoundRect(RectF(58f, 62f, 66f, 198f), 4f, 4f, paint)
    fun text(value: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false, maxWidth: Float = 936f) {
        paint.color = color; paint.textSize = size
        paint.typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        if (paint.measureText(value) > maxWidth) paint.textSize *= maxWidth / paint.measureText(value)
        canvas.drawText(value, x, y, paint)
    }
    text(categoryLabel(data.category).uppercase(uiLocale()), 94f, 87f, 25f, accent, true, 620f)
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFAFAFA.toInt(); textSize = 46f; typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    val title = StaticLayout.Builder.obtain(data.exerciseName, 0, data.exerciseName.length, titlePaint, 900)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL).setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END)
        .setIncludePad(false).build()
    canvas.save(); canvas.translate(94f, 112f); title.draw(canvas); canvas.restore()
    if (data.isPersonalRecord && showBadge) {
        val badge = RectF(800f, 48f, 1022f, 100f)
        paint.color = 0xFF171810.toInt()
        canvas.drawRoundRect(badge, 18f, 18f, paint)
        paint.color = 0xFFBA9647.toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f
        canvas.drawRoundRect(badge, 18f, 18f, paint)
        paint.style = Paint.Style.FILL

        paint.color = 0xFFFFD875.toInt()
        paint.textSize = 31f
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        val iconSize = 34f
        val gap = 12f
        val groupWidth = iconSize + gap + paint.measureText("PR")
        val groupLeft = badge.centerX() - groupWidth / 2f
        val iconTop = badge.centerY() - iconSize / 2f
        // Use the Material trophy silhouette, with no miniature frame around it.
        val trophy = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_share_trophy)!!.mutate()
        trophy.setBounds(groupLeft.toInt(), iconTop.toInt(), (groupLeft + iconSize).toInt(), (iconTop + iconSize).toInt())
        trophy.draw(canvas)
        val metrics = paint.fontMetrics
        val baseline = badge.centerY() - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText("PR", groupLeft + iconSize + gap, baseline, paint)
    }
    text("PERFORMANCE", 62f, 326f, 24f, 0xFFA1A1AA.toInt(), true)
    text(data.load, 58f, 435f, 98f, 0xFFFAFAFA.toInt(), true)
    text("× ${data.repetitions}", 62f, 508f, 44f, accent, true)
    if (showDate) text(SimpleDateFormat("d MMMM yyyy", uiLocale()).format(Date(data.date)), 62f, 578f, 30f, 0xFFA1A1AA.toInt())
    paint.color = 0xFF34343A.toInt(); canvas.drawRect(62f, 662f, 1018f, 664f, paint)
    val logo = BitmapFactory.decodeResource(context.resources, R.drawable.logo, BitmapFactory.Options().apply { inSampleSize = 4; inScaled = false })
    if (logo != null) {
        val logoHeight = 270f * logo.height / logo.width
        canvas.drawBitmap(logo, null, RectF(62f, 699f, 332f, 699f + logoHeight), paint)
        logo.recycle()
    }
    text(tr("CHAQUE RÉPÉTITION COMPTE"), 493f, 751f, 22f, 0xFFA1A1AA.toInt(), true, 525f)
    return bitmap
}

internal fun writeLiftShareJpeg(context: Context, bitmap: Bitmap): File {
    val directory = File(context.cacheDir, "lift-shares").apply { check(isDirectory || mkdirs()) }
    val expiry = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
    directory.listFiles()?.filter { it.lastModified() < expiry }?.forEach { it.delete() }
    val file = File.createTempFile("track-lift-", ".jpg", directory)
    try {
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
    } catch (e: Exception) { file.delete(); throw e }
    return file
}
