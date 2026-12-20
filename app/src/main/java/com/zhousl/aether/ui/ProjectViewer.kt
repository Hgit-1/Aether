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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Description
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
    Start(R.string.project_browser_new_tab, Icons.Rounded.Add),
    Files(R.string.project_viewer_tab_files, Icons.Rounded.Folder),
    File(R.string.project_viewer_tab_files, Icons.Rounded.Description),
    Diff(R.string.project_browser_changes, Icons.Rounded.CompareArrows),
    Web(R.string.project_viewer_tab_web, Icons.Rounded.Public),
    Terminal(R.string.project_browser_terminal, Icons.Rounded.Terminal),
    Git(R.string.project_git_tab, Icons.Rounded.AccountTree),
}

internal data class ViewerPage(val id: Int, val kind: ViewerTab, val location: String = "")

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
}

private const val MaxWorkspaceTabs = 12
private val ViewerTabsSaver = listSaver<ViewerTabs, Any>(
    save = { tabs ->
        listOf(tabs.active, tabs.nextId) + tabs.pages.flatMap { listOf(it.id, it.kind.name, it.location) }
    },
    restore = { values ->
        if (values.size < 5 || (values.size - 2) % 3 != 0) null
        else ViewerTabs(
            values.drop(2).chunked(3).take(MaxWorkspaceTabs).map { (id, kind, location) ->
                ViewerPage(id as Int, ViewerTab.valueOf(kind as String), location as String)
            }, values[0] as Int, values[1] as Int,
        )
    },
)

