package com.zhousl.aether.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.zhousl.aether.ui.theme.AetherOnSurface
import com.zhousl.aether.ui.theme.AetherSurface

@Composable
fun composerQuotaColor(pace: ComposerQuotaPace): Color {
    val ink = AetherOnSurface
    val dark = AetherSurface.luminance() < .4f
    return when (pace) {
        ComposerQuotaPace.Fast -> if (dark) Color(0xFFFFC249) else Color(0xFFB17900)
        ComposerQuotaPace.TooFast -> if (dark) Color(0xFFFF6670) else Color(0xFFD3323C)
        ComposerQuotaPace.Exhausted, ComposerQuotaPace.Unknown -> ink.copy(alpha = .40f)
        ComposerQuotaPace.Normal -> ink
    }
}

@Composable
fun ComposerQuotaGlyph(segments: List<ComposerQuotaSegment>) {
    val track = AetherOnSurface.copy(alpha = 0.15f)
    val neutral = composerQuotaColor(ComposerQuotaPace.Exhausted)
    val centerColor = composerQuotaColor(overallComposerQuotaPace(segments.map { it.pace }))
    val segmentColors = segments.map { composerQuotaColor(it.pace) }
    val fractions = segments.map {
        animateFloatAsState((it.remaining ?: 0) / 100f, label = "composerQuota${it.window.name}")
    }
    Canvas(Modifier.size(28.dp)) {
        val unit = size.minDimension / 32f
        val diamond = 6.7f * unit
        rotate(45f) {
            drawRoundRect(
                centerColor,
                topLeft = center - Offset(diamond / 2, diamond / 2),
                size = Size(diamond, diamond),
                cornerRadius = CornerRadius(1.45f * unit),
            )
        }
        val gap = 20f
        val shortSpan = (360f - 2 * gap) / 3
        val longSpan = 2 * shortSpan
        for ((index, segment) in segments.withIndex()) {
            val outer = segment.window == QuotaWindow.Month
            val radius = (if (outer) 14.35f else 10.2f) * unit
            val start = when (segment.window) {
                QuotaWindow.FiveHours -> -90f - shortSpan / 2
                QuotaWindow.Week -> 90f - longSpan / 2
                QuotaWindow.Month -> -90f
            }
            val span = when (segment.window) {
                QuotaWindow.FiveHours -> shortSpan
                QuotaWindow.Week -> longSpan
                QuotaWindow.Month -> 360f
            }
            val topLeft = center - Offset(radius, radius)
            val diameter = Size(2 * radius, 2 * radius)
            val strokeWidth = (if (outer) 1.65f else 1.95f) * unit
            val trackStroke = Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round,
                pathEffect = if (segment.pace == ComposerQuotaPace.Unknown)
                    PathEffect.dashPathEffect(floatArrayOf(0.45f * unit, 2.4f * unit))
                else null,
            )
            drawArc(
                if (segment.pace == ComposerQuotaPace.Exhausted) neutral else track,
                start, span, false, topLeft, diameter, style = trackStroke,
            )
            val fraction = fractions[index].value.coerceIn(0f, 1f)
            if ((segment.remaining ?: 0) > 0 && fraction > 0f) {
                drawArc(segmentColors[index], start, span * fraction, false, topLeft, diameter,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
            }
        }
    }
}
