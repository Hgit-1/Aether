package com.zhousl.aether.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhousl.aether.R
import com.zhousl.aether.runtime.AlpineRuntime
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal interface ProjectGitGraphSource {
    suspend fun graph(ref: String? = null): ProjectGitGraphData
    suspend fun commitDiff(commitId: String): String
    suspend fun currentBranch(): String? = graph().branch
    suspend fun workspaceSummary(): ProjectGitSummary = ProjectGitSummary(currentBranch(), null)
}

internal data class ProjectGitGraphData(val branch: String?, val rows: List<ProjectGitGraphRow>)
internal data class ProjectGitSummary(val branch: String?, val dirty: Boolean?)
internal data class ProjectGitGraphRow(
    val commitId: String,
    val parents: List<String>,
    val refs: List<String> = emptyList(),
    val subject: String = "",
    val author: String = "",
    val committedAt: String = "",
)

private const val MaxGraphOutput = 96_000
private const val MaxCommitDiff = 64_000
private const val MaxGraphRows = 80
private const val MaxVisibleGitLanes = 8
private val FullProjectGitCommitId = Regex("[0-9a-f]{40}(?:[0-9a-f]{24})?")

internal fun isProjectGitCommitId(input: String): Boolean = FullProjectGitCommitId.matches(input)

internal fun parseProjectGitGraph(output: String): ProjectGitGraphData {
    val source = output.lineSequence().iterator()
    val branchLine = if (source.hasNext()) source.next() else ""
    val branch = branchLine.removePrefix("branch:").takeIf { branchLine.startsWith("branch:") && it.isNotBlank() }
    val rows = mutableListOf<ProjectGitGraphRow>()
    while (source.hasNext() && rows.size < MaxGraphRows) {
        val line = source.next()
        val fields = line.split('\u001f', limit = 6)
        if (fields.size < 4 || !isProjectGitCommitId(fields[0])) continue
        val parents = fields[1].split(' ').filter(::isProjectGitCommitId).distinct().take(80)
        val refs = fields[2].split(", ").filter { it.isNotBlank() }.map {
            it.replace("refs/heads/", "").replace("refs/remotes/", "")
                .replace("tag: refs/tags/", "tag: ").replace("refs/tags/", "tag: ")
                .filterNot(Char::isISOControl).take(100)
        }.take(6)
        val author = fields.getOrNull(4)?.filterNot(Char::isISOControl)?.trim()?.take(80).orEmpty()
        val committedAt = fields.getOrNull(5)?.filterNot(Char::isISOControl)?.trim()?.take(24).orEmpty()
        rows += ProjectGitGraphRow(fields[0], parents, refs, fields[3].filterNot(Char::isISOControl).take(240), author, committedAt)
    }
    return ProjectGitGraphData(branch?.take(120), rows)
}

internal data class ProjectGitLaneRow(
    val commit: ProjectGitGraphRow,
    val lane: Int,
    val entersFromAbove: Boolean,
    val through: List<Int>,
    val parentLanes: List<Int>,
)

/** One lane per outstanding parent. A branch joins only where Git reports a shared ancestor. */
internal fun layoutProjectGitLanes(rows: List<ProjectGitGraphRow>): List<ProjectGitLaneRow> {
    val active = mutableListOf<String?>()
    fun put(id: String, preferred: Int = -1): Int {
        val existing = active.indexOf(id)
        if (existing >= 0) return existing
        val lane = if (preferred in active.indices && active[preferred] == null) preferred else active.indexOf(null)
        if (lane >= 0) {
            active[lane] = id
            return lane
        }
        active.add(id)
        return active.lastIndex
    }
    return rows.map { commit ->
        val above = active.indexOf(commit.commitId)
        val lane = if (above >= 0) above else put(commit.commitId)
        val through = active.indices.filter { it != lane && active[it] != null }
        active[lane] = null
        val parentLanes = commit.parents.mapIndexed { i, parent -> put(parent, if (i == 0) lane else -1) }
        ProjectGitLaneRow(commit, lane, above >= 0, through, parentLanes)
    }
}

