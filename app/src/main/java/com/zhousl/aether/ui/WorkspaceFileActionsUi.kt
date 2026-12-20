package com.zhousl.aether.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.SideEffect
import android.view.WindowManager
import com.zhousl.aether.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun WorkspaceFileActionsBar(
    path: String,
    actions: ProjectViewerMutations,
    canEdit: Boolean,
    onSaved: () -> Unit,
    onRenamed: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val name = path.substringAfterLast('/')
    var menu by remember(path) { mutableStateOf(false) }
    var editor by rememberSaveable(path) { mutableStateOf(false) }
    var renaming by rememberSaveable(path) { mutableStateOf(false) }
    var renameValue by rememberSaveable(path) { mutableStateOf<String?>(null) }
    var status by remember(path) { mutableStateOf<Int?>(null) }
    var busy by remember(path) { mutableStateOf(false) }

    Column {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 5.dp).heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(path, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            if (busy && !renaming) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            if (canEdit) TextButton(onClick = { status = null; editor = true }, enabled = !busy) {
                Text(stringResource(R.string.workspace_file_edit))
            }
            IconButton(onClick = { menu = true }, enabled = !busy) {
                Icon(Icons.Rounded.MoreVert, stringResource(R.string.workspace_file_actions), Modifier.size(20.dp))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.workspace_file_rename)) }, onClick = {
                    menu = false
                    status = null
                    renameValue = name
                    renaming = true
                })
                DropdownMenuItem(text = { Text(stringResource(R.string.workspace_file_share)) }, onClick = {
                    menu = false
                    status = null
                    busy = true
                    scope.launch {
                        try {
                            shareWorkspaceFile(context, actions, path)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            status = R.string.workspace_file_share_failed
                        } finally {
                            busy = false
                        }
                    }
                })
            }
        }
        if (!renaming) status?.let { message ->
            Text(stringResource(message), Modifier.padding(start = 12.dp, bottom = 5.dp),
                style = MaterialTheme.typography.labelMedium)
        }
    }
    if (editor) WorkspaceFileEditDialog(path, actions, onClose = { editor = false }, onSaved = {
        editor = false
        status = R.string.workspace_file_saved
        onSaved()
    })
    if (renaming) {
        val value = renameValue ?: name
        val valid = validWorkspaceLeafName(value)
        fun close() {
            if (!busy) {
                renaming = false
                status = null
            }
        }
        AlertDialog(
            onDismissRequest = ::close,
            title = { Text(stringResource(R.string.workspace_file_rename)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.workspace_file_rename_scope, name))
                    OutlinedTextField(
                        value, { if (it.length <= 255) renameValue = it; status = null },
                        label = { Text(stringResource(R.string.workspace_file_name)) },
                        singleLine = true, enabled = !busy, isError = !valid,
                    )
                    if (!valid) Text(stringResource(R.string.workspace_file_name_invalid), color = MaterialTheme.colorScheme.error)
                    status?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(enabled = !busy && valid && value != name, onClick = {
                    busy = true
                    status = null
                    scope.launch {
                        try {
                            val location = actions.rename(path, value)
                            renaming = false
                            onRenamed(location)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: WorkspaceTargetExists) {
                            status = R.string.workspace_file_exists
                        } catch (_: Exception) {
                            status = R.string.workspace_file_rename_failed
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(stringResource(R.string.workspace_file_rename)) }
            },
            dismissButton = { TextButton(onClick = ::close, enabled = !busy) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
private fun WorkspaceFileEditDialog(
    path: String,
    actions: ProjectViewerMutations,
    onClose: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var baseline by rememberSaveable(path) { mutableStateOf<String?>(null) }
    var revision by rememberSaveable(path) { mutableStateOf<String?>(null) }
    var content by rememberSaveable(path) { mutableStateOf("") }
    var discard by rememberSaveable(path) { mutableStateOf(false) }
    var busy by remember(path) { mutableStateOf(false) }
    var status by remember(path) { mutableStateOf<Int?>(null) }
    var overLimit by remember(path) { mutableStateOf(false) }
    var conflict by remember(path) { mutableStateOf(false) }
    val dirty = baseline != null && baseline != content

    LaunchedEffect(path, actions) {
        if (revision != null && baseline != null) return@LaunchedEffect
        try {
            val editable = actions.readEditable(path)
            baseline = editable.contents
            revision = editable.revision
            content = editable.contents
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: WorkspaceTextUnavailable) {
            status = R.string.workspace_file_text_only
        } catch (_: java.nio.charset.CharacterCodingException) {
            status = R.string.workspace_file_text_only
        } catch (_: IllegalArgumentException) {
            status = R.string.workspace_file_text_only
        } catch (_: Exception) {
            status = R.string.workspace_file_read_failed
        }
    }
    fun requestClose() {
        if (!busy) {
            if (dirty) discard = true else onClose()
        }
    }
    Dialog(onDismissRequest = ::requestClose, properties = DialogProperties(
        dismissOnClickOutside = false, usePlatformDefaultWidth = false,
    )) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(path, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = ::requestClose, enabled = !busy) { Text(stringResource(android.R.string.cancel)) }
                    Button(enabled = !busy && dirty && !conflict && !overLimit && revision != null, onClick = {
                        val expected = revision ?: return@Button
                        val requested = content
                        busy = true
                        status = null
                        scope.launch {
                            try {
                                actions.write(path, expected, requested)
                                onSaved()
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: WorkspaceRevisionConflict) {
                                conflict = true
                                status = R.string.workspace_file_conflict
                            } catch (_: Exception) {
                                status = R.string.workspace_file_write_failed
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text(stringResource(R.string.workspace_file_save)) }
                }
                val notice = if (overLimit) R.string.workspace_file_edit_limit else status
                notice?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error) }
                if (baseline != null) OutlinedTextField(
                    content, { updated ->
                        overLimit = updated.toByteArray(Charsets.UTF_8).size > WorkspaceEditByteLimit
                        if (!overLimit) content = updated
                        if (!conflict) status = null
                    },
                    Modifier.fillMaxWidth().weight(1f),
                    enabled = !busy,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Default),
                    label = { Text(stringResource(R.string.workspace_file_contents)) },
                ) else if (status == null) CircularProgressIndicator()
            }
        }
    }
    if (discard) AlertDialog(
        onDismissRequest = { discard = false },
        title = { Text(stringResource(R.string.workspace_file_discard)) },
        text = { Text(stringResource(R.string.workspace_file_discard_message)) },
        dismissButton = {
            TextButton(onClick = { discard = false }) { Text(stringResource(R.string.workspace_file_keep_editing)) }
        },
        confirmButton = {
            Button(onClick = { discard = false; onClose() }) { Text(stringResource(R.string.workspace_file_discard)) }
        },
    )
}