@Composable
private fun viewerPageTitle(page: ViewerPage): String = when (page.kind) {
    ViewerTab.File -> page.location.substringAfterLast('/')
    ViewerTab.Web -> runCatching { URI(page.location).host }.getOrNull()?.takeIf(String::isNotBlank)
        ?: stringResource(R.string.project_browser_blank_web)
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
    preferredTerminal: (@Composable (Int, () -> Unit) -> Unit)? = null,
    onCloseTerminal: (Int) -> Unit = {},
) {
    var tabs by rememberSaveable(projectRoot, stateSaver = ViewerTabsSaver) { mutableStateOf(ViewerTabs()) }
    LaunchedEffect(fileToOpen, projectRoot) {
        if (source != null && fileToOpen != null) {
            tabs = tabs.open(ViewerTab.File, fileToOpen, replace = tabs.selected.kind == ViewerTab.Start ||
                tabs.pages.size >= MaxWorkspaceTabs)
            onFileOpened()
        }
    }
    val page = tabs.selected
    var reload by remember { mutableIntStateOf(0) }
    val tabState = rememberSaveableStateHolder()
    val tabScroll = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val askAboutUrl = stringResource(R.string.project_browser_ask_url)
    val context = LocalContext.current
    val unavailable = stringResource(R.string.project_browser_activity_unavailable)
    var pendingWebTab by rememberSaveable { mutableStateOf<Int?>(null) }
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
    BackHandler(onBack = onBack)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.project_viewer_back), Modifier.size(19.dp))
                }
                LazyRow(
                    modifier = Modifier.weight(1f).selectableGroup(),
                    state = tabScroll,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    contentPadding = PaddingValues(horizontal = 3.dp),
                ) {
                    items(tabs.pages, key = { it.id }) { entry ->
                        val selected = entry.id == tabs.active
                        val colors = MaterialTheme.colorScheme
                        val label = viewerPageTitle(entry)
                        Row(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .background(if (selected) colors.surfaceVariant else Color.Transparent),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.heightIn(min = 42.dp)
                                    .selectable(selected, role = Role.Tab, onClick = { tabs = tabs.copy(active = entry.id) })
                                    .padding(start = 8.dp, end = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val tint = if (selected) colors.onSurface else colors.onSurfaceVariant
                                Icon(entry.kind.icon, null, Modifier.size(14.dp), tint = tint)
                                Text(label, color = tint, modifier = Modifier.widthIn(max = 126.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { closeTab(entry.id) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Close, stringResource(R.string.project_browser_close_tab, label), Modifier.size(14.dp))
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
                Modifier.fillMaxWidth().heightIn(min = 34.dp).workspaceReturnSwipe(onBack).padding(start = 12.dp, end = 4.dp),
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
                if (page.kind == ViewerTab.Terminal || page.kind == ViewerTab.Web) null else onBack,
            )) {
                tabState.SaveableStateProvider(page.id) {
                    when (page.kind) {
                        ViewerTab.Start -> WorkspaceStartPage(
                            source = source,
                            documents = documents,
                            openPage = { kind, location -> focusManager.clearFocus(); tabs = tabs.open(kind, location, replace = true) },
                        )
                        ViewerTab.Files -> WorkspaceFiles(source, documents, reload) { file ->
                            tabs = tabs.open(ViewerTab.File, file, replace = tabs.pages.size >= MaxWorkspaceTabs)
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
                                    if (file != null) tabs = tabs.open(ViewerTab.File, file, replace = tabs.pages.size >= MaxWorkspaceTabs)
                                    else if (url != null) tabs = tabs.open(ViewerTab.Web, url, replace = tabs.pages.size >= MaxWorkspaceTabs)
                                },
                            )
                        ViewerTab.Diff -> if (source == null) {
                            ViewerMessage(stringResource(R.string.project_viewer_diff_no_folder))
                        } else key(source, reload) {
                            ViewerLoad({
                                val diff = source.diff()
                                if (diff.isBlank()) null else withContext(Dispatchers.Default) { parseProjectChanges(diff) }
                            }) { changes ->
                                if (changes == null) ViewerMessage(stringResource(R.string.project_viewer_empty_diff))
                                else ProjectChangesView(changes)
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
                            preferredTerminal(page.id) { closeTab(page.id) }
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
    source: ProjectViewerSource?,
    documents: List<ProjectViewerDocument>,
    openPage: (ViewerTab, String) -> Unit,
) {
    val focus = LocalFocusManager.current
    var fileQuery by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var urlMode by rememberSaveable { mutableStateOf(false) }
    var results by remember { mutableStateOf<WorkspaceFileSearchResult?>(null) }
    var invalid by remember { mutableStateOf(false) }
    val term = if (urlMode) address.trim() else fileQuery.trim()
    val docMatches = if (urlMode || term.isEmpty()) emptyList()
        else documents.filter { it.name.contains(term, ignoreCase = true) }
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
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = if (maxWidth >= 520.dp) 5 else 3
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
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
                        label = { Text(stringResource(if (urlMode) R.string.project_web_address else R.string.workspace_find_files)) },
                        leadingIcon = { Icon(if (urlMode) ViewerTab.Web.icon else Icons.Rounded.Search, null) },
                        trailingIcon = { if (urlMode && term.isNotEmpty()) IconButton(onClick = ::submitUrl) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.project_viewer_go), Modifier.size(18.dp))
                        } },
                        singleLine = true, isError = urlMode && invalid, shape = RoundedCornerShape(30.dp),
                        keyboardOptions = KeyboardOptions(imeAction = if (urlMode) ImeAction.Go else ImeAction.Search),
                        keyboardActions = KeyboardActions(onGo = { submitUrl() }, onSearch = { focus.clearFocus() }),
                    )
                    if (urlMode && invalid) Text(stringResource(R.string.project_web_bad_address),
                        Modifier.padding(5.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    if (!urlMode) {
                        val scope = if (source == null) R.string.workspace_search_scope_chat else R.string.workspace_search_scope_project
                        Text(stringResource(scope), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall)
                        if (term.isNotEmpty() && source != null && results == null) {
                            Text(stringResource(R.string.workspace_search_running), Modifier.padding(top = 4.dp),
                                style = MaterialTheme.typography.labelSmall)
                        }
                        results?.let { search ->
                            Text(stringResource(R.string.workspace_search_scanned, search.searchedFolders),
                                Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall)
                            if (search.limited) Text(stringResource(R.string.workspace_search_limited), style = MaterialTheme.typography.labelSmall)
                            if (search.timedOut) Text(stringResource(R.string.workspace_search_timeout), style = MaterialTheme.typography.labelSmall)
                            if (search.unreadableFolders > 0) Text(
                                stringResource(R.string.workspace_search_unreadable, search.unreadableFolders),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        if (term.isNotEmpty() && docMatches.isEmpty() &&
                            (source == null || results?.files?.isEmpty() == true)) {
                            Text(stringResource(R.string.workspace_search_none), Modifier.padding(top = 4.dp),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (docMatches.size > 6) Text(stringResource(R.string.workspace_search_attachment_limit),
                            style = MaterialTheme.typography.labelSmall)
                        docMatches.take(6).forEach { document -> ViewerFileRow(document.name, false, document.open) }
                        results?.files.orEmpty().forEach { path -> ViewerFileRow(path, false) { openPage(ViewerTab.File, path) } }
                    }
                    Spacer(Modifier.height(22.dp))
                    Text(stringResource(R.string.project_browser_open), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 1.dp, bottom = 8.dp), style = MaterialTheme.typography.labelMedium)
                    listOf(ViewerTab.Web, ViewerTab.Diff, ViewerTab.Terminal, ViewerTab.Files, ViewerTab.Git).chunked(columns)
                        .forEach { row ->
                            Row(Modifier.fillMaxWidth().padding(bottom = 7.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                row.forEach { tab ->
                                    val label = stringResource(tab.kindShortcutLabel())
                                    Column(
                                        Modifier.weight(1f).heightIn(min = 67.dp).clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .clickable(role = Role.Button) { openPage(tab, "") }.padding(11.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(tab.icon, null, Modifier.size(17.dp))
                                        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                    }
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                }
            }
        }
    }
}

private fun ViewerTab.kindShortcutLabel(): Int = if (this == ViewerTab.Web) R.string.project_browser_pages else label

@Composable
private fun WorkspaceFiles(source: ProjectViewerSource?, documents: List<ProjectViewerDocument>, reload: Int, openFile: (String) -> Unit) {
    var directory by rememberSaveable { mutableStateOf("") }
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
        ViewerLocation(directory.ifBlank { "." }, if (directory.isNotEmpty()) {
            { directory = directory.substringBeforeLast('/', "") }
        } else null)
        key(source, directory, reload) {
            val requestedDirectory = directory
            ViewerLoad({
                val entries = source.list(requestedDirectory)
                val visible = entries.asSequence().filter { projectViewerChildPath(requestedDirectory, it.name) != null }
                    .distinctBy { it.name }.take(MaxDirectoryEntries).toList()
                visible to (entries.size > MaxDirectoryEntries)
            }) { (visible, limited) ->
                LazyColumn(Modifier.fillMaxSize()) {
                    if (visible.isEmpty()) item { ViewerMessage(stringResource(R.string.project_viewer_empty_directory)) }
                    items(visible, key = { "file:" + it.name }) { entry ->
                        ViewerFileRow(entry.name, entry.isDirectory) {
                            val path = projectViewerChildPath(directory, entry.name)
                            if (path != null) {
                                if (entry.isDirectory) directory = path else openFile(path)
                            }
                        }
                    }
                    if (limited) item {
                        ViewerMessage(stringResource(R.string.project_viewer_entry_limit, MaxDirectoryEntries))
                    }
                    if (directory.isEmpty() && documents.isNotEmpty()) {
                        item { ViewerSectionTitle(stringResource(R.string.project_viewer_chat_documents)) }
                        items(documents) { ViewerFileRow(it.name, false, it.open) }
                    }
                }
            }
        }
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
private fun ViewerFileRow(name: String, folder: Boolean, open: () -> Unit) {
    TextButton(
        modifier = Modifier.fillMaxWidth(),
        onClick = open,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(if (folder) Icons.Rounded.Folder else Icons.Rounded.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ViewerLocation(path: String, onUp: (() -> Unit)?) {
    Row(Modifier.padding(start = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onUp != null) TextButton(onClick = onUp) { Text(stringResource(R.string.project_viewer_up)) }
        Text(path, Modifier.weight(1f).padding(6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium)
    }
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
