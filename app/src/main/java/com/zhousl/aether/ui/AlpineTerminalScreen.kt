package com.zhousl.aether.ui

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.terminal.TerminalColors
import com.termux.terminal.TextStyle
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import com.zhousl.aether.R
import com.zhousl.aether.runtime.AlpineTerminalLaunchSpec
import com.zhousl.aether.termux.TermuxInlineFailure
import com.zhousl.aether.termux.TermuxInlineTerminalException
import com.zhousl.aether.ui.theme.AetherBackground
import com.zhousl.aether.ui.theme.AetherOnSurface
import com.zhousl.aether.ui.theme.AetherOnSurfaceVariant
import com.zhousl.aether.ui.theme.AetherSurface
import com.zhousl.aether.ui.theme.AetherSurfaceHigh
import com.zhousl.aether.ui.theme.AetherSurfaceHigher
import java.io.File
import kotlin.math.roundToInt

/** Owns the PTY without retaining the AndroidView or its Activity between tab presentations. */
internal class AlpineTerminalTabSession {
    var session by mutableStateOf<TerminalSession?>(null)
        private set
    var startedIn by mutableStateOf("")
        private set
    var title by mutableStateOf("Alpine")
        private set
    var finished by mutableStateOf(false)
        private set
    private var attachedView: TerminalView? = null
    private var generationCounter: Int = 0

    fun open(context: Context, spec: AlpineTerminalLaunchSpec) {
        if (session != null) return
        val generation = ++generationCounter
        val client = AetherTerminalSessionClient(
            context = context.applicationContext,
            invalidateTerminal = { if (generation == generationCounter) attachedView?.onScreenUpdated() },
            updateTitle = { if (generation == generationCounter) title = it.ifBlank { "Alpine" } },
            notifyFinished = { if (generation == generationCounter) finished = true },
        )
        startedIn = spec.guestWorkingDirectory
        session = spec.remoteTerminal?.let { TerminalSession(it, 2_000, client) }
            ?: TerminalSession(spec.executable, spec.workingDirectory, spec.arguments, spec.environment, 2_000, client)
    }

    fun attach(view: TerminalView, terminal: TerminalSession) {
        attachedView = view
        view.attachSession(terminal)
    }

    fun detach(view: TerminalView) {
        if (attachedView === view) attachedView = null
    }

    fun close() {
        generationCounter++
        val terminal = session
        attachedView = null
        session = null
        startedIn = ""
        title = "Alpine"
        finished = false
        // The terminal backend closes remote transports and never signals an unstarted local PTY.
        terminal?.finishIfRunning()
    }
}

/** Kept by AetherViewModel; leaving the workspace, or switching its active tab, does not close it. */
internal class WorkspaceTerminalSessions(private val maxTabs: Int = 12) {
    private val sessions = mutableMapOf<Pair<String, Int>, AlpineTerminalTabSession>()
    var releaseRevision by mutableIntStateOf(0)
        private set

    fun forTab(scope: String, tabId: Int): AlpineTerminalTabSession? {
        val key = scope to tabId
        sessions[key]?.let { return it }
        if (sessions.size >= maxTabs) return null
        return AlpineTerminalTabSession().also { sessions[key] = it }
    }

    fun closeTab(scope: String, tabId: Int) {
        sessions.remove(scope to tabId)?.let {
            it.close()
            releaseRevision++
        }
    }

    fun closeScope(scope: String) {
        val removed = sessions.keys.filter { it.first == scope }
        removed.forEach { key -> sessions.remove(key)?.close() }
        if (removed.isNotEmpty()) releaseRevision++
    }

    fun closeAll() {
        if (sessions.isEmpty()) return
        sessions.values.forEach(AlpineTerminalTabSession::close)
        sessions.clear()
        releaseRevision++
    }
}

internal fun workspaceTerminalRoot(boundRoot: String?, pickedRoot: String?, workspaceRoot: String): String =
    if (boundRoot != null) {
        require(boundRoot != workspaceRoot && (pickedRoot == null || pickedRoot == boundRoot)) {
            "The project terminal folder must match the chat's project."
        }
        boundRoot
    } else pickedRoot ?: workspaceRoot

@Composable
fun AlpineTerminalScreen(
    createLaunchSpec: suspend () -> Result<AlpineTerminalLaunchSpec>,
    onBack: () -> Unit,
) {
    val terminal = remember { AlpineTerminalTabSession() }
    DisposableEffect(terminal) { onDispose { terminal.close() } }
    AlpineTerminalBody(terminal, createLaunchSpec, onBack, workspace = false)
}

