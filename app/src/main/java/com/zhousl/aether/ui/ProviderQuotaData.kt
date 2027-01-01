package com.zhousl.aether.ui

import java.net.URI
import java.time.Instant
import org.json.JSONObject

internal val QuotaWindow.apiKey: String
    get() = when (this) {
        QuotaWindow.FiveHours -> "rolling"
        QuotaWindow.Week -> "weekly"
        QuotaWindow.Month -> "monthly"
    }

internal data class ProviderQuotaMeter(val remaining: Int, val resetsAt: Instant?)

internal fun parseOpenCodeQuota(json: String): Map<QuotaWindow, ProviderQuotaMeter> {
    val usage = JSONObject(json).optJSONObject("usage") ?: return emptyMap()
    return buildMap {
        QuotaWindow.entries.forEach { window ->
            val meter = usage.optJSONObject(window.apiKey) ?: return@forEach
            val used = meter.opt("percent") as? Number ?: return@forEach
            val percent = used.toDouble().takeIf { it in 0.0..100.0 && it % 1.0 == 0.0 } ?: return@forEach
            val expiry = runCatching { Instant.parse(meter.optString("resetsAt")) }.getOrNull()
            put(window, ProviderQuotaMeter(100 - percent.toInt(), expiry))
        }
    }
}

internal fun isOfficialOpenCodeGoBase(base: String): Boolean {
    if (base.isBlank()) return true // Built-in provider's default origin.
    return runCatching {
        val uri = URI(base)
        uri.scheme.equals("https", true) && uri.host.equals("opencode.ai", true) &&
            uri.userInfo == null && (uri.port == -1 || uri.port == 443) &&
            uri.query == null && uri.fragment == null &&
            uri.normalize().rawPath == uri.rawPath &&
            uri.rawPath.trimEnd('/') in setOf(
                "", "/inference/go", "/inference/go/v1",
                "/inference/go/openai", "/inference/go/openai/v1",
            )
    }.getOrDefault(false)
}
