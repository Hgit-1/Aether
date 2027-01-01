package com.zhousl.aether.ui

import java.io.ByteArrayOutputStream

private const val MaxChangeChars = 128_000
private const val MaxChangeFiles = 256
private const val MaxChangeLines = 3_500
private const val MaxChangeLineChars = 2_048
private val hunkHeader = Regex("^@@ -(\\d{1,9})(?:,(\\d{1,9}))? \\+(\\d{1,9})(?:,(\\d{1,9}))? @@.*$")
private val porcelain = Regex("^([ MADRCU?!]{2}) (.+)$")

internal enum class ProjectChangeKind { Context, Added, Removed, Hunk, Note }
internal data class ProjectChangeLine(
    val kind: ProjectChangeKind,
    val text: String,
    val oldLine: Int? = null,
    val newLine: Int? = null,
)
internal data class ProjectChangedFile(
    val path: String,
    val oldPath: String?,
    val status: String?,
    val lines: List<ProjectChangeLine>,
    val indexStatus: String = "",
    val worktreeStatus: String = "",
) {
    val added = lines.count { it.kind == ProjectChangeKind.Added }
    val removed = lines.count { it.kind == ProjectChangeKind.Removed }
    val isUntracked: Boolean get() = status == "??"
    val hasStaged: Boolean get() = indexStatus.isNotEmpty() && indexStatus != " " && indexStatus != "?" && indexStatus != "!"
    val hasUnstaged: Boolean get() = worktreeStatus.isNotEmpty() && worktreeStatus != " " && worktreeStatus != "?" && worktreeStatus != "!"
    val isPartiallyStaged: Boolean get() = hasStaged && hasUnstaged
}
internal data class ProjectChanges(val files: List<ProjectChangedFile>, val limited: Boolean)
internal data class ProjectSplitLine(val old: ProjectChangeLine?, val new: ProjectChangeLine?)
private data class PorcelainEntry(val display: String, val index: String, val worktree: String, val oldPath: String?)

private data class ChangeDraft(
    var oldPath: String? = null,
    var newPath: String? = null,
    val lines: MutableList<ProjectChangeLine> = mutableListOf(),
)

