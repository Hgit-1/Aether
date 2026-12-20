package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InterruptedTurnResumeTest {
    private val prompt = ChatMessage("user", MessageAuthor.User, "task")

    @Test fun checkpointAndPausedResponseOfferResumeForTheLatestResponseOnly() {
        val checkpoint = ChatMessage("checkpoint", MessageAuthor.Agent, "partial", isIncomplete = true)
        val paused = ChatMessage("paused", MessageAuthor.Agent, "stopped", providerPayloadJson = InterruptedTurnMetadata)
        assertEquals("checkpoint", listOf(prompt, checkpoint).activeInterruptedResponseId())
        assertEquals("paused", listOf(prompt, paused).activeInterruptedResponseId())
        assertNull(listOf(prompt, paused, prompt.copy(id = "new")).activeInterruptedResponseId())
        assertNull(listOf(prompt, checkpoint, paused.copy(id = "done", providerPayloadJson = "")).activeInterruptedResponseId())
    }

    @Test fun historicalInterruptionNoticeOnSuccessfulAnswerIsNotAResumeTarget() {
        val completed = ChatMessage("completed", MessageAuthor.Agent, "result",
            providerPayloadJson = """{"interruptedOperationCount":1}""")
        val olderRecovery = completed.copy(id = "legacy",
            providerPayloadJson = """{"localRecoveryOperations":[{"id":"known","tool":"bash"}]}""")
        assertNull(listOf(prompt, completed).activeInterruptedResponseId())
        assertEquals("legacy", listOf(prompt, olderRecovery).activeInterruptedResponseId())
        assertNull(listOf(prompt, completed.copy(providerPayloadJson = "bad json")).activeInterruptedResponseId())
    }
}
