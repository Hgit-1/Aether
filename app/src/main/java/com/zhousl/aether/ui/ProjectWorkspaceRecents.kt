package com.zhousl.aether.ui

import android.content.Context

internal const val MaxProjectRecents = 8

internal fun updateProjectRecents(current: List<String>, path: String, limit: Int = MaxProjectRecents): List<String> {
    if (limit <= 0) return emptyList()
    val clean = path.takeIf { it.isNotBlank() && it.length <= 1024 && '\n' !in it && '\r' !in it } ?: return current.take(limit)
    return (listOf(clean) + current.filterNot { it == clean }).take(limit)
}

/** Per-folder recent file paths, kept in app-private preferences; never stores file contents. */
internal class ProjectWorkspaceRecents(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("aether_project_recents_v1", Context.MODE_PRIVATE)

    fun load(scope: String): List<String> = prefs.getString(key(scope), "").orEmpty()
        .lineSequence().map(String::trim).filter { it.isNotEmpty() && it.length <= 1024 }.take(MaxProjectRecents).toList()

    fun record(scope: String, path: String): List<String> {
        val next = updateProjectRecents(load(scope), path)
        prefs.edit().putString(key(scope), next.joinToString("\n")).apply()
        return next
    }

    fun clear(scope: String) {
        prefs.edit().remove(key(scope)).apply()
    }

    private fun key(scope: String): String = "folder:$scope"
}
