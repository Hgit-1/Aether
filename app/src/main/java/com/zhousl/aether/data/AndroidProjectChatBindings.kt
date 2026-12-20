package com.zhousl.aether.data

import android.content.Context
import com.zhousl.aether.runtime.AlpineRuntime
import com.zhousl.aether.runtime.RuntimeRouter
import java.io.File
import java.util.UUID

private const val ProjectChatIdPrefix = "android-project-"

internal fun isAndroidProjectChat(sessionId: String): Boolean =
    sessionId.startsWith(ProjectChatIdPrefix)

/**
 * A missing binding is an error for a project chat, never an implicit /workspace fallback.
 * Keep this index Android-only so the shared chat schema and iOS are unchanged.
 * Call while holding the ViewModel's project-open mutex and off the main thread.
 */
internal class AndroidProjectChatBindings(context: Context) {
    private val preferences by lazy {
        context.applicationContext.getSharedPreferences("android_project_chat_bindings", Context.MODE_PRIVATE)
    }

    fun sessionIdFor(root: String): String? =
        preferences.getString(forwardKey(root), null)?.takeIf { id ->
            knownWorkspaceFor(id) == root
        }

    fun knownWorkspaceFor(sessionId: String): String? =
        if (isAndroidProjectChat(sessionId)) preferences.getString(reverseKey(sessionId), null) else null

    fun workspaceFor(sessionId: String): String? {
        if (!isAndroidProjectChat(sessionId)) return null
        return checkNotNull(knownWorkspaceFor(sessionId)) {
            "This project chat has no folder binding. Open the folder from Projects to start a new chat."
        }
    }

    fun reserveNewSession(root: String): String {
        val id = ProjectChatIdPrefix + UUID.randomUUID().toString()
        val editor = preferences.edit()
            .putString(forwardKey(root), id)
            .putString(reverseKey(id), root)
        // The forward key remembers the preferred chat; each reverse key remains valid.
        // This also preserves chats that were bound before multiple chats per folder existed.
        check(editor.commit()) { "Could not save the project folder binding." }
        return id
    }

    private fun forwardKey(root: String): String = "folder:$root"
    private fun reverseKey(id: String): String = "chat:$id"
}

internal fun RuntimeRouter.requireAndroidProjectRoot(path: String): String =
    (runtimeById(LocalRuntimeId.Alpine) as? AlpineRuntime
        ?: error("An Alpine runtime is required for project workspaces."))
        .requireAndroidProjectRoot(path)

internal fun AlpineRuntime.requireAndroidProjectRoot(path: String): String {
    val hostWorkspace = checkNotNull(resolveWorkspaceHostPath(workspaceRoot)).hostFile
    return requireAndroidProjectRoot(path, workspaceRoot, hostWorkspace)
}

/** Reject upward travel, aliases and symlink substitution instead of normalizing a new project identity. */
internal fun requireAndroidProjectRoot(path: String, guestWorkspace: String, hostWorkspace: File): String {
    val prefix = "$guestWorkspace/"
    require(path.startsWith(prefix)) { "Select a project folder inside $guestWorkspace." }
    val relativePath = path.removePrefix(prefix)
    require(relativePath.split('/').all { it.isNotBlank() && it != "." && it != ".." } &&
        relativePath.none { it.isISOControl() || it == '\\' }
    ) { "The project folder path is invalid." }
    val base = hostWorkspace.canonicalFile
    val expected = File(base, relativePath).absoluteFile
    val canonical = expected.canonicalFile
    require(canonical == expected && canonical.path.startsWith(base.path + File.separator) && canonical.isDirectory) {
        "The project folder is missing or is not a directly accessible Alpine workspace folder."
    }
    return path
}

/** Validate stored runtime before Pi's persisted session entries can replace the request runtime. */
internal fun projectTurnRuntime(projectRoot: String?, persistedRuntime: String?): LocalRuntimeId? {
    if (projectRoot == null) return null
    check(persistedRuntime.isNullOrBlank() || persistedRuntime == LocalRuntimeId.Alpine.storageValue) {
        "This project conversation cannot run outside its Alpine workspace."
    }
    return LocalRuntimeId.Alpine
}