@Composable
internal fun WorkspaceAlpineTerminalScreen(
    terminal: AlpineTerminalTabSession,
    createLaunchSpec: suspend () -> Result<AlpineTerminalLaunchSpec>,
    onClose: () -> Unit,
    runtimeLabel: String = "Alpine",
    tabTitle: String = "",
    runtimeKey: String = "",
    onOpenTermux: (() -> Unit)? = null,
    onOpenRuntimeSettings: (() -> Unit)? = null,
) {
    AlpineTerminalBody(
        terminal, createLaunchSpec, onClose, workspace = true, runtimeLabel = runtimeLabel,
        tabTitle = tabTitle, runtimeKey = runtimeKey,
        onOpenTermux = onOpenTermux, onOpenRuntimeSettings = onOpenRuntimeSettings,
    )
}

@Composable
private fun AlpineTerminalBody(
    holder: AlpineTerminalTabSession,
    createLaunchSpec: suspend () -> Result<AlpineTerminalLaunchSpec>,
    onBack: () -> Unit,
    workspace: Boolean,
    runtimeLabel: String = "Alpine",
    tabTitle: String = "",
    runtimeKey: String = "",
    onOpenTermux: (() -> Unit)? = null,
    onOpenRuntimeSettings: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val launchSpec by rememberUpdatedState(createLaunchSpec)
    var previousProcess by rememberSaveable { mutableStateOf(false) }
    var lastRuntimeKey by remember { mutableStateOf(runtimeKey) }
    var attempt by remember { mutableIntStateOf(0) }
    var extraKeys by rememberSaveable { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf("") }
    var termuxFailure by remember { mutableStateOf<TermuxInlineFailure?>(null) }
    val launchFailed = stringResource(R.string.workspace_terminal_launch_failed)
    var terminalView by remember { mutableStateOf<TerminalView?>(null) }
    var controlDown by remember { mutableStateOf(false) }
    var altDown by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val terminalTextSizePx = remember(context) { defaultTermuxTerminalTextSizePx(context) }
    val terminalTypeface = remember(context) { embeddedTerminalTypeface(context) }
    val isDarkTheme = isSystemInDarkTheme()
    val terminalBackgroundColor = if (isDarkTheme) AndroidColor.BLACK else AndroidColor.WHITE
    val terminalTextColor = if (isDarkTheme) AndroidColor.WHITE else AndroidColor.BLACK

    LaunchedEffect(isDarkTheme) {
        val colorScheme = TerminalColors.COLOR_SCHEME
        colorScheme.mDefaultColors[TextStyle.COLOR_INDEX_BACKGROUND] = terminalBackgroundColor
        colorScheme.mDefaultColors[TextStyle.COLOR_INDEX_FOREGROUND] = terminalTextColor
        colorScheme.setCursorColorForBackground()
    }

    LaunchedEffect(runtimeKey) {
        if (workspace && runtimeKey != lastRuntimeKey) {
            lastRuntimeKey = runtimeKey
            holder.close()
            previousProcess = false
            errorMessage = ""
            termuxFailure = null
            attempt++
        }
    }

    LaunchedEffect(holder, attempt) {
        if (holder.session != null) {
            if (workspace) previousProcess = true
        } else if (!workspace || !previousProcess) {
            launchSpec().fold(
                onSuccess = {
                    holder.open(appContext, it)
                    if (workspace) previousProcess = true
                },
                onFailure = {
                    termuxFailure = (it as? TermuxInlineTerminalException)?.failure
                    if (termuxFailure == null) errorMessage = it.message?.takeIf(String::isNotBlank) ?: launchFailed
                },
            )
        }
    }

    val terminal = holder.session
    val interrupted = workspace && previousProcess && terminal == null
    val status = when {
        termuxFailure == TermuxInlineFailure.PythonMissing -> stringResource(R.string.workspace_termux_missing_python)
        termuxFailure == TermuxInlineFailure.Setup -> stringResource(R.string.workspace_termux_setup)
        termuxFailure == TermuxInlineFailure.Timeout -> stringResource(R.string.workspace_termux_timeout)
        errorMessage.isNotBlank() -> errorMessage
        holder.finished -> stringResource(R.string.workspace_terminal_exited)
        interrupted -> stringResource(R.string.workspace_terminal_interrupted)
        else -> null
    }
    Column(
        modifier = Modifier.fillMaxSize().background(AetherBackground).then(
            if (workspace) Modifier else Modifier.imePadding().navigationBarsPadding(),
        ),
    ) {
        TerminalTopBar(
            title = if (workspace) listOf(runtimeLabel, tabTitle).filter(String::isNotBlank).joinToString(" · ") else holder.title,
            startedIn = holder.startedIn,
            workspace = workspace,
            onBack = onBack,
            extraKeysVisible = extraKeys,
            onToggleExtraKeys = if (workspace) ({ extraKeys = !extraKeys }) else null,
        )

        when {
            status != null -> Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(status, color = AetherOnSurfaceVariant)
                    TextButton(onClick = {
                        holder.close()
                        previousProcess = false
                        errorMessage = ""
                        termuxFailure = null
                        attempt++
                    }) { Text(stringResource(R.string.workspace_terminal_restart)) }
                    if (termuxFailure == TermuxInlineFailure.PythonMissing && onOpenTermux != null) {
                        TextButton(onClick = onOpenTermux) { Text(stringResource(R.string.termux_open_termux)) }
                    }
                    if ((termuxFailure == TermuxInlineFailure.Setup || termuxFailure == TermuxInlineFailure.Timeout)
                        && onOpenRuntimeSettings != null
                    ) {
                        TextButton(onClick = onOpenRuntimeSettings) { Text(stringResource(R.string.settings_title)) }
                    }
                }
            }
            terminal == null -> Box(Modifier.weight(1f).fillMaxWidth()) {
                CircularProgressIndicator(Modifier.align(Alignment.Center), color = AetherOnSurface)
            }
            else -> AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { viewContext ->
                    val view = TerminalView(viewContext, null).apply {
                        setBackgroundColor(terminalBackgroundColor)
                        setTextSize(terminalTextSizePx)
                        setTypeface(terminalTypeface)
                        isFocusable = true
                        isFocusableInTouchMode = true
                    }
                    view.setTerminalViewClient(AetherTerminalViewClient(view))
                    holder.attach(view, terminal)
                    // Tab and sidebar restores must not steal focus or raise the keyboard.
                    if (!workspace) {
                        view.requestFocus()
                        view.post { if (view.isAttachedToWindow) showKeyboard(view.context, view) }
                    }
                    terminalView = view
                    view
                },
                onRelease = { view ->
                    holder.detach(view)
                    if (terminalView === view) terminalView = null
                },
                update = { view ->
                    view.setBackgroundColor(terminalBackgroundColor)
                    view.setTextSize(terminalTextSizePx)
                    view.setTypeface(terminalTypeface)
                },
            )
        }

        if (status == null && (!workspace || extraKeys)) CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1f)) {
            TerminalExtraKeysBar(
                terminalView = terminalView,
                terminalSession = terminal,
                controlDown = controlDown,
                altDown = altDown,
                onControlDownChange = { controlDown = it },
                onAltDownChange = { altDown = it },
            )
        }
    }
}

