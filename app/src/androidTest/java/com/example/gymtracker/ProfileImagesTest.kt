package com.example.gymtracker

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream

class ProfileImagesTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun largePhotoIsBoundedWhenSelectedAndWhenLoadedFromFile() = runBlocking {
        val file = createLargePng(8000, 6000)
        try {
            // Call from Main to exercise the actual suspend API used by the UI.
            val selected = withContext(Dispatchers.Main) { decodeBitmapFromUri(context, Uri.fromFile(file)) }
            assertNotNull(selected)
            selected!!
            assertEquals(2048, selected.width)
            assertEquals(1536, selected.height)
            assertNotEquals(Bitmap.Config.HARDWARE, selected.config)
            selected.recycle()
            val cached = withContext(Dispatchers.Main) { decodeBitmapFromFile(file.absolutePath) }
            assertNotNull(cached)
            cached!!
            assertTrue(cached.width <= MAX_PROFILE_IMAGE_SIDE && cached.height <= MAX_PROFILE_IMAGE_SIDE)
            assertTrue(cached.allocationByteCount <= MAX_PROFILE_IMAGE_SIDE * MAX_PROFILE_IMAGE_SIDE * 4)
            cached.recycle()
        } finally { file.delete() }
    }

    @Test fun unreadablePhotoReturnsFailureWithoutCrashing() = runBlocking {
        val file = File.createTempFile("invalid-photo-", ".png", context.cacheDir)
        try {
            file.writeText("not an image")
            assertNull(withContext(Dispatchers.Main) { decodeBitmapFromUri(context, Uri.fromFile(file)) })
            assertNull(withContext(Dispatchers.Main) { decodeBitmapFromFile(file.absolutePath) })
        } finally { file.delete() }
    }

    private fun createLargePng(width: Int, height: Int): File {
        val file = File.createTempFile("large-photo-", ".png", context.cacheDir)
        // Generate a 48 MP fixture without allocating a 48 MP bitmap in the test.
        val row = ByteArray(width * 4 + 1)
        for (x in 0 until width) {
            row[x * 4 + 1] = 64
            row[x * 4 + 2] = 128.toByte()
            row[x * 4 + 3] = 192.toByte()
            row[x * 4 + 4] = 255.toByte()
        }
        val compressed = ByteArrayOutputStream()
        DeflaterOutputStream(compressed).use { deflater -> repeat(height) { deflater.write(row) } }
        DataOutputStream(file.outputStream()).use { output ->
            output.write(byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10))
            fun chunk(type: String, bytes: ByteArray) {
                val name = type.toByteArray(Charsets.US_ASCII)
                output.writeInt(bytes.size)
                output.write(name)
                output.write(bytes)
                output.writeInt(CRC32().apply { update(name); update(bytes) }.value.toInt())
            }
            val header = ByteArrayOutputStream().also { buffer ->
                DataOutputStream(buffer).use { it.writeInt(width); it.writeInt(height); it.write(byteArrayOf(8, 6, 0, 0, 0)) }
            }.toByteArray()
            chunk("IHDR", header)
            chunk("IDAT", compressed.toByteArray())
            chunk("IEND", byteArrayOf())
        }
        return file
    }
}
