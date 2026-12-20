package com.zhousl.aether.ui

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.annotation.UiThread
import androidx.webkit.JavaScriptExecutionException
import androidx.webkit.JavaScriptExecutionWorld
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewOutcomeReceiver
import java.net.URI
import java.util.Locale
import org.json.JSONArray
import org.json.JSONTokener

internal data class ProjectExternalElement(
    val tag: String, val selector: String, val left: Float, val top: Float, val width: Float, val height: Float,
)

private const val ElementWorld = "aether-element-inspector"
private const val ElementListener = "__aetherIsolatedElementReady"
private const val ElementReady = "aether-element-ready-v1"
private val ElementTag = Regex("[a-z][a-z0-9-]{0,31}")
private val StructuralStep = Regex("([a-z][a-z0-9-]{0,31}):nth-child\\(([1-9][0-9]{0,2})\\)")
private val BlockedElements = setOf("iframe", "frame", "object", "embed")
private const val MaxElementDepth = 24
private const val MaxSelectorLength = 700

internal enum class ProjectWebElementPickerMode { Unavailable, Isolated, Compatible }

internal fun projectWebElementPickerMode(
    hasCommittedPage: Boolean,
    hasIsolatedWorld: Boolean,
    pageScriptsEnabled: Boolean,
): ProjectWebElementPickerMode = when {
    !hasCommittedPage -> ProjectWebElementPickerMode.Unavailable
    hasIsolatedWorld -> ProjectWebElementPickerMode.Isolated
    pageScriptsEnabled -> ProjectWebElementPickerMode.Compatible
    else -> ProjectWebElementPickerMode.Unavailable
}

internal fun projectWebElementOrigin(raw: String?): String? {
    if (raw == null || raw.length !in 1..2_048 || raw.any { it == '\\' || it.isISOControl() }) return null
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    if (scheme !in setOf("http", "https") || uri.rawUserInfo != null) return null
    val host = uri.host?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
    val port = if (uri.port == -1) (if (scheme == "https") 443 else 80) else uri.port
    if (port !in 1..65_535) return null
    return "$scheme://$host:$port"
}

/** Android callbacks can differ by a default port, origin case, implicit slash or fragment. */
internal fun projectWebSameDocument(left: String?, right: String?): Boolean {
    fun key(raw: String?): Triple<String, String, String?>? {
        val origin = projectWebElementOrigin(raw) ?: return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        return Triple(origin, uri.rawPath.orEmpty().ifEmpty { "/" }, uri.rawQuery)
    }
    val expected = key(left) ?: return false
    return expected == key(right)
}

/** Compact, attribute-free wire response: [tag, selector, left, top, width, height]. */
internal fun parseProjectWebExternalElement(raw: String): ProjectExternalElement? {
    if (raw.length !in 1..1_024) return null
    return runCatching {
        val tokener = JSONTokener(raw)
        val array = tokener.nextValue() as? JSONArray ?: return null
        if (array.length() != 6 || tokener.nextClean() != '\u0000') return null
        val tag = array.opt(0) as? String ?: return null
        val selector = array.opt(1) as? String ?: return null
        if (!ElementTag.matches(tag) || tag in BlockedElements || selector.length !in 1..MaxSelectorLength) return null
        val steps = selector.split(" > ")
        if (steps.size !in 1..MaxElementDepth) return null
        val tags = steps.map {
            val step = StructuralStep.matchEntire(it) ?: return null
            if (step.groupValues[2].toInt() > 512) return null
            step.groupValues[1]
        }
        if (tags.first() != "html" || tags.last() != tag || tags.any { it in BlockedElements }) return null
        val bounds = (2..5).map { index ->
            (array.opt(index) as? Number)?.toFloat()?.takeIf { it.isFinite() && it in 0f..1f } ?: return null
        }
        val (left, top, width, height) = bounds
        if (width <= 0f || height <= 0f || left + width > 1.00001f || top + height > 1.00001f) return null
        ProjectExternalElement(tag, selector, left, top, width, height)
    }.getOrNull()
}

