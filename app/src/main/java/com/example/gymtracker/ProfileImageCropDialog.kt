package com.example.gymtracker

import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.flow.first
import java.util.*

private fun computeAvatarBaseSize(
    viewportWidth: Float,
    viewportHeight: Float,
    bitmapWidth: Int,
    bitmapHeight: Int
): Pair<Float, Float> {
    val bitmapAspect = bitmapWidth.toFloat() / bitmapHeight.toFloat()
    val viewportAspect = viewportWidth / viewportHeight
    return if (bitmapAspect > viewportAspect) {
        (viewportHeight * bitmapAspect) to viewportHeight
    } else {
        viewportWidth to (viewportWidth / bitmapAspect)
    }
}

private fun clampAvatarOffset(
    offset: Offset,
    viewportWidth: Float,
    viewportHeight: Float,
    displayedWidth: Float,
    displayedHeight: Float,
    zoom: Float
): Offset {
    val scaledWidth = displayedWidth * zoom
    val scaledHeight = displayedHeight * zoom
    val maxX = ((scaledWidth - viewportWidth) / 2f).coerceAtLeast(0f)
    val maxY = ((scaledHeight - viewportHeight) / 2f).coerceAtLeast(0f)
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY)
    )
}

private fun cropAvatarBitmap(
    source: Bitmap,
    viewportSize: IntSize,
    zoom: Float,
    offset: Offset
): Bitmap {
    val outputSize = minOf(viewportSize.width, viewportSize.height).coerceAtLeast(1)
    val output = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(output)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    val coverScale = maxOf(
        outputSize.toFloat() / source.width.toFloat(),
        outputSize.toFloat() / source.height.toFloat()
    )
    val finalScale = coverScale * zoom
    canvas.translate(outputSize / 2f + offset.x, outputSize / 2f + offset.y)
    canvas.scale(finalScale, finalScale)
    canvas.drawBitmap(source, -source.width / 2f, -source.height / 2f, paint)
    return output
}

@Composable
internal fun ProfileImageCropDialog(
    sourceBitmap: Bitmap,
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (Bitmap) -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f))
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = CardBg),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
            ) {
                val cropSide = 360.dp
                var viewportSize by remember { mutableStateOf(IntSize.Zero) }
                var zoom by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                val baseSize = if (viewportSize.width > 0 && viewportSize.height > 0) {
                    computeAvatarBaseSize(
                        viewportWidth = viewportSize.width.toFloat(),
                        viewportHeight = viewportSize.height.toFloat(),
                        bitmapWidth = sourceBitmap.width,
                        bitmapHeight = sourceBitmap.height
                    )
                } else {
                    0f to 0f
                }
                val displayedWidth = baseSize.first
                val displayedHeight = baseSize.second
                val previewBitmap = remember(sourceBitmap) { sourceBitmap.asImageBitmap() }

                LaunchedEffect(sourceBitmap) {
                    zoom = 1f
                    offset = Offset.Zero
                }

                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tr("Recadrer la photo"), color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(title, color = TextGray, fontSize = 12.sp)
                        }
                        TextButton(onClick = onDismiss) {
                            Text(tr("Annuler"), color = TextGray)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        tr("Pince pour zoomer, glisse pour déplacer"),
                        color = TextGray,
                        fontSize = 12.sp,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Box(
                        modifier = Modifier
                            .size(cropSide)
                            .clip(CircleShape)
                            .background(CardBgElevated)
                            .onSizeChanged { viewportSize = it }
                            .pointerInput(sourceBitmap, viewportSize, displayedWidth, displayedHeight) {
                                detectTransformGestures { _, pan, zoomChange, _ ->
                                    val newZoom = (zoom * zoomChange).coerceIn(1f, 5f)
                                    val proposedOffset = offset + pan
                                    offset = clampAvatarOffset(
                                        proposedOffset,
                                        viewportSize.width.toFloat(),
                                        viewportSize.height.toFloat(),
                                        displayedWidth,
                                        displayedHeight,
                                        newZoom
                                    )
                                    zoom = newZoom
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = previewBitmap,
                            contentDescription = tr("Aperçu de la photo"),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoom
                                    scaleY = zoom
                                    translationX = offset.x
                                    translationY = offset.y
                                }
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .border(2.dp, NeonBlue.copy(alpha = 0.95f), CircleShape)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                zoom = 1f
                                offset = Offset.Zero
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                        ) {
                            Text(tr("Réinitialiser"), color = TextGray)
                        }
                        Button(
                            onClick = {
                                if (viewportSize.width > 0 && viewportSize.height > 0) {
                                    onConfirm(
                                        cropAvatarBitmap(
                                            source = sourceBitmap,
                                            viewportSize = viewportSize,
                                            zoom = zoom,
                                            offset = clampAvatarOffset(
                                                offset,
                                                viewportSize.width.toFloat(),
                                                viewportSize.height.toFloat(),
                                                displayedWidth,
                                                displayedHeight,
                                                zoom
                                            )
                                        )
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonBlue),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(tr("Valider"), color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
