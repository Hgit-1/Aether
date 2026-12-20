package com.zhousl.aether.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

private val HtmlImageStart = Regex("^<(?:p|img)(?:\\s|>)", RegexOption.IGNORE_CASE)
private val HtmlImageEnd = Regex("(?:</p>|/?>)\\s*$", RegexOption.IGNORE_CASE)
private val MarkdownFence = Regex("^(`{3,}|~{3,})(.*)$")
private val ImagePreviewGate = Semaphore(2)

/** Convert isolated README image blocks into native Markdown image tokens, never into executable HTML. */
internal fun normalizeWorkspaceMarkdownImageHtml(text: String): String {
    val lines = text.lines()
    val out = ArrayList<String>(lines.size)
    var fence: String? = null
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        val marker = MarkdownFence.matchEntire(trimmed)
        if (marker != null) {
            val run = marker.groupValues[1]
            val old = fence
            if (old == null) fence = run
            else if (run.first() == old.first() && run.length >= old.length && marker.groupValues[2].isBlank()) fence = null
            out.add(line)
            i++
            continue
        }
        if (fence != null || line.startsWith("    ") || line.startsWith('\t') || !HtmlImageStart.containsMatchIn(trimmed)) {
            out.add(line)
            i++
            continue
        }
        val isParagraph = trimmed.lowercase().startsWith("<p")
        val candidate = StringBuilder()
        var replaced = false
        for (end in i until minOf(i + 6, lines.size)) {
            if (lines[end].length + candidate.length > 2_048) break
            if (candidate.isNotEmpty()) candidate.append('\n')
            candidate.append(lines[end].trim())
            if (!HtmlImageEnd.containsMatchIn(lines[end])) continue
            if (isParagraph && !lines[end].trimEnd().endsWith("</p>", ignoreCase = true)) continue
            val token = htmlImageToMarkdown(candidate.toString()) ?: break
            out.add(token)
            i = end + 1
            replaced = true
            break
        }
        if (!replaced) {
            out.add(line)
            i++
        }
    }
    return out.joinToString("\n")
}

private fun htmlImageToMarkdown(html: String): String? {
    val body = Jsoup.parseBodyFragment(html).body()
    val outer = body.children().singleOrNull() ?: return null
    if (body.childNodes().size != 1) return null
    val image = when (outer.normalName()) {
        "img" -> outer
        "p" -> {
            if (outer.hasText() || outer.attributes().any { it.key != "align" }) return null
            outer.children().singleOrNull()?.takeIf { it.normalName() == "img" } ?: return null
        }
        else -> return null
    }
    if (image.attributes().any { it.key !in setOf("src", "alt", "width", "height", "title") }) return null
    val raw = image.attr("src").trim()
    if (raw.length !in 1..1000 || raw.any { it.isISOControl() || it in "\\()<>[]\"'" }) return null
    val url = raw.replace(" ", "%20")
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val localPath = uri.path ?: return null
    if (uri.isAbsolute || uri.rawAuthority != null || uri.rawQuery != null || uri.rawFragment != null || localPath.startsWith('/')) return null
    if (projectWorkspaceMediaKind(localPath)?.isVideo != false) return null
    val alt = image.attr("alt").take(160).filterNot { it.isISOControl() || it in "[]\\<>" }
    val width = image.attr("width").toIntOrNull()?.coerceIn(24, 360)
    return "![$alt]($url)" + (width?.let { "{width=${it}dp}" } ?: "")
}

@Composable
internal fun WorkspaceMarkdownImage(source: ProjectViewerSource, path: String, url: String, alt: String, width: Int?) {
    val relative = projectMarkdownRelativeLink(path, url)
    if (relative == null || projectWorkspaceMediaKind(relative)?.isVideo != false) {
        Text(alt.take(200).ifBlank {
            androidx.compose.ui.res.stringResource(com.zhousl.aether.R.string.project_browser_markdown_image_omitted)
        }, style = MaterialTheme.typography.bodySmall)
        return
    }
    val context = LocalContext.current.applicationContext
    val preview by produceState<ImageBitmap?>(null, source, relative) {
        value = null
        var file: File? = null
        try {
            ImagePreviewGate.withPermit {
                withContext(Dispatchers.IO) { file = File.createTempFile("aether-md-raster-", ".preview", context.cacheDir) }
                val copy = checkNotNull(file)
                source.exportMedia(relative, copy)
                value = withContext(Dispatchers.IO) {
                    require(copy.length() in 1..8L * 1024 * 1024)
                    decodeBoundedProjectImage(copy, maxDimension = 720)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            value = null
        } finally {
            file?.delete()
        }
    }
    val bitmap = preview
    if (bitmap == null) {
        Text(alt.take(200).ifBlank { relative.substringAfterLast('/') }, style = MaterialTheme.typography.bodySmall)
    } else {
        val preferredWidth = width ?: bitmap.width.coerceIn(48, 360)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Image(bitmap, alt.takeIf(String::isNotBlank),
                Modifier.width(preferredWidth.coerceIn(24, 360).dp).heightIn(max = 232.dp))
        }
    }
}
