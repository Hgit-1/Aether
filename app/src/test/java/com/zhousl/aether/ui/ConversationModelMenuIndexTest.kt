package com.zhousl.aether.ui

import com.zhousl.aether.data.ModelCatalogInfo
import com.zhousl.aether.data.ProviderAuthMethod
import com.zhousl.aether.data.ProviderModelOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationModelMenuIndexTest {
    @Test
    fun largeCatalogAndSameNamedModelsStayGroupedBySourceProfile() {
        val options = (0 until 150).map { index ->
            model("profile-z", "copy-$index", providerId = "gateway")
        } + model("profile-a", "copy-149", providerId = "gateway") +
            model("signed-in", "copy-149", providerId = "openai-codex", auth = ProviderAuthMethod.OAuth)
        val groups = buildConversationModelIndex(options, emptyMap())
        assertEquals(3, groups.size)
        assertEquals(listOf("profile-a", "profile-z", "signed-in"), groups.map { it.id })
        assertEquals(listOf(1, 2, null), groups.map { it.accountOrdinal })
        assertEquals(ProviderAuthMethod.OAuth, groups.last().authMethod)
        assertEquals(152, groups.sumOf { it.rows.size })
        val matching = filterConversationModelIndex(groups, "GaTeWaY COPY-149")
        assertEquals(
            listOf("profile-a::copy-149", "profile-z::copy-149"),
            matching.flatMap { it.rows }.map { it.key },
        )
        assertEquals(listOf("signed-in::copy-149"), filterConversationModelIndex(groups, "openai-codex").flatMap { it.rows }.map { it.key })
        assertEquals(emptyList<ConversationModelGroup>(), filterConversationModelIndex(groups, "nonexistent"))
        assertEquals(groups, filterConversationModelIndex(groups, " \t "))
    }

    @Test
    fun canFindDisplayAliasAndLabWithoutIndexingCredentialsOrEndpoint() {
        val one = model("one", "model_id_3", providerId = "gateway")
        val info = ModelCatalogInfo("Aether Model", "sample-lab", "Sample Lab", "")
        val row = buildConversationModelIndex(listOf(one, one), mapOf(one.key to info)).single().let { group ->
            assertNull(group.accountOrdinal)
            group.rows.single()
        }
        val all = buildConversationModelIndex(listOf(one), mapOf(one.key to info))
        assertEquals(one.key, filterConversationModelIndex(all, "aether lab").single().rows.single().key)
        assertEquals(one.key, filterConversationModelIndex(all, "MODEL_ID_3").single().rows.single().key)
        assertEquals("Aether Model", row.displayName)
        assertFalse(row.toString().contains("sample-private-api-key"))
        assertFalse(row.toString().contains("sample-private-oauth"))
        assertFalse(row.toString().contains("internal-endpoint"))
    }

    private fun model(
        account: String,
        id: String,
        providerId: String,
        auth: ProviderAuthMethod = ProviderAuthMethod.ApiKey,
    ) = ProviderModelOption(
        key = "$account::$id",
        providerConfigId = account,
        providerId = providerId,
        providerName = "All Models",
        piProviderId = providerId,
        authMethod = auth,
        apiKey = "sample-private-api-key",
        oauthCredentialJson = "sample-private-oauth",
        providerEnvironmentVariables = emptyList(),
        baseUrl = "https://internal-endpoint.invalid",
        modelId = id,
        userAgent = "",
        customHeaders = emptyList(),
        compatibilityMode = false,
        developerRoleUnsupported = false,
        fullLabel = "$providerId/$id",
        chatLabel = id,
    )
}
