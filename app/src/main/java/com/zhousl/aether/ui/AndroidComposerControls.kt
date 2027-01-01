package com.zhousl.aether.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardVoice
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.zhousl.aether.R
import com.zhousl.aether.data.LlmProviderConfig
import com.zhousl.aether.ui.theme.AetherOnSurface
import com.zhousl.aether.ui.theme.AetherOnSurfaceVariant
import com.zhousl.aether.ui.theme.AetherSurface
import java.time.Duration
import java.time.Instant

internal class ComposerPopupAboveAnchor(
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
internal fun ComposerVoiceButton(conversationKey: String, onResult: (String) -> Unit) {
    val context = LocalContext.current
    var requestingConversation by rememberSaveable { mutableStateOf<String?>(null) }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val requestKey = requestingConversation
        requestingConversation = null
        if (requestKey == conversationKey && result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()?.trim()?.take(4000)?.takeIf(String::isNotEmpty)?.let(onResult)
        }
    }
    val unavailable = stringResource(R.string.chat_voice_unavailable)
    IconButton(
        modifier = Modifier.width(43.dp).height(44.dp),
        enabled = requestingConversation == null,
        onClick = {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            try {
                requestingConversation = conversationKey
                voice.launch(intent)
            } catch (_: ActivityNotFoundException) {
                requestingConversation = null
                Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
            } catch (_: SecurityException) {
                requestingConversation = null
                Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
            }
        },
    ) {
        Icon(Icons.Rounded.KeyboardVoice, stringResource(R.string.chat_voice), tint = AetherOnSurface)
    }
}

internal enum class ComposerQuotaPace {
    Normal, Fast, TooFast, Exhausted, Unknown,
}

internal fun composerQuotaPace(
    window: QuotaWindow,
    meter: ProviderQuotaMeter?,
    now: Instant,
): ComposerQuotaPace {
    val reset = meter?.resetsAt ?: return ComposerQuotaPace.Unknown
    if (!reset.isAfter(now)) return ComposerQuotaPace.Unknown
    if (meter.remaining == 0) return ComposerQuotaPace.Exhausted
    val duration = when (window) {
        QuotaWindow.FiveHours -> Duration.ofHours(5)
        QuotaWindow.Week -> Duration.ofDays(7)
        QuotaWindow.Month -> Duration.ofDays(30)
    }
    // Use the reset and the service window length to estimate elapsed time, not raw quota alone.
    val elapsed = 100.0 * (1 - Duration.between(now, reset).seconds.toDouble() / duration.seconds)
        .coerceIn(0.0, 1.0)
    val ahead = 100 - meter.remaining - elapsed
    return when {
        ahead >= 35 -> ComposerQuotaPace.TooFast
        ahead >= 15 -> ComposerQuotaPace.Fast
        else -> ComposerQuotaPace.Normal
    }
}

internal fun overallComposerQuotaPace(paces: Collection<ComposerQuotaPace>): ComposerQuotaPace = when {
    ComposerQuotaPace.Exhausted in paces -> ComposerQuotaPace.Exhausted
    ComposerQuotaPace.TooFast in paces -> ComposerQuotaPace.TooFast
    ComposerQuotaPace.Fast in paces -> ComposerQuotaPace.Fast
    paces.isEmpty() || ComposerQuotaPace.Unknown in paces -> ComposerQuotaPace.Unknown
    else -> ComposerQuotaPace.Normal
}

internal val ComposerQuotaPace.label: Int
    get() = when (this) {
        ComposerQuotaPace.Normal -> R.string.chat_quota_pace_normal
        ComposerQuotaPace.Fast -> R.string.chat_quota_pace_fast
        ComposerQuotaPace.TooFast -> R.string.chat_quota_pace_too_fast
        ComposerQuotaPace.Exhausted -> R.string.chat_quota_pace_exhausted
        ComposerQuotaPace.Unknown -> R.string.provider_quota_unknown
    }

internal val QuotaWindow.label: Int
    get() = when (this) {
        QuotaWindow.FiveHours -> R.string.provider_quota_5h
        QuotaWindow.Week -> R.string.provider_quota_1w
        QuotaWindow.Month -> R.string.provider_quota_1mo
    }

private data class ComposerQuotaSegment(
    val window: QuotaWindow,
    val remaining: Int?,
    val pace: ComposerQuotaPace,
    val fraction: Float,
)

