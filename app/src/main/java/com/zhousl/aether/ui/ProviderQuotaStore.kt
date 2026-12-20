package com.zhousl.aether.ui

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.zhousl.aether.data.LlmProviderConfig
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val quotaFreshFor: Duration = Duration.ofMinutes(15)
private const val MaxQuotaCacheBytes = 4096

internal data class OpenCodeQuotaSnapshot(
    val meters: Map<QuotaWindow, ProviderQuotaMeter> = emptyMap(),
    val lastRefresh: Instant? = null,
) {
    fun currentMeter(window: QuotaWindow, now: Instant): ProviderQuotaMeter? {
        val checkedAt = lastRefresh ?: return null
        if (now < checkedAt || now >= checkedAt.plus(quotaFreshFor)) return null
        return meters[window]?.takeIf { it.resetsAt?.isAfter(now) == true }
    }

    fun nextRefreshBoundary(now: Instant): Instant? =
        (meters.values.mapNotNull { it.resetsAt } + listOfNotNull(lastRefresh?.plus(quotaFreshFor)))
            .filter { it.isAfter(now) }.minOrNull()
}

internal class OpenCodeQuotaCache(
    private val directory: File,
    private val credentialTag: (String) -> String,
) {
    private val writes = Mutex()
    val revision = MutableStateFlow(0L)

    private fun file(scope: LlmProviderConfig): AtomicFile {
        val name = MessageDigest.getInstance("SHA-256").digest(scope.id.toByteArray(Charsets.UTF_8)).hex()
        return AtomicFile(File(directory, "$name.json"))
    }

    private fun tag(scope: LlmProviderConfig, legacy: Boolean = false): String? {
        val credential = scope.openCodeQuotaCredential() ?: return null
        // Length-delimit fields. V2 excludes mutable metadata such as the last settings edit.
        // The domain marker ensures this cannot be confused with a previous account tag.
        val fields = buildList {
            if (!legacy) add("aether-opencode-quota-scope-v2")
            addAll(listOf(
                scope.id, scope.providerId, scope.piProviderId, scope.baseUrl, scope.authMethod.name,
                scope.createdAtMillis.toString(),
            ))
            if (legacy) add(scope.updatedAtMillis.toString())
            add(credential)
        }
        return credentialTag(fields.joinToString("") { "${it.length}:$it" })
    }

    suspend fun load(scope: LlmProviderConfig): OpenCodeQuotaSnapshot =
        withContext(Dispatchers.IO) {
            writes.withLock {
                runCatching {
                    val expectedTag = tag(scope) ?: return@runCatching OpenCodeQuotaSnapshot()
                    val record = file(scope)
                    val cached = readVerified(record, scope, expectedTag) ?: return@runCatching OpenCodeQuotaSnapshot()
                    // A verified v1 snapshot is usable even if the atomic migration cannot write.
                    // V1 did not store its revision: a mismatch is unverified and remains untouched.
                    if (cached.legacy) runCatching { write(record, expectedTag, cached.snapshot) }
                    cached.snapshot
                }.getOrDefault(OpenCodeQuotaSnapshot())
            }
        }

    private data class VerifiedCache(val snapshot: OpenCodeQuotaSnapshot, val legacy: Boolean)

    private fun readVerified(record: AtomicFile, scope: LlmProviderConfig, stableTag: String): VerifiedCache? {
        val raw = readRaw(record) ?: return null
        val stable = decodeOpenCodeQuotaSnapshot(raw, stableTag)
        if (stable.lastRefresh != null) return VerifiedCache(stable, legacy = false)
        val legacyTag = tag(scope, legacy = true) ?: return null
        val legacy = decodeOpenCodeQuotaSnapshot(raw, legacyTag)
        return if (legacy.lastRefresh != null) VerifiedCache(legacy, legacy = true) else null
    }

    private fun readRaw(record: AtomicFile): String? = runCatching {
        record.openRead().use { input ->
            val bytes = ByteArray(MaxQuotaCacheBytes + 1)
            var count = 0
            while (count < bytes.size) {
                val read = input.read(bytes, count, bytes.size - count)
                if (read <= 0) break
                count += read
            }
            if (count > MaxQuotaCacheBytes) return@runCatching null
            bytes.decodeToString(endIndex = count)
        }
    }.getOrNull()

    private fun write(record: AtomicFile, tag: String, snapshot: OpenCodeQuotaSnapshot): Boolean {
        val payload = encodeOpenCodeQuotaSnapshot(tag, snapshot)
        val bytes = payload.toByteArray(Charsets.UTF_8)
        // Do not replace a previously verified record with out-of-range or oversized data.
        if (bytes.size > MaxQuotaCacheBytes || decodeOpenCodeQuotaSnapshot(payload, tag) != snapshot) return false
        if (!directory.isDirectory && !directory.mkdirs()) return false
        val stream = record.startWrite()
        try {
            stream.write(bytes)
            record.finishWrite(stream)
        } catch (error: Exception) {
            record.failWrite(stream)
            throw error
        }
        return readRaw(record)?.let { decodeOpenCodeQuotaSnapshot(it, tag) } == snapshot
    }

    suspend fun save(scope: LlmProviderConfig, snapshot: OpenCodeQuotaSnapshot): Boolean =
        withContext(Dispatchers.IO) {
            writes.withLock {
                if (snapshot.lastRefresh == null || snapshot.meters.isEmpty()) return@withLock false
                try {
                    val accountTag = tag(scope) ?: return@withLock false
                    val record = file(scope)
                    val known = readVerified(record, scope, accountTag)?.snapshot?.lastRefresh
                    if (known != null && snapshot.lastRefresh < known) return@withLock true
                    if (!write(record, accountTag, snapshot)) return@withLock false
                    revision.update { it + 1 }
                    true
                } catch (_: Exception) {
                    false
                }
            }
        }
}

