package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class MediaCopyTest {
    @Test fun copiesBytesAndRejectsOversizeAndEmptyStreams() {
        val bytes = ByteArray(150_000) { (it % 251).toByte() }
        val output = ByteArrayOutputStream()
        assertEquals(bytes.size.toLong(), copyMediaBounded(ByteArrayInputStream(bytes), output, bytes.size.toLong()))
        assertArrayEquals(bytes, output.toByteArray())
        assertThrows(IllegalArgumentException::class.java) { copyMediaBounded(ByteArrayInputStream(bytes), ByteArrayOutputStream(), 100) }
        assertThrows(IllegalArgumentException::class.java) { copyMediaBounded(ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream()) }
    }

    @Test fun recordIdentityCannotAttachMediaToReusedIds() {
        val record = Record(7, 3, 1000L, 60f, 8)
        val media = SetMedia("id", "image/jpeg", Exercise(3, "Squat", "Jambes"), record)
        assertTrue(media.matches(record.copy(weight = 80f, reps = 5)))
        assertFalse(media.matches(record.copy(date = 2000L)))
        assertFalse(media.matches(record.copy(exerciseId = 4)))
        assertFalse(media.matches(record.copy(id = 8)))
    }
}
