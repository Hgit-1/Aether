package com.zhousl.aether.ui

/** Session switches from the project header must not silently erase that chat's unsent draft. */
internal class ProjectHeaderDrafts(private val capacity: Int = 24) {
    private data class Draft(
        val input: String,
        val attachments: List<ChatAttachment>,
        val model: String,
        val skills: List<String>,
        val mcp: List<String>,
        val agent: Boolean,
        val chrome: Boolean,
        val workspaceId: String?,
        val editingSessionId: String?,
        val editingMessageId: String?,
    )

    private val drafts = mutableMapOf<String, Draft>()

    fun stash(chatId: String, state: AetherUiState): Boolean {
        if (state.currentSessionId != chatId || state.draftAttachments.any { it.workspaceState == AttachmentWorkspaceState.Pending }) return false
        val carried = Draft(
            state.draftInput, state.draftAttachments.toList(), state.draftSelectedModelKey,
            state.draftSelectedSkillIds, state.draftSelectedMcpServerIds, state.draftAgentModeEnabled,
            state.draftChromeEnabled, state.draftWorkspaceId, state.editingSessionId, state.editingMessageId,
        )
        if (carried.input.isEmpty() && carried.attachments.isEmpty() && carried.model.isEmpty() &&
            carried.skills.isEmpty() && carried.mcp.isEmpty() && !carried.agent && !carried.chrome &&
            carried.editingMessageId == null
        ) { drafts.remove(chatId); return true }
        // Don't evict a different chat's unsent content to make room.
        if (chatId !in drafts && drafts.size >= capacity) return false
        drafts[chatId] = carried
        return true
    }

    fun claim(chatId: String): ((AetherUiState) -> AetherUiState)? {
        val draft = drafts.remove(chatId) ?: return null
        return { state ->
            if (state.currentSessionId != chatId) state else state.copy(
            draftInput = draft.input,
            draftAttachments = draft.attachments,
            draftSelectedModelKey = draft.model,
            draftSelectedSkillIds = draft.skills,
            draftSelectedMcpServerIds = draft.mcp,
            draftAgentModeEnabled = draft.agent,
            draftChromeEnabled = draft.chrome,
            draftWorkspaceId = draft.workspaceId,
            editingSessionId = draft.editingSessionId,
                editingMessageId = draft.editingMessageId,
            )
        }
    }
}
