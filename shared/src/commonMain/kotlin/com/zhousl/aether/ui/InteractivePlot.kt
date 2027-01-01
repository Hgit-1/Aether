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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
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
private fun traceColors() = listOf(AetherPrimary, Color(0xFF129B88), Color(0xFFE78A37), Color(0xFF5084E7))

@Composable
internal fun InteractivePlot(state: AnswerState, plot: AnswerPlot, large: Boolean, active: Boolean) {
    val inputs = state.inputs
    val progress = state.frame / 120.0
    val g = remember(plot, inputs, if (plot.usesTime) state.frame else 0) {
        AnswerGeometry(plot.sample(inputs, progress), plot.type)
    }
    if (!g.hasPoints) {
        Text(stringResource(Res.string.visual_undefined), color = AetherOnSurfaceVariant)
        return
    }
    val pie = plot.type == "pie"
    val palette = traceColors()
    val ink = AetherOnSurface
    val meta = AetherOnSurfaceVariant
    val grid = ink.copy(alpha = .10f)
    val hidden = state.hidden
    val selected = state.selected
    val maxIndex = g.maxIndex
    val last = if (plot.animate && !plot.usesTime && !pie) maxIndex * state.frame / 120 else maxIndex
    fun name(i: Int) = plot.labels.getOrNull(i) ?: (i + 1).toString()
    fun color(i: Int) = if (!pie || i < palette.size) palette[i] else Color.hsl((i * 137.5f) % 360f, .57f, .52f)
    val current = if (selected in 0..last) selected else last
    val description = buildString {
        append(plot.xLabel)
        g.lines.forEachIndexed { i, series ->
            if (i !in hidden) {
                val point = series.getOrNull(current) ?: series.lastOrNull() ?: return@forEachIndexed
                append("  ${if (pie) name(current) else plot.series[i].name}: ${answerNumber(point.y)}")
            }
        }
    }
    if (!pie) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(answerNumber(g.high), style = MaterialTheme.typography.labelSmall, color = meta)
        Text(plot.xLabel, style = MaterialTheme.typography.labelSmall, color = meta)
    }
    val graphModifier = if (pie) Modifier.fillMaxWidth().height(if (large) 290.dp else 186.dp)
        else Modifier.fillMaxWidth().height(if (large) 300.dp else 164.dp)
    Canvas(graphModifier.semantics { contentDescription = description }
        .pointerInput(g, hidden, last) {
            detectTapGestures { tap ->
                val i = g.nearest(tap.x / size.width, tap.y / size.height, hidden, last)
                state.selected = if (state.selected == i) -1 else i
                state.playing = false
            }
        }) {
        val inset = 6.dp.toPx()
        val w = (size.width - inset * 2).coerceAtLeast(1f)
        val h = (size.height - inset * 2).coerceAtLeast(1f)
        if (pie) {
            var start = -90f
            val diameter = min(w, h)
            val topLeft = center - Offset(diameter / 2, diameter / 2)
            g.lines.first().forEachIndexed { i, p ->
                val sweep = (p.y / g.pieTotal * 360).toFloat()
                drawArc(color(i).copy(alpha = if (selected < 0 || selected == i) 1f else .3f), start, sweep,
                    true, topLeft, Size(diameter, diameter))
                start += sweep
            }
            return@Canvas
        }
        repeat(5) { i ->
            val y = inset + h * i / 4
            drawLine(grid, Offset(inset, y), Offset(inset + w, y), 1.dp.toPx())
        }
        if (g.low <= 0 && g.high >= 0) {
            val zero = inset + g.y(0.0) * h
            drawLine(ink.copy(alpha = .32f), Offset(inset, zero), Offset(inset + w, zero), 1.dp.toPx())
        }
        val lines = g.lines.size
        g.lines.forEachIndexed { i, series ->
            if (i in hidden) return@forEachIndexed
            val path = Path()
            var connected = false
            val thickness = w / series.size * .78f / lines
            val seriesLast = minOf(last, series.lastIndex)
            for (j in 0..seriesLast) {
                val point = series[j]
                if (!point.drawable()) { connected = false; continue }
                val x = inset + g.x(point) * w
                val y = inset + g.y(point.y) * h
                when (plot.type) {
                    "bar" -> {
                        val origin = inset + g.y(0.0) * h
                        drawRect(color(i).copy(alpha = if (selected < 0 || selected == j) .90f else .4f),
                            Offset(x + (i - lines / 2f) * thickness, min(origin, y)), Size(thickness, abs(y - origin)))
                    }
                    "scatter" -> drawCircle(color(i), 3.dp.toPx(), Offset(x, y))
                    else -> {
                        if (connected) path.lineTo(x, y) else path.moveTo(x, y)
                        connected = true
                        if (series.size <= 16) drawCircle(color(i), 2.6.dp.toPx(), Offset(x, y))
                    }
                }
                if (j == selected || (plot.animate && j == seriesLast && plot.type != "bar")) {
                    drawCircle(color(i).copy(alpha = .20f), 7.dp.toPx(), Offset(x, y))
                    drawCircle(color(i), 4.dp.toPx(), Offset(x, y))
                }
            }
            if (plot.type == "line") drawPath(path, color(i), style = Stroke(2.dp.toPx()))
        }
    }
    if (!pie) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(answerNumber(g.low), style = MaterialTheme.typography.labelSmall, color = meta)
        val x = g.lines.firstOrNull()?.let { it.getOrNull(current) ?: it.lastOrNull() }?.x ?: 0.0
        Text(plot.labels.getOrNull(current) ?: "x = ${answerNumber(x)}", style = MaterialTheme.typography.labelMedium, color = ink)
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val count = if (pie) g.lines.first().size else g.lines.size
        repeat(count) { i ->
            val point = if (pie) g.lines.first()[i] else g.lines[i].getOrNull(current) ?: g.lines[i].last()
            val text = if (pie) "${name(i)} · ${answerNumber(point.y)} (${answerNumber(point.y / g.pieTotal * 100)}%)"
                else "${plot.series[i].name} · ${answerNumber(point.y)}"
            val selectedSeries = if (pie) selected == i else i !in hidden
            Row(Modifier.clip(RoundedCornerShape(10.dp)).background(AetherSurfaceHigh)
                .clickable(role = Role.Button) {
                    if (pie) state.selected = if (selected == i) -1 else i
                    else if (i in hidden) state.hidden = hidden - i
                    else if (hidden.size < count - 1) state.hidden = hidden + i
                }.padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(if (!selectedSeries) grid else color(i), CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(text, color = if (!selectedSeries) meta else ink, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    if (plot.animate && !pie && active) AnswerPlayback(state)
}

@Composable
private fun AnswerPlayback(state: AnswerState) {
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
            Icon(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                stringResource(if (state.playing) Res.string.visual_pause else Res.string.visual_play))
        }
        Slider(state.frame / 120f, { state.playing = false; state.selected = -1; state.frame = (it * 120).roundToInt() }, Modifier.weight(1f))
        IconButton(onClick = {
            state.playing = false; state.selected = -1; state.frame = (state.frame + 1) % 121
        }) { Icon(Icons.Rounded.SkipNext, stringResource(Res.string.visual_step)) }
    }
}

@Composable
internal fun AnswerDiagram(state: AnswerState, large: Boolean) {
    val nodes = state.spec.nodes
    val ink = AetherOnSurfaceVariant
    val accent = AetherPrimary
    BoxWithConstraints(Modifier.fillMaxWidth().height(if (large) 330.dp else 200.dp)
        .clip(RoundedCornerShape(14.dp)).background(AetherSurfaceHigh)) {
        val diameter = 36.dp
        val width = (maxWidth - diameter).coerceAtLeast(0.dp)
        val height = maxHeight - diameter
        Canvas(Modifier.fillMaxSize()) {
            fun position(n: AnswerNode) = Offset(diameter.toPx() / 2 + n.x * width.toPx(), diameter.toPx() / 2 + n.y * height.toPx())
            state.spec.edges.forEach { (a, b) ->
                drawLine(if (a == state.node || b == state.node) accent else ink.copy(alpha = .3f),
                    position(nodes[a]), position(nodes[b]), 2.dp.toPx())
            }
        }
        nodes.forEachIndexed { index, node ->
            Box(Modifier.absoluteOffset(width * node.x, height * node.y).size(diameter).clip(CircleShape)
                .background(if (index == state.node) accent else AetherSurface)
                .semantics { contentDescription = node.label }.clickable { state.node = index }, contentAlignment = Alignment.Center) {
                Text((index + 1).toString(), color = if (index == state.node) AetherOnPrimary else AetherOnSurface)
            }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        nodes.forEachIndexed { i, node ->
            FilterChip(selected = state.node == i, onClick = { state.node = i }, label = { Text("${i + 1} · ${node.label}") })
        }
    }
    Text(nodes[state.node].detail, color = AetherOnSurface, style = MaterialTheme.typography.bodyMedium)
}
