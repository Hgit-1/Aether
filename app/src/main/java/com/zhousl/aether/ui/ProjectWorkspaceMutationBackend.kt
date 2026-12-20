package com.zhousl.aether.ui

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID

internal const val WorkspaceEditLimit = 64 * 1024
internal const val WorkspaceShareLimit = 96L * 1024 * 1024

internal fun validateWorkspaceMutationName(name: String) {
    require(name.isNotEmpty() && name != "." && name != ".." && !name.equals(".git", ignoreCase = true) &&
        name.none { it == '/' || it == '\\' || it.isISOControl() } &&
        name.length <= 255 && Charsets.UTF_8.newEncoder().canEncode(name) &&
        name.toByteArray(Charsets.UTF_8).size <= 255
    ) { "Invalid project filename." }
}

internal fun decodeEditableWorkspaceFile(bytes: ByteArray): String {
    if (bytes.size > WorkspaceEditLimit || bytes.any { it == 0.toByte() }) throw WorkspaceTextUnavailable()
    return try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) { throw WorkspaceTextUnavailable() }
}

internal fun encodeEditableWorkspaceFile(contents: String): ByteArray {
    require(contents.length <= WorkspaceEditLimit && '\u0000' !in contents) {
        "Only UTF-8 text up to 64 KiB can be edited."
    }
    val encoded = Charsets.UTF_8.newEncoder()
        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        .encode(CharBuffer.wrap(contents))
    require(encoded.remaining() <= WorkspaceEditLimit) { "Only UTF-8 text up to 64 KiB can be edited." }
    return ByteArray(encoded.remaining()).also { encoded.get(it) }
}

internal class ProjectWorkspaceMutationBackend(private val base: File) {
    // Serialize app-owned mutations across independently created Workspace sources. Alpine/git
    // do not share this lock; compare the content again immediately before the replacement.
    private companion object { val mutateLock = Any() }

    fun readEditable(relative: String): WorkspaceEditableFile = withParent(relative) { _, file ->
        snapshot(file).let { WorkspaceEditableFile(it.text, it.revision) }
    }