// Commands never stage, update refs, check out branches or fetch missing objects.
private val ProjectGitReadPrelude = """
    set -o pipefail
    unset GIT_COMMON_DIR GIT_OBJECT_DIRECTORY GIT_ALTERNATE_OBJECT_DIRECTORIES GIT_NAMESPACE GIT_EXEC_PATH GIT_EXTERNAL_DIFF GIT_CONFIG_PARAMETERS
    export GIT_DIR=./.git GIT_WORK_TREE=. GIT_CONFIG_COUNT=0 GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null
    export GIT_OPTIONAL_LOCKS=0 GIT_TERMINAL_PROMPT=0 GIT_NO_REPLACE_OBJECTS=1 GIT_NO_LAZY_FETCH=1
    command -v git >/dev/null || exit 12
    [ -d .git ] && [ ! -L .git ] || exit 11
    for pack in .git/objects/pack/*.promisor; do [ ! -e "${'$'}pack" ] || exit 13; done
    git_read() { git --no-pager -c core.fsmonitor=false -c core.hooksPath=/dev/null -c i18n.logOutputEncoding=UTF-8 "${'$'}@"; }
""".trimIndent()

private val ProjectGitSafeRef = Regex("[A-Za-z0-9._/-]{1,140}")

internal fun projectGitRevision(ref: String?): String? {
    if (ref == null) return null
    val revision = when {
        ref == "HEAD" -> "HEAD"
        ref.startsWith("tag: ") -> "refs/tags/" + ref.removePrefix("tag: ")
        else -> "refs/heads/$ref"
    }
    if (!ProjectGitSafeRef.matches(revision) || revision.startsWith('-') || revision.startsWith('/') ||
        revision.endsWith('/') || revision.endsWith('.') || revision.endsWith(".lock") ||
        ".." in revision || "@{" in revision || "//" in revision
    ) return null
    return revision
}

private fun projectGitLogCommand(revision: String?): String {
    val format = "%H%x1f%P%x1f%D%x1f%s%x1f%an%x1f%as"
    val decorate = "--decorate=full --decorate-refs=HEAD --decorate-refs='refs/heads/*' --decorate-refs='refs/tags/*'"
    if (revision != null) {
        return "git_read log --topo-order --max-count=80 '$revision' --no-color --no-show-signature $decorate " +
            "--format='$format' -- | { head -c 96000; cat >/dev/null; }"
    }
    return """
        |if git_read rev-parse --verify --quiet HEAD >/dev/null; then
        |    git_read log --topo-order --max-count=80 --branches HEAD --no-color --no-show-signature $decorate --format='$format' -- | { head -c 96000; cat >/dev/null; }
        |else
        |    git_read log --topo-order --max-count=80 --branches --no-color --no-show-signature $decorate --format='$format' -- | { head -c 96000; cat >/dev/null; }
        |fi
    """.trimMargin()
}

internal fun projectGitGraphCommand(ref: String? = null): String {
    val revision = if (ref == null) null else projectGitRevision(ref)
    val log = projectGitLogCommand(revision)
    return ProjectGitReadPrelude + """
        |
        |branch=${'$'}(git_read symbolic-ref --quiet --short HEAD) || branch=''
        |printf 'branch:%s\n' "${'$'}branch"
        |$log
    """.trimMargin()
}

internal fun projectGitBranchCommand(): String = ProjectGitReadPrelude + """
    |
    |branch=${'$'}(git_read symbolic-ref --quiet --short HEAD) || branch=''
    |printf 'branch:%s\n' "${'$'}branch"
""".trimMargin()

internal fun projectGitSummaryCommand(): String = ProjectGitReadPrelude + """
    |
    |branch=${'$'}(git_read symbolic-ref --quiet --short HEAD) || branch=''
    |changes=${'$'}(git_read status --porcelain=v1 --ignore-submodules=all --untracked-files=normal -- . | { head -c 1; cat >/dev/null; })
    |if [ -n "${'$'}changes" ]; then dirty=1; else dirty=0; fi
    |printf 'branch:%s\ndirty:%s\n' "${'$'}branch" "${'$'}dirty"
""".trimMargin()

internal fun projectGitCommitDiffCommand(commitId: String): String {
    require(isProjectGitCommitId(commitId)) { "Expected a complete Git commit ID." }
    return ProjectGitReadPrelude + """
        |
        |[ "${'$'}(git_read cat-file -t '$commitId')" = commit ] || exit 14
        |git_read show --no-color --no-show-signature --no-ext-diff --no-textconv --diff-merges=first-parent --format=short --root '$commitId' -- | { head -c 64000; cat >/dev/null; }
    """.trimMargin()
}

