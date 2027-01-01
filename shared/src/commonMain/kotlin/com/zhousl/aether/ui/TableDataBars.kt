package com.zhousl.aether.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.zhousl.aether.platform.LocalReduceMotion
import com.zhousl.aether.ui.theme.AetherPrimary

/** Only compare like units. Never interpret dates, versions, or missing values as zero. */
internal fun dataBarFractions(values: List<String>): List<Float> {
    if (values.size !in 2..40) return emptyList()
    val percent = values.first().trim().endsWith('%')
    val numbers = values.map {
        val value = it.trim()
        if (value.endsWith('%') != percent) return emptyList()
        val n = value.removeSuffix("%").trim().toDoubleOrNull() ?: return emptyList()
        if (!n.isFinite() || n < 0 || (percent && n > 100)) return emptyList()
        n
    }
    val max = if (percent) 100.0 else numbers.max()
    if (max <= 0) return emptyList()
    return numbers.map { (it / max).toFloat() }
}

@Composable
fun <T> rememberTableBars(rows: List<List<T>>, cellText: (T) -> String): List<Float> = remember(rows) {
    if (rows.size !in 2..40 || rows.any { it.size != 2 }) emptyList()
    else dataBarFractions(rows.map { cellText(it[1]) })
}

@Composable
fun Modifier.tableDataBar(fraction: Float?): Modifier {
    if (fraction == null) return this
    val ink = AetherPrimary
    val reduce = LocalReduceMotion.current
    val progress = remember { Animatable(0f) }
    LaunchedEffect(fraction, reduce) {
        if (reduce) progress.snapTo(fraction) else progress.animateTo(fraction, tween(360))
    }
    return drawBehind {
        val height = 3.dp.toPx()
        val inset = 12.dp.toPx()
        val width = (size.width - 2 * inset).coerceAtLeast(0f)
        val y = size.height - 6.dp.toPx()
        val radius = CornerRadius(height / 2)
        val filled = width * if (reduce) fraction else progress.value
        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - inset - filled else inset
        drawRoundRect(ink.copy(alpha = .10f), Offset(inset, y), Size(width, height), radius)
        drawRoundRect(ink.copy(alpha = .75f), Offset(x, y), Size(filled, height), radius)
    }
}
