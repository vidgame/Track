package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class ImageSizingTest {
    @Test fun landscapeAndPortraitPhotosAreBoundedBeforeAllocation() {
        assertEquals(2048 to 1536, boundedImageSize(8000, 6000))
        assertEquals(1536 to 2048, boundedImageSize(6000, 8000))
        assertEquals(2048 to 2048, boundedImageSize(12000, 12000))
    }

    @Test fun smallPhotosAreNotEnlarged() {
        assertEquals(512 to 256, boundedImageSize(512, 256))
        assertEquals(1 to 1, boundedImageSize(1, 1))
    }

    @Test fun extremeAspectRatiosNeverProduceAZeroDimension() {
        assertEquals(1 to 2048, boundedImageSize(1, Int.MAX_VALUE))
        assertEquals(2048 to 1, boundedImageSize(Int.MAX_VALUE, 1))
    }

    @Test fun fallbackUsesPowerOfTwoSubsampling() {
        assertEquals(4, bitmapSampleSize(8000, 6000))
        assertEquals(8, bitmapSampleSize(12000, 12000))
        assertEquals(1, bitmapSampleSize(512, 512))
        assertTrue(bitmapSampleSize(Int.MAX_VALUE, 1, 1) > 0)
    }
}
