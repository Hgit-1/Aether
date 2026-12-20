package com.zhousl.aether.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhousl.aether.R
import com.zhousl.aether.data.requireAndroidProjectRoot
import com.zhousl.aether.runtime.AlpineRuntime
import com.zhousl.aether.ui.theme.AetherOnSurface
import com.zhousl.aether.ui.theme.AetherOnSurfaceVariant
import com.zhousl.aether.ui.theme.AetherPrimary
import com.zhousl.aether.ui.theme.AetherSurface
import com.zhousl.aether.ui.theme.AetherSurfaceHigh
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class AndroidProjectRegistry(context: Context) {
    private val prefs = context.getSharedPreferences("android_project_workspaces_v1", Context.MODE_PRIVATE)
    var roots by mutableStateOf(prefs.getStringSet("roots", emptySet()).orEmpty().sorted())
        private set

    suspend fun add(root: String) {
        if (root in roots) return
        val updated = (roots + root).distinct().sorted()
        if (!withContext(Dispatchers.IO) { prefs.edit().putStringSet("roots", updated.toSet()).commit() }) {
            throw IOException("Could not save the project list.")
        }
        roots = updated
    }
}

internal class AlpineProjectFiles(private val runtime: AlpineRuntime, private val project: String) :
    ProjectViewerSource, ProjectViewerMutations {
    private fun projectFiles(): ProjectDirectory {
        val root = if (project == runtime.workspaceRoot) project else runtime.requireAndroidProjectRoot(project)
        val resolved = runtime.resolveWorkspaceHostPath(root)
            ?: throw IOException("Project is outside the Alpine workspace.")
        return ProjectDirectory(resolved.hostFile)
    }

    suspend fun folderPaths(relative: String): List<String> = withContext(Dispatchers.IO) {
        if (project == runtime.workspaceRoot && relative.isEmpty() &&
            runtime.resolveWorkspaceHostPath(project)?.hostFile?.exists() == false
        ) emptyList() else projectFiles().entries(relative, foldersOnly = true) { ensureActive() }.map { it.name }
    }

    override suspend fun list(relativeDirectory: String): List<ProjectViewerEntry> = withContext(Dispatchers.IO) {
        projectFiles().entries(relativeDirectory) { ensureActive() }
    }

    internal suspend fun hasGeneratedDocument(relativePath: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { projectFiles().isRegularFile(relativePath) }.getOrDefault(false)
    }

    override suspend fun read(relativePath: String): String = withContext(Dispatchers.IO) {
        projectFiles().read(relativePath)
    }

    override suspend fun exportDocument(relativePath: String, destination: File, limit: Long): Unit = withContext(Dispatchers.IO) {
        projectFiles().mutations().exportReadOnly(relativePath, destination, limit) { ensureActive() }
    }

    override suspend fun exportMedia(relativePath: String, destination: File): Unit = withContext(Dispatchers.IO) {
        projectFiles().exportMedia(relativePath, destination) { ensureActive() }
    }

    private fun mutations(): ProjectWorkspaceMutationBackend {
        require(project != runtime.workspaceRoot) { "Open a project folder before changing or sharing files." }
        return projectFiles().mutations()
    }

    override suspend fun readEditable(relativePath: String) = withContext(Dispatchers.IO) {
        mutations().readEditable(relativePath)
    }

    override suspend fun write(relativePath: String, expectedRevision: String, contents: String) =
        withContext(Dispatchers.IO) {
            mutations().write(relativePath, expectedRevision, contents)
        }

    override suspend fun rename(relativePath: String, newName: String) = withContext(Dispatchers.IO) {
        mutations().rename(relativePath, newName)
    }

    override suspend fun exportShare(relativePath: String, destination: File) = withContext(Dispatchers.IO) {
        mutations().exportShare(relativePath, destination) { ensureActive() }
    }

    override suspend fun diff(): String = withContext(Dispatchers.IO) {
        val directory = projectFiles()
        require(project != runtime.workspaceRoot && directory.hasGitDirectory()) {
            "Open a Git repository root to view its working-tree diff."
        }
        // No external diff, text conversion or hooks. Show tracked changes and untracked names only.
        val command = """set -o pipefail
            |unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE GIT_COMMON_DIR GIT_CONFIG GIT_CONFIG_COUNT GIT_CONFIG_PARAMETERS
            |export GIT_OPTIONAL_LOCKS=0 GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null GIT_TERMINAL_PROMPT=0
            |git --no-pager -c core.fsmonitor=false -c core.untrackedCache=false status --porcelain=v1 --ignore-submodules=all --untracked-files=normal | { head -c 12000; cat >/dev/null; } || exit 1
            |if git rev-parse --verify HEAD >/dev/null 2>&1; then base=HEAD; else base=--cached; fi
            |git --no-pager -c core.fsmonitor=false diff --ignore-submodules=all --no-ext-diff --no-textconv --no-color "${'$'}base" -- | { head -c 48000; cat >/dev/null; }
        """.trimMargin()
        val result = JSONObject(runtime.executeCommand(command, project, 8_000))
        if (!result.optBoolean("ok")) {
            throw IOException("Git could not read the diff. Check that Git is installed in Alpine.")
        }
        val output = result.optString("stdout")
        if (output.toByteArray().size >= 48_000) "$output\n\n[Preview limited; open files for details.]" else output
    }
}