@Composable
private fun TerminalTopBar(
    title: String,
    startedIn: String,
    workspace: Boolean,
    onBack: () -> Unit,
    extraKeysVisible: Boolean = true,
    onToggleExtraKeys: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (workspace) Modifier else Modifier.statusBarsPadding())
            .background(AetherBackground.copy(alpha = 0.86f))
            .padding(horizontal = if (workspace) 14.dp else 16.dp, vertical = if (workspace) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!workspace) {
            Box(
                modifier = Modifier.padding(end = 12.dp).background(AetherSurface, CircleShape)
                    .clickable(onClick = onBack).padding(10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.project_viewer_back),
                    tint = AetherOnSurface,
                    modifier = Modifier.padding(2.dp),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(text = title, color = AetherOnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (workspace && startedIn.isNotBlank()) Text(
                text = stringResource(R.string.workspace_terminal_cwd, startedIn),
                color = AetherOnSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.sp,
            )
        }
        if (onToggleExtraKeys != null) {
            Box(
                modifier = Modifier.padding(start = 8.dp)
                    .background(if (extraKeysVisible) AetherOnSurfaceVariant.copy(alpha = 0.22f) else AetherSurface, CircleShape)
                    .clickable(onClick = onToggleExtraKeys).padding(9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = stringResource(if (extraKeysVisible) R.string.workspace_terminal_hide_keys else R.string.workspace_terminal_show_keys),
                    tint = if (extraKeysVisible) AetherOnSurface else AetherOnSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun TerminalExtraKeysBar(
    terminalView: TerminalView?,
    terminalSession: TerminalSession?,
    controlDown: Boolean,
    altDown: Boolean,
    onControlDownChange: (Boolean) -> Unit,
    onAltDownChange: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(AetherSurfaceHigh)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ExtraKeyRow {
            ExtraKey("ESC") { terminalView.sendKey(KeyEvent.KEYCODE_ESCAPE, controlDown, altDown) }
            ExtraKey("TAB") { terminalView.sendKey(KeyEvent.KEYCODE_TAB, controlDown, altDown) }
            ExtraKey("CTRL", active = controlDown) { onControlDownChange(!controlDown) }
            ExtraKey("ALT", active = altDown) { onAltDownChange(!altDown) }
            ExtraKey("^C") { terminalSession?.write("\u0003") }
            ExtraKey("^D") { terminalSession?.write("\u0004") }
            ExtraKey("^L") { terminalSession?.write("\u000C") }
            ExtraKey("-") { terminalView.sendText("-", controlDown, altDown) }
            ExtraKey("/") { terminalView.sendText("/", controlDown, altDown) }
            ExtraKey("|") { terminalView.sendText("|", controlDown, altDown) }
            ExtraKey("HOME") { terminalView.sendKey(KeyEvent.KEYCODE_MOVE_HOME, controlDown, altDown) }
            ExtraKey("END") { terminalView.sendKey(KeyEvent.KEYCODE_MOVE_END, controlDown, altDown) }
            ExtraKey("PGUP") { terminalView.sendKey(KeyEvent.KEYCODE_PAGE_UP, controlDown, altDown) }
            ExtraKey("PGDN") { terminalView.sendKey(KeyEvent.KEYCODE_PAGE_DOWN, controlDown, altDown) }
        }
        ExtraKeyRow {
            ExtraKey("KEYB") { terminalView?.let { showKeyboard(it.context, it) } }
            ExtraKey("BKSP") { terminalView.sendKey(KeyEvent.KEYCODE_DEL, controlDown, altDown) }
            ExtraKey("DEL") { terminalView.sendKey(KeyEvent.KEYCODE_FORWARD_DEL, controlDown, altDown) }
            ExtraKey("INS") { terminalView.sendKey(KeyEvent.KEYCODE_INSERT, controlDown, altDown) }
            ExtraKey("LEFT") { terminalView.sendKey(KeyEvent.KEYCODE_DPAD_LEFT, controlDown, altDown) }
            ExtraKey("DOWN") { terminalView.sendKey(KeyEvent.KEYCODE_DPAD_DOWN, controlDown, altDown) }
            ExtraKey("UP") { terminalView.sendKey(KeyEvent.KEYCODE_DPAD_UP, controlDown, altDown) }
            ExtraKey("RIGHT") { terminalView.sendKey(KeyEvent.KEYCODE_DPAD_RIGHT, controlDown, altDown) }
            ExtraKey("ENTER") { terminalSession?.write("\r") }
        }
    }
}

@Composable
private fun ExtraKeyRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
        Spacer(Modifier.width(1.dp))
    }
}

@Composable
private fun ExtraKey(
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 32.dp)
            .background(
                color = if (active) AetherOnSurfaceVariant.copy(alpha = 0.28f) else AetherSurfaceHigher,
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) AetherOnSurface else AetherOnSurfaceVariant,
            fontSize = 12.sp,
        )
    }
}

