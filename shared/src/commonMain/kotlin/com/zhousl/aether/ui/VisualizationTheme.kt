package com.zhousl.aether.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

/**
 * Visualization surfaces have their own neutral light/dark themes instead of inheriting the
 * chat accent. Charts stay readable when the app theme changes and use a consistent series order.
 */
@Immutable
internal data class VisualizationPalette(
    val plotBackground: Color,
    val plotBorder: Color,
    val grid: Color,
    val axis: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val legendSurface: Color,
    val series: List<Color>,
) {
    fun seriesColor(index: Int): Color = series[index.mod(series.size)]
}

internal val LightVisualizationPalette = VisualizationPalette(
    plotBackground = Color(0xFFFCFDFF),
    plotBorder = Color(0xFFE1E7F0),
    grid = Color(0xFFE8EDF5),
    axis = Color(0xFFB8C2D1),
    ink = Color(0xFF172033),
    muted = Color(0xFF667085),
    accent = Color(0xFF2563EB),
    success = Color(0xFF0F9D72),
    warning = Color(0xFFD97706),
    danger = Color(0xFFD64545),
    legendSurface = Color(0xFFF3F6FA),
    series = listOf(
        Color(0xFF2563EB),
        Color(0xFFE11D48),
        Color(0xFF059669),
        Color(0xFFD97706),
        Color(0xFF7C3AED),
        Color(0xFF0891B2),
        Color(0xFF65A30D),
        Color(0xFFDB2777),
    ),
)

internal val DarkVisualizationPalette = VisualizationPalette(
    plotBackground = Color(0xFF111827),
    plotBorder = Color(0xFF2B3648),
    grid = Color(0xFF263244),
    axis = Color(0xFF526178),
    ink = Color(0xFFE7EDF7),
    muted = Color(0xFF98A6BA),
    accent = Color(0xFF60A5FA),
    success = Color(0xFF34D399),
    warning = Color(0xFFFBBF24),
    danger = Color(0xFFFB7185),
    legendSurface = Color(0xFF1A2434),
    series = listOf(
        Color(0xFF60A5FA),
        Color(0xFFFB7185),
        Color(0xFF34D399),
        Color(0xFFFBBF24),
        Color(0xFFA78BFA),
        Color(0xFF22D3EE),
        Color(0xFFA3E635),
        Color(0xFFF472B6),
    ),
)

@Composable
internal fun rememberVisualizationPalette(): VisualizationPalette {
    val dark = isSystemInDarkTheme()
    return remember(dark) { if (dark) DarkVisualizationPalette else LightVisualizationPalette }
}
