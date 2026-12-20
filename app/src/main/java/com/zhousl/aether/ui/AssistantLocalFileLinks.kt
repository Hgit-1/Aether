package com.zhousl.aether.ui

import android.net.Uri
import com.zhousl.aether.termux.TermuxContract

internal const val AssistantLocalFileLinkScheme = "aether-local-file"

internal fun buildAssistantLocalFileLink(path: String): String =
    "$AssistantLocalFileLinkScheme://${Uri.encode(path)}"

internal fun parseAssistantLocalFileLink(rawLink: String): String? {
    val prefix = "$AssistantLocalFileLinkScheme://"
    if (!rawLink.startsWith(prefix, ignoreCase = true)) return null
    return Uri.decode(rawLink.substring(prefix.length)).trim().ifBlank { null }
}

internal data class WorkspaceDocumentTarget(val root: String, val relative: String) {
    val absolutePath get() = "$root/$relative"
    val name get() = relative.substringAfterLast('/')
    val isTermux get() = isTermuxDocumentWorkspace(root)
}

internal fun isWorkspaceReadableDocument(path: String): Boolean =
    officeDocumentKind(path) != null || projectViewerIsMarkdown(path) ||
        path.substringAfterLast('.', "").lowercase() in setOf("txt", "csv", "tsv", "log", "json", "xml", "yaml", "yml")

internal fun scopedWorkspaceDocument(workspace: String?, raw: String): WorkspaceDocumentTarget? {
    val root = workspace?.trimEnd('/') ?: return null
    if (root != "/workspace" && !root.startsWith("/workspace/") && !isTermuxDocumentWorkspace(root)) return null
    val input = parseAssistantLocalFileLink(raw) ?: raw
    val path = if (input.startsWith("file:///", ignoreCase = true)) {
        Uri.decode(input.substring("file://".length))
    } else input
    if (path.isBlank() || path.length > 3072 || path.contains("://") || path.startsWith("~") || path.contains(':')) return null
    val relative = when {
        path.startsWith("$root/") -> path.removePrefix("$root/")
        path.startsWith('/') -> return null
        else -> path.removePrefix("./")
    }
    fun safePart(part: String) = part.isNotBlank() && !part.startsWith('.') &&
        part.none { it.isISOControl() || it == '\\' || it == '?' || it == '#' }
    if ((!isTermuxDocumentWorkspace(root) && !root.removePrefix("/").split('/').all(::safePart)) ||
        !relative.split('/').all(::safePart) ||
        !isWorkspaceReadableDocument(relative)) return null
    return WorkspaceDocumentTarget(root, relative)
}


internal fun isTermuxDocumentWorkspace(path: String): Boolean {
    val home = TermuxContract.HomeDirectory
    val perChat = "$home/.aether/workspaces/"
    return path == "$home/.aether/workspace" ||
        (path.startsWith(perChat) && path.removePrefix(perChat).matches(Regex("[A-Za-z0-9_-]{1,160}")))
}
