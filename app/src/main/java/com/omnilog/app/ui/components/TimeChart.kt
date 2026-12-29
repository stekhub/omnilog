package com.omnilog.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/** [axisLabel] is only set for the few points that should be named on the axis. */
data class ChartPoint(val label: String, val axisLabel: String?, val value: Double?, val goal: Double? = null)

enum class ChartStyle { BARS, LINE }

/** Axis from [min] to [max] with ticks at round numbers. */
internal data class Scale(val min: Double, val max: Double, val step: Double) {
    val ticks get() = generateSequence(min) { it + step }.takeWhile { it <= max + step / 1000 }.toList()

    companion object {
        fun of(low: Double, high: Double, targetSteps: Int = 3): Scale {
            val span = (high - low).takeIf { it > 0 } ?: max(high * 0.1, 1.0)
            val raw = span / targetSteps
            val magnitude = 10.0.pow(floor(log10(raw)))
            val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * magnitude >= raw * 0.999 } * magnitude
            val min = floor(low / step) * step
            return Scale(min, max(ceil(high / step) * step, min + step), step)
        }
    }
}

/**
 * Bar or line chart over time. Tap or drag across it to inspect a value. The caller shows the selected one.
 * One goal for all points is drawn as a line across the chart, differing goals as a mark at each point.
 */
@Composable
fun TimeChart(
    points: List<ChartPoint>, style: ChartStyle, color: Color, selected: Int?, onSelect: (Int?) -> Unit,
    description: String, modifier: Modifier = Modifier, goalLabel: String? = null,
) {
    val measurer = rememberTextMeasurer()
    val scheme = MaterialTheme.colorScheme
    val labelStyle: TextStyle = MaterialTheme.typography.labelMedium.copy(color = scheme.onSurfaceVariant)
    val surface = scheme.surfaceContainerLow
    val values = points.mapNotNull { it.value }
    val goals = points.mapNotNull { it.goal }.distinct()
    if (values.isEmpty()) return

    // Bars grow from zero. A line shows change, so it may start near the lowest value.
    val scale = if (style == ChartStyle.BARS) Scale.of(0.0, max(values.max(), goals.maxOrNull() ?: 0.0)) else Scale.of(values.min(), values.max())
    val decimals = if (scale.step < 0.1) 3 else 2 // enough for steps of 0.025 and 0.25
    val tickTexts = scale.ticks.map { it to measurer.measure(if (scale.max >= 10_000) it.compact() else it.short(decimals), labelStyle) }
    val axisWidth = tickTexts.maxOf { it.second.size.width }
    val grow = animatedProgress(1f)

    Canvas(
        modifier.fillMaxWidth().height(190.dp)
            .semantics { contentDescription = description }
            .pointerInput(points.size, axisWidth) {
                fun indexAt(x: Float): Int {
                    val left = axisWidth + 8.dp.toPx()
                    return ((x - left) / (size.width - left) * points.size).toInt().coerceIn(points.indices)
                }
                detectTapGestures { onSelect(indexAt(it.x)) }
            }
            .pointerInput(points.size, axisWidth) {
                fun indexAt(x: Float): Int {
                    val left = axisWidth + 8.dp.toPx()
                    return ((x - left) / (size.width - left) * points.size).toInt().coerceIn(points.indices)
                }
                detectHorizontalDragGestures(
                    onDragEnd = { onSelect(null) }, onDragCancel = { onSelect(null) },
                ) { change, _ ->
                    change.consume()
                    onSelect(indexAt(change.position.x))
                }
            },
    ) {
        val left = axisWidth + 8.dp.toPx()
        val top = 10.dp.toPx()
        val bottom = size.height - 24.dp.toPx()
        val slot = (size.width - left) / points.size
        fun x(i: Int) = left + slot * (i + 0.5f)
        fun y(v: Double) = (bottom - (v - scale.min) / (scale.max - scale.min) * (bottom - top)).toFloat()

        for ((tick, text) in tickTexts) {
            drawLine(scheme.outlineVariant, Offset(left, y(tick)), Offset(size.width, y(tick)), 1.dp.toPx())
            drawText(text, topLeft = Offset(axisWidth - text.size.width.toFloat(), y(tick) - text.size.height / 2f))
        }
        points.forEachIndexed { i, p ->
            p.axisLabel?.let {
                val text = measurer.measure(it, labelStyle)
                val tx = (x(i) - text.size.width / 2f).coerceIn(left, max(left, size.width - text.size.width))
                drawText(text, topLeft = Offset(tx, bottom + 6.dp.toPx()))
            }
        }
        if (style == ChartStyle.LINE && selected != null) {
            drawLine(scheme.outline, Offset(x(selected), top), Offset(x(selected), bottom), 1.dp.toPx())
        }

        when (style) {
            ChartStyle.BARS -> {
                val width = (slot - 2.dp.toPx()).coerceAtMost(24.dp.toPx()).coerceAtLeast(1.dp.toPx())
                val radius = CornerRadius(minOf(4.dp.toPx(), width / 2))
                points.forEachIndexed { i, p ->
                    val v = p.value?.takeIf { it > 0 } ?: return@forEachIndexed
                    val barTop = bottom - (bottom - y(v)) * grow
                    val rect = Rect(Offset(x(i) - width / 2, barTop), Size(width, bottom - barTop))
                    val path = Path().apply { addRoundRect(RoundRect(rect, topLeft = radius, topRight = radius)) }
                    drawPath(path, if (selected == null || selected == i) color else color.copy(alpha = 0.35f))
                }
            }
            ChartStyle.LINE -> {
                val dots = points.mapIndexedNotNull { i, p -> p.value?.let { Offset(x(i), y(it)) } }
                val line = Path().apply { dots.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
                if (dots.size > 1) {
                    val area = Path().apply {
                        addPath(line)
                        lineTo(dots.last().x, bottom)
                        lineTo(dots.first().x, bottom)
                        close()
                    }
                    drawPath(area, color.copy(alpha = 0.10f * grow))
                    drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                val marked = listOfNotNull(dots.last(), selected?.let { i -> points[i].value?.let { Offset(x(i), y(it)) } })
                val shown = if (dots.size <= 14) dots else marked
                (shown + marked).distinct().forEach {
                    drawCircle(surface, 6.dp.toPx(), it)
                    drawCircle(color, 4.dp.toPx(), it)
                }
            }
        }

        if (goals.isNotEmpty() && goals.all { it in scale.min..scale.max }) {
            val gy = y(goals.max())
            if (goals.size > 1) points.forEachIndexed { i, p ->
                p.goal?.let {
                    drawLine(scheme.onSurfaceVariant, Offset(x(i) - slot / 2, y(it)), Offset(x(i) + slot / 2, y(it)), 1.5.dp.toPx())
                }
            } else drawLine(
                scheme.onSurfaceVariant, Offset(left, gy), Offset(size.width, gy), 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
            )
            goalLabel?.let {
                val text = measurer.measure(it, labelStyle)
                val pad = 4.dp.toPx()
                val at = Offset(size.width - text.size.width - pad, (gy - text.size.height - pad).coerceAtLeast(0f))
                drawRoundRect(
                    surface.copy(alpha = 0.9f), Offset(at.x - pad, at.y),
                    Size(text.size.width + 2 * pad, text.size.height.toFloat()), CornerRadius(pad),
                )
                drawText(text, topLeft = at)
            }
        }
    }
}
