package com.zhousl.aether.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.view.View
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AdsClick
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.material3.Checkbox
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.zhousl.aether.R
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.URI
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

private const val WorkspaceWebPreviewProfile = "aether-project-readonly-browser"

private data class ProjectWebFailure(
    val reason: Int, val destination: String? = null, val recreateView: Boolean = false, val httpStatus: Int? = null,
)

internal fun projectWebHttpFailureReason(status: Int): Int = when (status) {
    401 -> R.string.workspace_web_sign_in
    403 -> R.string.workspace_web_access_denied
    404, 410 -> R.string.workspace_web_not_found
    429 -> R.string.workspace_web_rate_limit
    in 500..599 -> R.string.workspace_web_server_error
    else -> R.string.project_web_http_failed
}


private val ExplicitBrowserScheme = Regex("^([A-Za-z][A-Za-z0-9+.-]*):")
private val LooksLikeBareHostAndPort = Regex("^[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*:[0-9]+(?:[/?#]|$)")
private val ReservedBrowserSchemes = setOf(
    "http", "https", "file", "content", "intent", "javascript", "data", "about", "blob",
    "mailto", "tel", "sms", "ftp", "sftp", "ws", "wss", "view-source",
)
private val LocalNameSuffixes = listOf(".local", ".lan", ".home", ".internal", ".home.arpa")

internal fun projectWebBrowserUrl(raw: String): String? {
    val input = raw.trim()
    if (input.length !in 1..2_048 || input.startsWith("//") || input.any { it == '\\' || it.isISOControl() }) return null
    val scheme = ExplicitBrowserScheme.find(input)?.groupValues?.get(1)?.lowercase(Locale.ROOT)
    if (scheme != null && (scheme in ReservedBrowserSchemes || !LooksLikeBareHostAndPort.containsMatchIn(input))) {
        return verifiedProjectWebUrl(input)
    }
    val canonical = verifiedProjectWebUrl("https://$input") ?: return null
    return if (isLocalProjectWebAddress(canonical)) "http:" + canonical.removePrefix("https:") else canonical
}

internal fun isLocalProjectWebAddress(raw: String): Boolean {
    val checked = verifiedProjectWebUrl(raw) ?: return false
    val host = URI(checked).host.lowercase(Locale.ROOT).removeSuffix(".")
    if (host.startsWith("[")) {
        // URI has already validated a bracketed numeric IPv6 literal. Reject scoped
        // addresses here rather than consulting interface names or resolving DNS.
        if ('%' in host) return false
        val address = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
        val bytes = address.address
        return address.isLoopbackAddress || address.isLinkLocalAddress ||
            (bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc) ||
            (bytes.size == 4 && isLocalProjectWebIpv4(bytes.map { it.toInt() and 255 }))
    }
    val parts = host.split('.')
    if (parts.size == 4 && parts.all { part -> part.isNotEmpty() && part.all { it in '0'..'9' } }) {
        val bytes = parts.map { it.toIntOrNull() ?: return false }
        return bytes.all { it in 0..255 } && isLocalProjectWebIpv4(bytes)
    }
    return LocalNameSuffixes.any(host::endsWith) || ('.' !in host && host.any { it in 'a'..'z' })
}

private fun isLocalProjectWebIpv4(bytes: List<Int>): Boolean = when (bytes[0]) {
    10, 127 -> true
    172 -> bytes[1] in 16..31
    192 -> bytes[1] == 168
    169 -> bytes[1] == 254
    else -> false
}

internal fun projectWebHttpAlternative(raw: String): String? {
    val checked = verifiedProjectWebUrl(raw) ?: return null
    return if (checked.startsWith("https:", ignoreCase = true) && isLocalProjectWebAddress(checked)) {
        "http:" + checked.substringAfter(':')
    } else null
}

// WebView callbacks must never turn an unrelated scheme or relative URL into an HTTPS URL.
internal fun verifiedProjectWebUrl(raw: String): String? {
    if (raw.length !in 1..2_048 || raw.any { it == '\\' || it.isISOControl() }) return null
    val parsed = try {
        URI(raw)
    } catch (_: java.net.URISyntaxException) {
        return null
    }
    if (!parsed.scheme.equals("http", ignoreCase = true) && !parsed.scheme.equals("https", ignoreCase = true)) return null
    if (parsed.host.isNullOrBlank() || parsed.rawUserInfo != null || (parsed.port != -1 && parsed.port !in 1..65_535)) return null
    return parsed.toASCIIString()
}

