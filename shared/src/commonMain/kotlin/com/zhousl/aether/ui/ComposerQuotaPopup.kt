package com.zhousl.aether.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.zhousl.aether.shared.resources.*
import com.zhousl.aether.ui.theme.AetherOnSurface
import com.zhousl.aether.ui.theme.AetherOnSurfaceVariant
import com.zhousl.aether.ui.theme.AetherSurface
import org.jetbrains.compose.resources.stringResource

class ComposerPopupAboveAnchor(
    private val gapPx: Int,
    private val alignEnd: Boolean = false,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val width = popupContentSize.width
        val alignLeft = (layoutDirection == LayoutDirection.Ltr) != alignEnd
        val x = if (alignLeft) anchorBounds.left else anchorBounds.right - width
        val above = anchorBounds.top - gapPx - popupContentSize.height
        return IntOffset(
            x.coerceIn(0, (windowSize.width - width).coerceAtLeast(0)),
            above.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
        )
    }
}

@Composable
fun ComposerQuotaAnchor(
    description: String,
    segments: List<ComposerQuotaSegment>,
    onOpen: () -> Unit = {},
    content: @Composable (close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    val position = remember(gap) { ComposerPopupAboveAnchor(gap, alignEnd = true) }
    // Popup uses its parent as the anchor, so keep this Box the size of the button.
    Box {
        IconButton(
            modifier = Modifier.width(43.dp).height(44.dp).semantics { contentDescription = description },
            onClick = {
                keyboard?.hide()
                if (!open) onOpen()
                open = !open
            },
        ) { ComposerQuotaGlyph(segments) }
        if (open) Popup(
            popupPositionProvider = position,
            onDismissRequest = { open = false },
            properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
        ) {
            Surface(
                modifier = Modifier.width(216.dp).heightIn(max = 300.dp),
                shape = RoundedCornerShape(15.dp),
                color = AetherSurface,
                shadowElevation = 7.dp,
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 11.dp, vertical = 6.dp)) {
                    content { open = false }
                }
            }
        }
    }
}

@Composable
fun CompactComposerQuota(
    title: String,
    segments: List<ComposerQuotaSegment>,
    checkedAt: Long?,
    busy: Boolean,
    error: String?,
    refresh: () -> Unit,
    close: () -> Unit,
    openDashboard: (() -> Unit)? = null,
) {
    val ink = AetherOnSurface
    val meta = AetherOnSurfaceVariant
    val overall = overallComposerQuotaPace(segments.map { it.pace })
    val pace = stringResource(when (overall) {
        ComposerQuotaPace.Normal -> Res.string.composer_quota_normal
        ComposerQuotaPace.Fast -> Res.string.composer_quota_fast
        ComposerQuotaPace.TooFast -> Res.string.composer_quota_too_fast
        ComposerQuotaPace.Exhausted -> Res.string.composer_quota_exhausted
        ComposerQuotaPace.Unknown -> Res.string.composer_quota_unknown
    })
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val titleModifier = Modifier.weight(1f)
            Row(
                if (openDashboard == null) titleModifier else titleModifier.heightIn(min = 40.dp)
                    .clickable(onClickLabel = stringResource(Res.string.codex_dashboard), onClick = openDashboard),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, Modifier.weight(1f, fill = false), color = ink, fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (openDashboard != null) Icon(Icons.Rounded.OpenInNew, null,
                    Modifier.padding(start = 4.dp).size(13.dp), tint = meta)
            }
            IconButton(onClick = refresh, enabled = !busy, modifier = Modifier.size(40.dp)) {
                if (busy) {
                    val loading = stringResource(Res.string.composer_quota_loading)
                    CircularProgressIndicator(Modifier.size(15.dp).semantics { contentDescription = loading },
                        color = ink, strokeWidth = 1.5.dp)
                } else Icon(Icons.Rounded.Refresh, stringResource(Res.string.common_refresh), Modifier.size(17.dp), tint = meta)
            }
            IconButton(onClick = close, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.Close, stringResource(Res.string.common_close), Modifier.size(16.dp), tint = meta)
            }
        }
        segments.forEach { CompactQuotaRow(it) }
        HorizontalDivider(Modifier.padding(top = 3.dp, bottom = 5.dp), color = ink.copy(alpha = .12f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.composer_quota_pace, pace), Modifier.weight(1f),
                color = meta, style = MaterialTheme.typography.labelSmall)
            if (checkedAt != null) {
                val time = remember(checkedAt) { formatQuotaTimestamp(checkedAt, includeDate = false) }
                Text(stringResource(Res.string.composer_quota_checked, time), color = meta,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
        if (error != null) Text(error, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun CompactQuotaRow(segment: ComposerQuotaSegment) {
    val ink = AetherOnSurface
    val label = when (val minutes = segment.durationMinutes) {
        QuotaWindow.FiveHours.minutes -> "5h"
        QuotaWindow.Week.minutes -> "1w"
        QuotaWindow.Month.minutes -> "1mo"
        else -> if (minutes % 60 == 0) "${minutes / 60}h" else "${minutes}m"
    }
    val remaining = segment.remaining
    val percent = remaining?.let { "$it%" } ?: "—"
    val available = if (remaining == null) stringResource(Res.string.composer_quota_unknown)
        else stringResource(Res.string.composer_quota_remaining, percent)
    val reset = segment.resetAt?.let {
        val time = remember(it) { formatQuotaTimestamp(it, includeDate = true) }
        stringResource(Res.string.composer_quota_reset, time)
    } ?: stringResource(Res.string.composer_quota_pending)
    val track = ink.copy(alpha = if (segment.pace == ComposerQuotaPace.Exhausted) .40f else .12f)
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.widthIn(min = 28.dp), color = ink, style = MaterialTheme.typography.labelMedium)
            Text(percent, Modifier.widthIn(min = 39.dp).semantics { contentDescription = available },
                color = ink, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End,
                style = MaterialTheme.typography.labelMedium)
            Text(reset, Modifier.weight(1f).padding(start = 7.dp), color = AetherOnSurfaceVariant,
                style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End)
        }
        val fraction = (remaining ?: 0) / 100f
        Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(track)
            .then(if (remaining == null) Modifier else Modifier.semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
            })) {
            if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction).height(3.dp).background(composerQuotaColor(segment.pace), RoundedCornerShape(50)))
        }
    }
}
