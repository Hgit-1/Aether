package com.zhousl.aether.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AdsClick
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhousl.aether.R
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** All browser controls belong to the primary Activity's real window, never its child surface. */
@Composable
internal fun WorkspaceEmbeddedBrowser(
    url: String,
    onUrlChanged: (String) -> Unit,
    onAskPage: (String) -> Unit,
    onDraft: (ProjectWebDraft) -> Unit,
    onFailure: () -> Unit,
    onFullScreen: ((String) -> Unit)?,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val palette = MaterialTheme.colorScheme
    val unavailable = stringResource(R.string.project_web_browser_unavailable)
    val actions = remember { Channel<ProjectWebSurfaceCommand>(capacity = 8) }
    val commandFlow = remember(actions) { actions.receiveAsFlow() }
    DisposableEffect(actions) { onDispose { actions.close() } }
    var address by rememberSaveable { mutableStateOf(url) }
    var editing by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    var back by remember { mutableStateOf(false) }
    var forward by remember { mutableStateOf(false) }
    var scripts by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val latestUrl by rememberUpdatedState(url)
    var pick by remember { mutableStateOf<ProjectWebPick?>(null) }
    var snapshot by remember { mutableStateOf<String?>(null) }
    var includeImage by remember { mutableStateOf(true) }
    var draft by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf(false) }
    var revision by remember { mutableStateOf(0) }
    val labels = listOf(stringResource(R.string.project_web_annotations_ask),
        stringResource(R.string.project_web_annotations_change), stringResource(R.string.project_web_annotations_heading))
    fun closeAnnotation(keepImage: Boolean = false) {
        revision++
        if (!keepImage) snapshot?.let { webSelectionFile(context, it)?.delete() }
        snapshot = null
        pick = null
    }
    DisposableEffect(context) {
        onDispose { snapshot?.let { webSelectionFile(context, it)?.delete() } }
    }
    LaunchedEffect(url) { if (pick?.url?.let { !projectWebSameDocument(it, url) } == true) closeAnnotation() }
    LaunchedEffect(url, editing) { if (!editing && !invalid) address = url }
    fun dispatch(action: Int, addressedUrl: String? = null) {
        if (connected) actions.trySend(ProjectWebSurfaceCommand(action, addressedUrl))
    }
    androidx.activity.compose.BackHandler(enabled = pick != null || editing || (connected && back)) {
        when {
            pick != null -> closeAnnotation()
            editing -> { focus.clearFocus(force = true); invalid = false; address = url }
            else -> dispatch(ProjectWebSurfaceProtocol.BACK_ACTION)
        }
    }
    fun navigate() {
        val checked = projectWebBrowserUrl(address)
        invalid = checked == null
        if (checked == null) return
        focus.clearFocus(force = true)
        address = checked
        if (checked == url) {
            dispatch(ProjectWebSurfaceProtocol.RELOAD_ACTION)
        } else {
            back = false
            forward = false
            scripts = true
            onUrlChanged(checked)
        }
    }
    fun openBrowser() {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Surface(color = palette.background) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { dispatch(ProjectWebSurfaceProtocol.BACK_ACTION) }, enabled = connected && back,
                        modifier = Modifier.size(36.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.project_web_back), Modifier.size(18.dp))
                    }
                    IconButton(onClick = { dispatch(ProjectWebSurfaceProtocol.FORWARD_ACTION) }, enabled = connected && forward,
                        modifier = Modifier.size(36.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.project_web_forward), Modifier.size(18.dp))
                    }
                    IconButton(onClick = { dispatch(ProjectWebSurfaceProtocol.RELOAD_ACTION) }, enabled = connected,
                        modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Refresh, stringResource(R.string.project_web_reload), Modifier.size(18.dp))
                    }
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surfaceVariant.copy(alpha = .36f),
                        border = BorderStroke(1.dp, if (invalid) palette.error else palette.outlineVariant),
                    ) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            BasicTextField(
                                value = address, onValueChange = { address = it.take(2048); invalid = false },
                                modifier = Modifier.weight(1f).onFocusChanged { editing = it.isFocused },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.onSurface),
                                cursorBrush = SolidColor(palette.primary), singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { navigate() }),
                                decorationBox = { inner ->
                                    Box {
                                        if (address.isEmpty()) Text(
                                            stringResource(R.string.project_web_address), color = palette.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                        inner()
                                    }
                                },
                            )
                            IconButton(onClick = ::navigate, enabled = address.isNotBlank(), modifier = Modifier.size(40.dp)) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.project_web_go), Modifier.size(19.dp))
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Rounded.MoreVert, stringResource(R.string.project_web_more), Modifier.size(20.dp))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(if (scripts) R.string.project_web_scripts_disable else R.string.project_web_scripts_enable)) },
                                enabled = connected,
                                onClick = {
                                    menu = false
                                    if (scripts) dispatch(ProjectWebSurfaceProtocol.DISABLE_SCRIPT_ACTION)
                                    else dispatch(ProjectWebSurfaceProtocol.ENABLE_SCRIPT_ACTION, url)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.project_web_annotations_select)) }, enabled = connected,
                                onClick = { menu = false; dispatch(ProjectWebSurfaceProtocol.PICK_ACTION) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.project_web_annotations_static_open)) }, enabled = connected,
                                onClick = { menu = false; dispatch(ProjectWebSurfaceProtocol.STATIC_ACTION) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.project_web_open_external)) },
                                onClick = { menu = false; openBrowser() },
                            )
                            if (onFullScreen != null) DropdownMenuItem(
                                text = { Text(stringResource(R.string.project_web_native_fullscreen)) },
                                onClick = { menu = false; focus.clearFocus(force = true); onFullScreen(url) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.project_web_ask)) },
                                onClick = { menu = false; onAskPage(url) },
                            )
                            Text(stringResource(R.string.workspace_web_cookie_limits),
                                Modifier.widthIn(max = 248.dp).padding(horizontal = 12.dp, vertical = 7.dp),
                                color = palette.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (invalid) Text(stringResource(R.string.project_web_bad_address), Modifier.padding(top = 4.dp, start = 3.dp),
                    color = palette.error, style = MaterialTheme.typography.labelSmall)
            }
        }
        HorizontalDivider(color = palette.outlineVariant)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            ProjectEmbeddedWebSurface(
                url = url,
                onUrlChanged = onUrlChanged,
                onDraft = onDraft,
                onPick = { selected, bitmap ->
                    if (!projectWebSameDocument(latestUrl, selected.url)) bitmap?.recycle()
                    else {
                        val ticket = ++revision
                        scope.launch {
                            val token = try { bitmap?.let { persistWebSelection(context, it) } }
                                finally { bitmap?.recycle() }
                            if (ticket != revision || !projectWebSameDocument(latestUrl, selected.url)) {
                                token?.let { webSelectionFile(context, it)?.delete() }
                            } else {
                                snapshot?.let { webSelectionFile(context, it)?.delete() }
                                snapshot = token
                                draft = ""
                                edit = false
                                includeImage = true
                                pick = selected
                            }
                        }
                    }
                },
                onFailure = { connected = false; onFailure() },
                modifier = Modifier.fillMaxSize(),
                commands = commandFlow,
                onReady = { connected = it },
                onControls = { goBack, goForward, scriptsEnabled ->
                    back = goBack
                    forward = goForward
                    scripts = scriptsEnabled
                },
            )
            if (!connected) {
                Column(Modifier.align(Alignment.Center).padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.project_web_native_connecting), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    pick?.let { selected ->
        androidx.compose.runtime.key(revision) {
            AlertDialog(
                onDismissRequest = { closeAnnotation() },
                title = { Text(labels[2]) },
                text = { ProjectWebAnnotationEditor(selected.element, labels, edit, { edit = it }, draft,
                    { draft = it.take(600) }, false, snapshot, includeImage, { includeImage = it }) },
                dismissButton = { TextButton(onClick = { closeAnnotation() }) { Text(stringResource(android.R.string.cancel)) } },
                confirmButton = {
                    TextButton(enabled = draft.isNotBlank(), onClick = {
                        val image = snapshot.takeIf { includeImage }
                        val note = ExternalWebNote(selected.url, selected.element.tag, selected.element.selector,
                            edit, draft.trim(), image)
                        val text = buildExternalWebDraft(selected.url, listOf(note), labels[0], labels[1], labels[2])
                        closeAnnotation(keepImage = image != null && text.isNotEmpty())
                        if (text.isNotEmpty()) onDraft(ProjectWebDraft(text, listOfNotNull(image)))
                    }) { Text(stringResource(R.string.project_web_annotations_to_draft)) }
                },
            )
        }
    }
}