@Composable
internal fun ComposerQuotaButton(account: LlmProviderConfig?) {
    val activeAccount = account ?: return
    if (activeAccount.piProviderId == "openai-codex") {
        CodexUsageButton(activeAccount)
        return
    }
    val apiKey = activeAccount.openCodeQuotaCredential() ?: return
    val context = LocalContext.current
    val cache = rememberOpenCodeQuotaCache()
    val snapshot = rememberStoredOpenCodeQuota(activeAccount, cache)
    val now = rememberQuotaTime(snapshot)
    var show by remember(activeAccount.id, activeAccount.updatedAtMillis, apiKey) { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val popupPosition = remember(density) {
        ComposerPopupAboveAnchor(with(density) { 6.dp.roundToPx() }, alignEnd = true)
    }
    val fiveHours = snapshot.currentMeter(QuotaWindow.FiveHours, now)
    val week = snapshot.currentMeter(QuotaWindow.Week, now)
    val month = snapshot.currentMeter(QuotaWindow.Month, now)
    // Only OpenCode Go reaches this component today. A monthly ring is not assumed for other providers.
    val segments = key(activeAccount.id, activeAccount.updatedAtMillis, apiKey) {
        val short = composerQuotaSegment(QuotaWindow.FiveHours, fiveHours, now)
        val weekly = composerQuotaSegment(QuotaWindow.Week, week, now)
        if (QuotaWindow.Month in snapshot.meters) {
            listOf(short, weekly, composerQuotaSegment(QuotaWindow.Month, month, now))
        } else listOf(short, weekly)
    }
    val overall = overallComposerQuotaPace(segments.map { it.pace })
    val paceText = stringResource(R.string.chat_quota_pace_summary, stringResource(overall.label))
    val descriptions = mutableListOf<String>()
    run {
        for (segment in segments) {
            val window = stringResource(segment.window.label)
            val available = segment.remaining?.let { stringResource(R.string.provider_quota_remaining, it) }
                ?: stringResource(R.string.provider_quota_unknown)
            descriptions.add("$window: $available")
        }
    }
    val valuesDescription = descriptions.joinToString(", ")
    val description = "${stringResource(R.string.provider_quota_subscription)}. $valuesDescription. $paceText"
    Box {
        IconButton(
            modifier = Modifier.width(43.dp).height(44.dp).semantics { contentDescription = description },
            onClick = { keyboard?.hide(); show = !show },
        ) {
            ComposerQuotaGlyph(segments, overall)
        }
        if (show) Popup(
            popupPositionProvider = popupPosition,
            onDismissRequest = { show = false },
            properties = PopupProperties(
                focusable = true,
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
            ),
        ) {
            Surface(
                modifier = Modifier.width(216.dp).heightIn(max = 300.dp),
                shape = RoundedCornerShape(15.dp),
                color = AetherSurface,
                shadowElevation = 7.dp,
            ) {
                val prefs = context.applicationContext.getSharedPreferences("android_manual_provider_balance_v1", 0)
                val manual = prefs.getString("${activeAccount.id}:balance", "").orEmpty()
                val currency = prefs.getString("${activeAccount.id}:currency", "USD").orEmpty()
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 11.dp, vertical = 6.dp)) {
                    OpenCodeQuotaCard(activeAccount, snapshot, onClose = { show = false })
                    if (manual.isNotBlank()) {
                        Text(
                            stringResource(R.string.provider_quota_manual_title) + ": " + currency + " " + manual,
                            modifier = Modifier.padding(top = 5.dp),
                            color = AetherOnSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun composerQuotaSegment(window: QuotaWindow, meter: ProviderQuotaMeter?, now: Instant): ComposerQuotaSegment {
    val fraction by animateFloatAsState((meter?.remaining ?: 0) / 100f, label = "composerQuota${window.name}")
    return ComposerQuotaSegment(window, meter?.remaining, composerQuotaPace(window, meter, now), fraction)
}

@Composable
internal fun composerQuotaColor(pace: ComposerQuotaPace): Color {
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
private fun ComposerQuotaGlyph(segments: List<ComposerQuotaSegment>, overall: ComposerQuotaPace) {
    val track = AetherOnSurface.copy(alpha = 0.15f)
    val neutral = composerQuotaColor(ComposerQuotaPace.Exhausted)
    val centerColor = composerQuotaColor(overall)
    val segmentColors = segments.map { composerQuotaColor(it.pace) }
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
            if (segment.remaining != null && segment.remaining > 0 && segment.fraction > 0f) {
                drawArc(segmentColors[index], start, span * segment.fraction, false, topLeft, diameter,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
            }
        }
    }
}
