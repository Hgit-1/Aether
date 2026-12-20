package com.zhousl.aether.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zhousl.aether.aetherRuntime
import com.zhousl.aether.data.LlmProviderConfig
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class OpenCodeQuotaRefreshTrigger { Visible, Manual, Used }

internal data class OpenCodeQuotaRefreshResult(val errorCode: Int? = null)

/** One transport for startup, settings, composer and completed model turns. */
internal class LiveOpenCodeQuota(
    private val save: suspend (LlmProviderConfig, OpenCodeQuotaSnapshot) -> Boolean,
    private val fetch: suspend (String) -> Map<QuotaWindow, ProviderQuotaMeter> = ::fetchOpenCodeQuota,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
    private val now: () -> Instant = Instant::now,
    private val wait: suspend (Long) -> Unit = { delay(it) },
) {
    private data class Attempt(val started: Long, val result: OpenCodeQuotaRefreshResult)
    private class Gate { val mutex = Mutex(); var attempt: Attempt? = null }
    private val gates = ConcurrentHashMap<String, Gate>()
    @Volatile private var accounts: Map<String, LlmProviderConfig> = emptyMap()
    private val _errors = MutableStateFlow<Map<String, Int>>(emptyMap())
    val errors = _errors.asStateFlow()

    @Synchronized
    fun setAccounts(configs: List<LlmProviderConfig>) {
        val previous = accounts
        val next = configs.filter { it.openCodeQuotaCredential() != null }.associateBy { it.id }
        accounts = next
        val changed = previous.keys.filter { id ->
            val before = previous[id]
            val after = next[id]
            before?.createdAtMillis != after?.createdAtMillis ||
                before?.openCodeQuotaCredential() != after?.openCodeQuotaCredential()
        }.toSet()
        changed.forEach(gates::remove)
        if (changed.isNotEmpty()) _errors.update { it - changed }
    }

    suspend fun refresh(account: LlmProviderConfig, trigger: OpenCodeQuotaRefreshTrigger): OpenCodeQuotaRefreshResult {
        val key = account.openCodeQuotaCredential() ?: return OpenCodeQuotaRefreshResult()
        fun current(): LlmProviderConfig? = accounts[account.id]?.takeIf {
            it.createdAtMillis == account.createdAtMillis && it.openCodeQuotaCredential() == key
        }
        if (current() == null) return OpenCodeQuotaRefreshResult()
        val requestedAt = elapsed()
        val gate = gates.computeIfAbsent(account.id) { Gate() }
        return gate.mutex.withLock {
            val previous = gate.attempt
            if (previous != null) {
                val age = (elapsed() - previous.started).coerceAtLeast(0)
                val floor = when {
                    previous.result.errorCode == 429 -> 60_000L
                    trigger == OpenCodeQuotaRefreshTrigger.Visible -> 25_000L
                    else -> 5_000L
                }
                if (previous.started >= requestedAt ||
                    age < floor && (trigger == OpenCodeQuotaRefreshTrigger.Visible || previous.result.errorCode == 429)
                ) return@withLock previous.result
                if (age < floor) wait(floor - age)
            }
            if (current() == null) return@withLock OpenCodeQuotaRefreshResult()
            val started = elapsed()
            val checkedAt = now()
            val result = try {
                val meters = fetch(key)
                val matching = current()
                if (matching == null) OpenCodeQuotaRefreshResult()
                else if (meters.isNotEmpty() && save(matching, OpenCodeQuotaSnapshot(meters, checkedAt))) OpenCodeQuotaRefreshResult()
                else OpenCodeQuotaRefreshResult(QuotaCacheFailure)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: QuotaFetchFailure) {
                OpenCodeQuotaRefreshResult(error.code)
            } catch (_: Exception) {
                OpenCodeQuotaRefreshResult(0)
            }
            gate.attempt = Attempt(started, result)
            if (current() != null && gates[account.id] === gate) {
                _errors.update { errors ->
                    result.errorCode?.let { errors + (account.id to it) } ?: (errors - account.id)
                }
            }
            result
        }
    }
}

@Composable
internal fun WatchOpenCodeQuota(account: LlmProviderConfig?) {
    val active = account ?: return
    if (active.openCodeQuotaCredential() == null) return
    val runtime = LocalContext.current.applicationContext.aetherRuntime
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(runtime, lifecycle, active) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                runtime.liveOpenCodeQuota.refresh(active, OpenCodeQuotaRefreshTrigger.Visible)
                delay(30_000L)
            }
        }
    }
}
