package com.zhousl.aether.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.view.MotionEvent
import android.view.SurfaceControlViewHost
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.Flow

@Composable
internal fun ProjectEmbeddedWebSurface(
    url: String,
    onUrlChanged: (String) -> Unit,
    onDraft: (ProjectWebDraft) -> Unit,
    onPick: (ProjectWebPick, android.graphics.Bitmap?) -> Unit,
    onFailure: () -> Unit,
    modifier: Modifier = Modifier,
    commands: Flow<ProjectWebSurfaceCommand>? = null,
    onControls: ((Boolean, Boolean, Boolean) -> Unit)? = null,
    onReady: ((Boolean) -> Unit)? = null,
) {
    val latestUrlChanged by rememberUpdatedState(onUrlChanged)
    val latestDraft by rememberUpdatedState(onDraft)
    val latestPick by rememberUpdatedState(onPick)
    val latestFailure by rememberUpdatedState(onFailure)
    val latestControls by rememberUpdatedState(onControls)
    val latestReady by rememberUpdatedState(onReady)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        LaunchedEffect(Unit) { latestFailure() }
        return
    }
    var activeHost by remember { mutableStateOf<EmbeddedProjectWebView?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(activeHost, lifecycle) {
        val host = activeHost
        fun sync() { host?.setForeground(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
        val observer = LifecycleEventObserver { _, _ -> sync() }
        lifecycle.addObserver(observer)
        sync()
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(commands, activeHost) {
        val host = activeHost ?: return@LaunchedEffect
        // Commands are one-shot UI events. Never queue them for a later ready client/tab.
        commands?.collect { action -> host.sendAction(action) }
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            EmbeddedProjectWebView(
                context,
                { latestUrlChanged(it) },
                { latestDraft(it) },
                { pick, pixels -> latestPick(pick, pixels) },
                { latestFailure() },
                { back, forward, js -> latestControls?.invoke(back, forward, js) },
                { ready -> latestReady?.invoke(ready) },
            ).also { activeHost = it }
        },
        update = { it.navigateIfChanged(url) },
        onRelease = {
            if (activeHost === it) activeHost = null
            it.releaseHost()
        },
    )
}

@RequiresApi(Build.VERSION_CODES.R)
private class EmbeddedProjectWebView(
    context: Context,
    private val onUrlChanged: (String) -> Unit,
    private val onDraft: (ProjectWebDraft) -> Unit,
    private val onPick: (ProjectWebPick, android.graphics.Bitmap?) -> Unit,
    private val onFailure: () -> Unit,
    private val onControls: (Boolean, Boolean, Boolean) -> Unit,
    private val onReady: (Boolean) -> Unit,
) : SurfaceView(context), SurfaceHolder.Callback {
    private val handler = Handler(Looper.getMainLooper())
    private val appContext = context.applicationContext
    private var client: Client? = null
    private var sourceUrl: String? = null
    private var lastFromCompose: String? = null
    private var available = false
    private var foreground = false
    private var disposed = false
    private var failed = false
    private var frameWidth = 0
    private var frameHeight = 0

    init {
        // The child surface stays behind the host window. If Android delivers
        // touches to the host instead of the child, relay those touches only to
        // this tab's own private rendering hierarchy.
        if (Build.VERSION.SDK_INT >= 34) setSurfaceLifecycle(SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
        isFocusable = true
        isFocusableInTouchMode = true
        holder.addCallback(this)
    }

    fun navigateIfChanged(raw: String) {
        if (disposed || failed) return
        val url = verifiedProjectWebUrl(raw)
        if (url == null) {
            failHost()
            return
        }
        // A recomposition caused by a remote URL_CHANGED callback must not reconstruct WebView.
        if (lastFromCompose == url) return
        lastFromCompose = url
        if (sourceUrl == url) return
        sourceUrl = url
        closeClient()
        maybeStartClient()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        available = true
        frameWidth = holder.surfaceFrame.width()
        frameHeight = holder.surfaceFrame.height()
        resumeSurfaceClient()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        available = true
        frameWidth = width
        frameHeight = height
        if (width <= 0 || height <= 0) return
        if (!withinFrameBudget()) {
            failHost()
            return
        }
        val existing = client
        if (existing == null) maybeStartClient() else {
            existing.scheduleResize()
            existing.retryReattachIfPending()
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        available = false
        frameWidth = 0
        frameHeight = 0
        // A window going to the background can destroy its physical surface
        // without closing the tab. Keep the remote WebView and its state.
        client?.pauseSurface()
    }

    override fun onDetachedFromWindow() {
        available = false
        closeClient()
        super.onDetachedFromWindow()
    }

    fun setForeground(active: Boolean) {
        if (disposed || foreground == active) return
        foreground = active
        if (active) resumeSurfaceClient() else client?.pauseSurface()
    }

    private fun resumeSurfaceClient() {
        if (!foreground || !available) return
        val existing = client
        if (existing == null) maybeStartClient() else existing.reattach()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val target = client
        if (target?.relayTouch(event) != true) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    fun sendAction(action: ProjectWebSurfaceCommand) {
        if (action.id in ProjectWebSurfaceProtocol.BACK_ACTION..ProjectWebSurfaceProtocol.DISABLE_SCRIPT_ACTION) {
            client?.sendActionIfReady(action)
        }
    }

    fun releaseHost() {
        if (disposed) return
        disposed = true
        holder.removeCallback(this)
        closeClient()
    }

    private fun withinFrameBudget(): Boolean =
        frameWidth in 1..4096 && frameHeight in 1..4096 && frameWidth.toLong() * frameHeight <= 8_388_608L

    private fun maybeStartClient() {
        if (disposed || failed || !foreground || !available || client != null || frameWidth <= 0 || frameHeight <= 0) return
        val url = sourceUrl ?: return
        if (!withinFrameBudget()) {
            failHost()
            return
        }
        Client(url).also { session ->
            client = session
            session.bind()
        }
    }

    private fun closeClient() {
        val session = client ?: return
        // Invalidate the old identity before CLOSE or unbind can produce callbacks.
        client = null
        session.close()
        onReady(false)
        onControls(false, false, false)
        // API 30–35: SurfaceView drops its owned package on detach or replacement, and
        // our CLOSE promptly releases the remote host. API 36 can explicitly clear it.
        if (Build.VERSION.SDK_INT >= 36) clearChildSurfacePackage()
    }

    private fun failHost() {
        if (disposed || failed) return
        failed = true
        closeClient()
        handler.post { if (!disposed) onFailure() }
    }

    private data class ControlState(val back: Boolean, val forward: Boolean, val js: Boolean)

    private inner class Client(private val openedUrl: String) : ServiceConnection {
        private var server: Messenger? = null
        private var bound = false
        private var sentOpen = false
        private var ready = false
        private var reattachNeeded = false
        private var surfacePaused = false
        private var relayingTouch = false
        private var lastTouch: MotionEvent? = null
        private var pickSerial = 0
        private var earlyControls: ControlState? = null
        private var expectedWidth = 0
        private var expectedHeight = 0
        private val timeout = Runnable { if (current() && foreground && available && !ready) failHost() }
        private val retryOpen = Runnable { sendOpenWhenReady() }
        private val resize = Runnable { sendResizeIfNeeded() }
        // One receiver Binder per open, not per tab or view. Delayed replies cannot become
        // valid for a new client even if the next tab loads the same URL.
        private val receiver = Messenger(Handler(Looper.getMainLooper()) { message ->
            receive(message)
            true
        })

        private fun current(): Boolean = client === this && !disposed && !failed

        fun bind() {
            handler.postDelayed(timeout, 10_000L)
            try {
                bound = appContext.bindService(
                    Intent(appContext, ProjectWebSurfaceService::class.java), this, Context.BIND_AUTO_CREATE,
                )
            } catch (_: RuntimeException) {
                bound = false
            }
            if (!bound && current()) failHost()
        }

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (!current() || name.packageName != appContext.packageName) return
            server = Messenger(service)
            sendOpenWhenReady()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            if (current()) failHost()
        }

        override fun onBindingDied(name: ComponentName) {
            if (current()) failHost()
        }

        override fun onNullBinding(name: ComponentName) {
            if (current()) failHost()
        }

        private fun sendOpenWhenReady() {
            if (!current() || sentOpen || !foreground || !available || server == null) return
            if (frameWidth <= 0 || frameHeight <= 0) return
            if (!withinFrameBudget()) {
                failHost()
                return
            }
            if (!holder.surface.isValid) {
                retryOpenWhenAttached()
                return
            }
            val bounds = frameBundle()
            if (!putHostInputToken(bounds)) {
                retryOpenWhenAttached()
                return
            }
            expectedWidth = frameWidth
            expectedHeight = frameHeight
            bounds.putString(ProjectWebSurfaceProtocol.URL, openedUrl)
            sentOpen = send(ProjectWebSurfaceProtocol.OPEN, bounds)
            if (!sentOpen) failHost()
        }

        private fun retryOpenWhenAttached() {
            handler.removeCallbacks(retryOpen)
            if (current()) handler.postDelayed(retryOpen, 40L)
        }

        fun pauseSurface() {
            if (surfacePaused) return
            surfacePaused = true
            cancelTouch()
            handler.removeCallbacks(timeout)
            handler.removeCallbacks(resize)
            ready = false
            reattachNeeded = sentOpen
            onReady(false)
            if (sentOpen && !send(ProjectWebSurfaceProtocol.PAUSE)) failHost()
        }

        fun reattach() {
            if (!current() || !foreground || !available) return
            // Lifecycle resume + surface creation can both request the same attach.
            // Do not tear down READY or replace an attach already sent for this surface.
            if (sentOpen && !surfacePaused) {
                retryReattachIfPending()
                return
            }
            surfacePaused = false
            if (!sentOpen) {
                handler.removeCallbacks(timeout)
                handler.postDelayed(timeout, 10_000L)
                sendOpenWhenReady()
                return
            }
            ready = false
            reattachNeeded = true
            onReady(false)
            handler.removeCallbacks(timeout)
            handler.postDelayed(timeout, 8_000L)
            retryReattachIfPending()
        }

        fun retryReattachIfPending() {
            if (!reattachNeeded || !current() || !foreground || !available || !holder.surface.isValid ||
                !withinFrameBudget()
            ) return
            reattachNeeded = false
            expectedWidth = frameWidth
            expectedHeight = frameHeight
            if (!send(ProjectWebSurfaceProtocol.REATTACH, frameBundle())) failHost()
        }

        fun relayTouch(event: MotionEvent): Boolean {
            if (!current() || !ready || !foreground || !available) return false
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                cancelTouch()
                relayingTouch = true
            }
            if (!relayingTouch) return false
            val copy = MotionEvent.obtainNoHistory(event)
            if (!validProjectWebTouch(copy, frameWidth, frameHeight)) {
                copy.recycle()
                cancelTouch()
                return true
            }
            if (!send(ProjectWebSurfaceProtocol.TOUCH, Bundle().apply {
                    putParcelable(ProjectWebSurfaceProtocol.MOTION, copy)
                })) {
                copy.recycle()
                failHost()
                return true
            }
            lastTouch?.recycle()
            lastTouch = null
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                relayingTouch = false
                copy.recycle()
            } else lastTouch = copy
            return true
        }

        private fun cancelTouch() {
            val last = lastTouch
            lastTouch = null
            relayingTouch = false
            if (last != null) {
                last.action = MotionEvent.ACTION_CANCEL
                send(ProjectWebSurfaceProtocol.TOUCH, Bundle().apply {
                    putParcelable(ProjectWebSurfaceProtocol.MOTION, last)
                })
                last.recycle()
            }
            parent?.requestDisallowInterceptTouchEvent(false)
        }

        fun sendActionIfReady(action: ProjectWebSurfaceCommand) {
            if (!current() || !ready || !foreground || !available) return
            if (!send(ProjectWebSurfaceProtocol.ACTION, Bundle().apply {
                    putInt(ProjectWebSurfaceProtocol.ACTION_ID, action.id)
                    action.approvedUrl?.let { putString(ProjectWebSurfaceProtocol.APPROVED_URL, it) }
                })) failHost()
        }

        fun scheduleResize() {
            if (!sentOpen) {
                sendOpenWhenReady()
            } else if (current() && ready) {
                handler.removeCallbacks(resize)
                handler.postDelayed(resize, 70L)
            }
        }

        private fun sendResizeIfNeeded() {
            if (!current() || !ready || !available || !withinFrameBudget()) return
            if (expectedWidth == frameWidth && expectedHeight == frameHeight) return
            if (send(ProjectWebSurfaceProtocol.RESIZE, frameBundle())) {
                expectedWidth = frameWidth
                expectedHeight = frameHeight
            } else failHost()
        }

        private fun frameBundle() = Bundle().apply {
            putInt(ProjectWebSurfaceProtocol.WIDTH, frameWidth)
            putInt(ProjectWebSurfaceProtocol.HEIGHT, frameHeight)
        }

        private fun send(code: Int, data: Bundle = Bundle.EMPTY): Boolean {
            val peer = server ?: return false
            return try {
                peer.send(Message.obtain().apply {
                    what = code
                    replyTo = receiver
                    this.data = data
                })
                true
            } catch (_: Exception) {
                false
            }
        }

        private fun receive(message: Message) {
            // Framework sets sendingUid during Messenger Binder delivery. Do not deserialize
            // a package or forward a draft from anything other than our own process identity.
            if (message.sendingUid != Process.myUid()) return
            try {
                if (message.what == ProjectWebSurfaceProtocol.READY) {
                    val packageFromRemote = readPackage(message.data)
                    if (!current() || ready || !foreground || !available) {
                        packageFromRemote?.release()
                        return
                    }
                    if (packageFromRemote == null) {
                        failHost()
                        return
                    }
                    try {
                        setChildSurfacePackage(packageFromRemote)
                    } catch (_: RuntimeException) {
                        packageFromRemote.release()
                        failHost()
                        return
                    }
                    // SurfaceView owns the package after this call, including on replacement.
                    ready = true
                    reattachNeeded = false
                    onReady(true)
                    handler.removeCallbacks(timeout)
                    earlyControls?.also { onControls(it.back, it.forward, it.js) }
                    earlyControls = null
                    scheduleResize()
                } else if (current()) {
                    when (message.what) {
                        ProjectWebSurfaceProtocol.FAILED -> failHost()
                        ProjectWebSurfaceProtocol.URL_CHANGED -> if (sentOpen) {
                            val url = message.data.getString(ProjectWebSurfaceProtocol.URL)?.let(::verifiedProjectWebUrl)
                            if (url != null && url != sourceUrl) {
                                sourceUrl = url
                                onUrlChanged(url)
                            }
                        }
                        ProjectWebSurfaceProtocol.STATES -> if (sentOpen) {
                            val data = message.data
                            if (data.containsKey(ProjectWebSurfaceProtocol.CAN_BACK) &&
                                data.containsKey(ProjectWebSurfaceProtocol.CAN_FORWARD) &&
                                data.containsKey(ProjectWebSurfaceProtocol.JS_ENABLED)
                            ) {
                                val next = ControlState(
                                    data.getBoolean(ProjectWebSurfaceProtocol.CAN_BACK),
                                    data.getBoolean(ProjectWebSurfaceProtocol.CAN_FORWARD),
                                    data.getBoolean(ProjectWebSurfaceProtocol.JS_ENABLED),
                                )
                                if (ready) onControls(next.back, next.forward, next.js) else earlyControls = next
                            }
                        }
                        ProjectWebSurfaceProtocol.DRAFT_READY -> if (ready) {
                            message.data.getString(ProjectWebSurfaceProtocol.DRAFT)
                                ?.takeIf { it.length <= 16_384 && it.isNotBlank() && '\u0000' !in it }
                                ?.let { draft ->
                                    val captures = message.data.getStringArrayList(ProjectWebSurfaceProtocol.SCREENSHOTS).orEmpty()
                                    onDraft(ProjectWebDraft(draft, captures.filter(::validWebSelectionName).take(8)))
                                }
                        }
                        ProjectWebSurfaceProtocol.PICK_READY -> if (ready && foreground && available && hasWindowFocus()) {
                            val data = message.data
                            val page = data.getString(ProjectWebSurfaceProtocol.URL)?.let(::verifiedProjectWebUrl) ?: return
                            if (!projectWebSameDocument(sourceUrl, page)) return
                            val element = data.getString(ProjectWebSurfaceProtocol.PICK_ELEMENT)
                                ?.let(::parseProjectWebExternalElement) ?: return
                            val region = data.getIntArray(ProjectWebSurfaceProtocol.PICK_REGION)
                                ?.takeIf { it.size == 4 }?.let { android.graphics.Rect(it[0], it[1], it[2], it[3]) }
                                ?.takeIf { android.graphics.Rect(0, 0, frameWidth, frameHeight).contains(it) && !it.isEmpty }
                            val pick = ProjectWebPick(page, element, region)
                            val serial = ++pickSerial
                            if (region == null || !holder.surface.isValid) onPick(pick, null)
                            else requestWebSelectionBitmap(region, { bitmap ->
                                if (serial == pickSerial && current() && ready && foreground && available && hasWindowFocus() &&
                                    projectWebSameDocument(sourceUrl, page)) {
                                    onPick(pick, bitmap)
                                } else bitmap?.recycle()
                            }) { area, dest, done, handler ->
                                android.view.PixelCopy.request(this@EmbeddedProjectWebView, area, dest, done, handler)
                            }
                        }
                    }
                }
            } catch (_: RuntimeException) {
                if (current()) failHost()
            }
        }

        fun close() {
            cancelTouch()
            handler.removeCallbacks(timeout)
            handler.removeCallbacks(resize)
            handler.removeCallbacks(retryOpen)
            if (sentOpen) send(ProjectWebSurfaceProtocol.CLOSE)
            if (bound) {
                bound = false
                runCatching { appContext.unbindService(this) }
            }
            server = null
        }
    }

    private fun putHostInputToken(bundle: Bundle): Boolean {
        if (Build.VERSION.SDK_INT >= 35) {
            // SurfaceView inherits the window's AttachedSurfaceControl, which owns the API-35 token.
            // It can be absent while the parent window is attaching.
            val transferToken = runCatching { rootSurfaceControl?.inputTransferToken }.getOrNull()
            if (transferToken != null) {
                bundle.putParcelable(ProjectWebSurfaceProtocol.INPUT_TOKEN, transferToken)
                return true
            }
        }
        @Suppress("DEPRECATION")
        val legacy = hostToken ?: return false
        bundle.putBinder(ProjectWebSurfaceProtocol.TOKEN, legacy)
        return true
    }

    @Suppress("DEPRECATION")
    private fun readPackage(data: Bundle): SurfaceControlViewHost.SurfacePackage? {
        data.classLoader = SurfaceControlViewHost.SurfacePackage::class.java.classLoader
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            data.getParcelable(ProjectWebSurfaceProtocol.PACKAGE, SurfaceControlViewHost.SurfacePackage::class.java)
        } else {
            data.getParcelable(ProjectWebSurfaceProtocol.PACKAGE) as? SurfaceControlViewHost.SurfacePackage
        }
    }
}
