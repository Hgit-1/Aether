package com.zhousl.aether.ui

import org.json.JSONObject

internal const val InterruptedTurnMetadata = """{"aetherTurnInterrupted":true}"""

/** A historical interruption cannot resume over a later user message or a completed follow-up. */
internal fun List<ChatMessage>.activeInterruptedResponseId(): String? {
    val last = lastOrNull()?.takeIf { it.author == MessageAuthor.Agent } ?: return null
    if (last.isIncomplete) return last.id
    val payload = last.providerPayloadJson.takeIf(String::isNotBlank) ?: return null
    return runCatching {
        val metadata = JSONObject(payload)
        last.id.takeIf {
            metadata.optBoolean("aetherTurnInterrupted") ||
                (metadata.optJSONArray("localRecoveryOperations")?.length() ?: 0) > 0
        }
    }.getOrNull()
}

internal data class InterruptedTurnSubmission(val sessionId: String, val responseId: String, val text: String)