internal class ProjectDirectory(root: File) {
    private val base = root.canonicalFile

    init { require(base.isDirectory) { "Project folder does not exist." } }

    private fun resolve(relative: String): File {
        require(relative.isEmpty() || relative.split('/').all {
            it.isNotEmpty() && it != "." && it != ".." && it != ".git" && !it.contains('\\')
        }) { "Invalid project path." }
        val requested = if (relative.isEmpty()) base else File(base, relative)
        val candidate = requested.canonicalFile
        require(candidate == requested &&
            (candidate == base || candidate.path.startsWith(base.path + File.separator))) {
            "Symbolic links and paths outside the project are not supported."
        }
        return candidate
    }

    fun entries(relative: String, foldersOnly: Boolean = false, checkActive: () -> Unit = {}): List<ProjectViewerEntry> =
        listProjectDirectoryChildren(resolve(relative), foldersOnly, checkActive)

    fun isRegularFile(relative: String): Boolean = resolve(relative).isFile

    fun read(relative: String): String {
        val file = resolve(relative)
        require(file.isFile) { "File is not available." }
        val limit = 64 * 1024
        val bytes = file.inputStream().use { input ->
            val buffer = ByteArray(limit + 1)
            var count = 0
            while (count < buffer.size) {
                val read = input.read(buffer, count, buffer.size - count)
                if (read < 0) break
                count += read
            }
            buffer.copyOf(count)
        }
        require(bytes.none { it == 0.toByte() }) { "Binary files are not supported in this viewer." }
        if (bytes.size > limit && (relative.endsWith(".html", true) || relative.endsWith(".htm", true))) {
            error("HTML is too large to preview safely (64 KiB limit).")
        }
        if (bytes.size > limit) {
            return String(bytes, 0, limit, Charsets.UTF_8) + "\n\n[Preview limited to 64 KiB.]"
        }
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    }

    fun exportMedia(relative: String, destination: File, checkActive: () -> Unit) {
        val kind = projectWorkspaceMediaKind(relative) ?: throw IOException("Unsupported media file.")
        exportProjectWorkspaceMedia(resolve(relative), destination, kind, checkActive)
    }

    fun mutations() = ProjectWorkspaceMutationBackend(base)

    fun hasGitDirectory(): Boolean {
        val directory = File(base, ".git")
        return directory.isDirectory && directory.canonicalFile == directory.absoluteFile
    }
}

