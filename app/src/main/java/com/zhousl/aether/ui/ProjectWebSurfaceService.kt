package com.zhousl.aether.ui

import android.app.Service
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.MotionEvent
import android.view.SurfaceControlViewHost
import android.view.WindowManager
import android.window.InputTransferToken
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.zhousl.aether.AetherApplication
import com.zhousl.aether.R
import com.zhousl.aether.data.AppLanguage
import com.zhousl.aether.ui.theme.AetherTheme
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

internal data class ProjectWebSurfaceCommand(val id: Int, val approvedUrl: String? = null)

internal object ProjectWebSurfaceProtocol {
    const val OPEN = 1
    const val RESIZE = 2
    const val CLOSE = 3
    const val READY = 4
    const val URL_CHANGED = 5
    const val DRAFT_READY = 6
    const val FAILED = 7
    const val ACTION = 8
    const val STATES = 9
    const val TOUCH = 10
    const val PAUSE = 11
    const val REATTACH = 12
    const val PICK_READY = 13
    const val PICK_ELEMENT = "pick_element"
    const val PICK_REGION = "pick_region"
    const val SCREENSHOTS = "screenshots"

    const val BACK_ACTION = 1
    const val FORWARD_ACTION = 2
    const val RELOAD_ACTION = 3
    const val PICK_ACTION = 4
    const val STATIC_ACTION = 5
    const val SYSTEM_ACTION = 6
    const val ENABLE_SCRIPT_ACTION = 7
    const val DISABLE_SCRIPT_ACTION = 8

    const val TOKEN = "token"
    const val INPUT_TOKEN = "input_token"
    const val ACTION_ID = "action_id"
    const val APPROVED_URL = "approved_url"
    const val CAN_BACK = "can_back"
    const val CAN_FORWARD = "can_forward"
    const val JS_ENABLED = "js_enabled"
    const val WIDTH = "width"
    const val HEIGHT = "height"
    const val URL = "url"
    const val PACKAGE = "package"
    const val DRAFT = "draft"
    const val MOTION = "motion"
}

private const val MaxProjectWebSurfaces = 2
private const val MaxProjectWebDimension = 4096
private const val MaxProjectWebPixels = 8_388_608L

internal fun validProjectWebSurfaceSize(width: Int, height: Int): Boolean =
    width in 1..MaxProjectWebDimension && height in 1..MaxProjectWebDimension &&
        width.toLong() * height <= MaxProjectWebPixels

internal fun validProjectWebTouchPoint(x: Float, y: Float, width: Int, height: Int, down: Boolean): Boolean {
    if (!validProjectWebSurfaceSize(width, height) || !x.isFinite() || !y.isFinite()) return false
    // A drag started inside can temporarily leave the view's visible rectangle.
    return if (down) x >= 0f && x < width && y >= 0f && y < height
    else x >= -width && x <= width * 2f && y >= -height && y <= height * 2f
}

internal fun validProjectWebTouch(event: MotionEvent, width: Int, height: Int): Boolean {
    if (event.pointerCount !in 1..10 || event.historySize != 0 || event.downTime > event.eventTime) return false
    val action = event.actionMasked
    if (action !in MotionEvent.ACTION_DOWN..MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_OUTSIDE) return false
    if (action == MotionEvent.ACTION_DOWN && event.pointerCount != 1) return false
    return (0 until event.pointerCount).all {
        validProjectWebTouchPoint(event.getX(it), event.getY(it), width, height, action == MotionEvent.ACTION_DOWN)
    }
}

/** This only validates a gesture stream for one app-owned preview view, not system input. */
internal class ProjectWebTouchSequence {
    private var downAt: Long? = null

    fun accept(action: Int, downTime: Long): Boolean {
        if (action == MotionEvent.ACTION_DOWN) {
            downAt = downTime
            return true
        }
        if (downAt != downTime) return false
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) downAt = null
        return true
    }

    fun clear(): Long? = downAt.also { downAt = null }
}

/**
 * Hosts WebView and Compose only after the private :project_web Application has its suffix.
 * Messenger is non-exported and checks the sending UID; the rendered process is not a separate UID.
 */
