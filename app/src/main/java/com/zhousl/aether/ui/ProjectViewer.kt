package com.zhousl.aether.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.Build
import android.view.View
import android.widget.Toast
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.zhousl.aether.R
import com.zhousl.aether.runtime.AlpineTerminalLaunchSpec
import java.io.ByteArrayInputStream
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Runtime-owned, read-only access. Implementations must keep reads inside their selected root. */
internal interface ProjectViewerSource {
    /** Directories first, then case-insensitive name order with a case-sensitive tiebreak. */
    suspend fun list(relativeDirectory: String): List<ProjectViewerEntry>
    suspend fun read(relativePath: String): String
    suspend fun diff(): String
    suspend fun exportDocument(relativePath: String, destination: java.io.File, limit: Long) {
        throw java.io.IOException("Document preview is not available.")
    }
    suspend fun exportMedia(relativePath: String, destination: java.io.File) {
        throw java.io.IOException("Media preview is not available.")
    }
}

internal data class ProjectViewerEntry(val name: String, val isDirectory: Boolean)

private const val MaxViewerChars = 256_000
private const val MaxViewerLines = 4_000
private const val MaxViewerLineChars = 2_000
private const val MaxDirectoryEntries = 1_000

// Chat attachments use the app-owned preview callback, never a raw document path.
internal data class ProjectViewerDocument(val name: String, val open: () -> Unit)

internal enum class ViewerTab(val label: Int, val icon: ImageVector) {
    Start(R.string.project_browser_new_tab, Icons.Rounded.Home),
    Files(R.string.project_viewer_tab_files, Icons.Rounded.Folder),
    File(R.string.project_viewer_tab_files, Icons.Rounded.Description),
    Diff(R.string.project_browser_changes, Icons.Rounded.CompareArrows),
    Web(R.string.project_viewer_tab_web, Icons.Rounded.Public),
    Terminal(R.string.project_browser_terminal, Icons.Rounded.Terminal),
    Git(R.string.project_git_tab, Icons.Rounded.AccountTree),
}

internal data class ViewerPage(val id: Int, val kind: ViewerTab, val location: String = "", val pinned: Boolean = false)

internal data class ViewerTabs(
    val pages: List<ViewerPage> = listOf(ViewerPage(1, ViewerTab.Start)),
    val active: Int = 1,
    val nextId: Int = 2,
) {
    val selected: ViewerPage get() = pages.firstOrNull { it.id == active } ?: pages.first()

    fun open(kind: ViewerTab, location: String = "", replace: Boolean = false): ViewerTabs {
        val existing = if (kind == ViewerTab.File) pages.firstOrNull { it.kind == kind && it.location == location } else null
        if (existing != null) return copy(active = existing.id)
        if (replace) return copy(pages = pages.map { if (it.id == active) it.copy(kind = kind, location = location) else it })
        if (pages.size >= MaxWorkspaceTabs) return this
        return copy(pages = pages + ViewerPage(nextId, kind, location), active = nextId, nextId = nextId + 1)
    }

    fun close(id: Int): ViewerTabs {
        val index = pages.indexOfFirst { it.id == id }
        if (index < 0) return this
        val rest = pages.filterNot { it.id == id }
        if (rest.isEmpty()) return copy(pages = listOf(ViewerPage(nextId, ViewerTab.Start)), active = nextId, nextId = nextId + 1)
        return copy(pages = rest, active = if (id == active) rest[index.coerceAtMost(rest.lastIndex)].id else active)
    }

    fun renameFile(oldPath: String, newPath: String): ViewerTabs {
        val original = pages.firstOrNull { it.kind == ViewerTab.File && it.location == oldPath } ?: return this
        if (oldPath == newPath) return this
        val stale = pages.filter { it.kind == ViewerTab.File && it.location == newPath }.map { it.id }
        val updated = pages.filterNot { it.id in stale }.map {
            if (it.kind == ViewerTab.File && it.location == oldPath) it.copy(location = newPath) else it
        }
        return copy(pages = updated, active = if (active in stale) original.id else active)
    }

    fun locate(id: Int, value: String): ViewerTabs {
        if (pages.none { it.id == id && it.location != value }) return this
        return copy(pages = pages.map { if (it.id == id) it.copy(location = value) else it })
    }

    fun togglePinned(id: Int): ViewerTabs =
        if (pages.none { it.id == id }) this
        else copy(pages = pages.map { if (it.id == id) it.copy(pinned = !it.pinned) else it })

    fun move(id: Int, delta: Int): ViewerTabs {
        val from = pages.indexOfFirst { it.id == id }
        if (from < 0 || delta == 0) return this
        val to = (from + delta).coerceIn(0, pages.lastIndex)
        if (to == from) return this
        val reordered = pages.toMutableList()
        val page = reordered.removeAt(from)
        reordered.add(to, page)
        return copy(pages = reordered)
    }

    fun rename(id: Int, title: String): ViewerTabs {
        val clean = title.trim().filterNot(Char::isISOControl).take(40)
        if (clean.isEmpty() || pages.none { it.id == id }) return this
        return copy(pages = pages.map { if (it.id == id) it.copy(location = clean) else it })
    }

    fun closeOthers(id: Int): ViewerTabs {
        if (pages.none { it.id == id }) return this
        val kept = pages.filter { it.id == id || it.pinned }
        if (kept.size == pages.size) return this
        return copy(pages = kept, active = if (kept.any { it.id == active }) active else id)
    }
}

private const val MaxWorkspaceTabs = 12
private val ViewerTabsSaver = listSaver<ViewerTabs, Any>(
    save = { tabs ->
        listOf("v2", tabs.active, tabs.nextId) + tabs.pages.flatMap {
            listOf(it.id, it.kind.name, it.location, it.pinned)
        }
    },
    restore = { values ->
        if (values.size < 7 || values[0] != "v2" || (values.size - 3) % 4 != 0) null
        else ViewerTabs(
            values.drop(3).chunked(4).take(MaxWorkspaceTabs).map { (id, kind, location, pinned) ->
                ViewerPage(id as Int, ViewerTab.valueOf(kind as String), location as String, pinned as Boolean)
            }, values[1] as Int, values[2] as Int,
        )
    },
)

