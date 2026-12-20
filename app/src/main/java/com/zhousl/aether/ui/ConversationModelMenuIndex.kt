package com.zhousl.aether.ui

import com.zhousl.aether.data.ModelCatalogInfo
import com.zhousl.aether.data.ProviderAuthMethod
import com.zhousl.aether.data.ProviderModelOption
import java.util.Locale

internal data class ConversationModelGroup(
    val id: String,
    val name: String,
    val providerId: String,
    val authMethod: ProviderAuthMethod,
    val accountOrdinal: Int?,
    val rows: List<ConversationModelIndexRow>,
)

internal data class ConversationModelIndexRow(
    val key: String,
    val modelId: String,
    val displayName: String,
    val searchableText: String,
)

private fun String.searchForm(): String = lowercase(Locale.ROOT)

internal fun buildConversationModelIndex(
    options: List<ProviderModelOption>,
    catalog: Map<String, ModelCatalogInfo>,
): List<ConversationModelGroup> {
    val byAccount = options.distinctBy { it.key }.groupBy { it.providerConfigId }
    val identities = byAccount.mapValues { (_, rows) ->
        rows.first().let { Triple(it.providerName.ifBlank { it.providerId }.searchForm(), it.providerId.searchForm(), it.authMethod) }
    }
    val indistinguishableAccounts = identities.entries.groupBy({ it.value }, { it.key })
    val accountOrdinals = indistinguishableAccounts.values
        .filter { it.size > 1 }
        .flatMap { ids -> ids.sorted().mapIndexed { index, id -> id to index + 1 } }
        .toMap()
    return byAccount.entries.map { (accountId, models) ->
        val first = models.first()
        ConversationModelGroup(
            id = accountId,
            name = first.providerName.ifBlank { first.providerId },
            providerId = first.providerId,
            authMethod = first.authMethod,
            accountOrdinal = accountOrdinals[accountId],
            rows = models.map { option ->
                val info = catalog[option.key]
                val label = info?.displayName?.takeIf { it.isNotBlank() } ?: option.chatLabel
                ConversationModelIndexRow(
                    key = option.key,
                    modelId = option.modelId,
                    displayName = label,
                    searchableText = listOfNotNull(
                        label, option.modelId, option.chatLabel, option.providerName, option.providerId,
                        option.piProviderId, info?.labName, info?.labId, accountOrdinals[accountId]?.toString(),
                    ).joinToString(" ").searchForm(),
                )
            },
        )
    }.sortedWith(
        compareBy<ConversationModelGroup> { it.name.searchForm() }
            .thenBy { it.providerId.searchForm() }
            .thenBy { it.authMethod.name }
            .thenBy { it.id },
    )
}

internal fun filterConversationModelIndex(
    groups: List<ConversationModelGroup>,
    rawQuery: String,
): List<ConversationModelGroup> {
    val queryTerms = rawQuery.trim().searchForm().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (queryTerms.isEmpty()) return groups
    return groups.mapNotNull { group ->
        val filtered = group.rows.filter { row -> queryTerms.all(row.searchableText::contains) }
        if (filtered.isEmpty()) null else group.copy(rows = filtered)
    }
}