@Composable
internal fun ProjectWebBrowser(
    initialUrl: String,
    onUrlChanged: (String) -> Unit,
    onAskPage: (String) -> Unit,
    onAddAnnotationDraft: (ProjectWebDraft) -> Unit,
    useProcessDataDirectory: Boolean = false,
    onOpenIsolatedActivity: ((String) -> Unit)? = null,
    useEmbeddedSurface: Boolean = false,
    onEmbeddedPick: ((ProjectWebPick) -> Unit)? = null,
    embeddedCommands: Flow<ProjectWebSurfaceCommand>? = null,
    onEmbeddedControls: ((Boolean, Boolean, Boolean) -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val supportsProcessDirectory = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
    val canOpenSecondary = !useProcessDataDirectory && supportsProcessDirectory && onOpenIsolatedActivity != null
    val isolatedWebSupported = remember(useProcessDataDirectory) {
        if (useProcessDataDirectory) {
            // The host Activity started in its dedicated process and applied the data suffix
            // before creating any WebView. Do not ask the legacy WebView for profile APIs here.
            supportsProcessDirectory
        } else runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        }.getOrDefault(false)
    }
    var address by rememberSaveable { mutableStateOf(initialUrl) }
    var current by rememberSaveable { mutableStateOf(verifiedProjectWebUrl(initialUrl)) }
    var requested by remember { mutableStateOf(current) }
    var version by remember { mutableIntStateOf(0) }
    var browser by remember { mutableStateOf<WebView?>(null) }
    var back by remember { mutableStateOf(false) }
    var forward by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<ProjectWebFailure?>(null) }
    var actionNotice by remember { mutableStateOf<Int?>(null) }
    var scriptEnabled by remember { mutableStateOf(true) }
    val sendControls by rememberUpdatedState(onEmbeddedControls)

    val scope = rememberCoroutineScope()
    var staticJob by remember { mutableStateOf<Job?>(null) }
    var staticHtml by remember { mutableStateOf<ProjectExternalStaticHtml?>(null) }
    var staticFailed by remember { mutableStateOf(false) }
    var staticLoading by remember { mutableStateOf(false) }
    var bridge by remember { mutableStateOf<ProjectWebElementBridge?>(null) }
    var pickerMode by remember { mutableStateOf(ProjectWebElementPickerMode.Unavailable) }
    val selectionSupported = pickerMode != ProjectWebElementPickerMode.Unavailable
    val providerSupportsPicker = remember(isolatedWebSupported) {
        isolatedWebSupported && runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD)
        }.getOrDefault(false)
    }
    var picking by remember { mutableStateOf(false) }
    var element by remember { mutableStateOf<ProjectExternalElement?>(null) }
    var editMode by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var screenshot by remember { mutableStateOf<String?>(null) }
    var screenshotIncluded by remember { mutableStateOf(true) }
    var notes by remember { mutableStateOf(emptyList<ExternalWebNote>()) }
    var failedPick by remember { mutableStateOf(false) }
    var pickCounter by remember { mutableIntStateOf(0) }
    var review by remember { mutableStateOf(false) }
    val labels = listOf(
        stringResource(R.string.project_web_annotations_ask),
        stringResource(R.string.project_web_annotations_change),
        stringResource(R.string.project_web_annotations_heading),
    )
    DisposableEffect(context) {
        onDispose {
            screenshot?.let { webSelectionFile(context, it)?.delete() }
            notes.forEach { item -> item.screenshot?.let { webSelectionFile(context, it)?.delete() } }
        }
    }
    val activeNotes = current?.let { page -> notes.filter { it.url == page } }.orEmpty()

    fun discardSelectionImage() {
        screenshot?.let { webSelectionFile(context, it)?.delete() }
        screenshot = null
    }

    fun clearPick() {
        discardSelectionImage()
        picking = false
        element = null
        failedPick = false
        pickCounter++
    }

    fun togglePicker() {
        if (current == null) return
        focus.clearFocus()
        if (picking) clearPick() else { picking = true; failedPick = false; element = null }
    }

    fun selectAt(x: Float, y: Float) {
        val handle = bridge ?: return
        val url = current ?: return
        val serial = ++pickCounter
        handle.select(x, y) { result ->
            if (serial != pickCounter || current != url || bridge !== handle || !picking || loading) return@select
            if (result == null) { failedPick = true; return@select }
            failedPick = false
            val view = browser
            val region = webSelectionRegion(view, result, x, y)
            if (onEmbeddedPick != null) {
                onEmbeddedPick(ProjectWebPick(url, result, region))
                return@select
            }
            requestWebWindowSelection(view, region) { image ->
                scope.launch {
                    val name = try { image?.let { persistWebSelection(context, it) } } finally { image?.recycle() }
                    if (serial != pickCounter || current != url || bridge !== handle || !picking || loading) {
                        name?.let { webSelectionFile(context, it)?.delete() }
                        return@launch
                    }
                    discardSelectionImage()
                    screenshot = name
                    screenshotIncluded = true
                    element = result
                    note = ""
                    editMode = false
                }
            }
        }
    }

    fun saveNote() {
        val selected = element ?: return
        val url = current ?: return
        val body = note.trim().take(600)
        if (body.isEmpty() || activeNotes.size >= 8) return
        val image = screenshot.takeIf { screenshotIncluded }
        if (image == null) discardSelectionImage() else screenshot = null
        val updated = notes + ExternalWebNote(url, selected.tag, selected.selector, editMode, body, image)
        updated.dropLast(24).forEach { it.screenshot?.let { file -> webSelectionFile(context, file)?.delete() } }
        notes = updated.takeLast(24)
        element = null
    }

    fun sendNotes() {
        val url = current ?: return
        if (activeNotes.isEmpty()) return
        val draft = buildExternalWebDraft(url, activeNotes, labels[0], labels[1], labels[2])
        notes = notes.filterNot { it.url == url }
        clearPick()
        if (draft.isNotBlank()) onAddAnnotationDraft(ProjectWebDraft(draft, activeNotes.mapNotNull { it.screenshot }))
    }

    fun clearStaticPreview() {
        staticJob?.cancel()
        staticJob = null
        staticHtml = null
        staticFailed = false
        staticLoading = false
    }

    // A remotely hosted ComposeView has no Activity dispatcher; its parent handles back instead.
    if (!useEmbeddedSurface) {
        androidx.activity.compose.BackHandler(
            enabled = review || picking || element != null || staticHtml != null || staticLoading || editing || back,
        ) {
            when {
                review -> review = false
                picking || element != null -> clearPick()
                staticHtml != null || staticLoading -> clearStaticPreview()
                editing -> { focus.clearFocus(force = true); invalid = false; address = current.orEmpty() }
                else -> browser?.goBack()
            }
        }
    }

    fun openStaticPreview() {
        val url = current ?: return
        if (staticLoading) return
        staticFailed = false
        staticLoading = true
        staticJob = scope.launch {
            try {
                val snapshot = loadProjectExternalStaticHtml(url)
                if (current == url) {
                    requested = url
                    staticHtml = snapshot
                    clearPick()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (current == url) staticFailed = true
            } finally {
                if (current == url) staticLoading = false
            }
        }
    }

    fun openIsolated(url: String) {
        val launch = onOpenIsolatedActivity ?: return
        if (!canOpenSecondary) return
        try {
            launch(url)
        } catch (_: RuntimeException) {
            actionNotice = R.string.project_web_start_failed
        }
    }

    fun navigateTo(url: String, allowSecondaryLaunch: Boolean = false) {
        focus.clearFocus()
        clearPick()
        clearStaticPreview()
        failure = null
        actionNotice = null
        invalid = false
        requested = url
        current = url
        address = url
        onUrlChanged(url)
        version++
        if (allowSecondaryLaunch && !isolatedWebSupported && canOpenSecondary) openIsolated(url)
    }

    fun openAddress() {
        val url = projectWebBrowserUrl(address)
        invalid = url == null
        if (url != null) navigateTo(url, allowSecondaryLaunch = true)
    }

    fun reloadPage() {
        val retry = failure
        val url = retry?.destination ?: current ?: return
        if (retry != null || browser == null) {
            navigateTo(url)
        } else {
            clearPick()
            bridge?.pageStarted()
            clearStaticPreview()
            actionNotice = null
            browser?.reload()
        }
    }

    fun openExternally(url: String) {
        if (!openProjectWebSystemBrowser(context, url, useEmbeddedSurface)) {
            actionNotice = R.string.project_web_browser_unavailable
        }
    }

    fun changeSiteScripts(enabled: Boolean) {
        val view = browser ?: return
        if (scriptEnabled == enabled) return
        clearPick()
        bridge?.pageStarted()
        view.settings.javaScriptEnabled = enabled
        scriptEnabled = enabled
        reloadPage()
    }

    LaunchedEffect(back, forward, scriptEnabled, sendControls) {
        sendControls?.invoke(back, forward, scriptEnabled)
    }

    LaunchedEffect(embeddedCommands) {
        if (embeddedCommands == null) return@LaunchedEffect
        embeddedCommands.collect { command ->
            when (command.id) {
                ProjectWebSurfaceProtocol.BACK_ACTION -> browser?.takeIf { it.canGoBack() }?.goBack()
                ProjectWebSurfaceProtocol.FORWARD_ACTION -> browser?.takeIf { it.canGoForward() }?.goForward()
                ProjectWebSurfaceProtocol.RELOAD_ACTION -> reloadPage()
                ProjectWebSurfaceProtocol.PICK_ACTION -> togglePicker()
                ProjectWebSurfaceProtocol.STATIC_ACTION -> openStaticPreview()
                ProjectWebSurfaceProtocol.SYSTEM_ACTION -> current?.let(::openExternally)
                ProjectWebSurfaceProtocol.ENABLE_SCRIPT_ACTION -> changeSiteScripts(true)
                ProjectWebSurfaceProtocol.DISABLE_SCRIPT_ACTION -> changeSiteScripts(false)
            }
        }
    }

    LaunchedEffect(initialUrl) {
        // The separate Activity can return its final address through the owning tab. A result
        // reconciles the primary sidebar display without triggering another Activity launch.
        if (!isolatedWebSupported && canOpenSecondary) {
            val incoming = verifiedProjectWebUrl(initialUrl)
            if (incoming != null && incoming != current) {
                clearPick()
                clearStaticPreview()
                current = incoming
                requested = incoming
                address = incoming
                invalid = false
                failure = null
                actionNotice = null
            }
        }
    }

    val browserLifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(browser, browserLifecycle) {
        val activeView = browser
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (activeView == null || activeView !== browser) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    activeView.onResume()
                    // Schedule a fresh frame without navigating, replaying a POST, or losing history.
                    activeView.postInvalidateOnAnimation()
                }
                Lifecycle.Event.ON_PAUSE -> activeView.onPause()
                else -> Unit
            }
        }
        if (activeView != null) {
            if (!browserLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) activeView.onPause()
            browserLifecycle.addObserver(lifecycleObserver)
        }
        onDispose { browserLifecycle.removeObserver(lifecycleObserver) }
    }

    fun releaseBrowser(view: WebView) {
        if (browser === view) {
            // Clear references before destruction; pending Compose/lifecycle callbacks ignore old views.
            browser = null
            val oldBridge = bridge
            bridge = null
            pickerMode = ProjectWebElementPickerMode.Unavailable
            back = false
            forward = false
            loading = false
            clearPick()
            oldBridge?.close()
        }
        (view.parent as? FrameLayout)?.removeView(view)
        view.destroy()
    }

    LaunchedEffect(browser, version) {
        val view = browser ?: return@LaunchedEffect
        requested?.let(view::loadUrl)
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
        if (!useEmbeddedSurface) BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrow = maxWidth < 600.dp
            if (narrow) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    ProjectWebNav(back, forward, current != null && isolatedWebSupported, { browser?.goBack() },
                        { browser?.goForward() }, ::reloadPage)
                    ProjectWebAddress(address, invalid, { address = it.take(2_049); invalid = false }, { editing = it }, ::openAddress,
                        Modifier.weight(1f))
                    ProjectWebMore(current, more, { more = it }, { current?.let(onAskPage) },
                        { current?.let(::openExternally) }, ::openStaticPreview, useEmbeddedSurface,
                        scriptEnabled = if (isolatedWebSupported) scriptEnabled else null,
                        onToggleScripts = { changeSiteScripts(!scriptEnabled) },
                        onSeparateWindow = if (canOpenSecondary) { { current?.let(::openIsolated) } } else null,
                        onPick = if (isolatedWebSupported) ::togglePicker else null,
                        picking = picking)
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProjectWebNav(back, forward, current != null && isolatedWebSupported, { browser?.goBack() },
                        { browser?.goForward() }, ::reloadPage)
                    if (isolatedWebSupported) ProjectWebAsk(current, picking, ::togglePicker)
                    ProjectWebAddress(address, invalid, { address = it.take(2_049); invalid = false }, { editing = it }, ::openAddress,
                        Modifier.weight(1f))
                    ProjectWebMore(current, more, { more = it }, { current?.let(onAskPage) },
                        { current?.let(::openExternally) }, ::openStaticPreview, useEmbeddedSurface,
                            scriptEnabled = if (isolatedWebSupported) scriptEnabled else null,
                            onToggleScripts = { changeSiteScripts(!scriptEnabled) },
                            onSeparateWindow = if (canOpenSecondary) { { current?.let(::openIsolated) } } else null)
                }
            }
        }
        if (invalid) ProjectWebMessage(R.string.project_web_bad_address)
        actionNotice?.let { ProjectWebMessage(it) }
        if (picking && failure == null) {
            val label = when {
                loading -> R.string.project_web_annotations_loading
                !selectionSupported && !providerSupportsPicker && !scriptEnabled -> R.string.workspace_web_picker_enable_js
                !selectionSupported && !providerSupportsPicker -> R.string.workspace_web_picker_provider
                !selectionSupported -> R.string.workspace_web_picker_page
                failedPick -> R.string.project_web_annotations_no_target
                pickerMode == ProjectWebElementPickerMode.Compatible -> R.string.workspace_web_picker_compatible
                else -> R.string.project_web_annotations_select
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(label), Modifier.weight(1f).padding(vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = ::clearPick) { Text(stringResource(R.string.project_web_annotations_exit)) }
            }
            if (!selectionSupported && !loading) Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextButton(onClick = ::openStaticPreview, enabled = !staticLoading) {
                    Text(stringResource(R.string.project_web_annotations_static_open))
                }
                TextButton(onClick = { current?.let(onAskPage) }) { Text(stringResource(R.string.project_web_ask)) }
            }
        }
        if (staticLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (staticFailed) ProjectWebMessage(R.string.project_web_annotations_static_failed)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        val snapshot = staticHtml
        if (snapshot != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.project_web_annotations_static_open), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = ::clearStaticPreview) { Text(stringResource(R.string.project_web_annotations_static_exit)) }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                ProjectHtmlAnnotations(snapshot.source, snapshot.label, useEmbeddedSurface) { draft ->
                    clearStaticPreview()
                    onAddAnnotationDraft(ProjectWebDraft(draft))
                }
            }
        } else {
            val target = current
            when {
                target == null -> ProjectWebMessage(R.string.project_web_empty)
                !isolatedWebSupported || failure?.recreateView == true -> {
                    val shownFailure = failure
                    val failedUrl = shownFailure?.destination ?: target
                    ProjectWebFailureCard(
                        reason = shownFailure?.reason ?: if (canOpenSecondary) {
                            R.string.project_web_isolation_secondary
                        } else R.string.project_web_isolation,
                        httpStatus = shownFailure?.httpStatus,
                        onRetry = if (isolatedWebSupported && shownFailure != null) ::reloadPage else null,
                        onExternal = { openExternally(failedUrl) },
                        onSecondary = if (canOpenSecondary) { { openIsolated(failedUrl) } } else null,
                    )
                }
                else -> {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { viewContext ->
                                ProjectWebPickerHost(viewContext).apply {
                                    var created: WebView? = null
                                    try {
                                        val view = WebView(viewContext)
                                        created = view
                                        configureProjectWebView(view, useProcessDataDirectory, scriptEnabled,
                                            onHistory = { visited, url ->
                                            if (browser === visited) {
                                                back = visited.canGoBack()
                                                forward = visited.canGoForward()
                                                val validated = url?.let(::verifiedProjectWebUrl)
                                                if (validated != null) {
                                                    if (current != validated) {
                                                        current = validated
                                                        onUrlChanged(validated)
                                                    }
                                                    if (!editing) address = validated
                                                }
                                            }
                                        }, onLoading = { view, active ->
                                            if (view === browser) {
                                                loading = active
                                                if (active) {
                                                    failure = null
                                                    actionNotice = null
                                                    bridge?.pageStarted()
                                                    pickerMode = ProjectWebElementPickerMode.Unavailable
                                                    clearPick()
                                                }
                                            }
                                        }, onCommit = { view, url ->
                                            if (view === browser && failure == null) bridge?.pageCommitted(url)
                                        }, onError = { view, browserFailure ->
                                            if (view === browser) {
                                                if (failure?.reason != R.string.project_web_tls_failed ||
                                                    browserFailure.recreateView || browserFailure.reason == R.string.project_web_tls_failed
                                                ) failure = browserFailure
                                                loading = false
                                                pickerMode = ProjectWebElementPickerMode.Unavailable
                                                clearPick()
                                            }
                                        }, onRendererLost = ::releaseBrowser)
                                        val selector = ProjectWebElementBridge(view) { mode ->
                                            if (browser === view) pickerMode = mode
                                        }
                                        bridge = selector
                                        addView(view, FrameLayout.LayoutParams(-1, -1))
                                        browser = view
                                    } catch (_: RuntimeException) {
                                        bridge?.close()
                                        bridge = null
                                        created?.let(::releaseBrowser)
                                        failure = ProjectWebFailure(R.string.project_web_start_failed, recreateView = true)
                                        loading = false
                                    }
                                }
                            },
                            onRelease = { frame ->
                                (frame.getChildAt(0) as? WebView)?.let(::releaseBrowser)
                            },
                            update = { frame ->
                                // Preserve WebView history, but never expose its generated error page.
                                frame.visibility = if (failure == null) View.VISIBLE else View.INVISIBLE
                                frame.pickTap = if (picking && selectionSupported && !loading && failure == null) ::selectAt else null
                            },
                        )
                        failure?.let { failed ->
                            val failedUrl = failed.destination ?: target
                            val alternative = if (failed.reason == R.string.project_web_tls_failed) {
                                projectWebHttpAlternative(failedUrl)
                            } else null
                            ProjectWebFailureCard(
                                reason = failed.reason,
                                httpStatus = failed.httpStatus,
                                onRetry = ::reloadPage,
                                onExternal = { openExternally(failedUrl) },
                                onHttp = alternative?.let { fallback -> { navigateTo(fallback) } },
                            )
                        }
                        if (picking && selectionSupported && !loading && failure == null) {
                            val marker = element
                            Canvas(Modifier.fillMaxSize()) {
                                if (marker != null) {
                                    val start = Offset(marker.left * size.width, marker.top * size.height)
                                    val region = Size(marker.width * size.width, marker.height * size.height)
                                    drawRect(Color(0x253F81EC), start, region)
                                    drawRect(Color(0xFF397DEC), start, region, style = Stroke(2.dp.toPx()))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (activeNotes.isNotEmpty()) Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { review = true }) { Text(stringResource(R.string.project_web_annotations_count, activeNotes.size)) }
            Button(onClick = ::sendNotes, enabled = element == null && !loading) {
                Text(stringResource(R.string.project_web_annotations_to_draft))
            }
        }

    }
    element?.let { selected ->
        val title = stringResource(R.string.project_web_annotations_heading)
        val close = { element = null; discardSelectionImage() }
        val editor: @Composable () -> Unit = {
            ProjectWebAnnotationEditor(
                selected, labels, editMode, { editMode = it }, note, { note = it.take(600) }, activeNotes.size >= 8,
                screenshot, screenshotIncluded, { screenshotIncluded = it },
            )
        }
        val save: @Composable () -> Unit = {
            TextButton(onClick = ::saveNote, enabled = note.isNotBlank() && activeNotes.size < 8) {
                Text(stringResource(R.string.project_web_annotations_save))
            }
        }
        val cancel: @Composable () -> Unit = {
            TextButton(onClick = close) { Text(stringResource(android.R.string.cancel)) }
        }
        if (useEmbeddedSurface) ProjectWebInlinePanel(title, close, actions = { cancel(); save() }, body = editor)
        else AlertDialog(
            onDismissRequest = close,
            title = { Text(title) },
            text = editor,
            confirmButton = save,
            dismissButton = cancel,
        )
    }
    if (review) {
        val title = stringResource(R.string.project_web_annotations_count, activeNotes.size)
        val close = { review = false }
        val items: @Composable () -> Unit = {
            val base = Modifier.fillMaxWidth()
            Column(if (useEmbeddedSurface) base else base.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                activeNotes.forEach { item ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("<${item.tag}> · ${item.comment.take(85)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            item.screenshot?.let { webSelectionFile(context, it)?.delete() }
                            val index = notes.indexOf(item)
                            notes = notes.filterIndexed { position, _ -> position != index }
                            if (activeNotes.size == 1) review = false
                        }) { Text(stringResource(R.string.project_web_annotations_remove)) }
                    }
                }
            }
        }
        val confirm: @Composable () -> Unit = {
            TextButton(onClick = close) { Text(stringResource(android.R.string.ok)) }
        }
        if (useEmbeddedSurface) ProjectWebInlinePanel(title, close, actions = confirm, body = items)
        else AlertDialog(onDismissRequest = close, title = { Text(title) }, text = items, confirmButton = confirm)
    }
    }

}

