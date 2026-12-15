package com.example.gymtracker

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt

internal data class StepChartPoint(val date: Long, val steps: Int)

@Composable
private fun PedometerHistoryChart(points: List<StepChartPoint>) {
    if (points.isEmpty()) return

    val density = LocalDensity.current
    val axisDateFormat = remember { SimpleDateFormat("dd/MM", uiLocale()) }
    val tooltipDateFormat = remember { SimpleDateFormat("EEE d MMM", uiLocale()) }
    val maxVal = (points.maxOf { it.steps }.toFloat() * 1.15f).coerceAtLeast(1f)
    val minVal = 0f
    val range = (maxVal - minVal).coerceAtLeast(1f)
    val gridLines = 4
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    val leftPad = with(density) { 56.dp.toPx() }
    val rightPad = with(density) { 16.dp.toPx() }
    val topPad = with(density) { 20.dp.toPx() }
    val bottomPad = with(density) { 28.dp.toPx() }
    val labelPaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#A8A8A8")
            textSize = with(density) { 11.sp.toPx() }
            isAntiAlias = true
        }
    }

    val positions = remember(points, canvasSize) {
        if (canvasSize.width == 0 || points.isEmpty()) emptyList()
        else {
            val width = canvasSize.width.toFloat()
            val height = canvasSize.height.toFloat()
            val plotWidth = width - leftPad - rightPad
            val plotHeight = height - topPad - bottomPad
            points.mapIndexed { i, p ->
                val x = leftPad + (i.toFloat() / (points.size - 1).coerceAtLeast(1)) * plotWidth
                val y = topPad + (1f - (p.steps - minVal) / range) * plotHeight
                Offset(x, y)
            }
        }
    }

    LaunchedEffect(points) {
        selectedIndex = points.lastIndex
    }

    Box(modifier = Modifier.fillMaxWidth().height(260.dp)) {
        selectedIndex?.let { idx ->
            val point = points.getOrNull(idx)
            if (point != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                        .zIndex(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardBgElevated)
                        .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        tr("%s à %s pas", tooltipDateFormat.format(Date(point.date)), formatStepCount(point.steps)),
                        color = TextWhite,
                        fontSize = 12.sp
                    )
                }
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(CardBgElevated, CardBg)), RoundedCornerShape(16.dp))
                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
                .padding(8.dp)
                .onSizeChanged { canvasSize = it }
                .pointerInput(points, positions) {
                    detectTapGestures { tap ->
                        if (positions.isEmpty()) return@detectTapGestures
                        val hitRadius = with(density) { 28.dp.toPx() }
                        val nearest = positions.mapIndexed { index, pos -> index to pos }.minByOrNull { (_, pos) -> (pos - tap).getDistance() }
                        if (nearest != null && (nearest.second - tap).getDistance() <= hitRadius) {
                            selectedIndex = nearest.first
                        }
                    }
                }
        ) {
            if (positions.isEmpty()) return@Canvas
            val width = size.width
            val height = size.height
            val plotWidth = width - leftPad - rightPad
            val plotHeight = height - topPad - bottomPad

            repeat(gridLines + 1) { i ->
                val y = topPad + (plotHeight / gridLines) * i
                drawLine(Color.White.copy(alpha = 0.05f), Offset(leftPad, y), Offset(width - rightPad, y), strokeWidth = 1.dp.toPx())
                val value = ((maxVal / gridLines) * (gridLines - i)).roundToInt()
                drawContext.canvas.nativeCanvas.drawText(formatStepCount(value), 0f, y + 4.dp.toPx(), labelPaint)
            }
            drawLine(Color.White.copy(alpha = 0.08f), Offset(leftPad, topPad), Offset(leftPad, height - bottomPad), strokeWidth = 1.2.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.08f), Offset(leftPad, height - bottomPad), Offset(width - rightPad, height - bottomPad), strokeWidth = 1.2.dp.toPx())

            val path = Path()
            positions.forEachIndexed { i, pos ->
                if (i == 0) path.moveTo(pos.x, pos.y) else path.lineTo(pos.x, pos.y)
            }
            drawPath(path, NeonBlue, style = Stroke(2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (positions.size >= 2) {
                val fillPath = Path().apply {
                    addPath(path)
                    lineTo(positions.last().x, height - bottomPad)
                    lineTo(positions.first().x, height - bottomPad)
                    close()
                }
                drawPath(fillPath, Brush.verticalGradient(listOf(NeonBlue.copy(alpha = 0.25f), Color.Transparent)))
            }

            positions.forEachIndexed { i, pos ->
                val isSelected = selectedIndex == i
                drawCircle(if (isSelected) NeonPurple else NeonBlue, if (isSelected) 6.dp.toPx() else 4.dp.toPx(), pos)
            }

            val labelIndices = when {
                points.size <= 8 -> points.indices.toList()
                points.size <= 16 -> points.indices.filter { it % 2 == 0 || it == points.lastIndex }
                else -> listOf(0, points.size / 2, points.lastIndex)
            }.distinct()
            labelIndices.forEach { i ->
                val dateLabel = axisDateFormat.format(Date(points[i].date))
                val x = positions[i].x - labelPaint.measureText(dateLabel) / 2f
                val y = height - 6.dp.toPx()
                drawContext.canvas.nativeCanvas.drawText(dateLabel, x, y, labelPaint)
            }
        }
    }
}