internal fun projectWebElementSelectScript(x: Float, y: Float): String? {
    // The only interpolated input is finite, bounded numeric geometry from the native tap.
    if (!x.isFinite() || !y.isFinite() || x !in 0f..1f || y !in 0f..1f) return null
    return """
        (() => {
          if (window !== window.top || !/^https?:${'$'}/.test(location.protocol)) return null;
          const root = document.documentElement;
          if (!root) return null;
          const viewport = window.visualViewport;
          const w = viewport ? viewport.width : root.clientWidth;
          const h = viewport ? viewport.height : root.clientHeight;
          const px = viewport ? viewport.offsetLeft : 0;
          const py = viewport ? viewport.offsetTop : 0;
          if (!(w > 0 && h > 0)) return null;
          const element = document.elementFromPoint(px + Math.min(${x} * w, w - 0.01),
            py + Math.min(${y} * h, h - 0.01));
          if (!element) return null;
          const blocked = /^(iframe|frame|object|embed)${'$'}/;
          const structural = [];
          for (let node = element; node; node = node.parentElement) {
            const name = node.localName;
            if (structural.length >= ${MaxElementDepth} || !/^[a-z][a-z0-9-]{0,31}${'$'}/.test(name) || blocked.test(name)) return null;
            let nth = 1;
            for (let sib = node.previousElementSibling; sib; sib = sib.previousElementSibling) if (++nth > 512) return null;
            structural.unshift(name + ':nth-child(' + nth + ')');
          }
          if (!structural[0].startsWith('html:nth-child(')) return null;
          const rect = element.getBoundingClientRect();
          const unit = (n) => Math.max(0, Math.min(1, n));
          const left = unit((rect.left - px) / w), top = unit((rect.top - py) / h);
          const width = unit((rect.right - px) / w) - left, height = unit((rect.bottom - py) / h) - top;
          if (!(width > 0 && height > 0)) return null;
          const selector = structural.join(' > ');
          if (selector.length > ${MaxSelectorLength}) return null;
          return [element.localName, selector, left, top, width, height];
        })()
    """.trimIndent()
}

private val IsolatedReadyScript = """
    (() => {
      if (window === window.top && /^https?:${'$'}/.test(location.protocol)) {
        const bridge = globalThis.$ElementListener;
        if (bridge) bridge.postMessage('$ElementReady');
      }
    })()
""".trimIndent()

/**
 * For an already-isolated preview: prefer the isolated-world handshake. An older provider
 * may run a single geometry query in the page world on a user tap, only if site JS is already
 * enabled. That result is untrusted annotation metadata, not a bridge or a command.
 * Install before navigation; wire top-level start/commit events and close before destroy.
 */
