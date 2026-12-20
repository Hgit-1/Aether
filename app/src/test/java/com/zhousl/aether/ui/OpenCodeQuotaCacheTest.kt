package com.zhousl.aether.ui

import android.app.Application
import com.zhousl.aether.data.LlmProviderConfig
import com.zhousl.aether.data.ProviderAuthMethod
import java.security.MessageDigest
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class OpenCodeQuotaCacheTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val checked = Instant.parse("2026-12-19T23:12:00Z")
    private val resets = checked.plusSeconds(300)
    private val scope = LlmProviderConfig(
        id = "custom-account-a", providerId = "opencode-go", piProviderId = "opencode-go",
        name = "OpenCode Go test", apiKey = "test-key-must-not-appear", authMethod = ProviderAuthMethod.ApiKey,
        baseUrl = "https://opencode.ai/inference/go/v1", modelId = "fake-model",
        createdAtMillis = 111, updatedAtMillis = 222,
    )
    private val snapshot = OpenCodeQuotaSnapshot(
        mapOf(
            QuotaWindow.FiveHours to ProviderQuotaMeter(81, resets),
            QuotaWindow.Week to ProviderQuotaMeter(63, checked.plusSeconds(86_400)),
            QuotaWindow.Month to ProviderQuotaMeter(10, null),
        ),
        checked,
    )

    private fun testTag(input: String): String =
        MessageDigest.getInstance("SHA-256").digest(input.encodeToByteArray()).contentToString()

    private fun legacyRecord(account: LlmProviderConfig): String {
        val legacyScope = listOf(
            account.id, account.providerId, account.piProviderId, account.baseUrl,
            account.authMethod.name, account.createdAtMillis.toString(),
            account.updatedAtMillis.toString(), account.apiKey,
        ).joinToString("") { "${it.length}:$it" }
        return encodeOpenCodeQuotaSnapshot(testTag(legacyScope), snapshot)
    }

    @Test fun savesOnlyMetersAndRestoresTheSameAccountAcrossStoreInstances() = runBlocking {
        val dir = temporaryFolder.newFolder("quota")
        val settings = OpenCodeQuotaCache(dir, ::testTag)
        assertTrue(settings.save(scope, snapshot))
        val composer = OpenCodeQuotaCache(dir, ::testTag)
        assertEquals(snapshot, composer.load(scope))
        assertEquals(1, dir.listFiles()?.size)
        val bytes = dir.listFiles()!!.single().readText()
        assertFalse(bytes.contains(scope.apiKey))
        assertFalse(bytes.contains(scope.baseUrl))
        assertFalse(bytes.contains(scope.id))
    }

    @Test fun idsAndConfigurationChangesNeverReuseAnotherCredentialSnapshot() = runBlocking {
        val store = OpenCodeQuotaCache(temporaryFolder.newFolder("isolation"), ::testTag)
        assertTrue(store.save(scope, snapshot))
        assertEquals(OpenCodeQuotaSnapshot(), store.load(scope.copy(id = "other-account")))
        assertEquals(snapshot, store.load(scope.copy(name = "renamed", updatedAtMillis = 223)))
        assertEquals(snapshot, store.load(scope.copy(modelId = "different-model", updatedAtMillis = 225)))
        assertEquals(OpenCodeQuotaSnapshot(), store.load(scope.copy(createdAtMillis = 112)))
        assertEquals(OpenCodeQuotaSnapshot(), store.load(scope.copy(apiKey = "rotated")))
        assertEquals(OpenCodeQuotaSnapshot(), store.load(scope.copy(baseUrl = "")))
        assertEquals(OpenCodeQuotaSnapshot(), store.load(scope.copy(isEnabled = false)))
        assertFalse(store.save(scope.copy(baseUrl = "https://relay.example"), snapshot))
        assertEquals(snapshot, store.load(scope))
    }

    @Test fun matchingV1CacheMigratesWithoutChangingItsMetersOrTimestamp() = runBlocking {
        val dir = temporaryFolder.newFolder("legacy-valid")
        val store = OpenCodeQuotaCache(dir, ::testTag)
        assertTrue(store.save(scope, snapshot))
        val file = dir.listFiles()!!.single()
        val v2 = file.readText()
        val v1 = legacyRecord(scope)
        file.writeText(v1)
        assertEquals(snapshot, store.load(scope))
        assertEquals(v2, file.readText())
        assertEquals(snapshot, OpenCodeQuotaCache(dir, ::testTag).load(scope.copy(updatedAtMillis = 900)))
    }

    @Test fun legacyMigrationDoesNotOverwriteAnUnverifiableOrRotatedRecord() = runBlocking {
        val dir = temporaryFolder.newFolder("legacy-rejected")
        val store = OpenCodeQuotaCache(dir, ::testTag)
        assertTrue(store.save(scope, snapshot))
        val file = dir.listFiles()!!.single()
        val original = legacyRecord(scope)
        file.writeText(original)
        assertEquals(OpenCodeQuotaSnapshot(), store.load(scope.copy(updatedAtMillis = 900)))
        assertEquals(original, file.readText())
        assertEquals(OpenCodeQuotaSnapshot(), store.load(scope.copy(apiKey = "rotated")))
        assertEquals(original, file.readText())
        assertEquals(snapshot, store.load(scope))
    }

    @Test fun invalidUpdatesDoNotReplaceTheLastGoodSnapshot() = runBlocking {
        val dir = temporaryFolder.newFolder("offline")
        val store = OpenCodeQuotaCache(dir, ::testTag)
        assertTrue(store.save(scope, snapshot))
        assertFalse(store.save(scope, OpenCodeQuotaSnapshot()))
        assertFalse(store.save(scope, snapshot.copy(
            meters = mapOf(QuotaWindow.FiveHours to ProviderQuotaMeter(-1, resets)),
            lastRefresh = checked.plusSeconds(1),
        )))
        assertTrue(store.save(scope, snapshot.copy(lastRefresh = checked.minusSeconds(1))))
        assertEquals(snapshot, store.load(scope))
        dir.listFiles()!!.single().writeText("{ corrupted")
        assertEquals(OpenCodeQuotaSnapshot(), store.load(scope))
    }

    @Test fun neverShowsAnExpiredPercentAsCurrentAndKeepsItsLastReadValue() {
        assertNotNull(snapshot.currentMeter(QuotaWindow.FiveHours, resets.minusMillis(1)))
        assertNull(snapshot.currentMeter(QuotaWindow.FiveHours, resets))
        assertNotNull(snapshot.currentMeter(QuotaWindow.Week, checked.plusSeconds(899)))
        assertNull(snapshot.currentMeter(QuotaWindow.Week, checked.plusSeconds(900)))
        assertNull(snapshot.currentMeter(QuotaWindow.Month, checked))
        assertNull(snapshot.currentMeter(QuotaWindow.Week, checked.minusSeconds(1)))
        assertEquals(81, snapshot.meters[QuotaWindow.FiveHours]?.remaining)
    }
}
