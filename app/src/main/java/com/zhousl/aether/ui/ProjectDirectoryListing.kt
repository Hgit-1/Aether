package com.zhousl.aether.ui

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.PriorityQueue

/** Overflow sentinel lets the viewer distinguish exactly 1000 from a truncated listing. */
internal const val ProjectDirectoryReturnedEntries = 1001

private data class DirectoryCandidate(val entry: ProjectViewerEntry, val sortKey: String)
private val directoryOrder = compareBy<DirectoryCandidate>({ !it.entry.isDirectory }, { it.sortKey }, { it.entry.name })

internal fun listProjectDirectoryChildren(
    folder: File,
    foldersOnly: Boolean,
    checkActive: () -> Unit = {},
    inspect: (File) -> ProjectViewerEntry? = ::inspectProjectDirectoryChild,
): List<ProjectViewerEntry> {
    val first = PriorityQueue(ProjectDirectoryReturnedEntries, directoryOrder.reversed())
    Files.newDirectoryStream(folder.toPath()).use { children ->
        for (path in children) {
            checkActive()
            val file = path.toFile()
            if (file.name == ".git") continue
            val entry = inspect(file) ?: continue
            if (foldersOnly && !entry.isDirectory) continue
            val candidate = DirectoryCandidate(entry, entry.name.lowercase())
            if (first.size < ProjectDirectoryReturnedEntries) {
                first.add(candidate)
            } else if (directoryOrder.compare(candidate, first.peek()) < 0) {
                first.poll()
                first.add(candidate)
            }
        }
    }
    return first.sortedWith(directoryOrder).map { it.entry }
}

internal fun inspectProjectDirectoryChild(file: File): ProjectViewerEntry? {
    return try {
        // Read type once, and keep the existing canonical/ancestor check. The non-following
        // lookup also rejects same-directory links rather than classifying their targets.
        val attributes = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if ((!attributes.isDirectory && !attributes.isRegularFile) ||
            file.canonicalFile != file.absoluteFile
        ) null else ProjectViewerEntry(file.name, attributes.isDirectory)
    } catch (_: IOException) {
        // An entry may disappear between enumerating names and reading metadata.
        null
    }
}
