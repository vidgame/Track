package com.example.gymtracker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

internal suspend fun decodeBitmapFromUri(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    decodeProfileSafely {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val (width, height) = boundedImageSize(info.size.width, info.size.height)
                decoder.setTargetSize(width, height)
                decoder.isMutableRequired = false
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            decodeSampledProfileBitmap { context.contentResolver.openInputStream(uri) }
        }
    }
}

internal suspend fun decodeBitmapFromFile(path: String): Bitmap? = withContext(Dispatchers.IO) {
    decodeProfileSafely { decodeSampledProfileBitmap { File(path).inputStream() } }
}

private fun decodeSampledProfileBitmap(openStream: () -> InputStream?): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val header = openStream() ?: return null
    header.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = bitmapSampleSize(bounds.outWidth, bounds.outHeight)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val bitmap = openStream()?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
    val (width, height) = boundedImageSize(bitmap.width, bitmap.height)
    if (width == bitmap.width && height == bitmap.height) return bitmap
    return Bitmap.createScaledBitmap(bitmap, width, height, true).also { if (it !== bitmap) bitmap.recycle() }
}

private inline fun decodeProfileSafely(decode: () -> Bitmap?): Bitmap? = try {
    decode()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    android.util.Log.w("GymTracker", "Photo de profil illisible", e)
    null
} catch (e: OutOfMemoryError) {
    android.util.Log.w("GymTracker", "Mémoire insuffisante pour la photo de profil", e)
    null
}

internal suspend fun loadProfileBitmap(context: Context, storedPath: String?, storedUri: Uri?): Bitmap? {
    if (!storedPath.isNullOrBlank()) decodeBitmapFromFile(storedPath)?.let { return it }
    return storedUri?.let { decodeBitmapFromUri(context, it) }
}

internal suspend fun saveProfileBitmap(context: Context, bitmap: Bitmap): String = withContext(Dispatchers.IO) {
    val file = File.createTempFile("profile_picture_", ".jpg", context.filesDir)
    try {
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)) { tr("Impossible d'enregistrer la photo.") } }
        file.absolutePath
    } catch (e: Exception) {
        file.delete()
        throw e
    }
}