@Composable
private fun viewerPageTitle(page: ViewerPage): String = when (page.kind) {
    ViewerTab.File -> page.location.substringAfterLast('/')
    ViewerTab.Web -> runCatching { URI(page.location).host }.getOrNull()?.takeIf(String::isNotBlank)
        ?: stringResource(R.string.project_browser_blank_web)
    ViewerTab.Terminal -> page.location.ifBlank { stringResource(page.kind.label) }
    else -> stringResource(page.kind.label)
}

internal fun projectViewerIsHtml(path: String): Boolean =
    path.endsWith(".html", ignoreCase = true) || path.endsWith(".htm", ignoreCase = true)

internal fun projectViewerIsMarkdown(path: String): Boolean =
    path.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) in setOf("md", "markdown", "mdown", "mkd")

internal fun projectMarkdownRelativeLink(current: String, raw: String): String? {
    if (raw.length !in 1..2048 || raw.any { it.isISOControl() || it == '\\' }) return null
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    if (uri.isAbsolute || uri.rawAuthority != null || uri.rawQuery != null) return null
    val path = uri.path?.takeIf { it.isNotEmpty() && !it.startsWith('/') } ?: return null
    val parts = current.substringBeforeLast('/', "").split('/').filter(String::isNotEmpty).toMutableList()
    for (part in path.split('/')) {
        when (part) {
            "", "." -> Unit
            ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
            else -> {
                if (part == ".git" || projectViewerChildPath("", part) == null) return null
                parts.add(part)
            }
        }
    }
    return parts.joinToString("/").takeIf(String::isNotBlank)
}

internal fun projectViewerChildPath(parent: String, name: String): String? {
    if (name.isBlank() || name == "." || name == ".." || name.any { it == '/' || it == '\\' || it.isISOControl() }) {
        return null
    }
    return if (parent.isEmpty()) name else "$parent/$name"
}

