package com.zhousl.aether.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardVoice
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zhousl.aether.R
import com.zhousl.aether.data.LlmProviderConfig
import com.zhousl.aether.ui.theme.AetherOnSurface
import com.zhousl.aether.ui.theme.AetherOnSurfaceVariant
import java.time.Duration
import java.time.Instant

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

internal fun composerQuotaPace(
    window: QuotaWindow,
    meter: ProviderQuotaMeter?,
    now: Instant,
): ComposerQuotaPace {
    val reset = meter?.resetsAt ?: return ComposerQuotaPace.Unknown
    if (!reset.isAfter(now)) return ComposerQuotaPace.Unknown
    val timeLeft = Duration.between(now, reset).coerceAtMost(Duration.ofMinutes(window.minutes.toLong()))
    return composerQuotaPace(meter.remaining, timeLeft.toMillis().coerceAtLeast(1L), window.minutes)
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

internal fun OpenCodeQuotaSnapshot.composerSegments(now: Instant) = QuotaWindow.entries.mapNotNull { window ->
    if (window == QuotaWindow.Month && window !in meters) return@mapNotNull null
    val meter = currentMeter(window, now)
    ComposerQuotaSegment(window, meter?.remaining, composerQuotaPace(window, meter, now), meter?.resetsAt?.toEpochMilli())
}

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
    val segments = snapshot.composerSegments(now)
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
    key(activeAccount.id, activeAccount.updatedAtMillis, apiKey) {
        ComposerQuotaAnchor(description, segments) { close ->
            OpenCodeQuotaCard(activeAccount, snapshot, onClose = close)
            val prefs = context.applicationContext.getSharedPreferences("android_manual_provider_balance_v1", 0)
            val manual = prefs.getString("${activeAccount.id}:balance", "").orEmpty()
            if (manual.isNotBlank()) {
                val currency = prefs.getString("${activeAccount.id}:currency", "USD").orEmpty()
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
