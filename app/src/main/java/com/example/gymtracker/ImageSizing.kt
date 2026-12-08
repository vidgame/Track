package com.example.gymtracker

internal const val MAX_PROFILE_IMAGE_SIDE = 2048

internal fun boundedImageSize(width: Int, height: Int, maxSide: Int = MAX_PROFILE_IMAGE_SIDE): Pair<Int, Int> {
    require(width > 0 && height > 0 && maxSide > 0) { tr("Dimensions d'image invalides.") }
    val longest = maxOf(width, height)
    if (longest <= maxSide) return width to height
    return (width.toLong() * maxSide / longest).toInt().coerceAtLeast(1) to
        (height.toLong() * maxSide / longest).toInt().coerceAtLeast(1)
}

internal fun bitmapSampleSize(width: Int, height: Int, maxSide: Int = MAX_PROFILE_IMAGE_SIDE): Int {
    require(width > 0 && height > 0 && maxSide > 0)
    var sample = 1
    while ((maxOf(width, height).toLong() + sample - 1L) / sample > maxSide && sample < (1 shl 30)) sample *= 2
    return sample
}