private class AetherTerminalSessionClient(
    private val context: Context,
    private val invalidateTerminal: () -> Unit,
    private val updateTitle: (String) -> Unit,
    private val notifyFinished: () -> Unit,
) : TerminalSessionClient {
    override fun onTextChanged(changedSession: TerminalSession) {
        invalidateTerminal()
    }

    override fun onTitleChanged(changedSession: TerminalSession) {
        updateTitle(changedSession.title.orEmpty())
    }

    override fun onSessionFinished(finishedSession: TerminalSession) {
        notifyFinished()
        invalidateTerminal()
    }

    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("terminal", text))
    }

    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        if (text.isNotEmpty()) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            session?.write(bytes, 0, bytes.size)
        }
    }

    override fun onBell(session: TerminalSession) = Unit

    override fun onColorsChanged(session: TerminalSession) {
        invalidateTerminal()
    }

    override fun onTerminalCursorStateChange(state: Boolean) {
        invalidateTerminal()
    }

    override fun setTerminalShellPid(session: TerminalSession, pid: Int) = Unit

    override fun getTerminalCursorStyle(): Int? = TerminalEmulator.TERMINAL_CURSOR_STYLE_BLOCK

    override fun logError(tag: String, message: String) {
        Log.e(tag, message)
    }

    override fun logWarn(tag: String, message: String) {
        Log.w(tag, message)
    }

    override fun logInfo(tag: String, message: String) {
        Log.i(tag, message)
    }

    override fun logDebug(tag: String, message: String) {
        Log.d(tag, message)
    }

    override fun logVerbose(tag: String, message: String) {
        Log.v(tag, message)
    }

    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) {
        Log.e(tag, message, e)
    }

    override fun logStackTrace(tag: String, e: Exception) {
        Log.e(tag, e.message, e)
    }
}