@UiThread
internal class ProjectWebElementBridge(
    private val view: WebView,
    private val onMode: (ProjectWebElementPickerMode) -> Unit,
) : AutoCloseable {
    private data class Binding(val origin: String, val proxy: JavaScriptReplyProxy)
    private data class Request(val callback: (ProjectExternalElement?) -> Unit, val expire: Runnable)

    private val handler = Handler(Looper.getMainLooper())
    private var world: JavaScriptExecutionWorld? = null
    private var script: ScriptHandler? = null
    private var candidate: Binding? = null
    private var confirmed: Binding? = null
    private var confirming: Binding? = null
    private var committedOrigin: String? = null
    private var outstanding: Request? = null
    private var generation = 0L
    private var active = false
    private var closed = false

    init {
        onMode(ProjectWebElementPickerMode.Unavailable)
        val supported = runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD)
        }.getOrDefault(false)
        if (supported) {
            try {
                val isolatedWorld = WebViewCompat.getExecutionWorld(view, ElementWorld)
                world = isolatedWorld
                // WebKit uses "*" for all hosts. Script and native independently restrict
                // activation to the committed top-level HTTP(S) origin.
                val originRules = setOf("*")
                WebViewCompat.addWebMessageListener(view, ElementListener, originRules, isolatedWorld) { sender, message, origin, main, proxy ->
                    if (active && !closed && sender === view && main &&
                        message.type == WebMessageCompat.TYPE_STRING && message.data == ElementReady
                    ) {
                        projectWebElementOrigin(origin.toString())?.let { actual ->
                            val binding = Binding(actual, proxy)
                            candidate = binding
                            confirmWhenCurrent(binding)
                        }
                    }
                }
                script = WebViewCompat.addJavaScriptOnEvent(
                    view, IsolatedReadyScript, WebViewCompat.INJECTION_EVENT_DOCUMENT_END, originRules, isolatedWorld,
                )
                active = true
            } catch (_: RuntimeException) {
                cleanupRegistration()
            }
        }
    }

    fun pageStarted() {
        generation++
        committedOrigin = null
        candidate = null
        confirmed = null
        confirming = null
        onMode(ProjectWebElementPickerMode.Unavailable)
        complete(null)
    }

    fun pageCommitted(url: String?) {
        if (closed) return
        val committedUrl = url ?: return
        val origin = projectWebElementOrigin(committedUrl) ?: return
        val current = view.url ?: return
        if (!projectWebSameDocument(committedUrl, current)) return
        committedOrigin = origin
        onMode(selectionMode())
        candidate?.let(::confirmWhenCurrent)
    }

    private fun canQueryCurrentPage(): Boolean =
        !closed && committedOrigin != null && committedOrigin == projectWebElementOrigin(view.url)

    private fun selectionMode(): ProjectWebElementPickerMode = projectWebElementPickerMode(
        hasCommittedPage = canQueryCurrentPage(),
        hasIsolatedWorld = confirmed?.let(::isCurrent) == true,
        pageScriptsEnabled = view.settings.javaScriptEnabled,
    )

    private fun confirmWhenCurrent(binding: Binding) {
        if (confirmed === binding || confirming === binding || !isCurrent(binding)) return
        confirming = binding
        val previous = generation
        try {
            // The isolated world is the only control path, whether page scripts are enabled or not.
            binding.proxy.executeJavaScript("true", object : WebViewOutcomeReceiver<String, JavaScriptExecutionException> {
                override fun onResult(result: String) {
                    if (confirming === binding) confirming = null
                    if (result == "true" && generation == previous && candidate === binding && isCurrent(binding)) {
                        confirmed = binding
                        onMode(ProjectWebElementPickerMode.Isolated)
                    }
                }
                override fun onError(error: JavaScriptExecutionException) {
                    if (confirming === binding) confirming = null
                }
            })
        } catch (_: RuntimeException) {
            if (confirming === binding) confirming = null
            // A user tap can still use read-only compatibility mode if site JS is enabled.
        }
    }

    private fun isCurrent(binding: Binding): Boolean =
        !closed && active && binding.origin == committedOrigin &&
            binding.origin == projectWebElementOrigin(view.url)

    fun select(xFraction: Float, yFraction: Float, onResult: (ProjectExternalElement?) -> Unit) {
        val binding = confirmed
        val command = projectWebElementSelectScript(xFraction, yFraction)
        val mode = selectionMode()
        val url = view.url
        if (command == null || mode == ProjectWebElementPickerMode.Unavailable || url == null) {
            onResult(null)
            return
        }
        complete(null)
        val previous = generation
        lateinit var request: Request
        request = Request(onResult, Runnable { if (outstanding === request) complete(null) })
        outstanding = request
        handler.postDelayed(request.expire, 1_500L)

        fun currentDocument(): Boolean = generation == previous &&
            projectWebSameDocument(url, view.url) && canQueryCurrentPage()

        fun compatible() {
            if (outstanding !== request) return
            if (!currentDocument() || !view.settings.javaScriptEnabled) {
                complete(null)
                return
            }
            try {
                // One fallback geometry query on this same tap and document. No app object or page listener.
                view.evaluateJavascript(command) { raw ->
                    if (outstanding === request) complete(
                        raw?.takeIf { currentDocument() && view.settings.javaScriptEnabled }
                            ?.let(::parseProjectWebExternalElement),
                    )
                }
            } catch (_: RuntimeException) {
                if (outstanding === request) complete(null)
            }
        }

        if (mode == ProjectWebElementPickerMode.Isolated && binding != null) {
            try {
                binding.proxy.executeJavaScript(command, object : WebViewOutcomeReceiver<String, JavaScriptExecutionException> {
                    override fun onResult(result: String) {
                        if (outstanding !== request) return
                        val valid = currentDocument() && confirmed === binding && isCurrent(binding)
                        if (!valid) { complete(null); return }
                        // A legitimate "null" means no supported target; don't re-query the
                        // page world. Compatibility is only for actual execution failure.
                        complete(parseProjectWebExternalElement(result))
                    }

                    override fun onError(error: JavaScriptExecutionException) = compatible()
                })
            } catch (_: RuntimeException) {
                compatible()
            }
        } else if (mode == ProjectWebElementPickerMode.Compatible) {
            compatible()
        } else complete(null)
    }

    private fun complete(result: ProjectExternalElement?) {
        val request = outstanding ?: return
        outstanding = null
        handler.removeCallbacks(request.expire)
        request.callback(result)
    }

    override fun close() {
        if (closed) return
        closed = true
        pageStarted()
        cleanupRegistration()
    }

    private fun cleanupRegistration() {
        active = false
        runCatching { script?.remove() }
        runCatching { world?.let { WebViewCompat.removeWebMessageListener(view, it, ElementListener) } }
        script = null
        world = null
    }
}
