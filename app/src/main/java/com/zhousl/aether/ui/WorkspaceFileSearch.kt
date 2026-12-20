package com.zhousl.aether.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal data class WorkspaceFileSearchResult(
    val files: List<String>,
    val searchedFolders: Int,
    val unreadableFolders: Int,
    val limited: Boolean,
    val timedOut: Boolean,
)

internal val WorkspaceSearchExcludedFolders = setOf(".git", ".gradle", "node_modules", "build", "target", "vendor")

internal suspend fun searchWorkspaceFileNames(
    source: ProjectViewerSource,
    term: String,
    timeLimitMillis: Long = 2_500,
): WorkspaceFileSearchResult {
    val queue = ArrayDeque<Pair<String, Int>>().apply { add("" to 0) }
    var scanned = 0
    var unreadable = 0
    var limited = false
    val matches = mutableListOf<String>()
    val result = withTimeoutOrNull(timeLimitMillis) {
        while (scanned + unreadable < 10 && queue.isNotEmpty()) {
            val (folder, depth) = queue.removeFirst()
            val entries = try {
                source.list(folder)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                unreadable++
                continue
            }
            scanned++
            if (entries.size >= 250) limited = true
            for (item in entries.take(250)) {
                val path = projectViewerChildPath(folder, item.name) ?: continue
                if (item.isDirectory) {
                    if (item.name in WorkspaceSearchExcludedFolders) continue
                    if (depth < 3 && queue.size < 24) queue.addLast(path to depth + 1) else limited = true
                } else if (path.contains(term, ignoreCase = true)) {
                    if (matches.size < 8) matches.add(path) else limited = true
                }
            }
        }
        true
    }
    return WorkspaceFileSearchResult(matches.toList(), scanned, unreadable, limited || queue.isNotEmpty(), result == null)
}