private fun buildStepSeries(history: List<StepHistoryEntry>, rangeDays: Int): List<StepChartPoint> {
    if (rangeDays <= 0) return emptyList()
    val byDay = history.associate { it.dayKey to it.steps }
    val todayStart = startOfDay(System.currentTimeMillis())
    return (rangeDays - 1 downTo 0).map { offset ->
        val calendar = Calendar.getInstance().apply {
            timeInMillis = todayStart
            add(Calendar.DAY_OF_YEAR, -offset)
        }
        val date = calendar.timeInMillis
        StepChartPoint(date = date, steps = byDay[dayKey(date)] ?: 0)
    }
}

@Composable
internal fun PedometerWeeklyBarChart(
    points: List<StepChartPoint>,
    selectedWeekOffset: Int,
    modifier: Modifier = Modifier.height(260.dp)
) {
    if (points.isEmpty()) return

    val density = LocalDensity.current
    val axisDateFormat = remember { SimpleDateFormat("EEE", uiLocale()) }
    val tooltipDateFormat = remember { SimpleDateFormat("EEE d MMM", uiLocale()) }
    val todayStart = startOfDay(System.currentTimeMillis())
    val maxVal = (points.maxOf { it.steps }.toFloat() * 1.15f).coerceAtLeast(1f)
    val gridLines = 4
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    val leftPad = with(density) { 46.dp.toPx() }
    val rightPad = with(density) { 16.dp.toPx() }
    val topPad = with(density) { 18.dp.toPx() }
    val bottomPad = with(density) { 30.dp.toPx() }
    val labelPaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#A8A8A8")
            textSize = with(density) { 11.sp.toPx() }
            isAntiAlias = true
        }
    }

    val bars = remember(points, canvasSize) {
        if (canvasSize.width == 0 || points.isEmpty()) emptyList()
        else {
            val width = canvasSize.width.toFloat()
            val height = canvasSize.height.toFloat()
            val plotWidth = width - leftPad - rightPad
            val plotHeight = height - topPad - bottomPad
            val slotWidth = plotWidth / points.size
            val barWidth = (slotWidth * 0.62f).coerceAtMost(with(density) { 28.dp.toPx() })
            points.mapIndexed { index, point ->
                val centerX = leftPad + slotWidth * (index + 0.5f)
                val barHeight = if (maxVal <= 0f) 0f else ((point.steps / maxVal) * plotHeight).coerceAtLeast(with(density) { 3.dp.toPx() })
                val top = topPad + plotHeight - barHeight
                val rect = Rect(centerX - barWidth / 2f, top, centerX + barWidth / 2f, height - bottomPad)
                rect
            }
        }
    }

    LaunchedEffect(points, selectedWeekOffset) {
        selectedIndex = points.indexOfLast { it.date <= todayStart }.takeIf { it >= 0 } ?: points.lastIndex
    }

    Box(modifier = Modifier.fillMaxWidth().height(260.dp)) {
        selectedIndex?.let { idx ->
            val point = points.getOrNull(idx)
            if (point != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                        .zIndex(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardBgElevated)
                        .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        tr("%s • %s pas", tooltipDateFormat.format(Date(point.date)), formatStepCount(point.steps)),
                        color = TextWhite,
                        fontSize = 12.sp
                    )
                }
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(CardBgElevated, CardBg)), RoundedCornerShape(16.dp))
                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
                .padding(8.dp)
                .onSizeChanged { canvasSize = it }
                .pointerInput(points, bars) {
                    detectTapGestures { tap ->
                        if (bars.isEmpty()) return@detectTapGestures
                        val hitRadius = with(density) { 24.dp.toPx() }
                        val nearest = bars.mapIndexed { index, rect ->
                            index to Offset(rect.left + rect.width / 2f, rect.top + rect.height / 2f)
                        }.minByOrNull { (_, center) -> (center - tap).getDistance() }
                        if (nearest != null && (nearest.second - tap).getDistance() <= hitRadius) {
                            selectedIndex = nearest.first
                        }
                    }
                }
        ) {
            if (bars.isEmpty()) return@Canvas
            val width = size.width
            val height = size.height
            val plotHeight = height - topPad - bottomPad

            repeat(gridLines + 1) { i ->
                val y = topPad + (plotHeight / gridLines) * i
                drawLine(Color.White.copy(alpha = 0.05f), Offset(leftPad, y), Offset(width - rightPad, y), strokeWidth = 1.dp.toPx())
                val value = ((maxVal / gridLines) * (gridLines - i)).roundToInt()
                drawContext.canvas.nativeCanvas.drawText(formatStepCount(value), 0f, y + 4.dp.toPx(), labelPaint)
            }
            drawLine(Color.White.copy(alpha = 0.08f), Offset(leftPad, topPad), Offset(leftPad, height - bottomPad), strokeWidth = 1.2.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.08f), Offset(leftPad, height - bottomPad), Offset(width - rightPad, height - bottomPad), strokeWidth = 1.2.dp.toPx())

            bars.forEachIndexed { index, rect ->
                val point = points[index]
                val isSelected = selectedIndex == index
                val isFuture = point.date > todayStart && selectedWeekOffset == 0
                val color = when {
                    isSelected -> NeonPurple
                    isFuture -> TextGray.copy(alpha = 0.35f)
                    else -> NeonBlue
                }
                val barColor = if (isFuture) color else color.copy(alpha = if (point.steps == 0) 0.65f else 1f)
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(rect.left, rect.top),
                    size = androidx.compose.ui.geometry.Size(rect.width, rect.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )

                val label = axisDateFormat.format(Date(point.date))
                val x = rect.left + rect.width / 2f - labelPaint.measureText(label) / 2f
                drawContext.canvas.nativeCanvas.drawText(label, x, height - 6.dp.toPx(), labelPaint)
            }
        }
    }
}
