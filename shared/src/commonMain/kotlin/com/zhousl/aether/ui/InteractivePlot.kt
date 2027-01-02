package com.zhousl.aether.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhousl.aether.platform.LocalReduceMotion
import com.zhousl.aether.platform.SharedApplicationLifecycle
import com.zhousl.aether.shared.resources.*
import com.zhousl.aether.ui.theme.*
import kotlin.math.*
import org.jetbrains.compose.resources.stringResource

private fun AnswerPoint.drawable() = x.isFinite() && y.isFinite() && abs(x) <= 1e100 && abs(y) <= 1e100

internal class AnswerGeometry(val lines: List<List<AnswerPoint>>, val type: String) {
    private val points = lines.flatten().filter { it.drawable() }
    val hasPoints = points.isNotEmpty()
    val low = min(if (type == "bar") 0.0 else Double.POSITIVE_INFINITY, points.minOfOrNull { it.y } ?: 0.0)
    val high = max(if (type == "bar") 0.0 else Double.NEGATIVE_INFINITY, points.maxOfOrNull { it.y } ?: 0.0)
    val left = points.minOfOrNull { it.x } ?: 0.0
    val right = points.maxOfOrNull { it.x } ?: 0.0
    val pieTotal = if (type == "pie") lines.first().sumOf { it.y } else 0.0
    val maxIndex: Int get() = lines.maxOfOrNull { it.lastIndex } ?: 0
    fun x(p: AnswerPoint): Float = when {
        type == "bar" -> ((p.x + .5) / (lines.maxOfOrNull { it.size } ?: 1)).toFloat()
        left == right -> .5f
        else -> ((p.x - left) / (right - left)).toFloat()
    }
    fun y(value: Double) = if (high == low) .5f else ((high - value) / (high - low)).toFloat()
    fun pointAt(lineIndex: Int, index: Int): AnswerPoint? =
        lines.getOrNull(lineIndex)?.let { it.getOrNull(index) ?: it.lastOrNull() }
    fun nearest(x: Float, y: Float, hidden: Set<Int>, last: Int): Int {
        if (type == "pie") {
            var angle = (atan2(y - .5f, x - .5f) / (2 * PI) + 1.25) % 1.0
            lines.first().forEachIndexed { i, p ->
                angle -= p.y / pieTotal
                if (angle < 0) return i
            }
            return lines.first().lastIndex
        }
        var closest = Double.POSITIVE_INFINITY
        var result = -1
        lines.forEachIndexed { line, series ->
            if (line !in hidden) series.forEachIndexed { index, p ->
                if (index <= last && p.drawable()) {
                    val dx = this.x(p) - x
                    val dy = if (type == "bar") 0f else this.y(p.y) - y
                    val d = (dx * dx + dy * dy).toDouble()
                    if (d < closest) { result = index; closest = d }
                }
            }
        }
        return result
    }
}