internal fun alpineProjectGitGraphSource(runtime: AlpineRuntime, project: String): ProjectGitGraphSource =
    object : ProjectGitGraphSource {
        private suspend fun execute(command: String, maxChars: Int): String = withContext(Dispatchers.IO) {
            val root = runtime.resolveWorkspaceHostPath(project)?.hostFile
                ?: throw ProjectGitGraphException(ProjectGitFailure.Folder)
            val git = File(root, ".git")
            if (!git.isDirectory || git.canonicalFile != git.absoluteFile) {
                throw ProjectGitGraphException(ProjectGitFailure.Folder)
            }
            val data = JSONObject(runtime.executeCommand(command, project, 8_000))
            if (!data.optBoolean("ok")) throw ProjectGitGraphException(
                when (data.optInt("exit_code", -1)) {
                    11 -> ProjectGitFailure.Folder
                    12 -> ProjectGitFailure.MissingGit
                    13 -> ProjectGitFailure.PartialClone
                    14 -> ProjectGitFailure.Commit
                    else -> ProjectGitFailure.Load
                },
            )
            data.optString("stdout").take(maxChars)
        }

        override suspend fun graph(ref: String?): ProjectGitGraphData =
            parseProjectGitGraph(execute(projectGitGraphCommand(ref), MaxGraphOutput + 140))

        override suspend fun currentBranch(): String? =
            parseProjectGitGraph(execute(projectGitBranchCommand(), 256)).branch

        override suspend fun workspaceSummary(): ProjectGitSummary {
            val lines = execute(projectGitSummaryCommand(), 512).lineSequence().toList()
            val branch = lines.firstOrNull { it.startsWith("branch:") }?.removePrefix("branch:")
                ?.takeIf { it.isNotBlank() }?.take(120)
            val dirty = lines.firstOrNull { it.startsWith("dirty:") }?.removePrefix("dirty:")
                ?.let { if (it == "1") true else if (it == "0") false else null }
            return ProjectGitSummary(branch, dirty)
        }

        override suspend fun commitDiff(commitId: String): String =
            execute(projectGitCommitDiffCommand(commitId), MaxCommitDiff)
    }

private enum class ProjectGitFailure(val label: Int) {
    Folder(R.string.project_git_folder), MissingGit(R.string.project_git_missing),
    PartialClone(R.string.project_git_partial), Commit(R.string.project_git_commit_missing),
    Load(R.string.project_git_error),
}
private class ProjectGitGraphException(val reason: ProjectGitFailure) : Exception()

internal data class ProjectGitDiffStats(val files: Int, val added: Int, val removed: Int)

internal fun projectGitDiffStats(raw: String): ProjectGitDiffStats {
    var files = 0
    var added = 0
    var removed = 0
    var inDiff = false
    for (rawLine in raw.lineSequence()) {
        val line = rawLine.trimEnd('\r')
        if (line.startsWith("diff --git ")) {
            files++
            inDiff = true
            continue
        }
        if (!inDiff) continue
        if (line.startsWith("+++") || line.startsWith("---")) continue
        when (line.firstOrNull()) {
            '+' -> added++
            '-' -> removed++
        }
    }
    return ProjectGitDiffStats(files, added, removed)
}

private fun projectGitAvailableRefs(data: ProjectGitGraphData): List<String> =
    data.rows.flatMap { it.refs }
        .filterNot { it == "HEAD" || it.startsWith("HEAD ->") }
        .distinct().sorted()