internal fun projectViewerWebUrl(raw: String): String? = projectWebBrowserUrl(raw)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ProjectViewer(
    projectName: String,
    projectRoot: String?,
    onBack: () -> Unit,
    source: ProjectViewerSource?,
    allowFileActions: Boolean = false,
    fileToOpen: String? = null,
    onFileOpened: () -> Unit = {},
    gitGraph: ProjectGitGraphSource? = null,
    workspaceControls: @Composable (() -> Unit)? = null,
    documents: List<ProjectViewerDocument> = emptyList(),
    addToDraft: (String) -> Unit = {},
    addWebDraft: (ProjectWebDraft) -> Unit = { addToDraft(it.text) },
    launchTerminal: (suspend () -> Result<AlpineTerminalLaunchSpec>)? = null,
    preferredTerminal: (@Composable (Int, String, () -> Unit) -> Unit)? = null,
    onCloseTerminal: (Int) -> Unit = {},
    onChooseFolder: (() -> Unit)? = null,
    onClearFolder: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var tabs by rememberSaveable(projectRoot, stateSaver = ViewerTabsSaver) { mutableStateOf(ViewerTabs()) }
    val recentsScope = projectRoot ?: projectName
    val recentsStore = remember(context, recentsScope) { ProjectWorkspaceRecents(context) }
    var recentFiles by remember(recentsScope) { mutableStateOf(recentsStore.load(recentsScope)) }
    fun recordRecent(path: String) {
        if (path.isNotBlank()) recentFiles = recentsStore.record(recentsScope, path)
    }
    LaunchedEffect(fileToOpen, projectRoot) {
        if (source != null && fileToOpen != null) {
            recordRecent(fileToOpen)
            tabs = tabs.open(ViewerTab.File, fileToOpen, replace = tabs.selected.kind == ViewerTab.Start ||
                tabs.pages.size >= MaxWorkspaceTabs)
            onFileOpened()
        }
    }
    val page = tabs.selected
    val nextTerminalIndex = (tabs.pages.filter { it.kind == ViewerTab.Terminal }
        .maxOfOrNull { it.location.substringAfterLast(' ').toIntOrNull() ?: 0 } ?: 0) + 1
    val nextTerminalTitle = stringResource(R.string.project_browser_terminal_named, nextTerminalIndex)
    var reload by remember { mutableIntStateOf(0) }
    val tabState = rememberSaveableStateHolder()
    val tabScroll = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val askAboutUrl = stringResource(R.string.project_browser_ask_url)
    val unavailable = stringResource(R.string.project_browser_activity_unavailable)
    var pendingWebTab by rememberSaveable { mutableStateOf<Int?>(null) }
    var tabMenu by remember { mutableStateOf<Int?>(null) }
    var renameTarget by remember { mutableStateOf<ViewerPage?>(null) }
    var renameTitle by remember { mutableStateOf("") }
    val standaloneBrowser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { returned ->
        val tabId = pendingWebTab
        pendingWebTab = null
        if (returned.resultCode != Activity.RESULT_OK || tabId == null) return@rememberLauncherForActivityResult
        if (tabs.pages.none { it.id == tabId && it.kind == ViewerTab.Web }) return@rememberLauncherForActivityResult
        val result = projectWebActivityResult(returned.data) ?: return@rememberLauncherForActivityResult
        tabs = tabs.locate(tabId, result.lastUrl)
        result.draft?.takeIf(String::isNotBlank)?.let { addWebDraft(ProjectWebDraft(it, result.screenshots)) }
    }
    fun openStandaloneBrowser(tabId: Int, input: String) {
        val url = verifiedProjectWebUrl(input) ?: return
        if (Build.VERSION.SDK_INT < 28 || pendingWebTab != null) return
        focusManager.clearFocus(force = true)
        pendingWebTab = tabId
        try {
            standaloneBrowser.launch(projectWebActivityIntent(context, url))
        } catch (_: ActivityNotFoundException) {
            pendingWebTab = null
            Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            pendingWebTab = null
            Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(projectRoot) { focusManager.clearFocus() }
    LaunchedEffect(tabs.active, tabs.pages.size) {
        val index = tabs.pages.indexOfFirst { it.id == tabs.active }
        if (index >= 0 && tabScroll.layoutInfo.visibleItemsInfo.none { it.index == index }) tabScroll.scrollToItem(index)
    }
    fun closeTab(id: Int) {
        if (tabs.pages.any { it.id == id && it.kind == ViewerTab.Terminal }) onCloseTerminal(id)
        tabs = tabs.close(id)
        tabState.removeState(id)
    }
    // Returning from a document selects its originating tab without closing editors or PTYs.
    var origins by rememberSaveable(projectRoot) { mutableStateOf(hashMapOf<Int, Int>()) }
    fun openChild(kind: ViewerTab, location: String = "") {
        val parent = tabs.active
        val next = tabs.open(kind, location, replace = tabs.pages.size >= MaxWorkspaceTabs)
        if (next.active != parent) {
            origins = HashMap(origins.filter { (id, from) ->
                from != next.active && next.pages.any { it.id == id } && next.pages.any { it.id == from }
            }).apply { put(next.active, parent) }
        }
        tabs = next
    }
    val dispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val navigateBack: () -> Unit = { dispatcher?.onBackPressed() ?: onBack() }
    BackHandler {
        val origin = origins[tabs.active]
        if (origin != null && tabs.pages.any { it.id == origin }) {
            origins = HashMap(origins).apply { remove(tabs.active) }
            tabs = tabs.copy(active = origin)
        } else onBack()
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = navigateBack, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.project_viewer_back), Modifier.size(19.dp))
                }
                LazyRow(
                    modifier = Modifier.weight(1f).selectableGroup(),
                    state = tabScroll,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    contentPadding = PaddingValues(horizontal = 3.dp),
                ) {
                    itemsIndexed(tabs.pages, key = { _, entry -> entry.id }) { index, entry ->
                        val selected = entry.id == tabs.active
                        val colors = MaterialTheme.colorScheme
                        val label = viewerPageTitle(entry)
                        Box {
                            Row(
                                Modifier.clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) colors.secondaryContainer else Color.Transparent)
                                    .combinedClickable(
                                        role = Role.Tab,
                                        onClick = { tabs = tabs.copy(active = entry.id) },
                                        onLongClick = { tabMenu = entry.id },
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    Modifier.heightIn(min = 40.dp)
                                        .padding(start = 10.dp, end = if (selected) 1.dp else 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
                                    if (entry.pinned) Box(
                                        Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(colors.primary),
                                    )
                                    Icon(entry.kind.icon, null, Modifier.size(14.dp), tint = tint)
                                    Text(label, color = tint, modifier = Modifier.widthIn(max = if (selected) 138.dp else 118.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (selected) {
                                    IconButton(onClick = { closeTab(entry.id) }, modifier = Modifier.size(30.dp)) {
                                        Icon(Icons.Rounded.Close, stringResource(R.string.project_browser_close_tab, label), Modifier.size(13.dp))
                                    }
                                }
                            }
                            DropdownMenu(expanded = tabMenu == entry.id, onDismissRequest = { tabMenu = null }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (entry.pinned) R.string.project_browser_unpin_tab else R.string.project_browser_pin_tab)) },
                                    onClick = { tabs = tabs.togglePinned(entry.id); tabMenu = null },
                                )
                                if (index > 0) DropdownMenuItem(
                                    text = { Text(stringResource(R.string.project_browser_move_tab_left)) },
                                    onClick = { tabs = tabs.move(entry.id, -1); tabMenu = null },
                                )
                                if (index < tabs.pages.lastIndex) DropdownMenuItem(
                                    text = { Text(stringResource(R.string.project_browser_move_tab_right)) },
                                    onClick = { tabs = tabs.move(entry.id, 1); tabMenu = null },
                                )
                                if (entry.kind == ViewerTab.Terminal) DropdownMenuItem(
                                    text = { Text(stringResource(R.string.project_browser_rename_tab)) },
                                    onClick = { renameTarget = entry; renameTitle = entry.location; tabMenu = null },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.project_browser_close_others)) },
                                    onClick = {
                                        val before = tabs
                                        val next = tabs.closeOthers(entry.id)
                                        before.pages.filter { old -> next.pages.none { it.id == old.id } }.forEach { old ->
                                            if (old.kind == ViewerTab.Terminal) onCloseTerminal(old.id)
                                            tabState.removeState(old.id)
                                        }
                                        tabs = next
                                        tabMenu = null
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.project_browser_close_tab_short)) },
                                    onClick = { closeTab(entry.id); tabMenu = null },
                                )
                            }
                        }
                    }
                }
                IconButton(
                    enabled = tabs.pages.size < MaxWorkspaceTabs,
                    onClick = { focusManager.clearFocus(); tabs = tabs.open(ViewerTab.Start) },
                    modifier = Modifier.size(42.dp),
                ) {
                    Icon(Icons.Rounded.Add, stringResource(R.string.project_browser_new_tab), Modifier.size(19.dp))
                }
            }
            HorizontalDivider()
            if (page.kind != ViewerTab.Start && page.kind != ViewerTab.Web && page.kind != ViewerTab.Terminal) Row(
                Modifier.fillMaxWidth().heightIn(min = 34.dp).workspaceReturnSwipe(navigateBack).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(projectRoot ?: projectName, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                if (page.kind == ViewerTab.Files || page.kind == ViewerTab.File || page.kind == ViewerTab.Diff || page.kind == ViewerTab.Git) {
                    IconButton(onClick = { reload++ }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Refresh, stringResource(R.string.project_viewer_refresh), Modifier.size(16.dp))
                    }
                }
            }
            workspaceControls?.invoke()
            Box(Modifier.fillMaxWidth().weight(1f).workspaceReturnSwipe(
                if (page.kind == ViewerTab.Terminal || page.kind == ViewerTab.Web) null else navigateBack,
            )) {
                tabState.SaveableStateProvider(page.id) {
                    when (page.kind) {
                        ViewerTab.Start -> WorkspaceStartPage(
                            projectName = projectName,
                            projectRoot = projectRoot,
                            source = source,
                            gitGraph = gitGraph,
                            documents = documents,
                            recentFiles = recentFiles,
                            newTerminalTitle = nextTerminalTitle,
                            reload = reload,
                            onRefresh = { reload++ },
                            onChooseFolder = onChooseFolder,
                            onClearFolder = onClearFolder,
                            openPage = { kind, location ->
                                focusManager.clearFocus()
                                if (kind == ViewerTab.File && location.isNotBlank()) recordRecent(location)
                                tabs = tabs.open(kind, location, replace = true)
                            },
                            openTerminal = { name ->
                                focusManager.clearFocus()
                                tabs = tabs.open(ViewerTab.Terminal, location = name, replace = true)
                            },
                        )
                        ViewerTab.Files -> WorkspaceFiles(source, documents, reload, addToDraft) { file ->
                            recordRecent(file)
                            openChild(ViewerTab.File, file)
                        }
                        ViewerTab.File -> if (source == null) ViewerMessage(stringResource(R.string.project_viewer_no_folder))
                            else WorkspaceFile(
                                source = source, path = page.location, reload = reload, addToDraft = addToDraft,
                                allowFileActions = allowFileActions,
                                onSaved = { reload++ },
                                onRenamed = { updated ->
                                    val previous = tabs
                                    tabs = tabs.renameFile(page.location, updated)
                                    previous.pages.filter { old -> tabs.pages.none { it.id == old.id } }
                                        .forEach { old -> tabState.removeState(old.id) }
                                    reload++
                                },
                                openLink = { link ->
                                    val file = projectMarkdownRelativeLink(page.location, link)
                                    val url = verifiedProjectWebUrl(link)
                                    if (file != null) {
                                        recordRecent(file)
                                        openChild(ViewerTab.File, file)
                                    } else if (url != null) openChild(ViewerTab.Web, url)
                                },
                            )
                        ViewerTab.Diff -> if (source == null) {
                            WorkspaceEmptyState(
                                icon = ViewerTab.Diff.icon,
                                title = stringResource(R.string.project_viewer_diff_no_folder),
                                message = null,
                            )
                        } else key(source, reload) {
                            ViewerLoad({
                                val diff = source.diff()
                                if (diff.isBlank()) null
                                else withContext(Dispatchers.Default) { parseProjectChanges(diff) to diff }
                            }) { loaded ->
                                if (loaded == null) {
                                    WorkspaceEmptyState(
                                        icon = Icons.Rounded.CheckCircle,
                                        title = stringResource(R.string.project_changes_clean_title),
                                        message = stringResource(R.string.project_viewer_empty_diff),
                                        primaryAction = stringResource(R.string.project_changes_view_history) to {
                                            openChild(ViewerTab.Git)
                                        },
                                        secondaryAction = stringResource(R.string.project_changes_browse_files) to {
                                            openChild(ViewerTab.Files)
                                        },
                                    )
                                } else {
                                    val reviewPrompt = stringResource(R.string.project_changes_agent_prompt)
                                    ProjectChangesView(loaded.first, onAskAgent = {
                                        addToDraft(reviewPrompt + loaded.second.take(12_000))
                                    })
                                }
                            }
                        }
                        ViewerTab.Web -> WorkspaceWebPage(
                            page = page,
                            onUrlChanged = { url -> tabs = tabs.locate(page.id, url) },
                            onAskPage = { url -> addToDraft(askAboutUrl.format(projectBrowserShareableUrl(url))) },
                            onAnnotationDraft = addWebDraft,
                            onFullScreen = if (Build.VERSION.SDK_INT >= 28) {
                                { url -> openStandaloneBrowser(page.id, url) }
                            } else null,
                        )
                        ViewerTab.Git -> if (gitGraph == null) {
                            ViewerMessage(stringResource(R.string.project_viewer_git_no_folder))
                        } else ProjectGitGraph(gitGraph, reloadToken = reload)
                        ViewerTab.Terminal -> if (preferredTerminal != null) {
                            preferredTerminal(page.id, page.location) { closeTab(page.id) }
                        } else {
                            var open by remember { mutableStateOf(false) }
                            if (open && launchTerminal != null) {
                                AlpineTerminalScreen(createLaunchSpec = launchTerminal, onBack = { open = false })
                            } else Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.project_browser_terminal_hint))
                                if (launchTerminal != null) TextButton(onClick = { open = true }) {
                                    Text(stringResource(R.string.project_browser_open_terminal))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.project_browser_rename_tab)) },
            text = {
                OutlinedTextField(
                    value = renameTitle,
                    onValueChange = { renameTitle = it.take(40) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.project_browser_tab_name)) },
                )
            },
            confirmButton = {
                TextButton(enabled = renameTitle.isNotBlank(), onClick = {
                    tabs = tabs.rename(target.id, renameTitle)
                    renameTarget = null
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}

internal enum class WorkspaceWebPresentation { InlineProfile, InlineIsolatedSurface, SeparateWindow, ExternalOnly }

internal fun workspaceWebPresentation(sdk: Int, supportsProfile: Boolean, surfaceFailed: Boolean = false): WorkspaceWebPresentation =
    when {
        supportsProfile -> WorkspaceWebPresentation.InlineProfile
        sdk >= Build.VERSION_CODES.R && !surfaceFailed -> WorkspaceWebPresentation.InlineIsolatedSurface
        sdk >= Build.VERSION_CODES.P -> WorkspaceWebPresentation.SeparateWindow
        else -> WorkspaceWebPresentation.ExternalOnly
    }

@Composable
private fun WorkspaceWebPage(
    page: ViewerPage,
    onUrlChanged: (String) -> Unit,
    onAskPage: (String) -> Unit,
    onAnnotationDraft: (ProjectWebDraft) -> Unit,
    onFullScreen: ((String) -> Unit)?,
) {
    val profiled = remember { runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }.getOrDefault(false) }
    var surfaceFailed by rememberSaveable(page.id) { mutableStateOf(false) }
    val presentation = workspaceWebPresentation(Build.VERSION.SDK_INT, profiled, surfaceFailed)
    val address = verifiedProjectWebUrl(page.location)
    var offeredSeparateWindow by rememberSaveable(page.id) { mutableStateOf(false) }
    if (presentation == WorkspaceWebPresentation.InlineIsolatedSurface && address != null) {
        WorkspaceEmbeddedBrowser(address, onUrlChanged, onAskPage, onAnnotationDraft, onFullScreen = onFullScreen,
            onFailure = { surfaceFailed = true })
        return
    }
    LaunchedEffect(page.id, presentation, address, onFullScreen != null) {
        // Opening a URL on an older WebView uses a real Activity window. Do not launch
        // again after a Back result, switching tabs, or reentering the foreground.
        if (presentation == WorkspaceWebPresentation.SeparateWindow && !surfaceFailed &&
            !offeredSeparateWindow && address != null && onFullScreen != null
        ) {
            offeredSeparateWindow = true
            onFullScreen(address)
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (surfaceFailed) Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.project_browser_surface_unavailable), Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall)
            TextButton(onClick = { surfaceFailed = false }) {
                Text(stringResource(R.string.project_browser_surface_retry))
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            ProjectWebBrowser(
                initialUrl = page.location,
                onUrlChanged = onUrlChanged,
                onAskPage = onAskPage,
                onAddAnnotationDraft = onAnnotationDraft,
                onOpenIsolatedActivity = onFullScreen.takeUnless {
                    presentation == WorkspaceWebPresentation.InlineIsolatedSurface
                },
            )
        }
    }
}