    fun write(relative: String, expectedRevision: String, contents: String): WorkspaceEditableFile = synchronized(mutateLock) {
        val bytes = encodeEditableWorkspaceFile(contents)
        withParent(relative) { parent, file ->
            val before = snapshot(file)
            if (before.revision != expectedRevision) throw WorkspaceRevisionConflict()
            if (before.bytes.contentEquals(bytes)) return@withParent WorkspaceEditableFile(before.text, before.revision)
            val temp = siblingOf(file, ".aether-write-${UUID.randomUUID()}")
            val flags = OsConstants.O_WRONLY or OsConstants.O_CREAT or OsConstants.O_EXCL or
                OsConstants.O_NOFOLLOW or OsConstants.O_CLOEXEC
            val fd = Os.open(temp, flags, 0x180) // 0600 until the replacement is ready.
            val created = Os.fstat(fd)
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(fd)).use { output ->
                    output.write(bytes)
                    output.flush()
                    // Preserve POSIX rwx bits, not privileged special bits or stale extended attributes.
                    Os.fchmod(fd, before.stat.st_mode and 0x1ff)
                    Os.fsync(fd)
                }
                val staged = snapshot(temp)
                requireParentUnchanged(parent)
                val after = snapshot(file)
                if (after.revision != expectedRevision || !after.bytes.contentEquals(before.bytes)) {
                    throw WorkspaceRevisionConflict()
                }
                Os.rename(temp, file)
                WorkspaceEditableFile(contents, staged.revision)
            } finally {
                runCatching { Os.close(fd) }
                runCatching {
                    val found = Os.lstat(temp)
                    if (found.st_dev == created.st_dev && found.st_ino == created.st_ino) Os.remove(temp)
                }
            }
        }
    }

    fun rename(relative: String, newName: String): String = synchronized(mutateLock) {
        validateWorkspaceMutationName(newName)
        withParent(relative) { parent, file ->
            val initial = Os.lstat(file)
            require(OsConstants.S_ISREG(initial.st_mode)) { "Only regular files can be renamed." }
            if (newName == relative.substringAfterLast('/')) return@withParent relative
            val target = siblingOf(file, newName)
            requireParentUnchanged(parent)
            try {
                // Single-winner: link creates the destination only if the name is unused.
                // Unlike check-then-rename it cannot overwrite a concurrent destination.
                Os.link(file, target)
            } catch (error: ErrnoException) {
                if (error.errno == OsConstants.EEXIST) throw WorkspaceTargetExists()
                throw error
            }
            val linked = Os.lstat(target)
            try {
                requireParentUnchanged(parent)
                if (!sameInode(initial, Os.lstat(file)) || !sameInode(initial, linked)) {
                    throw WorkspaceRevisionConflict()
                }
                Os.remove(file)
            } catch (error: Exception) {
                // Never remove a name that no longer denotes the hard link created by this call.
                runCatching {
                    if (sameInode(initial, linked) && sameInode(linked, Os.lstat(target))) Os.remove(target)
                }
                throw error
            }
            listOf(relative.substringBeforeLast('/', ""), newName).filter(String::isNotEmpty).joinToString("/")
        }
    }

    fun exportShare(relative: String, destination: File, checkActive: () -> Unit) =
        exportReadOnly(relative, destination, WorkspaceShareLimit, checkActive)

    fun exportReadOnly(relative: String, destination: File, maxBytes: Long, checkActive: () -> Unit) = withParent(relative) { parent, file ->
        withRegular(file) { input, stat ->
            require(stat.st_size in 0..maxBytes) { "File exceeds the size limit." }
            requireParentUnchanged(parent)
            destination.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    checkActive()
                    val size = input.read(buffer)
                    if (size == -1) break
                    total += size
                    if (total > maxBytes) throw IOException("File exceeds the size limit.")
                    output.write(buffer, 0, size)
                }
            }
        }
    }

    private data class Parent(val canonical: File, val descriptor: ParcelFileDescriptor)
    private data class Snapshot(val bytes: ByteArray, val text: String, val stat: StructStat, val revision: String)

    private fun <T> withParent(relative: String, operation: (Parent, String) -> T): T {
        val segments = relative.split('/')
        segments.forEach(::validateWorkspaceMutationName)
        val parent = segments.dropLast(1).fold(base, ::File)
        require(parent.canonicalFile == parent && base.canonicalFile == base) { "Symbolic links are not supported." }
        val fd = Os.open(parent.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or
            OsConstants.O_NONBLOCK or OsConstants.O_CLOEXEC, 0)
        try {
            require(OsConstants.S_ISDIR(Os.fstat(fd).st_mode)) { "Project folder changed." }
            ParcelFileDescriptor.dup(fd).use { descriptor ->
                val opened = Parent(parent, descriptor)
                requireParentUnchanged(opened)
                return operation(opened, "${descriptorPath(descriptor)}/${segments.last()}")
            }
        } finally {
            Os.close(fd)
        }
    }

    private fun requireParentUnchanged(parent: Parent) {
        if (Os.readlink(descriptorPath(parent.descriptor)) != parent.canonical.path ||
            !sameInode(Os.lstat(parent.canonical.path), Os.fstat(parent.descriptor.fileDescriptor))
        ) throw IOException("Project directory changed while reading it.")
    }

    private fun <T> withRegular(file: String, operation: (InputStream, StructStat) -> T): T {
        val fd = Os.open(file, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or
            OsConstants.O_CLOEXEC or OsConstants.O_NONBLOCK, 0)
        try {
            val descriptor = ParcelFileDescriptor.dup(fd)
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                val stat = Os.fstat(descriptor.fileDescriptor)
                require(OsConstants.S_ISREG(stat.st_mode)) { "Only regular project files are supported." }
                if (!sameInode(stat, Os.lstat(file))) throw WorkspaceRevisionConflict()
                return operation(input, stat)
            }
        } finally {
            Os.close(fd)
        }
    }

    private fun snapshot(file: String): Snapshot = withRegular(file) { input, stat ->
        if (stat.st_size !in 0..WorkspaceEditLimit.toLong()) throw WorkspaceTextUnavailable()
        val scratch = ByteArray(WorkspaceEditLimit + 1)
        var count = 0
        while (count < scratch.size) {
            val read = input.read(scratch, count, scratch.size - count)
            if (read < 0) break
            count += read
        }
        val bytes = scratch.copyOf(count)
        val text = decodeEditableWorkspaceFile(bytes)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            (it.toInt() and 0xff).toString(16).padStart(2, '0')
        }
        Snapshot(bytes, text, stat, "${stat.st_dev}:${stat.st_ino}:${stat.st_mode}:$digest")
    }

    private fun descriptorPath(descriptor: ParcelFileDescriptor) = "/proc/self/fd/${descriptor.fd}"
    private fun siblingOf(file: String, name: String) = "${file.substringBeforeLast('/')}/$name"
    private fun sameInode(first: StructStat, second: StructStat) =
        first.st_dev == second.st_dev && first.st_ino == second.st_ino && first.st_mode == second.st_mode
}