@Composable
internal fun ProjectGitGraph(source: ProjectGitGraphSource, modifier: Modifier = Modifier, reloadToken: Int = 0) {
    val context = LocalContext.current
    var history by remember(source) { mutableStateOf<ProjectGitGraphData?>(null) }
    var selection by rememberSaveable { mutableStateOf<String?>(null) }
    var diff by remember(source) { mutableStateOf<String?>(null) }
    var graphError by remember(source) { mutableStateOf<String?>(null) }
    var diffError by remember(source) { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var refs by remember(source) { mutableStateOf<List<String>>(emptyList()) }
    var selectedRef by rememberSaveable { mutableStateOf<String?>(null) }
    var expandedCommit by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(source) {
        refs = emptyList()
        selectedRef = null
    }
    LaunchedEffect(source, reload, reloadToken, selectedRef) {
        history = null
        graphError = null
        try {
            val loaded = source.graph(selectedRef)
            history = loaded
            val found = projectGitAvailableRefs(loaded)
            refs = if (selectedRef == null || refs.isEmpty()) found else (refs + found).distinct().sorted()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            graphError = context.getString((error as? ProjectGitGraphException)?.reason?.label ?: R.string.project_git_error)
        }
    }
    LaunchedEffect(source, selection, reloadToken, reload) {
        diff = null
        diffError = null
        val commit = selection ?: return@LaunchedEffect
        try {
            diff = source.commitDiff(commit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            diffError = context.getString((error as? ProjectGitGraphException)?.reason?.label ?: R.string.project_git_error)
        }
    }

    Column(modifier.fillMaxSize()) {
        val selected = selection
        if (selected != null) {
            val stats = remember(diff) { diff?.let(::projectGitDiffStats)?.takeIf { it.files > 0 } }
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { selection = null }) { Text(stringResource(R.string.project_git_all_commits)) }
                    Text(selected.take(12), style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                            as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("commit", selected))
                    }) { Text(stringResource(R.string.project_git_copy_hash)) }
                }
                if (stats != null) Text(
                    stringResource(R.string.project_git_stats, stats.files, stats.added, stats.removed),
                    Modifier.padding(start = 12.dp, bottom = 5.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider()
            val result = diff
            when {
                diffError != null -> GraphStatus(diffError.orEmpty()) { reload++ }
                result == null -> GraphBusy()
                result.isBlank() -> GraphStatus(stringResource(R.string.project_git_empty_diff))
                else -> {
                    val lines = remember(result) { result.lineSequence().take(3_001).toList() }
                    SelectionContainer {
                        LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                            itemsIndexed(lines.take(3_000)) { _, line ->
                                val background = when {
                                    line.startsWith('+') && !line.startsWith("+++") -> MaterialTheme.colorScheme.primaryContainer
                                    line.startsWith('-') && !line.startsWith("---") -> MaterialTheme.colorScheme.errorContainer
                                    else -> MaterialTheme.colorScheme.surface
                                }
                                Text(line.take(2_000).ifEmpty { " " }, Modifier.fillMaxWidth().background(background).padding(2.dp),
                                    style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                            if (lines.size > 3_000 || result.toByteArray().size >= MaxCommitDiff - 8) {
                                item { GraphStatus(stringResource(R.string.project_git_diff_limited)) }
                            }
                        }
                    }
                }
            }
        } else {
            val current = history
            when {
                graphError != null -> GraphStatus(graphError.orEmpty()) { reload++ }
                current == null -> GraphBusy()
                else -> {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(current.branch?.let { stringResource(R.string.project_git_current, it) }
                            ?: stringResource(R.string.project_git_detached), Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = {
                            searchOpen = !searchOpen
                            if (!searchOpen) query = ""
                        }, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Rounded.Search, stringResource(R.string.project_git_search), Modifier.size(18.dp))
                        }
                    }
                    if (searchOpen) OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(120) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                        placeholder = { Text(stringResource(R.string.project_git_search_hint)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(17.dp)) },
                        singleLine = true,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    )
                    if (refs.isNotEmpty()) Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = selectedRef == null,
                            onClick = { selectedRef = null },
                            label = { Text(stringResource(R.string.project_git_all_refs)) },
                        )
                        refs.forEach { ref ->
                            FilterChip(
                                selected = selectedRef == ref,
                                onClick = { selectedRef = if (selectedRef == ref) null else ref },
                                label = { Text(ref, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                    HorizontalDivider()
                    if (current.rows.isEmpty()) GraphStatus(stringResource(R.string.project_git_empty))
                    else {
                        val layout = remember(current.rows) { layoutProjectGitLanes(current.rows) }
                        val visible = remember(layout, query) {
                            val needle = query.trim()
                            if (needle.isEmpty()) layout else layout.filter { row ->
                                val commit = row.commit
                                commit.subject.contains(needle, ignoreCase = true) ||
                                    commit.commitId.startsWith(needle, ignoreCase = true) ||
                                    commit.author.contains(needle, ignoreCase = true) ||
                                    commit.committedAt.contains(needle, ignoreCase = true) ||
                                    commit.refs.any { it.contains(needle, ignoreCase = true) }
                            }
                        }
                        val laneWidth = layout.maxOf { row ->
                            maxOf(row.lane, row.through.maxOrNull() ?: 0, row.parentLanes.maxOrNull() ?: 0)
                        } + 1
                        if (visible.isEmpty()) GraphStatus(stringResource(R.string.project_git_search_empty))
                        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                            itemsIndexed(visible, key = { _, row -> row.commit.commitId }) { _, row ->
                                val commit = row.commit
                                val isHead = commit.refs.any { it == "HEAD" || it.startsWith("HEAD -> ") }
                                val headColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
                                Row(
                                    Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 64.dp)
                                        .then(if (isHead) Modifier.background(headColor) else Modifier)
                                        .clickable { selection = commit.commitId }
                                        .padding(horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ProjectGitLaneGlyph(row, laneWidth)
                                    Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        val expanded = expandedCommit == commit.commitId
                                        Text(commit.subject.ifBlank { commit.commitId.take(12) },
                                            maxLines = if (expanded) 8 else 2,
                                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                        if (commit.subject.length > 56) Text(
                                            stringResource(if (expanded) R.string.project_git_collapse else R.string.project_git_expand),
                                            Modifier.clickable { expandedCommit = if (expanded) null else commit.commitId }
                                                .padding(vertical = 1.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        val meta = listOfNotNull(
                                            commit.commitId.take(8).takeIf(String::isNotBlank),
                                            commit.author.takeIf(String::isNotBlank),
                                            commit.committedAt.takeIf(String::isNotBlank),
                                        ).joinToString(" · ")
                                        Text(meta, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (commit.refs.isNotEmpty()) Row(
                                            Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            commit.refs.forEach { ref ->
                                                val refColor = gitLaneColor(row.lane)
                                                val shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp)
                                                Text(ref, Modifier.background(refColor.copy(alpha = 0.15f), shape)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                                    maxLines = 1, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                            item { GraphStatus(stringResource(R.string.project_git_history_limited)) }
                        }
                    }
                }
            }
        }
    }
}

private val GitLanePalette = listOf(
    Color(0xFF8C63D4), Color(0xFF29838A), Color(0xFFB35F2C), Color(0xFF576FC7),
    Color(0xFF438451), Color(0xFFB84D7D), Color(0xFF8E721F), Color(0xFF4A79A5),
)

private fun gitLaneColor(lane: Int) = GitLanePalette[lane % GitLanePalette.size]

@Composable
private fun ProjectGitLaneGlyph(row: ProjectGitLaneRow, totalLanes: Int) {
    val shownLanes = totalLanes.coerceIn(1, MaxVisibleGitLanes)
    val nodeCenter = MaterialTheme.colorScheme.surface
    Canvas(Modifier.width((shownLanes * 12 + 8).dp).fillMaxHeight()) {
        fun x(lane: Int) = (8 + lane * 12).dp.toPx()
        val middle = size.height * 0.5f
        val lineWidth = 2.dp.toPx()
        for (lane in row.through.filter { it < shownLanes }) {
            drawLine(gitLaneColor(lane), Offset(x(lane), 0f), Offset(x(lane), size.height), lineWidth)
        }
        if (row.lane >= shownLanes) return@Canvas
        val nodeX = x(row.lane)
        if (row.entersFromAbove) {
            drawLine(gitLaneColor(row.lane), Offset(nodeX, 0f), Offset(nodeX, middle), lineWidth)
        }
        row.parentLanes.filter { it < shownLanes }.forEach { parentLane ->
            val parentX = x(parentLane)
            val connection = Path().apply {
                moveTo(nodeX, middle)
                if (parentLane == row.lane) lineTo(parentX, size.height)
                else cubicTo(nodeX, middle + (size.height - middle) * .55f,
                    parentX, size.height - (size.height - middle) * .55f, parentX, size.height)
            }
            drawPath(connection, gitLaneColor(parentLane), style = Stroke(lineWidth))
        }
        drawCircle(nodeCenter, radius = 3.6.dp.toPx(), center = Offset(nodeX, middle))
        drawCircle(gitLaneColor(row.lane), radius = 3.6.dp.toPx(), center = Offset(nodeX, middle),
            style = Stroke(lineWidth))
    }
}

@Composable
private fun GraphBusy() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
private fun GraphStatus(message: String, retry: (() -> Unit)? = null) {
    Column(Modifier.padding(12.dp)) {
        Text(message, style = MaterialTheme.typography.bodyMedium)
        if (retry != null) TextButton(onClick = retry) { Text(stringResource(R.string.project_git_refresh)) }
    }
}
