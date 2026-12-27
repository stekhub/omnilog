package com.omnilog.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnilog.app.R
import com.omnilog.app.domain.Macros
import com.omnilog.app.ui.theme.metrics

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(20.dp),
    container: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.cardColors(containerColor = container)
    val body: @Composable ColumnScope.() -> Unit = { Column(Modifier.padding(padding), content = content) }
    if (onClick == null) Card(modifier, MaterialTheme.shapes.large, colors, content = body)
    else Card(onClick, modifier, shape = MaterialTheme.shapes.large, colors = colors, content = body)
}

/** Animates from zero when it first appears, then follows [target]. */
@Composable
fun animatedProgress(target: Float): Float {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val value by animateFloatAsState(
        if (started) target else 0f, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessVeryLow), label = "progress",
    )
    return value
}

/** Open ring gauge. Anything above the goal is drawn as a second lap in the "over" colour. */
@Composable
fun GaugeRing(
    progress: Float, color: Color, modifier: Modifier = Modifier, stroke: Dp = 14.dp, sweep: Float = 270f,
    overColor: Color = MaterialTheme.metrics.over, content: @Composable ColumnScope.() -> Unit = {},
) {
    val shown = animatedProgress(progress.coerceIn(0f, 2f))
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val width = stroke.toPx()
            val size = Size(size.minDimension - width, size.minDimension - width)
            val topLeft = Offset((this.size.width - size.width) / 2, (this.size.height - size.height) / 2)
            val start = 90f + (360f - sweep) / 2
            val style = Stroke(width, cap = StrokeCap.Round)
            drawArc(track, start, sweep, false, topLeft, size, style = style)
            if (shown > 0.004f) drawArc(color, start, sweep * shown.coerceAtMost(1f), false, topLeft, size, style = style)
            if (shown > 1.004f) drawArc(overColor, start, sweep * (shown - 1f), false, topLeft, size, style = style)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}

@Composable
fun ProgressLine(progress: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val shown = animatedProgress(progress.coerceIn(0f, 1f))
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier.fillMaxWidth().height(height)) {
        val y = size.height / 2
        val r = size.height / 2
        drawLine(track, Offset(r, y), Offset(size.width - r, y), size.height, StrokeCap.Round)
        if (shown > 0.01f) {
            drawLine(color, Offset(r, y), Offset(r + (size.width - 2 * r) * shown, y), size.height, StrokeCap.Round)
        }
    }
}

@Composable
fun IconBadge(icon: ImageVector, color: Color, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.55f), tint = color)
    }
}

/** kcal, protein, carbs and fat in one row, each named, so colour is never the only cue. */
@Composable
fun MacroSummary(macros: Macros, modifier: Modifier = Modifier) {
    val m = MaterialTheme.metrics
    Row(modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        listOf(
            Triple(stringResource(R.string.kcal), macros.kcal.grouped(), m.calories),
            Triple(stringResource(R.string.protein), stringResource(R.string.grams, macros.protein.short()), m.protein),
            Triple(stringResource(R.string.carbs), stringResource(R.string.grams, macros.carbs.short()), m.carbs),
            Triple(stringResource(R.string.fat), stringResource(R.string.grams, macros.fat.short()), m.fat),
        ).forEach { (label, value, color) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value, style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(color))
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun NumberField(
    value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    suffix: String? = null, decimal: Boolean = true, imeAction: ImeAction = ImeAction.Next, onDone: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value, onValueChange = { onValueChange(it.filterNumber(decimal)) }, modifier = modifier,
        label = { Text(label, maxLines = 1) }, suffix = suffix?.let { { Text(it) } }, singleLine = true,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onDone = onDone?.let { { it() } }),
    )
}

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
}

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 32.dp), textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(start = 4.dp, top = 12.dp), style = MaterialTheme.typography.titleMedium)
}
