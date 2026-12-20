package com.zhousl.aether.data

import com.zhousl.aether.runtime.AlpineRuntime
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.text.Normalizer

/** Creates a single explicitly named project folder without shell commands or replacing entries. */
internal fun AlpineRuntime.createAetherProjectFolder(parentRelative: String, requestedName: String): String {
    val workspace = checkNotNull(resolveWorkspaceHostPath(workspaceRoot)).hostFile
    return createAetherProjectFolder(workspace, workspaceRoot, parentRelative, requestedName)
}

internal fun createAetherProjectFolder(
    workspace: File,
    guestRoot: String,
    parentRelative: String,
    requestedName: String,
): String {
    val name = Normalizer.normalize(requestedName.trim(), Normalizer.Form.NFC)
    require(name.isNotBlank() && !name.startsWith('.') &&
        name.none { it == '/' || it == '\\' || it.isISOControl() } &&
        name.toByteArray(Charsets.UTF_8).size <= 180
    ) { "Invalid project folder name." }

    val base = workspace.absoluteFile
    require(base.canonicalFile == base) { "The workspace cannot be a symbolic link." }
    val parentGuest = if (parentRelative.isEmpty()) guestRoot else "$guestRoot/$parentRelative"
    val parent = if (parentRelative.isEmpty()) {
        Files.createDirectories(base.toPath())
        base
    } else {
        requireAndroidProjectRoot(parentGuest, guestRoot, base)
        File(base, parentRelative)
    }
    require(parent.canonicalFile == parent.absoluteFile &&
        Files.isDirectory(parent.toPath(), LinkOption.NOFOLLOW_LINKS)) { "Invalid project parent." }
    // mkdir is the conflict check: an existing directory, file, or symlink is never replaced.
    Files.createDirectory(File(parent, name).toPath())
    val result = "$parentGuest/$name"
    return requireAndroidProjectRoot(result, guestRoot, base)
}
