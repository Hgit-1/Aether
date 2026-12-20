package com.zhousl.aether.ui

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import com.zhousl.aether.data.requireAndroidProjectRoot
import com.zhousl.aether.runtime.AlpineRuntime
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val MaxHeadBytes = 1_024
private const val BranchCacheTtl = 3_000L
private const val MaxCachedBranches = 24

/** A detached, malformed or nonlocal HEAD produces no label; never invent a branch name. */
internal fun parseProjectCurrentBranch(head: String): String? {
    val line = head.trimEnd('\r', '\n')
    if (!line.startsWith("ref: refs/heads/")) return null
    val name = line.removePrefix("ref: refs/heads/")
    if (name.isEmpty() || name.length > 120 || name.endsWith('.') || "@{" in name || ".." in name ||
        name.any { it.isWhitespace() || it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() || it in "~^:?*[\\" }
    ) return null
    if (name.split('/').any { it.isEmpty() || it.startsWith('.') || it.endsWith(".lock") }) return null
    return name
}

internal fun projectWorkspaceHeaderLabel(workspace: String, branch: String?): String =
    if (branch.isNullOrEmpty()) workspace else "$workspace · $branch"

/** Small live metadata reads, independent of Git log/graph and scoped to a real bound root. */
internal class ProjectCurrentBranchReader(private val runtime: AlpineRuntime) {
    private data class Cached(val readAt: Long, val branch: String?)

    private val lock = Mutex()
    private val branches = LinkedHashMap<String, Cached>()

    suspend fun current(root: String): String? = withContext(Dispatchers.IO) {
        lock.withLock {
            val now = SystemClock.elapsedRealtime()
            branches[root]?.takeIf { now - it.readAt < BranchCacheTtl }?.let { return@withLock it.branch }
            val branch = runCatching { readLocalHead(root) }.getOrNull()
            branches.remove(root)
            branches[root] = Cached(SystemClock.elapsedRealtime(), branch)
            while (branches.size > MaxCachedBranches) branches.remove(branches.keys.first())
            branch
        }
    }

    private fun readLocalHead(root: String): String? {
        val actual = runtime.requireAndroidProjectRoot(root)
        val host = runtime.resolveWorkspaceHostPath(actual)?.hostFile ?: return null
        val metadata = File(host, ".git")
        if (!metadata.isDirectory || metadata.canonicalFile != metadata.absoluteFile) return null
        val head = File(metadata, "HEAD")
        val descriptor = Os.open(head.absolutePath, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or
            OsConstants.O_NONBLOCK or OsConstants.O_CLOEXEC, 0)
        try {
            val copy = ParcelFileDescriptor.dup(descriptor)
            ParcelFileDescriptor.AutoCloseInputStream(copy).use { input ->
                val stat = Os.fstat(copy.fileDescriptor)
                if (!OsConstants.S_ISREG(stat.st_mode) || stat.st_size !in 1..MaxHeadBytes.toLong() ||
                    Os.readlink("/proc/self/fd/${copy.fd}") != head.absolutePath
                ) return null
                val buffer = ByteArray(MaxHeadBytes + 1)
                var length = 0
                while (length < buffer.size) {
                    val count = input.read(buffer, length, buffer.size - length)
                    if (count < 0) break
                    if (count == 0) return null
                    length += count
                }
                if (length !in 1..MaxHeadBytes) return null
                val utf8 = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                return parseProjectCurrentBranch(utf8.decode(ByteBuffer.wrap(buffer, 0, length)).toString())
            }
        } finally {
            Os.close(descriptor)
        }
    }
}
