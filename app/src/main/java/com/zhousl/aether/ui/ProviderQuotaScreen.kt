package com.zhousl.aether.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import com.zhousl.aether.ui.theme.AetherOnSurface
import com.zhousl.aether.ui.theme.AetherOnSurfaceVariant
import com.zhousl.aether.ui.theme.AetherSurface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhousl.aether.R
import com.zhousl.aether.aetherRuntime
import com.zhousl.aether.data.LlmProviderConfig
import com.zhousl.aether.data.ProviderAuthMethod
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private const val QuotaEndpoint = "https://opencode.ai/inference/go/v1/usage"
private val quotaHttpClient by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(12, TimeUnit.SECONDS).build()
}
internal class QuotaFetchFailure(val code: Int) : Exception()
internal const val QuotaCacheFailure = -1

internal suspend fun fetchOpenCodeQuota(apiKey: String): Map<QuotaWindow, ProviderQuotaMeter> =
    withContext(Dispatchers.IO) {
        // This credential is only sent to its fixed official provider, and never to custom endpoints or redirects.
        val request = Request.Builder().url(QuotaEndpoint).header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json").get().build()
        quotaHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw QuotaFetchFailure(response.code)
            val body = response.body ?: throw QuotaFetchFailure(0)
            val source = body.source()
            val limit = 32_768L
            if (source.request(limit + 1)) throw QuotaFetchFailure(0)
            parseOpenCodeQuota(source.readUtf8()).ifEmpty { throw QuotaFetchFailure(0) }
        }
    }

private fun String.asManualBalance(): BigDecimal? =
    takeIf { it.length <= 23 && Regex("[0-9]{1,14}(\\.[0-9]{1,8})?").matches(it) }
        ?.toBigDecimalOrNull()

@Composable
internal fun ProviderQuotaContent(configs: List<LlmProviderConfig>, currentConfigId: String?) {
    val context = LocalContext.current
    val enabled = remember(configs) { configs.filter { it.isEnabled } }
    var selection by rememberSaveable(currentConfigId) { mutableStateOf(currentConfigId) }
    val selected = enabled.firstOrNull { it.id == selection } ?: enabled.firstOrNull()
    if (selected == null) {
        Text(stringResource(R.string.provider_quota_no_accounts))
        return
    }
    var isSelecting by remember(enabled.size) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box {
            SettingsCardGroup {
                Row(
                    Modifier.fillMaxWidth().then(if (enabled.size > 1) Modifier.clickable(role = Role.Button) {
                        isSelecting = true
                    } else Modifier).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(if (selected.id == currentConfigId) R.string.provider_quota_current
                            else R.string.provider_quota_account_hint), color = AetherOnSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium)
                        Text(selected.name.ifBlank { selected.piProviderId }, color = AetherOnSurface,
                            style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (enabled.size > 1) Icon(Icons.Rounded.KeyboardArrowDown,
                        stringResource(R.string.quota_switch_account), tint = AetherOnSurface)
                }
            }
            DropdownMenu(expanded = isSelecting, onDismissRequest = { isSelecting = false }) {
                enabled.forEachIndexed { index, config ->
                    DropdownMenuItem(text = { Text("${index + 1}. ${config.name.ifBlank { config.piProviderId }}") },
                        onClick = { selection = config.id; isSelecting = false })
                }
            }
        }
        val apiKey = selected.openCodeQuotaCredential()
        androidx.compose.runtime.key(selected.id, selected.updatedAtMillis, apiKey) {
            if (apiKey != null) {
                val cache = rememberOpenCodeQuotaCache()
                val snapshot = rememberStoredOpenCodeQuota(selected, cache)
                OpenCodeQuotaCard(selected, snapshot)
            } else if (selected.piProviderId == "openai-codex" && selected.authMethod == ProviderAuthMethod.OAuth) {
                CodexUsageCard(selected)
            } else {
                SubscriptionSource(selected.piProviderId == "openai-codex")
            }
        }
        androidx.compose.runtime.key(selected.id) {
            ManualProviderBalance(context, selected.id)
        }
    }
}