/** A windowless Compose panel; unlike Dialog/Popup this never asks WindowManager for a window token. */
@Composable
internal fun ProjectWebInlinePanel(
    title: String,
    onDismiss: () -> Unit,
    actions: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.30f))
                .clickable(onClickLabel = stringResource(android.R.string.cancel), onClick = onDismiss),
        )
        Surface(
            Modifier.align(Alignment.Center).padding(12.dp).widthIn(max = 440.dp).fillMaxWidth()
                .heightIn(max = (maxHeight - 24.dp).coerceAtLeast(0.dp))
                .semantics { paneTitle = title },
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(title, Modifier.semantics { heading() }.padding(vertical = 7.dp),
                    style = MaterialTheme.typography.titleMedium)
                Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                ) { body() }
                Row(
                    Modifier.fillMaxWidth().padding(top = 5.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) { actions() }
            }
        }
    }
}

@Composable
private fun ProjectWebInlineAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(enabled = enabled, onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(label, Modifier.fillMaxWidth())
    }
}

@Composable
internal fun ProjectWebAnnotationEditor(
    selected: ProjectExternalElement,
    labels: List<String>,
    editMode: Boolean,
    onEditMode: (Boolean) -> Unit,
    note: String,
    onNote: (String) -> Unit,
    atLimit: Boolean,
    screenshot: String? = null,
    includeScreenshot: Boolean = true,
    onIncludeScreenshot: (Boolean) -> Unit = {},
) {
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val editorView = androidx.compose.ui.platform.LocalView.current
    val context = LocalContext.current
    LaunchedEffect(selected, atLimit) {
        if (!atLimit) {
            withFrameNanos { }
            requester.requestFocus()
            withFrameNanos { }
            for (attempt in 0 until 12) {
                if (editorView.hasWindowFocus()) break
                kotlinx.coroutines.delay(24)
            }
            keyboard?.show()
        }
    }
    val preview by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, screenshot) {
        value = screenshot?.let { readWebSelection(context, it) }
    }
    Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("<${selected.tag}> · ${selected.selector}", style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace)
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            FilterChip(selected = !editMode, onClick = { onEditMode(false) }, label = { Text(labels[0]) })
            FilterChip(selected = editMode, onClick = { onEditMode(true) }, label = { Text(labels[1]) })
        }
        OutlinedTextField(value = note, onValueChange = onNote, modifier = Modifier.fillMaxWidth().focusRequester(requester),
            enabled = !atLimit,
            label = { Text(stringResource(if (editMode) R.string.project_web_annotations_change_hint else R.string.project_web_annotations_ask_hint)) },
            minLines = 2, maxLines = 4)
        if (atLimit) Text(stringResource(R.string.project_web_annotations_limit))
        val image = preview
        if (image != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = includeScreenshot, onCheckedChange = onIncludeScreenshot)
                Text(stringResource(R.string.project_web_include_screenshot), style = MaterialTheme.typography.bodySmall)
            }
            if (includeScreenshot) Image(image.asImageBitmap(),
                stringResource(R.string.project_web_include_screenshot),
                Modifier.fillMaxWidth().heightIn(max = 112.dp))
        } else if (screenshot == null) Text(stringResource(R.string.project_web_screenshot_unavailable), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ProjectWebAddress(
    address: String,
    invalid: Boolean,
    onAddress: (String) -> Unit,
    onEditing: (Boolean) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface)
    Surface(
        modifier = modifier, shape = RoundedCornerShape(16.dp),
        color = if (invalid) colors.errorContainer else colors.surfaceVariant.copy(alpha = 0.42f),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 13.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val hint = stringResource(R.string.project_web_address)
            BasicTextField(
                value = address, onValueChange = onAddress, singleLine = true, textStyle = textStyle,
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier.weight(1f).onFocusChanged { onEditing(it.isFocused) }
                    .semantics { contentDescription = hint },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onOpen() }),
                decorationBox = { inner ->
                    Box {
                        if (address.isEmpty()) Text(hint, maxLines = 1, style = textStyle, color = colors.onSurfaceVariant)
                        inner()
                    }
                },
            )
            IconButton(enabled = address.isNotBlank(), onClick = onOpen, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.project_web_go), Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun ProjectWebNav(
    back: Boolean, forward: Boolean, reload: Boolean,
    onBack: () -> Unit, onForward: () -> Unit, onReload: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(enabled = back, onClick = onBack, modifier = Modifier.size(40.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.project_web_back), Modifier.size(20.dp))
        }
        IconButton(enabled = forward, onClick = onForward, modifier = Modifier.size(40.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.project_web_forward), Modifier.size(20.dp))
        }
        IconButton(enabled = reload, onClick = onReload, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Rounded.Refresh, stringResource(R.string.project_web_reload), Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProjectWebFailureCard(
    reason: Int,
    onRetry: (() -> Unit)?,
    onExternal: () -> Unit,
    onHttp: (() -> Unit)? = null,
    onSecondary: (() -> Unit)? = null,
    httpStatus: Int? = null,
) {
    Surface(
        Modifier.fillMaxWidth().padding(16.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.LinkOff, null, Modifier.size(19.dp))
                Text(stringResource(R.string.project_web_error_heading), style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() })
            }
            Text(stringResource(reason), style = MaterialTheme.typography.bodyMedium)
            if (httpStatus != null) Text(stringResource(R.string.workspace_web_http_status, httpStatus),
                style = MaterialTheme.typography.labelSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (onRetry != null) Button(onClick = onRetry) { Text(stringResource(R.string.project_web_retry)) }
                if (onSecondary != null) Button(onClick = onSecondary) { Text(stringResource(R.string.project_web_open_in_app)) }
                TextButton(onClick = onExternal) { Text(stringResource(R.string.project_web_open_external)) }
                if (onHttp != null) TextButton(onClick = onHttp) { Text(stringResource(R.string.project_web_use_http)) }
            }
        }
    }
}