class ProjectWebSurfaceService : Service() {
    private var controller: ProjectWebSurfaceSessions? = null

    override fun onBind(intent: Intent): IBinder? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val current = controller ?: ProjectWebSurfaceSessions(this).also { controller = it }
        current.bind()
        return current.binder
    }

    override fun onUnbind(intent: Intent): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) controller?.unbind()
        return false
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) controller?.unbind()
        controller = null
        super.onDestroy()
    }
}

@RequiresApi(Build.VERSION_CODES.R)
private class ProjectWebSurfaceSessions(private val service: Service) {
    private val sessions = mutableMapOf<IBinder, HostedProjectSurface>()
    private val main = Handler(Looper.getMainLooper(), ::receive)
    private var accepting = false
    val binder: IBinder = Messenger(main).binder

    private fun receive(message: Message): Boolean {
        if (!accepting || message.sendingUid != Process.myUid()) return true
        val reply = message.replyTo ?: return true
        val client = reply.binder
        try {
            when (message.what) {
                ProjectWebSurfaceProtocol.OPEN -> open(client, reply, message.data)
                ProjectWebSurfaceProtocol.RESIZE -> {
                    val current = sessions[client] ?: return true
                    val width = message.data.getInt(ProjectWebSurfaceProtocol.WIDTH)
                    val height = message.data.getInt(ProjectWebSurfaceProtocol.HEIGHT)
                    check(validProjectWebSurfaceSize(width, height))
                    current.host.relayout(width, height)
                }
                ProjectWebSurfaceProtocol.CLOSE -> close(client)
                ProjectWebSurfaceProtocol.PAUSE -> {
                    val current = sessions[client] ?: return true
                    current.cancelTouch()
                    current.owner.pause()
                }
                ProjectWebSurfaceProtocol.REATTACH -> {
                    val current = sessions[client] ?: return true
                    val width = message.data.getInt(ProjectWebSurfaceProtocol.WIDTH)
                    val height = message.data.getInt(ProjectWebSurfaceProtocol.HEIGHT)
                    check(validProjectWebSurfaceSize(width, height))
                    current.host.relayout(width, height)
                    current.owner.resume()
                    current.view.postInvalidateOnAnimation()
                    publishSurface(client, reply, current.host)
                }
                ProjectWebSurfaceProtocol.TOUCH -> {
                    val current = sessions[client] ?: return true
                    val touch = readTouch(message.data) ?: return true
                    try {
                        if (current.owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                            validProjectWebTouch(touch, current.view.width, current.view.height)
                        ) {
                            if (touch.actionMasked == MotionEvent.ACTION_DOWN) current.cancelTouch()
                            if (current.touchSequence.accept(touch.actionMasked, touch.downTime)) {
                                current.view.dispatchTouchEvent(touch)
                            }
                        }
                    } finally {
                        touch.recycle()
                    }
                }
                ProjectWebSurfaceProtocol.ACTION -> {
                    val current = sessions[client] ?: return true
                    val action = message.data.getInt(ProjectWebSurfaceProtocol.ACTION_ID)
                    if (action in ProjectWebSurfaceProtocol.BACK_ACTION..ProjectWebSurfaceProtocol.DISABLE_SCRIPT_ACTION) {
                        // Drop excess taps rather than blocking the renderer or retaining unbounded work.
                        val approvedUrl = message.data.getString(ProjectWebSurfaceProtocol.APPROVED_URL)?.let(::verifiedProjectWebUrl)
                        if (action != ProjectWebSurfaceProtocol.ENABLE_SCRIPT_ACTION || approvedUrl != null) {
                            current.commands.trySend(ProjectWebSurfaceCommand(action, approvedUrl))
                        }
                    }
                }
            }
        } catch (_: RuntimeException) {
            close(client)
            send(reply, ProjectWebSurfaceProtocol.FAILED)
        } catch (_: RemoteException) {
            close(client)
        } catch (_: LinkageError) {
            close(client)
            send(reply, ProjectWebSurfaceProtocol.FAILED)
        }
        return true
    }

