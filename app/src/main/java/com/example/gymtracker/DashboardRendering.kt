package com.example.gymtracker

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Geometry is only read by touch handling, so moving a row must not invalidate composition. */
internal class DashboardSearchGeometry {
    var list: LayoutCoordinates? = null
    var field: LayoutCoordinates? = null
    var button: LayoutCoordinates? = null
}

/** Hold small, unscaled images outside lazy items to avoid decoding large drawables during flings. */
@Composable
internal fun rememberDashboardArtwork(includeLogo: Boolean = true): Map<Int, ImageBitmap> {
    val resources = LocalContext.current.resources
    val requests = remember(includeLogo) {
        CATEGORIES.associate { it.iconRes to 256 } + if (includeLogo) mapOf(R.drawable.logo to 768) else emptyMap()
    }
    val artwork by produceState<Map<Int, ImageBitmap>>(emptyMap(), resources, requests) {
        value = withContext(Dispatchers.IO) {
            requests.mapNotNull { (id, maxSide) ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; inScaled = false }
                BitmapFactory.decodeResource(resources, id, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@mapNotNull null
                val options = BitmapFactory.Options().apply {
                    inScaled = false
                    inSampleSize = bitmapSampleSize(bounds.outWidth, bounds.outHeight, maxSide)
                }
                BitmapFactory.decodeResource(resources, id, options)?.let { id to it.asImageBitmap() }
            }.toMap()
        }
    }
    return artwork
}
