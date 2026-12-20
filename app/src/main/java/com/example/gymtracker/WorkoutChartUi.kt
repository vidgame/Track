package com.example.gymtracker

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale

/** Rendering shared only by the two exercise charts; all values come from their existing series. */
@Composable
internal fun WorkoutPlot(
    values: List<Float>,
    labels: Map<Int, String>,
    accent: Color,
    header: String,
    valueLabel: String,
    selectedIndex: Int?,
    onPointSelected: (Int?) -> Unit,
    modifier: Modifier = Modifier,
    seriesLabel: String = tr("Performance"),
    footer: String = tr("Touchez un point pour voir la séance"),
    summary: String? = null,
    defaultHighlightedIndex: Int = values.lastIndex
) {
    if (values.isEmpty()) return
    val density = LocalDensity.current
    val currentOnPointSelected by rememberUpdatedState(onPointSelected)
    val scale = remember(values) { workoutChartScale(values) }
    val range = scale.maximum - scale.minimum
    val tangents = remember(values) { workoutChartTangents(values) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val rightPad = with(density) { 24.dp.toPx() }
    val topPad = with(density) { 12.dp.toPx() }
    val bottomPad = with(density) { 30.dp.toPx() }
    val numberFormat = remember {
        NumberFormat.getNumberInstance(uiLocale()).apply { maximumFractionDigits = 2 }
    }
    val labelPaint = remember(density) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color(0xFF949EAD).toArgb()
            textSize = with(density) { 10.sp.toPx() }
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
    }
    val axisLabels = scale.ticks.reversed().map { numberFormat.format(it) }
    val leftPad = maxOf(with(density) { 44.dp.toPx() },
        axisLabels.maxOf { labelPaint.measureText(it) } + with(density) { 30.dp.toPx() })
    val positions = remember(values, canvasSize, density, leftPad) {
        val plotWidth = (canvasSize.width - leftPad - rightPad).coerceAtLeast(0f)
        val plotHeight = (canvasSize.height - topPad - bottomPad).coerceAtLeast(0f)
        values.mapIndexed { index, value ->
            val fraction = if (values.size == 1) 0.5f else index.toFloat() / values.lastIndex
            Offset(leftPad + fraction * plotWidth, topPad + (1f - (value - scale.minimum) / range) * plotHeight)
        }
    }
    val shape = RoundedCornerShape(26.dp)
    val surface = Color(0xFF11161D)
    Column(modifier.fillMaxWidth()
        .clip(shape)
        .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.09f).compositeOver(surface), surface, Color(0xFF101216))))
        .border(1.dp, Brush.linearGradient(listOf(accent.copy(alpha = 0.23f), Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.08f))), shape)) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(6.dp).background(accent, CircleShape))
                Text(seriesLabel, color = Color(0xFFB4BEC9), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(10.dp))
            Text(buildAnnotatedString {
                append(valueLabel.removeSuffix(" kg"))
                if (valueLabel.endsWith(" kg")) withStyle(SpanStyle(color = Color(0xFF96A4B5), fontSize = 17.sp, fontWeight = FontWeight.Medium)) { append(" kg") }
            }, color = TextWhite, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
            Spacer(Modifier.height(5.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(header, color = Color(0xFF9BA8B8), fontSize = 11.sp, modifier = Modifier.weight(1f))
                if (summary != null) Text(summary, color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.background(accent.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp))
            }
        }
        Canvas(Modifier.fillMaxWidth().height(184.dp).onSizeChanged { canvasSize = it }
            .semantics { contentDescription = "$seriesLabel, $header, $valueLabel. ${trPlural(values.size, "%s point", "%s points")}." }
            .pointerInput(values, positions) {
                detectTapGestures { tap ->
                    // Select by horizontal position so small markers remain easy to reach.
                    val inPlot = tap.x >= leftPad - 12.dp.toPx() && tap.x <= canvasSize.width - rightPad + 12.dp.toPx() &&
                        tap.y >= topPad - 12.dp.toPx() && tap.y <= canvasSize.height - bottomPad
                    val nearest = if (inPlot) positions.indices.minByOrNull { kotlin.math.abs(positions[it].x - tap.x) } else null
                    currentOnPointSelected(nearest)
                }
            }) {
            if (canvasSize == IntSize.Zero) return@Canvas
            val bottom = size.height - bottomPad
            val plotHeight = bottom - topPad
            val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx()))
            axisLabels.forEachIndexed { index, label ->
                val y = topPad + plotHeight * index / axisLabels.lastIndex
                drawLine(Color.White.copy(alpha = if (index == axisLabels.lastIndex) 0.10f else 0.065f),
                    Offset(leftPad, y), Offset(size.width - rightPad, y),
                    strokeWidth = 0.75.dp.toPx(), pathEffect = if (index == axisLabels.lastIndex) null else dash)
                drawContext.canvas.nativeCanvas.drawText(label, leftPad - labelPaint.measureText(label) - 12.dp.toPx(), y + 3.dp.toPx(), labelPaint)
            }
            val line = Path().apply {
                moveTo(positions.first().x, positions.first().y)
                for (index in 1..positions.lastIndex) {
                    val previous = positions[index - 1]
                    val current = positions[index]
                    val controlWidth = (current.x - previous.x) / 3f
                    val valueToY = plotHeight / range / 3f
                    cubicTo(previous.x + controlWidth, previous.y - tangents[index - 1] * valueToY,
                        current.x - controlWidth, current.y + tangents[index] * valueToY, current.x, current.y)
                }
            }
            if (positions.size > 1) {
                val area = Path().apply {
                    addPath(line)
                    lineTo(positions.last().x, bottom)
                    lineTo(positions.first().x, bottom)
                    close()
                }
                drawPath(area, Brush.verticalGradient(
                    listOf(accent.copy(alpha = 0.22f), accent.copy(alpha = 0.06f), Color.Transparent),
                    startY = topPad, endY = bottom))
                // Layered strokes create a restrained halo without a costly blur or shadow.
                drawPath(line, accent.copy(alpha = 0.035f), style = Stroke(11.dp.toPx(), cap = StrokeCap.Round))
                drawPath(line, accent.copy(alpha = 0.09f), style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                drawPath(line, Brush.horizontalGradient(listOf(accent.copy(alpha = 0.70f), accent, lerp(accent, Color.White, 0.25f))),
                    style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            val markerIndex = selectedIndex ?: defaultHighlightedIndex
            positions.getOrNull(markerIndex)?.let { point ->
                drawLine(accent.copy(alpha = 0.25f), Offset(point.x, point.y), Offset(point.x, bottom),
                    strokeWidth = 1.dp.toPx(), pathEffect = dash)
            }
            if (positions.size <= 12) positions.forEachIndexed { index, point ->
                if (index != markerIndex) {
                    drawCircle(surface, 3.5.dp.toPx(), point)
                    drawCircle(accent.copy(alpha = 0.8f), 2.dp.toPx(), point)
                }
            }
            positions.getOrNull(markerIndex)?.let { point ->
                drawCircle(accent.copy(alpha = 0.08f), 12.dp.toPx(), point)
                drawCircle(accent.copy(alpha = 0.16f), 8.dp.toPx(), point)
                drawCircle(surface, 5.dp.toPx(), point)
                drawCircle(accent, 3.5.dp.toPx(), point)
                drawCircle(Color.White.copy(alpha = 0.95f), 1.5.dp.toPx(), point)
            }
            var previousLabelEnd = Float.NEGATIVE_INFINITY
            labels.entries.sortedBy { it.key }.forEach { (index, label) ->
                positions.getOrNull(index)?.let { point ->
                    val labelWidth = labelPaint.measureText(label)
                    val x = (point.x - labelWidth / 2f).coerceIn(0f, (size.width - labelWidth).coerceAtLeast(0f))
                    if (x >= previousLabelEnd + 8.dp.toPx()) {
                        drawContext.canvas.nativeCanvas.drawText(label, x, size.height - 9.dp.toPx(), labelPaint)
                        previousLabelEnd = x + labelWidth
                    }
                }
            }
        }
        Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.06f)))
        Text(footer, color = Color(0xFF929EAD), fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
    }
}