@Composable
internal fun InteractivePlot(state: AnswerState, plot: AnswerPlot, large: Boolean, active: Boolean) {
    val palette = rememberVisualizationPalette()
    var expressionEditorOpen by remember { mutableStateOf(false) }
    val inputs = state.inputs
    // Data-series reveal animates entirely in the draw phase; reading frame here would recompose
    // the whole plot card on every frame.
    val usesTime = plot.usesTime
    val progress = if (usesTime) state.frame / 120.0 else 1.0
    val geometry = remember(plot, inputs, if (usesTime) state.frame else 0) {
        AnswerGeometry(plot.sample(inputs, progress), plot.type)
    }
    if (!geometry.hasPoints) {
        Text(stringResource(Res.string.visual_undefined), color = palette.muted,
            style = MaterialTheme.typography.bodySmall)
        return
    }
    val pie = plot.type == "pie"
    val hidden = state.hidden
    val selected = state.selected
    val maxIndex = geometry.maxIndex
    // Selection/final values are enough for the composed legend; the animated cut-off lives in draw.
    val last = maxIndex
    val current = if (selected in 0..last) selected else last
    val seriesColors = remember(plot, palette) {
        plot.series.mapIndexed { index, series ->
            series.color?.let { Color(it) } ?: palette.seriesColor(index)
        }
    }
    fun baseColor(index: Int): Color = seriesColors.getOrElse(index) { palette.seriesColor(index) }
    fun pointColor(seriesIndex: Int, pointIndex: Int): Color =
        plot.series.getOrNull(seriesIndex)?.pointColors?.getOrNull(pointIndex)?.let { Color(it) }
            ?: baseColor(seriesIndex)
    fun segmentColor(seriesIndex: Int, segmentIndex: Int): Color {
        val series = plot.series.getOrNull(seriesIndex) ?: return baseColor(seriesIndex)
        series.segmentColors.getOrNull(segmentIndex)?.let { return Color(it) }
        series.pointColors.getOrNull(segmentIndex)?.let { return Color(it) }
        return baseColor(seriesIndex)
    }
    fun pointName(index: Int) = plot.labels.getOrNull(index) ?: (index + 1).toString()

    val description = buildString {
        append(plot.xLabel)
        geometry.lines.forEachIndexed { index, series ->
            if (index !in hidden) {
                val point = series.getOrNull(current) ?: series.lastOrNull() ?: return@forEachIndexed
                append("  ${if (pie) pointName(current) else plot.series[index].name}: ${answerNumber(point.y)}")
            }
        }
    }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(palette.plotBackground)
            .border(1.dp, palette.plotBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (pie) {
            val pieHeight = if (large) 286.dp else 190.dp
            Box(Modifier.fillMaxWidth().height(pieHeight), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().semantics { contentDescription = description }
                    .pointerInput(geometry) {
                        detectTapGestures { tap ->
                            val index = geometry.nearest(
                                tap.x / size.width, tap.y / size.height, state.hidden, geometry.maxIndex,
                            )
                            state.selected = if (state.selected == index) -1 else index
                            state.playing = false
                        }
                    }) {
                    val inset = 4.dp.toPx()
                    val diameter = min(size.width, size.height) - inset * 2
                    val topLeft = center - Offset(diameter / 2, diameter / 2)
                    var start = -90f
                    geometry.lines.first().forEachIndexed { index, point ->
                        val sweep = (point.y / geometry.pieTotal * 360).toFloat()
                        val tint = pointColor(0, index)
                        drawArc(
                            tint.copy(alpha = if (selected < 0 || selected == index) 1f else .28f),
                            start, sweep, true, topLeft, Size(diameter, diameter),
                        )
                        start += sweep
                    }
                }
            }
            PlotLegend(
                palette = palette,
                labels = geometry.lines.first().mapIndexed { index, point ->
                    val name = pointName(index)
                    val pointValue = "$name · ${answerNumber(point.y)} (${answerNumber(point.y / geometry.pieTotal * 100)}%)"
                    pointValue to pointColor(0, index)
                },
                isSelected = { index -> selected < 0 || selected == index },
                onClick = { index -> state.selected = if (state.selected == index) -1 else index },
            )
        } else {
            Row(Modifier.fillMaxWidth().height(if (large) 300.dp else 176.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.width(46.dp).fillMaxHeight().padding(end = 6.dp, top = 3.dp, bottom = 3.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(answerNumber(geometry.high), style = MaterialTheme.typography.labelSmall, color = palette.muted, maxLines = 1)
                    Text(answerNumber((geometry.high + geometry.low) / 2), style = MaterialTheme.typography.labelSmall, color = palette.muted, maxLines = 1)
                    Text(answerNumber(geometry.low), style = MaterialTheme.typography.labelSmall, color = palette.muted, maxLines = 1)
                }
                Canvas(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = description }
                    .pointerInput(geometry) {
                        detectTapGestures { tap ->
                            val activeLast = if (plot.animate && !usesTime && !pie) {
                                geometry.maxIndex * state.frame / 120
                            } else geometry.maxIndex
                            val index = geometry.nearest(
                                tap.x / size.width, tap.y / size.height, state.hidden, activeLast,
                            )
                            state.selected = if (state.selected == index) -1 else index
                            state.playing = false
                        }
                    }) {
                    val drawLast = if (plot.animate && !usesTime && !pie) {
                        maxIndex * state.frame / 120
                    } else maxIndex
                    val inset = 2.dp.toPx()
                    val width = (size.width - inset * 2).coerceAtLeast(1f)
                    val height = (size.height - inset * 2).coerceAtLeast(1f)
                    // Horizontal guides and a slightly stronger zero line give the chart structure.
                    repeat(4) { index ->
                        val y = inset + height * index / 3f
                        drawLine(palette.grid, Offset(inset, y), Offset(inset + width, y), 1.dp.toPx())
                    }
                    if (geometry.low <= 0 && geometry.high >= 0) {
                        val zero = inset + geometry.y(0.0) * height
                        drawLine(palette.axis, Offset(inset, zero), Offset(inset + width, zero), 1.1.dp.toPx())
                    }
                    val seriesCount = geometry.lines.size
                    geometry.lines.forEachIndexed { seriesIndex, series ->
                        if (seriesIndex in hidden) return@forEachIndexed
                        val base = baseColor(seriesIndex)
                        val seriesLast = minOf(drawLast, series.lastIndex)
                        if (seriesLast < 0) return@forEachIndexed
                        val hasPointColors = plot.series.getOrNull(seriesIndex)?.pointColors?.isNotEmpty() == true
                        if (plot.type == "bar") {
                            val barWidth = width / series.size * .78f / seriesCount
                            val origin = inset + geometry.y(0.0) * height
                            for (i in 0..seriesLast) {
                                val point = series[i]
                                if (!point.drawable()) continue
                                val x = inset + geometry.x(point) * width + (seriesIndex - seriesCount / 2f) * barWidth
                                val y = inset + geometry.y(point.y) * height
                                drawRoundRect(
                                    color = pointColor(seriesIndex, i).copy(alpha = if (selected < 0 || selected == i) .92f else .38f),
                                    topLeft = Offset(x, min(origin, y)),
                                    size = Size(barWidth, abs(y - origin)),
                                    cornerRadius = CornerRadius(min(barWidth / 2, 3.dp.toPx())),
                                )
                            }
                        } else if (plot.type == "scatter") {
                            for (i in 0..seriesLast) {
                                val point = series[i]
                                if (!point.drawable()) continue
                                val center = Offset(inset + geometry.x(point) * width, inset + geometry.y(point.y) * height)
                                drawCircle(pointColor(seriesIndex, i), 3.4.dp.toPx(), center)
                            }
                        } else {
                            // Draw every segment independently so up/down or arbitrary stock moves can
                            // use their own color without splitting the series into multiple lines.
                            val strokeWidth = 2.2.dp.toPx()
                            var previous: Offset? = null
                            for (i in 0..seriesLast) {
                                val point = series[i]
                                if (!point.drawable()) { previous = null; continue }
                                val offset = Offset(inset + geometry.x(point) * width, inset + geometry.y(point.y) * height)
                                previous?.let { start ->
                                    drawLine(
                                        color = segmentColor(seriesIndex, i - 1),
                                        start = start,
                                        end = offset,
                                        strokeWidth = strokeWidth,
                                        cap = StrokeCap.Round,
                                    )
                                }
                                previous = offset
                            }
                            val hasSegmentColors = plot.series.getOrNull(seriesIndex)?.segmentColors?.isNotEmpty() == true
                            if (hasPointColors || hasSegmentColors || series.size <= 24 || plot.animate) {
                                val radius = if (hasPointColors) 2.8.dp.toPx() else 1.7.dp.toPx()
                                for (i in 0..seriesLast) {
                                    val point = series[i]
                                    if (!point.drawable()) continue
                                    drawCircle(
                                        pointColor(seriesIndex, i),
                                        radius,
                                        Offset(inset + geometry.x(point) * width, inset + geometry.y(point.y) * height),
                                    )
                                }
                            }
                        }
                        val focus = if (selected in 0..seriesLast) selected else if (plot.animate) seriesLast else -1
                        if (focus in 0..seriesLast && plot.type != "bar") {
                            val point = series[focus]
                            if (point.drawable()) {
                                val center = Offset(inset + geometry.x(point) * width, inset + geometry.y(point.y) * height)
                                val tint = pointColor(seriesIndex, focus)
                                drawCircle(tint.copy(alpha = .18f), 7.dp.toPx(), center)
                                drawCircle(tint, 3.8.dp.toPx(), center)
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 46.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val xPoint = geometry.lines.firstOrNull()?.let { it.getOrNull(current) ?: it.lastOrNull() }
                Text(
                    plot.labels.getOrNull(current) ?: "x = ${answerNumber(xPoint?.x ?: 0.0)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.ink,
                    maxLines = 1,
                )
                if (plot.xLabel.isNotBlank()) {
                    Text(plot.xLabel, style = MaterialTheme.typography.labelSmall, color = palette.muted, maxLines = 1)
                }
            }
            PlotLegend(
                palette = palette,
                labels = geometry.lines.mapIndexed { seriesIndex, _ ->
                    val point = geometry.pointAt(seriesIndex, current)
                    val label = "${plot.series[seriesIndex].name} · ${answerNumber(point?.y ?: Double.NaN)}"
                    label to baseColor(seriesIndex)
                },
                isSelected = { index -> index !in hidden },
                onClick = { index ->
                    state.hidden = when {
                        index in hidden -> hidden - index
                        hidden.size < geometry.lines.size - 1 -> hidden + index
                        else -> hidden
                    }
                },
            )
        }
        if (plot.animate && !pie && active) AnswerPlayback(state, palette)
        if (plot.series.any { it.expr != null }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { expressionEditorOpen = true }) {
                    Icon(LucideIcons.SquarePen, null, Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(Res.string.visual_edit_functions), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    if (expressionEditorOpen) {
        PlotExpressionDialog(plot = plot, state = state, onDismiss = { expressionEditorOpen = false })
    }
}

private data class PlotExpressionDraft(
    val originalIndex: Int?,
    val name: String,
    val source: String,
)

@Composable
private fun PlotExpressionDialog(
    plot: AnswerPlot,
    state: AnswerState,
    onDismiss: () -> Unit,
) {
    val drafts = remember(plot.series) {
        mutableStateListOf<PlotExpressionDraft>().apply {
            plot.series.forEachIndexed { index, series ->
                if (series.expr != null) add(PlotExpressionDraft(index, series.name, series.exprSource.orEmpty()))
            }
        }
    }
    var domainMin by remember(plot.domain) { mutableStateOf(answerNumber(plot.domain[0])) }
    var domainMax by remember(plot.domain) { mutableStateOf(answerNumber(plot.domain[1])) }
    var invalidDomain by remember { mutableStateOf(false) }
    var invalidFunction by remember { mutableStateOf(false) }
    val controlNames = state.spec.controls.map { it.id }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.visual_edit_functions)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                drafts.forEachIndexed { draftIndex, draft ->
                    OutlinedTextField(
                        value = draft.source,
                        onValueChange = { value ->
                            drafts[draftIndex] = draft.copy(source = value)
                            invalidFunction = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(draft.name.ifBlank { "f(x)" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        textStyle = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (plot.series.size + drafts.count { it.originalIndex == null } < 4) {
                    TextButton(onClick = {
                        drafts += PlotExpressionDraft(null, "f(x)", "sin(x)")
                        invalidFunction = false
                    }) {
                        Text(stringResource(Res.string.visual_add_function))
                    }
                }
                Text(stringResource(Res.string.visual_x_range), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = domainMin,
                        onValueChange = { domainMin = it; invalidDomain = false },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("x min") },
                        textStyle = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = domainMax,
                        onValueChange = { domainMax = it; invalidDomain = false },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("x max") },
                        textStyle = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (invalidDomain) {
                    Text(stringResource(Res.string.visual_domain_invalid), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall)
                }
                if (invalidFunction) {
                    Text(stringResource(Res.string.visual_function_invalid), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val min = domainMin.trim().toDoubleOrNull()
                val max = domainMax.trim().toDoubleOrNull()
                if (min == null || max == null || !min.isFinite() || !max.isFinite() || max <= min) {
                    invalidDomain = true
                    return@TextButton
                }
                val validSources = try {
                    drafts.forEach { draft ->
                        require(draft.source.isNotBlank())
                        AnswerExpression(draft.source, controlNames, allowX = true, allowT = plot.animate)
                    }
                    true
                } catch (_: Exception) {
                    false
                }
                if (!validSources) {
                    invalidFunction = true
                    return@TextButton
                }
                state.updatePlotDomain(min, max)
                drafts.forEach { draft ->
                    val original = draft.originalIndex
                    if (original != null) state.updatePlotExpression(original, draft.source)
                    else state.addPlotExpression(draft.source)
                }
                onDismiss()
            }) { Text(stringResource(Res.string.common_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.common_cancel)) }
        },
    )
}

@Composable
private fun PlotLegend(
    palette: VisualizationPalette,
    labels: List<Pair<String, Color>>,
    isSelected: (Int) -> Boolean,
    onClick: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        labels.forEachIndexed { index, (text, tint) ->
            val selected = isSelected(index)
            Row(
                Modifier.clip(RoundedCornerShape(9.dp))
                    .background(if (selected) palette.legendSurface else palette.plotBackground)
                    .border(1.dp, if (selected) palette.plotBorder else palette.plotBackground, RoundedCornerShape(9.dp))
                    .clickable(role = Role.Button) { onClick(index) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(if (selected) tint else palette.axis))
                Spacer(Modifier.width(5.dp))
                Text(
                    text,
                    color = if (selected) palette.ink else palette.muted,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun AnswerPlayback(state: AnswerState, palette: VisualizationPalette) {
    val background by SharedApplicationLifecycle.backgrounded.collectAsState()
    val focused = LocalWindowInfo.current.isWindowFocused
    val reduce = LocalReduceMotion.current
    val loop = state.spec.plot?.usesTime == true
    LaunchedEffect(state.playing, background, focused, reduce, loop) {
        if (!state.playing) return@LaunchedEffect
        if (background || !focused || reduce) { state.playing = false; return@LaunchedEffect }
        val start = withFrameMillis { it }
        val initial = state.frame
        while (state.playing) {
            withFrameMillis { now ->
                val step = initial + ((now - start) / 33).toInt()
                state.frame = if (loop) step % 121 else step.coerceAtMost(120)
                if (!loop && state.frame >= 120) state.playing = false
            }
        }
        state.playing = false
    }
    DisposableEffect(state) { onDispose { state.playing = false } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!reduce) IconButton(onClick = {
            state.selected = -1
            if (state.frame == 120) state.frame = 0
            state.playing = !state.playing
        }) {
            Icon(
                if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                stringResource(if (state.playing) Res.string.visual_pause else Res.string.visual_play),
                tint = palette.accent,
            )
        }
        Slider(
            state.frame / 120f,
            { state.playing = false; state.selected = -1; state.frame = (it * 120).roundToInt() },
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent),
        )
        IconButton(onClick = {
            state.playing = false; state.selected = -1; state.frame = (state.frame + 1) % 121
        }) { Icon(Icons.Rounded.SkipNext, stringResource(Res.string.visual_step), tint = palette.accent) }
    }
}

@Composable
internal fun AnswerDiagram(state: AnswerState, large: Boolean) {
    val nodes = state.spec.nodes
    val palette = rememberVisualizationPalette()
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(if (large) 330.dp else 200.dp)
            .clip(RoundedCornerShape(14.dp)).background(palette.legendSurface)
            .border(1.dp, palette.plotBorder, RoundedCornerShape(14.dp)),
    ) {
        val diameter = 36.dp
        val width = (maxWidth - diameter).coerceAtLeast(0.dp)
        val height = maxHeight - diameter
        Canvas(Modifier.fillMaxSize()) {
            fun position(n: AnswerNode) = Offset(diameter.toPx() / 2 + n.x * width.toPx(), diameter.toPx() / 2 + n.y * height.toPx())
            state.spec.edges.forEach { (a, b) ->
                drawLine(
                    if (a == state.node || b == state.node) palette.accent else palette.axis,
                    position(nodes[a]), position(nodes[b]), 2.dp.toPx(),
                )
            }
        }
        nodes.forEachIndexed { index, node ->
            Box(
                Modifier.absoluteOffset(width * node.x, height * node.y).size(diameter).clip(CircleShape)
                    .background(if (index == state.node) palette.accent else palette.plotBackground)
                    .semantics { contentDescription = node.label }
                    .clickable { state.node = index },
                contentAlignment = Alignment.Center,
            ) {
                Text((index + 1).toString(), color = if (index == state.node) Color.White else palette.ink)
            }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        nodes.forEachIndexed { i, node ->
            FilterChip(selected = state.node == i, onClick = { state.node = i }, label = { Text("${i + 1} · ${node.label}") })
        }
    }
    Text(nodes[state.node].detail, color = palette.ink, style = MaterialTheme.typography.bodyMedium)
}
