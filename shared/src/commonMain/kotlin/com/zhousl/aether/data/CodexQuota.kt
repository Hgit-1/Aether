package com.zhousl.aether.data

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.json.*
import kotlin.math.roundToInt

internal data class CodexWindow(val minutes: Int, val remaining: Int, val resetAt: Long)

private data class CachedCodexQuota(val windows: List<CodexWindow>, val fetchedAt: Long)
private const val CodexQuotaCacheTtlMillis = 300_000L
private val codexQuotaCache = mutableMapOf<String, Pair<Int, CachedCodexQuota>>()

/** Keeps a short-lived, credential-fingerprinted in-memory snapshot; never persists tokens or responses. */
internal fun cachedCodexWindows(account: LlmProviderConfig, now: Long): Pair<List<CodexWindow>, Long>? {
    val cached = codexQuotaCache[account.id] ?: return null
    if (cached.first != account.oauthCredentialJson.hashCode() ||
        now - cached.second.fetchedAt !in 0..CodexQuotaCacheTtlMillis
    ) return null
    val valid = cached.second.windows.filter { it.resetAt > now }
    return valid.takeIf { it.isNotEmpty() }?.let { it to cached.second.fetchedAt }
}

internal fun cacheCodexWindows(account: LlmProviderConfig, windows: List<CodexWindow>, fetchedAt: Long) {
    codexQuotaCache[account.id] = account.oauthCredentialJson.hashCode() to CachedCodexQuota(windows, fetchedAt)
}

internal fun clearCodexQuotaCache() {
    codexQuotaCache.clear()
}

internal fun parseCodexWindows(body: String, now: Long): List<CodexWindow> {
    val root = Json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
    val limits = root["rate_limit"] as? JsonObject ?: return emptyList()
    return listOf("primary_window", "secondary_window").mapNotNull { key ->
        val row = limits[key] as? JsonObject ?: return@mapNotNull null
        val used = (row["used_percent"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        val duration = (row["limit_window_seconds"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
        val reset = (row["reset_at"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
        if (used !in 0.0..100.0 || duration < 60 || reset !in 1..(Long.MAX_VALUE / 1000) || reset * 1000 <= now) {
            return@mapNotNull null
        }
        CodexWindow(duration / 60, (100 - used).roundToInt(), reset * 1000)
    }.sortedBy { it.minutes }
}

internal fun LlmProviderConfig.supportsCodexUsage(): Boolean = isEnabled && piProviderId == "openai-codex" &&
    authMethod == ProviderAuthMethod.OAuth && baseUrl.trim().trimEnd('/') in setOf("", "https://chatgpt.com/backend-api")

// The subscription endpoint belongs to ChatGPT, not arbitrary OpenAI-compatible API hosts.
// Never send a refresh token, custom headers, or the vendor's raw response to the UI.
internal suspend fun fetchCodexWindows(account: LlmProviderConfig): List<CodexWindow> {
    require(account.supportsCodexUsage())
    val auth = Json.parseToJsonElement(account.oauthCredentialJson).jsonObject
    val access = auth["access"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val id = auth["accountId"]?.jsonPrimitive?.contentOrNull.orEmpty()
    require(access.isNotBlank() && access.none(Char::isWhitespace) && id.matches(Regex("[A-Za-z0-9_-]{1,128}")))
    require((auth["expires"]?.jsonPrimitive?.longOrNull ?: Long.MAX_VALUE) > platformCurrentTimeMillis())
    val client = HttpClient {
        followRedirects = false
        install(HttpTimeout) { requestTimeoutMillis = 10_000 }
    }
    return try {
        val response = client.get("https://chatgpt.com/backend-api/wham/usage") {
            header("Authorization", "Bearer $access")
            header("ChatGPT-Account-Id", id)
            header("Accept", "application/json")
        }
        check(response.status.isSuccess())
        parseCodexWindows(response.bodyAsText(), platformCurrentTimeMillis()).also { check(it.isNotEmpty()) }
    } finally {
        client.close()
    }
}
