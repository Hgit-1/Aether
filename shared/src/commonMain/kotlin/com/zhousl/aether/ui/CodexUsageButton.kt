package com.zhousl.aether.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zhousl.aether.data.*
import com.zhousl.aether.shared.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

@Composable
fun CodexUsageButton(account: LlmProviderConfig?) {
    if (account == null || !account.supportsCodexUsage()) return
    // Do not use rememberSaveable: neither credentials nor account snapshots belong in saved UI state.
    key(account.id, account.oauthCredentialJson) {
        val initial = remember(account.id, account.oauthCredentialJson) {
            cachedCodexWindows(account, platformCurrentTimeMillis())
        }
        var open by remember { mutableStateOf(false) }
        var refresh by remember { mutableIntStateOf(0) }
        var busy by remember { mutableStateOf(initial == null) }
        var failed by remember { mutableStateOf(false) }
        var windows by remember { mutableStateOf(initial?.first.orEmpty()) }
        var checked by remember { mutableStateOf(initial?.second ?: 0L) }
        var now by remember { mutableStateOf(platformCurrentTimeMillis()) }
        var linkFailed by remember { mutableStateOf(false) }
        val uri = LocalUriHandler.current
        LaunchedEffect(account.id, account.oauthCredentialJson, refresh) {
            if (refresh == 0) {
                val cached = cachedCodexWindows(account, platformCurrentTimeMillis())
                if (cached != null) {
                    windows = cached.first
                    checked = cached.second
                    now = platformCurrentTimeMillis()
                    failed = false
                    busy = false
                    return@LaunchedEffect
                }
            }
            busy = true
            try {
                windows = fetchCodexWindows(account)
                checked = platformCurrentTimeMillis()
                cacheCodexWindows(account, windows, checked)
                failed = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                now = platformCurrentTimeMillis()
                busy = false
            }
        }
        LaunchedEffect(checked, windows) {
            while (true) {
                now = platformCurrentTimeMillis()
                val reset = windows.filter { it.resetAt > now }.minOfOrNull { it.resetAt }
                delay(((reset ?: (now + 60_000)) - now).coerceIn(1000L, 60_000L))
            }
        }
        val valid = windows.filter { it.resetAt > now }
        val labels = valid.map { window ->
            val period = when (window.minutes) {
                300 -> stringResource(Res.string.codex_short)
                10080 -> stringResource(Res.string.codex_week)
                else -> stringResource(Res.string.codex_window_minutes, window.minutes)
            }
            "$period · ${window.remaining}%"
        }
        val title = stringResource(Res.string.codex_remaining)
        val unknown = stringResource(Res.string.codex_unavailable)
        val description = "$title: ${labels.joinToString().ifEmpty { unknown }}"
        val palette = MaterialTheme.colorScheme
        IconButton(onClick = {
            now = platformCurrentTimeMillis()
            if (!busy && (now - checked >= 300_000 || windows.any { it.resetAt <= now })) refresh++
            linkFailed = false
            open = true
        }, modifier = Modifier.size(44.dp).semantics { contentDescription = description }) {
            if (valid.isEmpty()) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Text("—", color = palette.onSurfaceVariant)
            } else Canvas(Modifier.size(26.dp)) {
                valid.forEachIndexed { index, meter ->
                    val inset = (2 + index * 4).dp.toPx()
                    val diameter = size.minDimension - 2 * inset
                    val stroke = Stroke(width = 2.6.dp.toPx())
                    val tint = quotaColor(meter.remaining, index, palette)
                    drawCircle(tint.copy(alpha = 0.20f), diameter / 2, style = stroke)
                    drawArc(tint, -90f, 3.6f * meter.remaining, false, Offset(inset, inset), Size(diameter, diameter), style = stroke)
                }
            }
        }
        if (open) {
            AlertDialog(
                onDismissRequest = { open = false },
                title = { Text(title) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(account.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        valid.forEachIndexed { index, window ->
                            Text(labels[index], style = MaterialTheme.typography.titleMedium)
                            LinearProgressIndicator(
                                progress = { (window.remaining / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                                color = quotaColor(window.remaining, index, palette),
                            )
                            val mins = (window.resetAt - now + 59_999) / 60_000
                            Text(
                                if (mins >= 1440) stringResource(
                                    Res.string.codex_reset_days, (mins / 1440).toInt(), ((mins % 1440) / 60).toInt(),
                                ) else stringResource(Res.string.codex_reset, (mins / 60).toInt(), (mins % 60).toInt()),
                            )
                        }
                        if (checked > 0 && valid.isNotEmpty()) Text(stringResource(Res.string.codex_age,
                            ((now - checked).coerceAtLeast(0) / 60_000).toInt()), style = MaterialTheme.typography.bodySmall)
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else if (valid.isEmpty()) Text(unknown)
                        else if (failed) Text(stringResource(Res.string.codex_stale), color = palette.error)
                        TextButton(onClick = {
                            linkFailed = runCatching { uri.openUri("https://chatgpt.com/codex/settings/usage") }.isFailure
                        }) { Text(stringResource(Res.string.codex_dashboard)) }
                        if (linkFailed) Text("https://chatgpt.com/codex/settings/usage")
                    }
                },
                dismissButton = { TextButton(enabled = !busy, onClick = { refresh++ }) { Text(stringResource(Res.string.common_refresh)) } },
                confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(Res.string.common_close)) } },
            )
        }
    }
}

private fun quotaColor(remaining: Int, index: Int, palette: ColorScheme): Color = when {
    remaining <= 10 -> palette.error
    remaining < 20 -> Color(0xFFE08A00)
    remaining < 50 -> Color(0xFF3B82F6)
    index == 0 -> palette.primary
    else -> palette.tertiary
}