internal fun encodeOpenCodeQuotaSnapshot(tag: String, snapshot: OpenCodeQuotaSnapshot): String =
    JSONObject().apply {
        put("scope", tag)
        put("checkedAt", requireNotNull(snapshot.lastRefresh).toString())
        put("windows", JSONObject().apply {
            snapshot.meters.forEach { (window, meter) ->
                put(window.apiKey, JSONObject().apply {
                    put("left", meter.remaining)
                    meter.resetsAt?.let { put("resetsAt", it.toString()) }
                })
            }
        })
    }.toString()

internal fun decodeOpenCodeQuotaSnapshot(raw: String, tag: String): OpenCodeQuotaSnapshot = runCatching {
    if (raw.length > MaxQuotaCacheBytes) return@runCatching OpenCodeQuotaSnapshot()
    val data = JSONObject(raw)
    if (data.optString("scope") != tag) return@runCatching OpenCodeQuotaSnapshot()
    val checkedAt = Instant.parse(data.getString("checkedAt"))
    val windows = data.getJSONObject("windows")
    val parsed = buildMap {
        QuotaWindow.entries.forEach { window ->
            val item = windows.optJSONObject(window.apiKey) ?: return@forEach
            val left = (item.opt("left") as? Int)?.takeIf { it in 0..100 } ?: return@forEach
            val resetsAt = item.optString("resetsAt").takeIf(String::isNotBlank)?.let(Instant::parse)
            put(window, ProviderQuotaMeter(left, resetsAt))
        }
    }
    if (parsed.isEmpty()) OpenCodeQuotaSnapshot() else OpenCodeQuotaSnapshot(parsed, checkedAt)
}.getOrDefault(OpenCodeQuotaSnapshot())

private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

internal object OpenCodeQuotaCacheProvider {
    private const val alias = "aether_opencode_quota_scope_v1"
    private var instance: OpenCodeQuotaCache? = null

    @Synchronized
    fun get(context: Context): OpenCodeQuotaCache = instance ?: OpenCodeQuotaCache(
        File(context.noBackupFilesDir, "open_code_quota_v1"), ::accountTag,
    ).also { instance = it }

    private fun accountTag(value: String): String {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setDigests(KeyProperties.DIGEST_SHA256).build())
                generateKey()
            }
        return Mac.getInstance("HmacSHA256").run {
            init(key)
            doFinal(value.toByteArray(Charsets.UTF_8)).hex()
        }
    }
}

@Composable
internal fun rememberOpenCodeQuotaCache(): OpenCodeQuotaCache {
    val context = LocalContext.current.applicationContext
    return remember(context) { OpenCodeQuotaCacheProvider.get(context) }
}

private class ScopedQuotaSnapshot(val scope: LlmProviderConfig, val snapshot: OpenCodeQuotaSnapshot)

@Composable
internal fun rememberStoredOpenCodeQuota(
    account: LlmProviderConfig?,
    cache: OpenCodeQuotaCache,
): OpenCodeQuotaSnapshot {
    val revision by cache.revision.collectAsState()
    val stored by produceState<ScopedQuotaSnapshot?>(null, account, cache, revision) {
        value = account?.let { ScopedQuotaSnapshot(it, cache.load(it)) }
    }
    // produceState may still hold the previous account value while the new read starts.
    return stored?.takeIf { it.scope == account }?.snapshot ?: OpenCodeQuotaSnapshot()
}

@Composable
internal fun rememberQuotaTime(snapshot: OpenCodeQuotaSnapshot): Instant {
    val now by produceState(Instant.now(), snapshot) {
        while (true) {
            val next = Instant.now()
            value = next
            val boundary = snapshot.nextRefreshBoundary(next) ?: break
            delay(Duration.between(next, boundary).toMillis().coerceIn(1, 30_000))
        }
    }
    return now
}
