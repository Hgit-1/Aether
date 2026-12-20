package com.zhousl.aether.ui

import com.zhousl.aether.data.LlmProviderConfig
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One read-only refresh per eligible account for the lifetime of an app process. */
internal class StartupQuotaRefresh(
    private val save: suspend (LlmProviderConfig, OpenCodeQuotaSnapshot) -> Boolean,
    private val fetch: suspend (String) -> Map<QuotaWindow, ProviderQuotaMeter> = ::fetchOpenCodeQuota,
    private val now: () -> Instant = Instant::now,
    private val refreshAccount: (suspend (LlmProviderConfig) -> Unit)? = null,
) {
    @Volatile private var accounts: List<LlmProviderConfig> = emptyList()
    private val inFlight = Mutex()
    private val attempted = mutableSetOf<String>()

    fun setAccounts(current: List<LlmProviderConfig>) {
        accounts = current.filter { it.openCodeQuotaCredential() != null }
    }

    suspend fun refresh() = inFlight.withLock {
        for (account in accounts) {
            val key = account.openCodeQuotaCredential() ?: continue
            if (account !in accounts || !attempted.add(account.id)) continue
            val checkedAt = now()
            try {
                if (refreshAccount != null) {
                    refreshAccount.invoke(account)
                    continue
                }
                val meters = fetch(key)
                if (meters.isNotEmpty() && account in accounts) {
                    save(account, OpenCodeQuotaSnapshot(meters, checkedAt))
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Stay usable offline and retain the last cached snapshot; manual refresh still works.
            }
        }
    }
}