private class AetherTerminalViewClient(
    private val terminalView: TerminalView,
) : TerminalViewClient {
    override fun onScale(scale: Float): Float = scale.coerceIn(0.7f, 1.6f)

    override fun onSingleTapUp(e: MotionEvent) {
        showKeyboard(terminalView.context, terminalView)
    }

    override fun shouldBackButtonBeMappedToEscape(): Boolean = false
    override fun shouldEnforceCharBasedInput(): Boolean = true
    override fun shouldUseCtrlSpaceWorkaround(): Boolean = true
    override fun isTerminalViewSelected(): Boolean = terminalView.hasFocus()
    override fun copyModeChanged(copyMode: Boolean) = Unit
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean = false
    override fun onLongPress(event: MotionEvent): Boolean = false
    override fun readControlKey(): Boolean = false
    override fun readAltKey(): Boolean = false
    override fun readShiftKey(): Boolean = false
    override fun readFnKey(): Boolean = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean = false
    override fun onEmulatorSet() = Unit
    override fun logError(tag: String, message: String) {
        Log.e(tag, message)
    }

    override fun logWarn(tag: String, message: String) {
        Log.w(tag, message)
    }

    override fun logInfo(tag: String, message: String) {
        Log.i(tag, message)
    }

    override fun logDebug(tag: String, message: String) {
        Log.d(tag, message)
    }

    override fun logVerbose(tag: String, message: String) {
        Log.v(tag, message)
    }

    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) {
        Log.e(tag, message, e)
    }

    override fun logStackTrace(tag: String, e: Exception) {
        Log.e(tag, e.message, e)
    }
}

private fun showKeyboard(
    context: Context,
    view: android.view.View,
) {
    view.post {
        view.requestFocus()
        val inputMethodManager = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        inputMethodManager.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }
}

private fun defaultTermuxTerminalTextSizePx(context: Context): Int {
    val dipInPixels = context.resources.displayMetrics.density
    val minFontSize = (4f * dipInPixels).toInt()
    var fontSize = (12f * dipInPixels).roundToInt()
    if (fontSize % 2 == 1) fontSize--
    return fontSize.coerceIn(minFontSize, 256)
}

private fun embeddedTerminalTypeface(context: Context): Typeface =
    runCatching {
        Typeface.createFromAsset(context.assets, "fonts/JetBrainsMono-Regular.ttf")
    }.getOrElse {
        systemTerminalTypeface()
    }

private fun systemTerminalTypeface(): Typeface {
    val systemMono = File("/system/fonts/DroidSansMono.ttf")
    return if (systemMono.isFile && systemMono.length() > 0L) {
        Typeface.createFromFile(systemMono)
    } else {
        Typeface.MONOSPACE
    }
}

private fun TerminalView?.sendKey(
    keyCode: Int,
    controlDown: Boolean,
    altDown: Boolean,
) {
    val view = this ?: return
    val keyMod = buildKeyMod(controlDown, altDown)
    if (!view.handleKeyCode(keyCode, keyMod)) {
        val metaState = buildMetaState(controlDown, altDown)
        val event = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, keyCode, 0, metaState)
        view.onKeyDown(keyCode, event)
    }
    view.requestFocus()
}

private fun TerminalView?.sendText(
    text: String,
    controlDown: Boolean,
    altDown: Boolean,
) {
    val view = this ?: return
    text.codePoints().forEach { codePoint ->
        view.inputCodePoint(TerminalView.KEY_EVENT_SOURCE_VIRTUAL_KEYBOARD, codePoint, controlDown, altDown)
    }
    view.requestFocus()
}

private fun buildKeyMod(
    controlDown: Boolean,
    altDown: Boolean,
): Int {
    var keyMod = 0
    if (controlDown) keyMod = keyMod or KeyHandler.KEYMOD_CTRL
    if (altDown) keyMod = keyMod or KeyHandler.KEYMOD_ALT
    return keyMod
}

private fun buildMetaState(
    controlDown: Boolean,
    altDown: Boolean,
): Int {
    var metaState = 0
    if (controlDown) metaState = metaState or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
    if (altDown) metaState = metaState or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
    return metaState
}