internal fun parseProjectChanges(raw: String): ProjectChanges {
    val statuses = linkedMapOf<String, PorcelainEntry>()
    val patches = linkedMapOf<String, ChangeDraft>()
    var current: ChangeDraft? = null
    var oldLine = 0
    var newLine = 0
    var oldRemaining = 0
    var newRemaining = 0
    var sawPatch = false
    var limited = raw.length > MaxChangeChars

    fun finishFile() {
        val patch = current ?: return
        val path = patch.newPath ?: patch.oldPath ?: return
        if (path !in patches && patches.size >= MaxChangeFiles) limited = true
        else patches[path] = patch
    }

    for ((index, untrimmed) in raw.take(MaxChangeChars).lineSequence().withIndex()) {
        if (index >= MaxChangeLines) { limited = true; break }
        if (untrimmed.startsWith("[Preview limited;")) { limited = true; continue }
        val line = untrimmed.trimEnd('\r')
        if (line.length > MaxChangeLineChars) limited = true
        if (line.startsWith("diff --git ")) {
            finishFile()
            sawPatch = true
            val (old, new) = gitHeaderPaths(line.removePrefix("diff --git "))
            current = ChangeDraft(old, new)
            oldRemaining = 0
            newRemaining = 0
            continue
        }

        if (line.startsWith("--- ") && !sawPatch && current == null) {
            sawPatch = true
            current = ChangeDraft()
        }
        val file = current
        if (file == null) {
            val match = porcelain.matchEntire(line) ?: continue
            val rawStatus = match.groupValues[1]
            val status = rawStatus.trim()
            val names = match.groupValues[2]
            val arrow = if ('R' in status || 'C' in status) unquotedArrow(names) else -1
            val path = pathForDisplay(if (arrow >= 0) names.substring(arrow + 4) else names) ?: continue
            val old = if (arrow >= 0) pathForDisplay(names.substring(0, arrow)) else null
            val entry = PorcelainEntry(status, rawStatus.getOrNull(0)?.toString().orEmpty(), rawStatus.getOrNull(1)?.toString().orEmpty(), old)
            if (path !in statuses && statuses.size >= MaxChangeFiles) limited = true else statuses[path] = entry
            continue
        }
        val header = hunkHeader.matchEntire(line.take(MaxChangeLineChars))
        if (header != null) {
            oldLine = header.groupValues[1].toInt()
            newLine = header.groupValues[3].toInt()
            oldRemaining = header.groupValues[2].toIntOrNull() ?: 1
            newRemaining = header.groupValues[4].toIntOrNull() ?: 1
            file.lines += ProjectChangeLine(ProjectChangeKind.Hunk, cleanDiffText(line))
            continue
        }
        if (oldRemaining > 0 || newRemaining > 0) {
            when (line.firstOrNull()) {
                ' ' -> if (oldRemaining > 0 && newRemaining > 0) {
                    file.lines += ProjectChangeLine(ProjectChangeKind.Context, cleanDiffText(line.drop(1)), oldLine++, newLine++)
                    oldRemaining--; newRemaining--; continue
                }
                '-' -> if (oldRemaining > 0) {
                    file.lines += ProjectChangeLine(ProjectChangeKind.Removed, cleanDiffText(line.drop(1)), oldLine++)
                    oldRemaining--; continue
                }
                '+' -> if (newRemaining > 0) {
                    file.lines += ProjectChangeLine(ProjectChangeKind.Added, cleanDiffText(line.drop(1)), newLine = newLine++)
                    newRemaining--; continue
                }
            }
            if (line.startsWith("\\ No newline")) {
                file.lines += ProjectChangeLine(ProjectChangeKind.Note, cleanDiffText(line))
                continue
            }
        }
        when {
            line.startsWith("--- ") -> file.oldPath = pathForDisplay(line.drop(4).substringBefore('\t'), "a/")
            line.startsWith("+++ ") -> file.newPath = pathForDisplay(line.drop(4).substringBefore('\t'), "b/")
            line.startsWith("rename from ") -> file.oldPath = pathForDisplay(line.removePrefix("rename from "))
            line.startsWith("rename to ") -> file.newPath = pathForDisplay(line.removePrefix("rename to "))
            line.startsWith("copy from ") -> file.oldPath = pathForDisplay(line.removePrefix("copy from "))
            line.startsWith("copy to ") -> file.newPath = pathForDisplay(line.removePrefix("copy to "))
            line.startsWith("Binary files ") || line.startsWith("GIT binary patch") ||
                line.startsWith("old mode ") || line.startsWith("new mode ") ||
                line.startsWith("new file mode ") || line.startsWith("deleted file mode ") ||
                line.startsWith("\\ No newline") -> file.lines += ProjectChangeLine(ProjectChangeKind.Note, cleanDiffText(line))
        }
    }
    if (oldRemaining > 0 || newRemaining > 0) limited = true
    finishFile()
    if (statuses.keys.plus(patches.keys).size > MaxChangeFiles) limited = true
    return ProjectChanges(
        files = (statuses.keys + patches.keys).take(MaxChangeFiles).map { path ->
            val patch = patches[path]
            ProjectChangedFile(
                path = path,
                oldPath = (patch?.oldPath ?: statuses[path]?.oldPath)?.takeUnless { it == path },
                status = statuses[path]?.display,
                lines = patch?.lines.orEmpty(),
                indexStatus = statuses[path]?.index.orEmpty(),
                worktreeStatus = statuses[path]?.worktree.orEmpty(),
            )
        },
        limited = limited,
    )
}