    private fun open(client: IBinder, reply: Messenger, request: Bundle) {
        check((service.application as? AetherApplication)?.isolatedProjectWebReady == true)
        val width = request.getInt(ProjectWebSurfaceProtocol.WIDTH)
        val height = request.getInt(ProjectWebSurfaceProtocol.HEIGHT)
        check(validProjectWebSurfaceSize(width, height))
        val url = checkNotNull(request.getString(ProjectWebSurfaceProtocol.URL)?.let(::verifiedProjectWebUrl))
        close(client)
        check(sessions.size < MaxProjectWebSurfaces)
        val display = checkNotNull(service.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY))
        val visualContext = service.createDisplayContext(display)
            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION, null)
        val themed = ContextThemeWrapper(visualContext, R.style.Theme_Aether)
        val lifecycleOwner = ProjectSurfaceOwners()
        val composeView = ComposeView(themed).apply {
            // Required for Compose's SaveableStateRegistry wrapper even though this host never
            // writes activity state to disk.
            id = android.view.View.generateViewId()
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        }
        val host = createProjectHost(themed, display, request)
        val commands = Channel<ProjectWebSurfaceCommand>(capacity = 16)
        val commandFlow = commands.receiveAsFlow()
        val death = IBinder.DeathRecipient {
            main.post { if (sessions[client]?.host === host) close(client) }
        }
        sessions[client] = HostedProjectSurface(host, composeView, lifecycleOwner, death, commands)
        client.linkToDeath(death, 0)
        val language = when (themed.resources.configuration.locales[0]?.language) {
            "zh" -> AppLanguage.SimplifiedChinese
            "fa" -> AppLanguage.Persian
            "ru" -> AppLanguage.Russian
            else -> AppLanguage.English
        }
        fun publish(code: Int, extra: Bundle) {
            if (sessions[client]?.host !== host) return
            if (!send(reply, code, extra)) main.post {
                if (sessions[client]?.host === host) close(client)
            }
        }
        composeView.setContent {
            AetherTheme(language = language) {
                // SurfaceView reveals black wherever the remote hierarchy is transparent.
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    ProjectWebBrowser(
                        initialUrl = url,
                        onUrlChanged = { target ->
                            verifiedProjectWebUrl(target)?.let { validated ->
                                publish(ProjectWebSurfaceProtocol.URL_CHANGED, Bundle().apply {
                                    putString(ProjectWebSurfaceProtocol.URL, validated)
                                })
                            }
                        },
                        onAskPage = { address ->
                            shareableProjectWebActivityUrl(address)?.let { share ->
                                scrubProjectWebDraft(themed.getString(R.string.project_browser_ask_url, share))?.let { draft ->
                                    publish(ProjectWebSurfaceProtocol.DRAFT_READY, Bundle().apply {
                                        putString(ProjectWebSurfaceProtocol.DRAFT, draft)
                                    })
                                }
                            }
                        },
                        onAddAnnotationDraft = { note ->
                            scrubProjectWebDraft(note.text)?.let { draft ->
                                publish(ProjectWebSurfaceProtocol.DRAFT_READY, Bundle().apply {
                                    putString(ProjectWebSurfaceProtocol.DRAFT, draft)
                                    putStringArrayList(ProjectWebSurfaceProtocol.SCREENSHOTS, ArrayList(note.screenshots.take(8)))
                                })
                            }
                        },
                        onEmbeddedPick = { pick ->
                            publish(ProjectWebSurfaceProtocol.PICK_READY, Bundle().apply {
                                putString(ProjectWebSurfaceProtocol.URL, pick.url)
                                val e = pick.element
                                putString(ProjectWebSurfaceProtocol.PICK_ELEMENT, org.json.JSONArray(
                                    listOf(e.tag, e.selector, e.left.toDouble(), e.top.toDouble(), e.width.toDouble(), e.height.toDouble()),
                                ).toString())
                                pick.region?.let { putIntArray(ProjectWebSurfaceProtocol.PICK_REGION, intArrayOf(it.left, it.top, it.right, it.bottom)) }
                            })
                        },
                        useProcessDataDirectory = true,
                        useEmbeddedSurface = true,
                        embeddedCommands = commandFlow,
                        onEmbeddedControls = { canBack, canForward, jsEnabled ->
                            publish(ProjectWebSurfaceProtocol.STATES, Bundle().apply {
                                putBoolean(ProjectWebSurfaceProtocol.CAN_BACK, canBack)
                                putBoolean(ProjectWebSurfaceProtocol.CAN_FORWARD, canForward)
                                putBoolean(ProjectWebSurfaceProtocol.JS_ENABLED, jsEnabled)
                            })
                        },
                    )
                }
            }
        }
        host.setView(composeView, width, height)
        lifecycleOwner.resume()
        publishSurface(client, reply, host)
    }

    @Suppress("DEPRECATION")
    private fun readTouch(data: Bundle): MotionEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        data.getParcelable(ProjectWebSurfaceProtocol.MOTION, MotionEvent::class.java)
    } else data.getParcelable(ProjectWebSurfaceProtocol.MOTION) as? MotionEvent

    private fun publishSurface(client: IBinder, reply: Messenger, host: SurfaceControlViewHost) {
        val surface = checkNotNull(host.surfacePackage)
        try {
            val delivered = send(reply, ProjectWebSurfaceProtocol.READY, Bundle().apply {
                putParcelable(ProjectWebSurfaceProtocol.PACKAGE, surface)
            })
            if (!delivered) close(client)
        } finally {
            // Messenger has marshalled its own SurfacePackage reference; keep only the view host.
            surface.release()
        }
    }

    @Suppress("DEPRECATION")
    private fun createProjectHost(context: ContextThemeWrapper, display: Display, request: Bundle): SurfaceControlViewHost {
        if (Build.VERSION.SDK_INT >= 35) {
            val input = request.getParcelable(ProjectWebSurfaceProtocol.INPUT_TOKEN, InputTransferToken::class.java)
            if (input != null) return SurfaceControlViewHost(context, display, input)
        }
        val legacy = checkNotNull(request.getBinder(ProjectWebSurfaceProtocol.TOKEN))
        return SurfaceControlViewHost(context, display, legacy)
    }

    private fun send(reply: Messenger, code: Int, payload: Bundle? = null): Boolean =
        try {
            reply.send(Message.obtain(null, code).apply {
                if (payload != null) data = payload
            })
            true
        } catch (_: RemoteException) {
            false
        }

    private fun close(client: IBinder) {
        val hosted = sessions.remove(client) ?: return
        hosted.commands.cancel()
        runCatching { client.unlinkToDeath(hosted.death, 0) }
        // Release independent resources even if a detached renderer raises during teardown.
        runCatching { hosted.owner.destroy() }
        runCatching { hosted.view.disposeComposition() }
        runCatching { hosted.host.release() }
    }

    fun bind() {
        accepting = true
    }

    fun unbind() {
        accepting = false
        sessions.keys.toList().forEach(::close)
    }
}

@RequiresApi(Build.VERSION_CODES.R)
private data class HostedProjectSurface(
    val host: SurfaceControlViewHost,
    val view: ComposeView,
    val owner: ProjectSurfaceOwners,
    val death: IBinder.DeathRecipient,
    val commands: Channel<ProjectWebSurfaceCommand>,
) {
    val touchSequence = ProjectWebTouchSequence()

    fun cancelTouch() {
        val downTime = touchSequence.clear() ?: return
        val cancel = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        try {
            view.dispatchTouchEvent(cancel)
        } finally {
            cancel.recycle()
        }
    }
}

private class ProjectSurfaceOwners : SavedStateRegistryOwner, ViewModelStoreOwner {
    override val lifecycle = LifecycleRegistry(this)
    override val viewModelStore = ViewModelStore()
    private val savedState = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = savedState.savedStateRegistry

    init {
        savedState.performAttach()
        savedState.performRestore(null)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    fun resume() { lifecycle.currentState = Lifecycle.State.RESUMED }

    fun pause() { lifecycle.currentState = Lifecycle.State.STARTED }

    fun destroy() {
        lifecycle.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}
