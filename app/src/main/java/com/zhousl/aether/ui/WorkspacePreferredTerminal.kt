package com.zhousl.aether.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zhousl.aether.R
import com.zhousl.aether.data.LocalRuntimeId

/** Only an existing Termux tab in an Alpine folder needs a runtime switch prompt. */
@Composable
internal fun WorkspacePreferredTerminal(
    runtime: LocalRuntimeId?,
    terminalReady: Boolean,
    onOpenTermux: () -> Unit,
    onOpenRuntimeSettings: () -> Unit,
    onUseAlpine: (() -> Unit)? = null,
    alpineContent: @Composable () -> Unit,
    termuxContent: (@Composable () -> Unit)? = null,
) {
    if (runtime == LocalRuntimeId.Alpine && terminalReady) {
        alpineContent()
        return
    }
    if (runtime == LocalRuntimeId.Termux && terminalReady && termuxContent != null) {
        if (onUseAlpine == null) {
            termuxContent()
            return
        }
        Column(Modifier.fillMaxSize()) {
            Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        stringResource(R.string.workspace_terminal_runtime_mismatch),
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    TextButton(onClick = onUseAlpine) {
                        Text(stringResource(R.string.workspace_terminal_use_alpine), style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = onOpenRuntimeSettings) {
                        Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Box(Modifier.weight(1f)) { termuxContent() }
        }
        return
    }

    val canOpenTermux = runtime == LocalRuntimeId.Termux && terminalReady
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (runtime) {
            LocalRuntimeId.Termux -> Text("Termux", style = MaterialTheme.typography.titleMedium)
            LocalRuntimeId.Alpine -> Text("Alpine", style = MaterialTheme.typography.titleMedium)
            else -> Unit
        }
        if (!canOpenTermux) {
            Text(
                stringResource(R.string.settings_runtime_defaults_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FilledTonalButton(onClick = if (canOpenTermux) onOpenTermux else onOpenRuntimeSettings) {
            Text(stringResource(if (canOpenTermux) R.string.termux_open_termux else R.string.settings_title))
        }
    }
}