@Composable
private fun ProjectWebMore(
    url: String?,
    expanded: Boolean,
    setExpanded: (Boolean) -> Unit,
    onAsk: () -> Unit,
    onExternal: () -> Unit,
    onStatic: () -> Unit,
    useEmbeddedSurface: Boolean,
    scriptEnabled: Boolean?,
    onToggleScripts: () -> Unit,
    onSeparateWindow: (() -> Unit)?,
    onPick: (() -> Unit)? = null,
    picking: Boolean = false,
) {
    Box {
        IconButton(onClick = { setExpanded(!expanded) }, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Rounded.MoreVert, stringResource(R.string.project_web_more))
        }
        if (!useEmbeddedSurface) DropdownMenu(expanded = expanded, onDismissRequest = { setExpanded(false) }) {
            if (scriptEnabled != null) DropdownMenuItem(
                text = { Text(stringResource(if (scriptEnabled) R.string.project_web_scripts_disable else R.string.project_web_scripts_enable)) },
                enabled = url != null,
                onClick = { setExpanded(false); onToggleScripts() },
            )
            if (onPick != null) DropdownMenuItem(
                text = { Text(stringResource(if (picking) R.string.project_web_annotations_exit else R.string.project_web_annotations_select)) },
                enabled = url != null,
                onClick = { setExpanded(false); onPick() },
            )
            DropdownMenuItem(text = { Text(stringResource(R.string.project_web_annotations_static_open)) }, enabled = url != null,
                onClick = { setExpanded(false); onStatic() })
            if (onSeparateWindow != null) DropdownMenuItem(
                text = { Text(stringResource(R.string.project_web_open_separate_window)) },
                enabled = url != null,
                onClick = { setExpanded(false); onSeparateWindow() },
            )
            DropdownMenuItem(text = { Text(stringResource(R.string.project_web_open_external)) }, enabled = url != null,
                onClick = { setExpanded(false); onExternal() })
            DropdownMenuItem(text = { Text(stringResource(R.string.project_web_ask)) }, enabled = url != null,
                onClick = { setExpanded(false); onAsk() })
            Text(stringResource(R.string.workspace_web_cookie_limits),
                Modifier.widthIn(max = 248.dp).padding(horizontal = 12.dp, vertical = 7.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ProjectWebAsk(url: String?, active: Boolean, onAsk: () -> Unit) {
    Surface(shape = CircleShape, color = if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent) {
        IconButton(enabled = url != null, onClick = onAsk, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Rounded.AdsClick, stringResource(
                if (active) R.string.project_web_annotations_exit else R.string.project_web_annotations_select,
            ))
        }
    }
}

@Composable
private fun ProjectWebMessage(label: Int) {
    Text(stringResource(label), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
}

private fun openProjectWebSystemBrowser(context: Context, raw: String, useEmbeddedSurface: Boolean): Boolean {
    val url = verifiedProjectWebUrl(raw) ?: return false
    return try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        if (useEmbeddedSurface) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: android.content.ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

private fun configureProjectWebView(
    view: WebView,
    useProcessDataDirectory: Boolean,
    enablePageJavaScript: Boolean,
    onHistory: (WebView, String?) -> Unit,
    onLoading: (WebView, Boolean) -> Unit,
    onCommit: (WebView, String?) -> Unit,
    onError: (WebView, ProjectWebFailure) -> Unit,
    onRendererLost: (WebView) -> Unit,
) {
    if (useProcessDataDirectory) {
        // This is the default cookie jar *within the dedicated data directory/process only*.
        CookieManager.getInstance().apply {
            setAcceptCookie(false)
            setAcceptThirdPartyCookies(view, false)
        }
    } else {
        WebViewCompat.setProfile(view, WorkspaceWebPreviewProfile)
        WebViewCompat.getProfile(view).cookieManager.setAcceptCookie(false)
    }
    view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    @Suppress("DEPRECATION")
    view.settings.apply {
        javaScriptEnabled = enablePageJavaScript
        allowFileAccess = false
        allowContentAccess = false
        domStorageEnabled = true
        setGeolocationEnabled(false)
        mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        setSupportMultipleWindows(false)
        javaScriptCanOpenWindowsAutomatically = false
    }
    view.webViewClient = object : WebViewClient() {
        private var mainDestination: String? = null

        private fun matchesMain(requestUrl: String?): Boolean {
            val destination = requestUrl?.let(::verifiedProjectWebUrl)?.substringBefore('#') ?: return false
            val expected = mainDestination ?: view.url?.let(::verifiedProjectWebUrl) ?: return true
            return expected.substringBefore('#') == destination
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val requested = verifiedProjectWebUrl(request.url.toString())
            if (requested == null) return true
            if (request.isForMainFrame) mainDestination = requested
            return false
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            // Modern sites use POST/OPTIONS for sign-in bootstrap, API queries and CORS.
            // Leave ordinary HTTP(S) to Chromium; filesystem/intent schemes stay blocked.
            if (verifiedProjectWebUrl(request.url.toString()) != null) return null
            return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(byteArrayOf()))
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            // Some providers issue a start callback for their own synthetic error page.
            // It is not a new user navigation and must not clear the failure card.
            val started = url?.let(::verifiedProjectWebUrl) ?: return
            mainDestination = started
            onLoading(view, true)
        }
        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            onHistory(view, url)
        }
        override fun onPageCommitVisible(view: WebView, url: String?) {
            onCommit(view, url)
        }
        override fun onPageFinished(view: WebView, url: String?) {
            onCommit(view, url)
            onHistory(view, url)
            onLoading(view, false)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            val destination = verifiedProjectWebUrl(request.url.toString())
            if (!request.isForMainFrame || !matchesMain(destination)) return
            val reason = if (error.errorCode == ERROR_FAILED_SSL_HANDSHAKE ||
                error.description.contains("ERR_SSL_", ignoreCase = true) ||
                error.description.contains("ERR_CERT_", ignoreCase = true) ||
                error.description.contains("ERR_TLS_", ignoreCase = true)
            ) R.string.project_web_tls_failed else when (error.errorCode) {
                ERROR_HOST_LOOKUP -> R.string.workspace_web_dns
                ERROR_TIMEOUT -> R.string.workspace_web_timeout
                ERROR_CONNECT, ERROR_IO -> R.string.workspace_web_connection
                else -> R.string.project_web_load_failed
            }
            onError(view, ProjectWebFailure(reason, destination))
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            val destination = verifiedProjectWebUrl(request.url.toString())
            if (request.isForMainFrame && response.statusCode >= 400 && matchesMain(destination)) {
                onError(view, ProjectWebFailure(
                    projectWebHttpFailureReason(response.statusCode), destination, httpStatus = response.statusCode,
                ))
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            // Always fail closed, including errors on subresources. Do not replace a sound
            // page when an image/frame, rather than the main page, has a bad certificate.
            handler.cancel()
            val destination = error.url?.let(::verifiedProjectWebUrl)
            if (matchesMain(destination)) onError(view, ProjectWebFailure(R.string.project_web_tls_failed, destination))
        }

        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String) {
            handler.cancel()
            if (mainDestination?.let { URI(it).host.equals(host, ignoreCase = true) } == true) {
                onError(view, ProjectWebFailure(R.string.workspace_web_sign_in, mainDestination, httpStatus = 401))
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            onError(view, ProjectWebFailure(R.string.project_web_renderer_closed, recreateView = true))
            // Android requires removing and destroying this exact WebView before reporting handled.
            // A replacement is created only via the visible retry or a new explicit navigation.
            onRendererLost(view)
            return true
        }
    }
}

internal data class ExternalWebNote(val url: String, val tag: String, val selector: String, val edit: Boolean, val comment: String, val screenshot: String? = null)

internal fun buildExternalWebDraft(url: String, notes: List<ExternalWebNote>, ask: String, change: String, heading: String): String {
    val checked = verifiedProjectWebUrl(url) ?: return ""
    val uri = URI(checked)
    // Do not paste search strings, token-bearing query parameters or fragments into chat.
    val sharingUrl = URI(uri.scheme, null, uri.host, uri.port, uri.path, null, null).toASCIIString()
    val pageNotes = notes.filter { it.url == url }.take(8)
    if (pageNotes.isEmpty()) return ""
    return buildString {
        appendLine("$heading · $sharingUrl")
        pageNotes.forEachIndexed { i, entry ->
            appendLine("${i + 1}. ${if (entry.edit) change else ask} · <${entry.tag}> · ${entry.selector}")
            entry.comment.take(600).lineSequence().forEach { appendLine("   $it") }
        }
    }.trimEnd()
}
