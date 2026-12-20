package com.zhousl.aether.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class WorkspaceEditableFile(val contents: String, val revision: String)

internal interface ProjectViewerMutations {
    suspend fun readEditable(relativePath: String): WorkspaceEditableFile
    suspend fun write(relativePath: String, expectedRevision: String, contents: String): WorkspaceEditableFile
    suspend fun rename(relativePath: String, newName: String): String
    suspend fun exportShare(relativePath: String, destination: File)
}

internal class WorkspaceRevisionConflict : IOException()
internal class WorkspaceTargetExists : IOException()
internal class WorkspaceTextUnavailable : IOException()

internal const val WorkspaceEditByteLimit = 64 * 1024
private const val ShareRetentionMillis = 24L * 60 * 60 * 1000

internal fun validWorkspaceLeafName(name: String): Boolean =
    name.isNotBlank() && name !in setOf(".", "..") && !name.equals(".git", ignoreCase = true) &&
        name.toByteArray(Charsets.UTF_8).size <= 255 &&
        name.none { it == '/' || it == '\\' || it.isISOControl() }

internal fun workspaceShareMime(name: String): String = when (val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
    "md", "markdown" -> "text/markdown"
    "kt", "kts", "yml", "yaml", "toml", "rs", "sh" -> "text/plain"
    else -> android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
}

private data class WorkspaceShare(val uri: Uri, val name: String)

/** Export one immutable snapshot into a provider path dedicated to deliberate workspace shares. */
internal suspend fun shareWorkspaceFile(context: Context, source: ProjectViewerMutations, relativePath: String) {
    val name = relativePath.substringAfterLast('/')
    require(validWorkspaceLeafName(name))
    val snapshot = withContext(Dispatchers.IO) {
        val cache = File(context.cacheDir, "workspace-shares")
        if (!cache.isDirectory && !cache.mkdirs() && !cache.isDirectory) throw IOException("Could not prepare file share.")
        val cutoff = System.currentTimeMillis() - ShareRetentionMillis
        cache.listFiles()?.filter { file ->
            file.name.startsWith("share-") && file.isDirectory && file.lastModified() in 1 until cutoff
        }?.forEach { it.deleteRecursively() }
        val directory = Files.createTempDirectory(cache.toPath(), "share-").toFile()
        val export = File(directory, name)
        try {
            source.exportShare(relativePath, export)
            if (!export.isFile) throw IOException("Could not export workspace file.")
            WorkspaceShare(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", export), name)
        } catch (error: Throwable) {
            directory.deleteRecursively()
            throw error
        }
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = workspaceShareMime(snapshot.name)
        putExtra(Intent.EXTRA_STREAM, snapshot.uri)
        // ClipData reliably carries the single read grant through the Android chooser.
        clipData = ClipData.newUri(context.contentResolver, snapshot.name, snapshot.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, context.getString(com.zhousl.aether.R.string.workspace_file_share)))
}