@Composable
internal fun ProjectWorkspaceDialog(
    roots: List<String>,
    active: String?,
    alpineRoot: String,
    folders: AlpineProjectFiles,
    relative: String?,
    busy: Boolean,
    error: String?,
    onBrowse: (String?) -> Unit,
    onOpen: (String, Boolean) -> Unit,
    onCreate: (String, String) -> Unit,
    onResetError: () -> Unit,
    onClose: () -> Unit,
    selectExistingOnly: Boolean = false,
) {
    var naming by rememberSaveable { mutableStateOf(false) }
    var folderName by rememberSaveable { mutableStateOf("") }
    val childFolders by produceState<Result<List<String>>?>(null, folders, relative, naming) {
        value = null
        if (relative != null && !naming) {
            value = try { Result.success(folders.folderPaths(relative)) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
        }
    }
    val selected = relative.orEmpty()
    val parentLabel = if (selected.isBlank()) alpineRoot else "$alpineRoot/$selected"
    val canCreate = !busy && folderName.isNotBlank()
    val startNaming = {
        folderName = ""
        onResetError()
        naming = true
    }
    val goBack = {
        when {
            naming -> { naming = false; onResetError() }
            relative != null -> onBrowse(null)
            else -> onClose()
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) goBack() },
        containerColor = AetherSurface,
        titleContentColor = AetherOnSurface,
        textContentColor = AetherOnSurfaceVariant,
        title = {
            Text(stringResource(when {
                naming -> R.string.project_workspace_new
                selectExistingOnly -> R.string.chat_viewer_choose_folder
                relative != null -> R.string.project_workspace_folder
                else -> R.string.project_workspace_title
            }))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) CircularProgressIndicator(color = AetherPrimary, modifier = Modifier.size(22.dp))
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                when {
                    naming -> {
                        Text(stringResource(R.string.project_workspace_create_in, parentLabel), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = folderName,
                            onValueChange = { folderName = it; if (error != null) onResetError() },
                            singleLine = true,
                            enabled = !busy,
                            label = { Text(stringResource(R.string.project_workspace_folder_name)) },
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { if (canCreate) onCreate(selected, folderName) }),
                        )
                    }
                    relative != null -> {
                        Text(parentLabel)
                        if (selected.isNotEmpty()) {
                            TextButton(enabled = !busy, onClick = { onBrowse(selected.substringBeforeLast('/', "")) }) {
                                Text(stringResource(R.string.project_workspace_up))
                            }
                        }
                        if (childFolders == null && !busy) CircularProgressIndicator(modifier = Modifier.size(22.dp))
                        childFolders?.exceptionOrNull()?.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (childFolders?.getOrNull()?.isEmpty() == true) {
                            Text(stringResource(R.string.project_workspace_empty_folder), style = MaterialTheme.typography.bodySmall)
                        }
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp)) {
                            items(childFolders?.getOrNull().orEmpty(), key = { it }) { name ->
                                TextButton(enabled = !busy, onClick = { onBrowse(listOf(selected, name).filter(String::isNotBlank).joinToString("/")) }) {
                                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (!selectExistingOnly) {
                            TextButton(enabled = !busy, onClick = startNaming) { Text(stringResource(R.string.project_workspace_new)) }
                        }
                    }
                    else -> {
                        Text(
                            stringResource(if (selectExistingOnly) R.string.chat_viewer_folder_scope else R.string.project_workspace_scope),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp)) {
                            items(roots, key = { it }) { root ->
                                TextButton(enabled = !busy, onClick = { onOpen(root, false) }) {
                                    val name = root.removePrefix("$alpineRoot/")
                                    Text(if (root == active) "✓ $name" else name)
                                }
                            }
                        }
                        TextButton(enabled = !busy, onClick = { onBrowse("") }) {
                            Text(stringResource(R.string.project_workspace_existing))
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!selectExistingOnly || relative != null) Button(
                enabled = when {
                    naming -> canCreate
                    relative != null -> !busy && selected.isNotBlank()
                    else -> !busy
                },
                colors = ButtonDefaults.buttonColors(containerColor = AetherPrimary, contentColor = Color.White),
                onClick = {
                    when {
                        naming -> onCreate(selected, folderName)
                        relative != null -> onOpen("$alpineRoot/$selected", true)
                        else -> startNaming()
                    }
                },
            ) { Text(stringResource(when {
                naming -> R.string.project_workspace_create
                relative != null -> R.string.project_workspace_use_folder
                else -> R.string.project_workspace_new
            })) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = goBack) {
                Text(stringResource(if (relative == null && !naming) R.string.project_workspace_close else R.string.project_workspace_back))
            }
        },
    )
}
