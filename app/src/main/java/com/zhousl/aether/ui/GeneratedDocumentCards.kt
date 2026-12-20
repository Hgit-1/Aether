package com.zhousl.aether.ui

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.zhousl.aether.AetherApplication
import com.zhousl.aether.data.WorkspaceFileBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private val CandidateLink = Regex("""(?<!!)\[[^\]\r\n]{1,260}]\(\s*(?:<([^>\r\n]+)>|([^\s)]+))(?:\s+"[^"]*")?\s*\)""")
private val CandidateQuoted = Regex("""`([^`\r\n]+)`|[「『“]([^」』”\r\n]+)[」』”]""")
private val CandidatePlain = Regex("""(?<![\w./:@%?=#-])((?:[\p{L}\p{N}_,@.+%~/-]{1,220})\.(?:md|markdown|pdf|docx|xlsx|pptx|csv|tsv|txt|log|json|xml|ya?ml))(?![\w./?=#%-])""",RegexOption.IGNORE_CASE)
private val ExpectedWriteResult = Regex("""^Successfully (?:wrote|replaced|edited)\b""",RegexOption.IGNORE_CASE)
private val SupportedWriteTool = setOf("write","edit")

/** Detect explicit file references, plus real Pi write/edit results; never scrape shell commands. */
internal fun candidateGeneratedDocuments(
    root: String?, replies: List<String>, tools: List<ChatToolInvocation>,
): List<WorkspaceDocumentTarget> {
    if (root == null) return emptyList()
    val files = linkedSetOf<WorkspaceDocumentTarget>()
    fun add(raw: String) {
        if (files.size < 8) scopedWorkspaceDocument(root, raw.trim())?.let(files::add)
    }
    for (tool in tools.takeLast(24).asReversed()) {
        if (tool.isRunning || tool.toolName.lowercase() !in SupportedWriteTool ||
            !ExpectedWriteResult.containsMatchIn(tool.outputJson.trimStart().take(256)) ||
            tool.argumentsJson.length > 256 * 1024) continue
        runCatching { JSONObject(tool.argumentsJson) }.getOrNull()?.let { args ->
            args.optString("path").ifBlank { args.optString("file_path") }.takeIf(String::isNotBlank)?.let(::add)
        }
    }
    for (reply in replies.takeLast(12).asReversed()) {
        var fence: Char? = null
        for (line in reply.take(60_000).lineSequence()) {
            if (files.size >= 8) return files.toList()
            val trim = line.trimStart()
            val marker = trim.firstOrNull()
            if (marker != null && (trim.startsWith("```") || trim.startsWith("~~~"))) {
                if (fence == null) fence = marker
                else if (fence == marker && trim.all { it == marker || it.isWhitespace() }) fence = null
                continue
            }
            if (fence != null) continue
            CandidateLink.findAll(line).forEach { add(it.groupValues[1].ifBlank { it.groupValues[2] }) }
            val noLinks = CandidateLink.replace(line, " ")
            CandidateQuoted.findAll(noLinks).forEach { add(it.groupValues[1].ifBlank { it.groupValues[2] }) }
            // Never separate a URL's basename and pretend it is a local file.
            val prose = CandidateQuoted.replace(noLinks, " ").replace(Regex("(?i)[a-z][a-z0-9+.-]*://\\S+"), " ")
            CandidatePlain.findAll(prose).forEach { add(it.groupValues[1]) }
        }
    }
    return files.toList()
}

internal fun generatedDocumentSource(ctx: Context, target: WorkspaceDocumentTarget): ProjectViewerSource? {
    val runtime = (ctx.applicationContext as? AetherApplication)?.runtime ?: return null
    return if (target.isTermux) GeneratedTermuxSource(runtime.workspaceFileBridge, target.root)
    else AlpineProjectFiles(runtime.alpineRuntime, target.root)
}

private class GeneratedTermuxSource(private val bridge: WorkspaceFileBridge, private val root: String) : ProjectViewerSource {
    override suspend fun list(relativeDirectory: String): List<ProjectViewerEntry> = emptyList()
    override suspend fun read(relativePath: String): String = error("Use the scoped streaming preview.")
    override suspend fun diff(): String = ""
    override suspend fun exportDocument(relativePath: String, destination: File, limit: Long) {
        val target = requireNotNull(scopedWorkspaceDocument(root, relativePath))
        bridge.copyGeneratedWorkspaceDocument(root, target.absolutePath, destination, limit)
    }
}

@Composable
internal fun GeneratedDocumentCards(
    messages: List<ChatMessage>, workspace: String?, open: (String) -> Unit,
) {
    if (workspace == null || messages.isEmpty()) return
    val ctx = LocalContext.current.applicationContext
    val verified by key(messages, workspace) {
        produceState(emptyList<WorkspaceDocumentTarget>(), ctx) {
            val runtime = (ctx as? AetherApplication)?.runtime ?: return@produceState
            val candidates = withContext(Dispatchers.Default) {
                candidateGeneratedDocuments(workspace, messages.map { it.text }, messages.flatMap { it.toolInvocations })
                    .filterNot { target -> messages.any { message -> message.attachments.any { it.workspacePath == target.absolutePath } } }
            }
            value = if (candidates.isEmpty()) emptyList()
            else if (candidates.first().isTermux) {
                try {
                    val present = runtime.workspaceFileBridge.generatedDocumentPresence(workspace, candidates.map { it.absolutePath })
                    candidates.filterIndexed { index, _ -> index in present }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                val source = AlpineProjectFiles(runtime.alpineRuntime, candidates.first().root)
                candidates.filter { source.hasGeneratedDocument(it.relative) }
            }
        }
    }
    verified.forEach { target ->
        key(target.absolutePath) { WorkspaceDocumentCard(target) { open(target.absolutePath) } }
    }
}

internal suspend fun saveGeneratedDocument(ctx: Context, target: WorkspaceDocumentTarget, destination: android.net.Uri): Boolean {
    val source = generatedDocumentSource(ctx,target) ?: return false
    return withContext(Dispatchers.IO) {
        var cache: File? = null
        try {
            val temp = File.createTempFile("aether-export-", ".preview", ctx.cacheDir).also { cache = it }
            source.exportDocument(target.relative, temp, 48L shl 20)
            ctx.contentResolver.openOutputStream(destination,"w")?.use { output ->
                temp.inputStream().use { it.copyTo(output) }
            } == temp.length()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        } finally {
            cache?.delete()
        }
    }
}