@Composable
private fun SubscriptionSource(codex: Boolean) {
    val uriHandler = LocalUriHandler.current
    var failed by remember { mutableStateOf(false) }
    SettingsCardGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.provider_quota_subscription), color = AetherOnSurface,
                style = MaterialTheme.typography.titleMedium)
            Text(stringResource(if (codex) R.string.quota_codex_help else R.string.provider_quota_unsupported),
                color = AetherOnSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            if (codex) {
                Button(onClick = {
                    // Never attach the provider credential or the conversation to a browser link.
                    failed = runCatching { uriHandler.openUri("https://chatgpt.com/codex/settings/usage") }.isFailure
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AetherOnSurface, contentColor = AetherSurface)) {
                    Text(stringResource(R.string.quota_codex_open))
                }
                if (failed) Text(stringResource(R.string.quota_browser_error), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

internal fun LlmProviderConfig.openCodeQuotaCredential(): String? =
    apiKey.takeIf {
        isEnabled && piProviderId == "opencode-go" && authMethod == ProviderAuthMethod.ApiKey &&
            it.isNotBlank() && isOfficialOpenCodeGoBase(baseUrl)
    }

@Composable
internal fun OpenCodeQuotaCard(
    account: LlmProviderConfig,
    snapshot: OpenCodeQuotaSnapshot,
    onClose: (() -> Unit)? = null,
) {
    val runtime = LocalContext.current.applicationContext.aetherRuntime
    if (onClose == null) WatchOpenCodeQuota(account)
    else LaunchedEffect(account, runtime) {
        runtime.liveOpenCodeQuota.refresh(account, OpenCodeQuotaRefreshTrigger.Visible)
    }
    val errors by runtime.liveOpenCodeQuota.errors.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val displayed = snapshot
    val now = rememberQuotaTime(displayed)
    val formatter = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()) }
    val refresh: () -> Unit = {
        if (!busy) {
            busy = true
            scope.launch {
                try {
                    runtime.liveOpenCodeQuota.refresh(account, OpenCodeQuotaRefreshTrigger.Manual)
                } finally {
                    busy = false
                }
            }
        }
    }
    val errorLabel = errors[account.id]?.takeUnless { busy }?.let {
        stringResource(when (it) {
            QuotaCacheFailure -> R.string.provider_quota_cache_error
            401 -> R.string.provider_quota_error_auth
            403 -> R.string.provider_quota_error_plan
            else -> R.string.provider_quota_error_generic
        })
    }
    if (onClose != null) {
        CompactOpenCodeQuota(displayed, now, busy, errorLabel, refresh, onClose)
        return
    }
    SettingsCardGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("OpenCode Go", style = MaterialTheme.typography.titleMedium)
                TextButton(enabled = !busy, onClick = refresh) {
                    Text(stringResource(if (busy) R.string.provider_quota_loading else R.string.provider_quota_refresh))
                }
            }
            QuotaWindow.entries.forEach { window ->
                val meter = displayed.meters[window]
                val current = displayed.currentMeter(window, now)
                val label = stringResource(when (window) {
                    QuotaWindow.FiveHours -> R.string.provider_quota_5h
                    QuotaWindow.Week -> R.string.provider_quota_1w
                    QuotaWindow.Month -> R.string.provider_quota_1mo
                })
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(label)
                        Text(when {
                            current != null -> stringResource(R.string.provider_quota_remaining, current.remaining)
                            meter != null -> stringResource(R.string.provider_quota_historical, meter.remaining)
                            else -> stringResource(R.string.provider_quota_unknown)
                        })
                    }
                    if (current != null) {
                        LinearProgressIndicator(progress = { current.remaining / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                    meter?.resetsAt?.let { resetsAt ->
                        val label = if (resetsAt <= now) R.string.provider_quota_reset_passed else R.string.provider_quota_reset_at
                        Text(stringResource(label, formatter.format(resetsAt)), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            displayed.lastRefresh?.let { Text(stringResource(R.string.provider_quota_updated_at, formatter.format(it)), style = MaterialTheme.typography.bodySmall) }
            errorLabel?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun CompactOpenCodeQuota(
    snapshot: OpenCodeQuotaSnapshot,
    now: Instant,
    busy: Boolean,
    error: String?,
    refresh: () -> Unit,
    close: () -> Unit,
) {
    val metaColor = com.zhousl.aether.ui.theme.AetherOnSurfaceVariant
    val ink = com.zhousl.aether.ui.theme.AetherOnSurface
    val resetFormatter = remember {
        DateTimeFormatter.ofPattern("M/d HH:mm").withZone(ZoneId.systemDefault())
    }
    val checkedFormatter = remember {
        DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    }
    val windows = QuotaWindow.entries.filter { it != QuotaWindow.Month || it in snapshot.meters }
    val overall = overallComposerQuotaPace(windows.map { composerQuotaPace(it, snapshot.currentMeter(it, now), now) })
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("OpenCode Go", Modifier.weight(1f), color = ink, fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = refresh, enabled = !busy, modifier = Modifier.size(40.dp)) {
                if (busy) {
                    val loading = stringResource(R.string.provider_quota_loading)
                    CircularProgressIndicator(
                    modifier = Modifier.size(15.dp).semantics { contentDescription = loading },
                    strokeWidth = 1.5.dp,
                    )
                } else Icon(Icons.Rounded.Refresh, stringResource(R.string.provider_quota_refresh),
                    Modifier.size(17.dp), tint = metaColor)
            }
            IconButton(onClick = close, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.Close, stringResource(R.string.chat_quota_close),
                    Modifier.size(16.dp), tint = metaColor)
            }
        }
        windows.forEach { window ->
            val current = snapshot.currentMeter(window, now)
            val label = stringResource(window.label)
            val available = current?.let { stringResource(R.string.provider_quota_remaining, it.remaining) }
                ?: stringResource(R.string.provider_quota_unknown)
            val reset = current?.resetsAt?.let {
                stringResource(R.string.provider_quota_reset_at, resetFormatter.format(it))
            } ?: stringResource(R.string.provider_quota_pending_short)
            val pace = composerQuotaPace(window, current, now)
            val trackColor = ink.copy(alpha = if (pace == ComposerQuotaPace.Exhausted) .40f else .12f)
            Column(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.width(28.dp), color = ink, style = MaterialTheme.typography.labelMedium)
                    Text(current?.let { "${it.remaining}%" } ?: "—",
                        Modifier.width(39.dp).semantics { contentDescription = available },
                        color = ink, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    Text(reset, Modifier.weight(1f).padding(start = 7.dp), color = metaColor,
                        style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val fraction = (current?.remaining ?: 0) / 100f
                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(trackColor)
                    .then(if (current == null) Modifier else Modifier.semantics {
                        contentDescription = label
                        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    })) {
                    if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction).height(3.dp)
                        .clip(RoundedCornerShape(50)).background(composerQuotaColor(pace)))
                }
            }
        }
        HorizontalDivider(Modifier.padding(top = 3.dp, bottom = 5.dp), color = ink.copy(alpha = .12f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.chat_quota_pace_summary, stringResource(overall.label)),
                Modifier.weight(1f), color = metaColor, style = MaterialTheme.typography.labelSmall)
            snapshot.lastRefresh?.let {
                Text(
                    stringResource(R.string.provider_quota_checked_short, checkedFormatter.format(it)),
                    color = metaColor, style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        error?.let {
            Text(it, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ManualProviderBalance(context: Context, accountId: String) {
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences("android_manual_provider_balance_v1", Context.MODE_PRIVATE)
    }
    var saved by remember(accountId) { mutableStateOf(prefs.getString("$accountId:balance", "").orEmpty()) }
    var savedCurrency by remember(accountId) { mutableStateOf(prefs.getString("$accountId:currency", "USD").orEmpty()) }
    var raw by rememberSaveable(accountId) { mutableStateOf(saved) }
    var currency by rememberSaveable(accountId) { mutableStateOf(savedCurrency) }
    val validCurrency = currency.trim().uppercase().takeIf { code ->
        runCatching { java.util.Currency.getInstance(code) }.isSuccess
    }
    val amount = raw.trim().replace(',', '.').asManualBalance()
    var editing by rememberSaveable(accountId) { mutableStateOf(false) }
    var confirmClear by remember(accountId) { mutableStateOf(false) }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.quota_confirm_clear, "$savedCurrency $saved")) },
        confirmButton = { TextButton(onClick = {
            prefs.edit().remove("$accountId:balance").apply()
            saved = ""; raw = ""; editing = false; confirmClear = false
        }) { Text(stringResource(R.string.provider_quota_clear), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
    SettingsCardGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.provider_quota_manual_title), color = AetherOnSurface,
                style = MaterialTheme.typography.titleMedium)
            if (saved.isNotEmpty()) Text("$savedCurrency $saved", color = AetherOnSurface,
                style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.provider_quota_manual_hint), color = AetherOnSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
            if (!editing) {
                TextButton(onClick = { raw = saved; currency = savedCurrency; editing = true }) {
                    Text(stringResource(if (saved.isEmpty()) R.string.quota_add_note else R.string.quota_edit_note),
                        color = AetherOnSurface)
                }
                return@Column
            }
            OutlinedTextField(
                value = raw, onValueChange = { raw = it }, modifier = Modifier.fillMaxWidth(),
                isError = raw.isNotEmpty() && amount == null,
                label = { Text(stringResource(R.string.provider_quota_amount)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            OutlinedTextField(
                value = currency, onValueChange = { currency = it }, modifier = Modifier.fillMaxWidth(),
                isError = validCurrency == null,
                label = { Text(stringResource(R.string.provider_quota_currency)) }, singleLine = true,
            )
            if (raw.isNotEmpty() && amount == null || validCurrency == null) {
                Text(stringResource(R.string.quota_invalid_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
            Button(modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = AetherOnSurface, contentColor = AetherSurface),
                enabled = amount != null && validCurrency != null, onClick = {
                    if (amount != null && validCurrency != null) {
                        saved = amount.toPlainString()
                        savedCurrency = validCurrency
                        prefs.edit().putString("$accountId:balance", saved).putString("$accountId:currency", savedCurrency).apply()
                    }
                    editing = false
                }) { Text(stringResource(R.string.provider_quota_save)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { editing = false }) { Text(stringResource(android.R.string.cancel), color = AetherOnSurface) }
                if (saved.isNotEmpty()) TextButton(onClick = { confirmClear = true }) {
                    Text(stringResource(R.string.provider_quota_clear), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