private fun projectBrowserShareableUrl(url: String): String =
    runCatching { URI(url).run { URI(scheme, null, host, port, path, null, null).toASCIIString() } }.getOrDefault("")

@Composable
private fun WorkspaceStartPage(
    projectName: String,
    projectRoot: String?,
    source: ProjectViewerSource?,
    gitGraph: ProjectGitGraphSource?,
    documents: List<ProjectViewerDocument>,
    recentFiles: List<String>,
    newTerminalTitle: String,
    reload: Int,
    onRefresh: () -> Unit,
    onChooseFolder: (() -> Unit)?,
    onClearFolder: (() -> Unit)?,
    openPage: (ViewerTab, String) -> Unit,
    openTerminal: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    var fileQuery by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var urlMode by rememberSaveable { mutableStateOf(false) }
    var results by remember { mutableStateOf<WorkspaceFileSearchResult?>(null) }
    var invalid by remember { mutableStateOf(false) }
    var summary by remember(gitGraph, projectRoot) { mutableStateOf<ProjectGitSummary?>(null) }
    val term = if (urlMode) address.trim() else fileQuery.trim()
    val docMatches = if (urlMode || term.isEmpty()) emptyList()
        else documents.filter { it.name.contains(term, ignoreCase = true) }
    LaunchedEffect(gitGraph, projectRoot, reload) {
        summary = try {
            gitGraph?.workspaceSummary()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    LaunchedEffect(source, term, urlMode) {
        results = null
        if (urlMode || source == null || term.isEmpty()) return@LaunchedEffect
        delay(235)
        results = withContext(Dispatchers.IO) { searchWorkspaceFileNames(source, term) }
    }
    fun submitUrl() {
        val candidate = projectViewerWebUrl(address)
        invalid = candidate == null
        if (candidate != null) { focus.clearFocus(); openPage(ViewerTab.Web, candidate) }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Column(Modifier.widthIn(max = 620.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = colors.surfaceVariant.copy(alpha = 0.36f),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                                .background(colors.primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Folder, null, Modifier.size(20.dp), tint = colors.primary)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                projectName.ifBlank { stringResource(R.string.project_browser_workspace) },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                projectRoot ?: stringResource(R.string.project_viewer_no_folder),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            val branch = summary?.branch?.takeIf(String::isNotBlank)
                            val dirty = summary?.dirty
                            if (branch != null || dirty != null) Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (branch != null) Surface(shape = RoundedCornerShape(9.dp), color = colors.secondaryContainer) {
                                    Row(
                                        Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(ViewerTab.Git.icon, null, Modifier.size(12.dp), tint = colors.onSecondaryContainer)
                                        Text(
                                            branch, modifier = Modifier.widthIn(max = 150.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSecondaryContainer,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (dirty != null) Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        Modifier.size(7.dp).clip(RoundedCornerShape(50))
                                            .background(if (dirty) colors.error else colors.primary),
                                    )
                                    Text(
                                        stringResource(if (dirty) R.string.project_browser_dirty else R.string.project_browser_clean),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onRefresh, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.Refresh, stringResource(R.string.project_viewer_refresh), Modifier.size(17.dp))
                        }
                    }
                }
                if (onChooseFolder != null || (projectRoot != null && onClearFolder != null)) Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onChooseFolder != null) TextButton(
                        onClick = onChooseFolder,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(stringResource(if (projectRoot == null) R.string.chat_viewer_choose_folder else R.string.chat_viewer_change_folder))
                    }
                    if (projectRoot != null && onClearFolder != null) TextButton(
                        onClick = onClearFolder,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Text(stringResource(R.string.chat_viewer_clear_folder)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    FilterChip(selected = !urlMode, onClick = { urlMode = false; invalid = false },
                        label = { Text(stringResource(R.string.workspace_find_files)) })
                    FilterChip(selected = urlMode, onClick = { urlMode = true; invalid = false },
                        label = { Text(stringResource(R.string.workspace_open_url)) })
                }
                OutlinedTextField(
                    value = if (urlMode) address else fileQuery,
                    onValueChange = {
                        if (urlMode) { address = it.take(2048); invalid = false }
                        else { fileQuery = it.take(2048); results = null }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(if (urlMode) R.string.project_web_address else R.string.project_browser_search_hint)) },
                    leadingIcon = { Icon(if (urlMode) ViewerTab.Web.icon else Icons.Rounded.Search, null) },
                    trailingIcon = { if (urlMode && term.isNotEmpty()) IconButton(onClick = ::submitUrl) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.project_viewer_go), Modifier.size(18.dp))
                    } },
                    singleLine = true, isError = urlMode && invalid, shape = RoundedCornerShape(30.dp),
                    keyboardOptions = KeyboardOptions(imeAction = if (urlMode) ImeAction.Go else ImeAction.Search),
                    keyboardActions = KeyboardActions(onGo = { submitUrl() }, onSearch = { focus.clearFocus() }),
                )
                if (urlMode && invalid) Text(stringResource(R.string.project_web_bad_address),
                    color = colors.error, style = MaterialTheme.typography.labelSmall)
                if (!urlMode) {
                    val scope = if (source == null) R.string.workspace_search_scope_chat else R.string.workspace_search_scope_project
                    Text(stringResource(scope), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    if (term.isNotEmpty() && source != null && results == null) {
                        Text(stringResource(R.string.workspace_search_running),
                            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                    results?.let { search ->
                        Text(stringResource(R.string.workspace_search_scanned, search.searchedFolders),
                            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        if (search.limited) Text(stringResource(R.string.workspace_search_limited), style = MaterialTheme.typography.labelSmall)
                        if (search.timedOut) Text(stringResource(R.string.workspace_search_timeout), style = MaterialTheme.typography.labelSmall)
                        if (search.unreadableFolders > 0) Text(
                            stringResource(R.string.workspace_search_unreadable, search.unreadableFolders),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    if (term.isNotEmpty() && docMatches.isEmpty() &&
                        (source == null || results?.files?.isEmpty() == true)) {
                        Text(stringResource(R.string.workspace_search_none), style = MaterialTheme.typography.bodySmall)
                    }
                    if (docMatches.size > 6) Text(stringResource(R.string.workspace_search_attachment_limit),
                        style = MaterialTheme.typography.labelSmall)
                    docMatches.take(6).forEach { document -> ViewerFileRow(document.name, false, document.open) }
                    results?.files.orEmpty().forEach { path -> ViewerFileRow(path, false, open = { openPage(ViewerTab.File, path) }) }
                }
                Text(
                    stringResource(R.string.project_browser_quick_access),
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, start = 1.dp),
                    style = MaterialTheme.typography.labelMedium,
                )
                listOf(ViewerTab.Files, ViewerTab.Terminal, ViewerTab.Git, ViewerTab.Diff).chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { tab ->
                            WorkspaceQuickCard(tab, Modifier.weight(1f)) {
                                if (tab == ViewerTab.Terminal) openTerminal(newTerminalTitle) else openPage(tab, "")
                            }
                        }
                    }
                }
                WorkspaceQuickCard(ViewerTab.Web, Modifier.fillMaxWidth(), wide = true) { openPage(ViewerTab.Web, "") }
                if (!urlMode && term.isEmpty() && recentFiles.isNotEmpty()) {
                    Text(
                        stringResource(R.string.project_browser_recent_files),
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, start = 1.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    recentFiles.take(5).forEach { path ->
                        ViewerFileRow(path, false, open = { openPage(ViewerTab.File, path) })
                    }
                }
                if (!urlMode && term.isEmpty() && documents.isNotEmpty()) {
                    Text(
                        stringResource(R.string.project_viewer_chat_documents),
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, start = 1.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    documents.take(4).forEach { document -> ViewerFileRow(document.name, false, document.open) }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun WorkspaceQuickCard(tab: ViewerTab, modifier: Modifier, wide: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(tab.kindShortcutLabel())
    val base = modifier.clip(RoundedCornerShape(16.dp))
        .background(colors.surfaceVariant.copy(alpha = 0.52f))
        .clickable(role = Role.Button, onClick = onClick)
    if (wide) {
        Row(
            base.heightIn(min = 54.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(colors.primary.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(tab.icon, null, Modifier.size(17.dp), tint = colors.primary)
            }
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
        }
    } else {
        Column(
            base.heightIn(min = 76.dp).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(colors.primary.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(tab.icon, null, Modifier.size(17.dp), tint = colors.primary)
            }
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun WorkspaceEmptyState(
    icon: ImageVector,
    title: String,
    message: String?,
    primaryAction: Pair<String, () -> Unit>? = null,
    secondaryAction: Pair<String, () -> Unit>? = null,
) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (!message.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                message,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        if (primaryAction != null || secondaryAction != null) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                primaryAction?.let { (label, action) ->
                    androidx.compose.material3.FilledTonalButton(onClick = action) { Text(label) }
                }
                secondaryAction?.let { (label, action) ->
                    TextButton(onClick = action) { Text(label) }
                }
            }
        }
    }
}

private fun ViewerTab.kindShortcutLabel(): Int = if (this == ViewerTab.Web) R.string.project_browser_pages else label

@Composable
private fun WorkspaceFiles(
    source: ProjectViewerSource?,
    documents: List<ProjectViewerDocument>,
    reload: Int,
    addToDraft: (String) -> Unit,
    openFile: (String) -> Unit,
) {
    var directory by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    var sortMode by rememberSaveable { mutableIntStateOf(0) }
    var actionPath by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = actionPath != null || query.isNotEmpty() || directory.isNotEmpty()) {
        when {
            actionPath != null -> actionPath = null
            query.isNotEmpty() -> query = ""
            else -> directory = directory.substringBeforeLast('/', "")
        }
    }
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        if (source == null) {
            LazyColumn(Modifier.fillMaxSize()) {
                item { ViewerMessage(stringResource(R.string.project_viewer_no_folder)) }
                if (documents.isNotEmpty()) {
                    item { ViewerSectionTitle(stringResource(R.string.project_viewer_chat_documents)) }
                    items(documents) { ViewerFileRow(it.name, false, it.open) }
                } else item { ViewerMessage(stringResource(R.string.project_viewer_no_documents)) }
            }
            return@Column
        }
        WorkspaceBreadcrumbs(directory) { directory = it; actionPath = null }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceVariant.copy(alpha = 0.38f),
            ) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it.take(120) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    decorationBox = { inner ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Search, null, Modifier.size(15.dp), tint = colors.onSurfaceVariant)
                            Box(Modifier.weight(1f).padding(start = 6.dp)) {
                                if (query.isEmpty()) Text(
                                    stringResource(R.string.project_files_filter),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant, maxLines = 1,
                                )
                                inner()
                            }
                        }
                    },
                )
            }
            FileToolbarButton(stringResource(when (sortMode) {
                0 -> R.string.project_files_sort_name_asc
                1 -> R.string.project_files_sort_name_desc
                else -> R.string.project_files_sort_type
            })) { sortMode = (sortMode + 1) % 3 }
            FileToolbarButton(
                stringResource(if (showHidden) R.string.project_files_hide_hidden else R.string.project_files_show_hidden),
                active = showHidden,
            ) { showHidden = !showHidden }
        }
        key(source, directory, reload) {
            val requestedDirectory = directory
            ViewerLoad({
                val entries = source.list(requestedDirectory)
                val visible = entries.asSequence().filter { projectViewerChildPath(requestedDirectory, it.name) != null }
                    .distinctBy { it.name }.take(MaxDirectoryEntries).toList()
                visible to (entries.size > MaxDirectoryEntries)
            }) { (entries, limited) ->
                val needle = query.trim()
                val visible = remember(entries, needle, showHidden, sortMode) {
                    entries.filter { showHidden || !it.name.startsWith('.') }
                        .filter { needle.isEmpty() || it.name.contains(needle, ignoreCase = true) }
                        .sortedWith(when (sortMode) {
                            1 -> compareBy<ProjectViewerEntry> { !it.isDirectory }.thenByDescending { it.name.lowercase() }
                            2 -> compareBy<ProjectViewerEntry> { !it.isDirectory }
                                .thenBy { it.name.substringAfterLast('.', "").lowercase() }
                                .thenBy { it.name.lowercase() }
                            else -> compareBy<ProjectViewerEntry> { !it.isDirectory }.thenBy { it.name.lowercase() }
                        })
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    if (visible.isEmpty()) item {
                        ViewerMessage(stringResource(if (entries.isEmpty()) R.string.project_viewer_empty_directory else R.string.project_files_no_matches))
                    }
                    items(visible, key = { "file:" + it.name }) { entry ->
                        val path = projectViewerChildPath(directory, entry.name)
                        Box {
                            ViewerFileRow(
                                entry.name, entry.isDirectory,
                                open = {
                                    if (path != null) {
                                        if (entry.isDirectory) {
                                            directory = path
                                            query = ""
                                            actionPath = null
                                        } else openFile(path)
                                    }
                                },
                                onLongClick = if (path != null) ({ actionPath = path }) else null,
                            )
                            if (path != null) DropdownMenu(
                                expanded = actionPath == path,
                                onDismissRequest = { actionPath = null },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.project_files_copy_path)) },
                                    onClick = {
                                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                            as android.content.ClipboardManager
                                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("path", path))
                                        actionPath = null
                                    },
                                )
                                if (!entry.isDirectory) DropdownMenuItem(
                                    text = { Text(stringResource(R.string.project_files_add_to_draft)) },
                                    onClick = { actionPath = null; addToDraft(path) },
                                )
                            }
                        }
                    }
                    if (limited) item {
                        ViewerMessage(stringResource(R.string.project_viewer_entry_limit, MaxDirectoryEntries))
                    }
                    if (directory.isEmpty() && documents.isNotEmpty() && needle.isEmpty()) {
                        item { ViewerSectionTitle(stringResource(R.string.project_viewer_chat_documents)) }
                        items(documents) { ViewerFileRow(it.name, false, it.open) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileToolbarButton(label: String, active: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.clip(RoundedCornerShape(9.dp))
            .background(if (active) colors.secondaryContainer else colors.surfaceVariant.copy(alpha = 0.45f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun WorkspaceFile(
    source: ProjectViewerSource, path: String, reload: Int, addToDraft: (String) -> Unit,
    allowFileActions: Boolean,
    onSaved: () -> Unit,
    onRenamed: (String) -> Unit,
    openLink: (String) -> Unit,
) {
    val media = projectWorkspaceMediaKind(path) != null
    val officeKind = officeDocumentKind(path)
    val legacyOffice = path.substringAfterLast('.', "").lowercase() in setOf("doc", "xls", "ppt")
    val actions = if (allowFileActions) source as? ProjectViewerMutations else null
    val html = projectViewerIsHtml(path)
    val markdown = projectViewerIsMarkdown(path)
    var markdownSource by rememberSaveable(path) { mutableStateOf(false) }
    var mode by rememberSaveable(path) { mutableStateOf(if (html) "preview" else "source") }
    BackHandler(enabled = markdownSource || (html && mode != "preview")) {
        if (html) mode = "preview" else markdownSource = false
    }
    Column(Modifier.fillMaxSize()) {
        if (actions != null) WorkspaceFileActionsBar(path, actions, canEdit = !media && officeKind == null && !legacyOffice, onSaved = onSaved, onRenamed = onRenamed)
        if (officeKind != null) {
            key(source, path, reload) {
                OfficeDocumentPreview(officeKind, path, { source.exportDocument(path, it, officeKind.maxBytes) }, Modifier.weight(1f))
            }
            return@Column
        }
        if (legacyOffice) {
            ViewerMessage(stringResource(R.string.office_legacy_preview))
            return@Column
        }
        if (media) {
            key(source, path, reload) { ProjectWorkspaceMedia(source, path, Modifier.fillMaxSize()) }
            return@Column
        }
        if (html) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = mode == "preview", onClick = { mode = "preview" },
                    label = { Text(stringResource(R.string.project_viewer_preview_html)) })
                FilterChip(selected = mode == "source", onClick = { mode = "source" },
                    label = { Text(stringResource(R.string.project_viewer_raw_file)) })
                FilterChip(selected = mode == "annotate", onClick = { mode = "annotate" },
                    leadingIcon = { Icon(Icons.Rounded.GpsFixed, null, Modifier.size(15.dp)) },
                    label = { Text(stringResource(R.string.project_browser_annotate)) })
            }
        }
        if (markdown) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = !markdownSource, onClick = { markdownSource = false },
                label = { Text(stringResource(R.string.project_browser_markdown_read)) })
            FilterChip(selected = markdownSource, onClick = { markdownSource = true },
                label = { Text(stringResource(R.string.project_viewer_raw_file)) })
        }
        Box(Modifier.weight(1f)) {
            key(source, path, reload) {
                ViewerLoad({ source.read(path) }) { contents ->
                    when {
                        markdown && !markdownSource -> WorkspaceMarkdown(source, path, contents, openLink)
                        !html || mode == "source" -> ViewerText(contents, path = path)
                        contents.length > MaxViewerChars -> ViewerMessage(stringResource(R.string.project_viewer_html_limit))
                        mode == "annotate" -> ProjectHtmlAnnotations(contents, path, addToDraft)
                        else -> ViewerHtml(contents, onSource = { mode = "source" })
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspaceMarkdown(source: ProjectViewerSource, path: String, text: String, openLink: (String) -> Unit) {
    val (preview, limited) = remember(text) {
        val source = text.take(64_000).trimStart('﻿')
        val lines = source.lineSequence().take(901).toList()
        lines.take(900).joinToString("\n") to
            (text.length > 64_000 || lines.size > 900)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
        MarkdownContent(
            markdown = preview, modifier = Modifier.fillMaxWidth(),
            onLinkClick = openLink, offlinePreview = true,
            offlineImage = { url, alt, width -> WorkspaceMarkdownImage(source, path, url, alt, width) },
        )
        if (limited) ViewerMessage(stringResource(R.string.project_viewer_truncated))
    }
}

@Composable
private fun ViewerSectionTitle(label: String) {
    Text(label, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun WorkspaceBreadcrumbs(path: String, onNavigate: (String) -> Unit) {
    val parts = remember(path) { path.split('/').filter(String::isNotEmpty) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val colors = MaterialTheme.colorScheme
        Text(
            stringResource(R.string.project_browser_workspace),
            modifier = Modifier.clip(RoundedCornerShape(7.dp)).clickable(role = Role.Button) { onNavigate("") }
                .padding(horizontal = 6.dp, vertical = 5.dp),
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
        )
        var target = ""
        parts.forEach { part ->
            target = if (target.isEmpty()) part else "$target/$part"
            val destination = target
            Text("/", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            Text(
                part,
                modifier = Modifier.clip(RoundedCornerShape(7.dp)).clickable(role = Role.Button) { onNavigate(destination) }
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                color = colors.onSurface, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ViewerFileRow(name: String, folder: Boolean, open: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val fileName = name.substringAfterLast('/').ifEmpty { name }
    val parent = name.substringBeforeLast('/', "")
    val interaction = if (onLongClick != null) {
        Modifier.combinedClickable(role = Role.Button, onClick = open, onLongClick = onLongClick)
    } else Modifier.clickable(role = Role.Button, onClick = open)
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).then(interaction)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(10.dp))
                .background(colors.surfaceVariant.copy(alpha = 0.52f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                viewerFileIcon(name, folder), null, Modifier.size(17.dp),
                tint = if (folder) colors.primary else viewerFileTint(name, colors),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            if (parent.isNotEmpty()) Text(
                parent, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

private fun viewerFileIcon(name: String, folder: Boolean): ImageVector {
    if (folder) return Icons.Rounded.Folder
    return when (name.substringAfterLast('.', "").lowercase()) {
        "kt", "kts", "java", "ts", "tsx", "js", "jsx", "py", "rs", "go", "c", "cc", "cpp", "h", "hpp", "swift",
        "sh", "bash", "zsh", "json", "jsonc", "xml", "yaml", "yml", "toml", "gradle", "properties", "css", "scss", "html", "htm" ->
            Icons.Rounded.Code
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "ico", "heic" -> Icons.Rounded.Image
        else -> Icons.Rounded.Description
    }
}

private fun viewerFileTint(name: String, colors: androidx.compose.material3.ColorScheme): Color = when {
    name.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "ico", "heic") ->
        colors.tertiary
    else -> colors.onSurfaceVariant
}

@Composable
private fun ViewerMessage(message: String) {
    Text(message, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
}

private sealed interface ViewerLoadState<out T> {
    data object Loading : ViewerLoadState<Nothing>
    data class Loaded<T>(val result: T) : ViewerLoadState<T>
    data class Failed(val message: String) : ViewerLoadState<Nothing>
}

@Composable
private fun <T> ViewerLoad(load: suspend () -> T, content: @Composable (T) -> Unit) {
    var state by remember { mutableStateOf<ViewerLoadState<T>>(ViewerLoadState.Loading) }
    val loadError = stringResource(R.string.project_viewer_load_error)
    LaunchedEffect(Unit) {
        state = try {
            ViewerLoadState.Loaded(withContext(Dispatchers.IO) { load() })
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            ViewerLoadState.Failed(error.localizedMessage?.take(280) ?: loadError)
        }
    }
    when (val value = state) {
        ViewerLoadState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is ViewerLoadState.Failed -> ViewerMessage(value.message)
        is ViewerLoadState.Loaded -> content(value.result)
    }
}

@Composable
private fun ViewerText(text: String, diff: Boolean = false, path: String = "") {
    val lines = remember(text) { text.take(MaxViewerChars).lineSequence().take(MaxViewerLines + 1).toList() }
    val visibleLines = remember(lines) { lines.take(MaxViewerLines) }
    val cropped = remember(visibleLines) {
        visibleLines.map { line -> if (line.length > MaxViewerLineChars) line.take(MaxViewerLineChars) + " …" else line }
    }
    val highlighted = rememberProjectHighlightedLines(if (diff) "" else path, cropped)
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            itemsIndexed(visibleLines) { index, original ->
                val color = when {
                    diff && original.startsWith('+') && !original.startsWith("+++") -> MaterialTheme.colorScheme.primaryContainer
                    diff && original.startsWith('-') && !original.startsWith("---") -> MaterialTheme.colorScheme.errorContainer
                    else -> MaterialTheme.colorScheme.surface
                }
                Row(Modifier.fillMaxWidth().background(color).padding(horizontal = 4.dp, vertical = 1.dp)) {
                    if (!diff) Text("${index + 1}  ", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    Text(highlighted.getOrNull(index)?.takeUnless { it.isEmpty() } ?: androidx.compose.ui.text.AnnotatedString(" "), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (text.length > MaxViewerChars || lines.size > MaxViewerLines) item { ViewerMessage(stringResource(R.string.project_viewer_truncated)) }
        }
    }
}

/** One in-memory document, no script or access to network / sibling resources. */
@Composable
private fun ViewerHtml(html: String, onSource: () -> Unit) {
    val context = LocalContext.current
    var unavailable by remember(html) { mutableStateOf(false) }
    val hasWebView = remember(context) { runCatching { WebViewCompat.getCurrentWebViewPackage(context) != null }.getOrDefault(false) }
    if (!hasWebView || unavailable) {
        Column {
            ViewerMessage(stringResource(R.string.project_browser_local_unavailable))
            TextButton(onClick = onSource) { Text(stringResource(R.string.project_viewer_raw_file)) }
        }
    } else AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { viewContext ->
            runCatching {
                WebView(viewContext).apply {
                    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                    settings.apply {
                        javaScriptEnabled = false
                        allowFileAccess = false
                        allowContentAccess = false
                        domStorageEnabled = false
                        blockNetworkLoads = true
                        mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                            WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(byteArrayOf()))
                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                            unavailable = true
                            return true
                        }
                    }
                    loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                }
            }.getOrElse { unavailable = true; View(viewContext) }
        },
        onRelease = { (it as? WebView)?.destroy() },
        update = {},
    )
}