/** Pair contiguous edits; context and header rows never drift across hunks. */
internal fun splitProjectChanges(lines: List<ProjectChangeLine>): List<ProjectSplitLine> = buildList {
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        if (line.kind != ProjectChangeKind.Added && line.kind != ProjectChangeKind.Removed) {
            add(ProjectSplitLine(line, line))
            index++
            continue
        }
        val old = mutableListOf<ProjectChangeLine>()
        val new = mutableListOf<ProjectChangeLine>()
        while (index < lines.size) {
            val edit = lines[index]
            when (edit.kind) {
                ProjectChangeKind.Added -> new.add(edit)
                ProjectChangeKind.Removed -> old.add(edit)
                else -> break
            }
            index++
        }
        repeat(maxOf(old.size, new.size)) { position ->
            add(ProjectSplitLine(old.getOrNull(position), new.getOrNull(position)))
        }
    }
}

private fun gitHeaderPaths(header: String): Pair<String?, String?> {
    if (header.startsWith('"')) {
        val closing = quotedEnd(header)
        if (closing > 0) return pathForDisplay(header.take(closing + 1), "a/") to
            pathForDisplay(header.drop(closing + 1).trimStart(), "b/")
    }
    val separators = Regex(" \"?b/").findAll(header).map { it.range.first }.toList()
    val separator = separators.firstOrNull { at ->
        pathForDisplay(header.take(at), "a/") == pathForDisplay(header.drop(at + 1), "b/")
    } ?: separators.firstOrNull()
    return if (separator == null) pathForDisplay(header, "a/") to null else
        pathForDisplay(header.take(separator), "a/") to pathForDisplay(header.drop(separator + 1), "b/")
}

private fun unquotedArrow(raw: String): Int {
    var quoted = false
    var escaped = false
    for (index in raw.indices) {
        if (escaped) { escaped = false; continue }
        when (raw[index]) {
            '\\' -> if (quoted) escaped = true
            '"' -> quoted = !quoted
            ' ' -> if (!quoted && raw.startsWith(" -> ", index)) return index
        }
    }
    return -1
}

private fun quotedEnd(raw: String): Int {
    var escaped = false
    for (index in 1 until raw.length) {
        if (escaped) { escaped = false; continue }
        if (raw[index] == '\\') escaped = true else if (raw[index] == '"') return index
    }
    return -1
}

private fun pathForDisplay(raw: String, stripPrefix: String = ""): String? {
    val name = if (raw.startsWith('"') && quotedEnd(raw) == raw.lastIndex) {
        val bytes = ByteArrayOutputStream()
        var index = 1
        val stop = raw.lastIndex
        while (index < stop) {
            if (raw[index] == '\\' && index + 1 < stop) {
                index++
                if (index + 2 < stop && raw.substring(index, index + 3).all { it in '0'..'7' }) {
                    bytes.write(raw.substring(index, index + 3).toInt(8))
                    index += 3
                    continue
                }
                val escaped = when (raw[index]) {
                    't' -> '\t'
                    'n' -> '\n'
                    'r' -> '\r'
                    'b' -> '\b'
                    'f' -> '\u000c'
                    'v' -> '\u000b'
                    'a' -> '\u0007'
                    else -> raw[index]
                }
                bytes.write(escaped.toString().toByteArray())
                index++
            } else {
                val start = index
                while (index < stop && raw[index] != '\\') index++
                bytes.write(raw.substring(start, index).toByteArray())
            }
        }
        bytes.toString(Charsets.UTF_8.name())
    } else raw
    return name.removePrefix(stripPrefix).takeUnless { it.isBlank() || it == "/dev/null" }
        ?.let(::cleanDiffText)
}

private fun cleanDiffText(text: String): String =
    buildString {
        text.take(MaxChangeLineChars).forEach { char ->
            when {
                char == '\t' -> append("    ")
                char.isISOControl() || char in '\u202a'..'\u202e' || char in '\u2066'..'\u2069' -> append('\ufffd')
                else -> append(char)
            }
        }
        if (text.length > MaxChangeLineChars) append('…')
    }
