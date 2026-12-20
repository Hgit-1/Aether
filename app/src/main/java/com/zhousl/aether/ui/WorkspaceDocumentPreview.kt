package com.zhousl.aether.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhousl.aether.R
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun WorkspaceDocumentCard(target: WorkspaceDocumentTarget, open: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Row(Modifier.clickable(role = Role.Button, onClick = open).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Description, null)
            Column {
                Text(target.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.office_open_in_app), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun WorkspaceDocumentPreviewDialog(
    target: WorkspaceDocumentTarget, source: ProjectViewerSource, onDismiss: () -> Unit, onSave: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.94f).widthIn(max = 720.dp).fillMaxHeight(.87f), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(target.name, Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, stringResource(R.string.attachment_close_preview)) }
                }
                HorizontalDivider()
                val kind = officeDocumentKind(target.name)
                if (kind != null) {
                    OfficeDocumentPreview(kind, target.absolutePath, { source.exportDocument(target.relative, it, kind.maxBytes) },
                        Modifier.weight(1f))
                } else {
                    val context = LocalContext.current.applicationContext
                    val text by produceState<Result<String>?>(null, source, target) {
                        var cache: File? = null
                        value = try {
                            val file = withContext(Dispatchers.IO) {
                                File.createTempFile("aether-document-", ".preview", context.cacheDir).also { cache = it }
                            }
                            source.exportDocument(target.relative, file, 64L * 1024)
                            Result.success(withContext(Dispatchers.IO) {
                                Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(file.readBytes())).toString().trimStart('﻿')
                            })
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        } finally {
                            cache?.delete()
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().padding(10.dp)) {
                        when {
                            text == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                            text?.isFailure == true -> Text(stringResource(R.string.office_preview_failed))
                            else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                                val value = text?.getOrNull().orEmpty()
                                if (projectViewerIsMarkdown(target.name)) MarkdownContent(value, offlinePreview = true)
                                else SelectionContainer { Text(value) }
                            }
                        }
                    }
                }
                HorizontalDivider()
                TextButton(modifier = Modifier.align(Alignment.End), onClick = onSave) { Text(stringResource(R.string.common_save)) }
            }
        }
    }
}
