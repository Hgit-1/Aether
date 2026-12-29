package com.zhousl.aether.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Only full exports may enter destructive restore. Migration readers remain best effort. */
internal fun requireFullAppBackup(root: JsonObject) {
    require(root["exportType"] == JsonPrimitive("app")) { "Select a full app backup, not a single conversation." }
    val version = root["schemaVersion"] as? JsonPrimitive
    require(version != null && !version.isString && (version.intOrNull ?: 0) in 2..SharedAppDataSchemaVersion) {
        "Unsupported backup version."
    }
    val settings = root["settings"] as? JsonObject
    require(settings != null && listOf("themeMode", "piProviderId", "providerConfigId", "modelId").any {
        (settings[it] as? JsonPrimitive)?.isString == true
    }) { "Missing backup settings." }
    val sessions = root["sessions"] as? JsonArray ?: error("Missing conversations.")
    val accounts = root["providerConfigs"] as? JsonArray ?: error("Missing provider list.")
    require(root["skillBundles"] is JsonArray) { "Missing skill list." }
    if ("extensionArchive" in root) {
        val archive = root["extensionArchive"] as? JsonObject
        require(archive != null && archive["packageSources"] is JsonArray && archive["importedBundles"] is JsonArray) {
            "Incomplete extension archive."
        }
    }
    val sessionIds = sessions.checkedIds()
    accounts.checkedIds()
    sessions.forEach { session ->
        val messages = (session as JsonObject)["messages"] as? JsonArray ?: error("Missing message list.")
        messages.checkedIds()
        messages.forEach { message ->
            val item = message as JsonObject
            require((item["text"] as? JsonPrimitive)?.isString == true &&
                (item["author"] == JsonPrimitive("User") || item["author"] == JsonPrimitive("Agent"))) {
                "Invalid chat message."
            }
        }
    }
    if ("piSessions" in root) {
        val entries = root["piSessions"] as? JsonArray ?: error("Invalid session archive.")
        require(entries.checkedIds("sessionId").all { it in sessionIds }) { "Unmatched session archive." }
        // Older Android exports include an empty string for sessions without a Pi transcript.
        entries.forEach { entry ->
            val item = entry as JsonObject
            val transcript = item["jsonl"] as? JsonPrimitive
            require(transcript != null && transcript.isString) { "Invalid session transcript." }
            if (transcript.content.isNotBlank()) {
                validateBackupTranscript(transcript.content, (item["sessionId"] as JsonPrimitive).content)
            }
        }
    }
    require(parseProviderConfigs(accounts.toString()).size == accounts.size) { "Unreadable provider configuration." }
}

// Match the bridge's JSONL checks before either platform starts writing skills or settings.
private fun validateBackupTranscript(jsonl: String, sessionId: String) {
    require(sessionId.none { it in "/\\\u0000\r\n" }) { "Invalid session ID." }
    val seen = mutableSetOf<String>()
    jsonl.lineSequence().forEachIndexed { index, line ->
        if (index > 0 && line.isBlank()) return@forEachIndexed
        val entry = Json.parseToJsonElement(line) as? JsonObject ?: error("Invalid transcript entry.")
        val type = entry["type"] as? JsonPrimitive
        val id = entry["id"] as? JsonPrimitive
        require(type != null && type.isString && id != null && id.isString && id.content.isNotEmpty())
        if (index == 0) {
            require(type.content == "session" && id.content == sessionId)
        } else {
            val parent = entry["parentId"]
            require(parent == null || parent == JsonNull ||
                (parent is JsonPrimitive && parent.isString && parent.content in seen))
            require(type.content != "session" && seen.add(id.content))
            if (type.content == "message") {
                val role = (entry["message"] as? JsonObject)?.get("role") as? JsonPrimitive
                require(role?.isString == true)
            }
        }
    }
}

private fun JsonArray.checkedIds(key: String = "id"): Set<String> {
    val ids = mutableSetOf<String>()
    for (item in this) {
        val id = (item as? JsonObject)?.get(key) as? JsonPrimitive
        require(id != null && id.isString && id.content.isNotBlank() && id.content == id.content.trim() && ids.add(id.content)) {
            "Missing or duplicate backup identifier."
        }
    }
    return ids
}
