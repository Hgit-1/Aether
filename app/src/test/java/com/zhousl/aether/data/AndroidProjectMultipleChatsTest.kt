package com.zhousl.aether.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class AndroidProjectMultipleChatsTest {
    @Test fun addingAnotherChatPreservesEarlierBindingsAfterRestart() {
        val context = RuntimeEnvironment.getApplication()
        val root = "/workspace/project-one"
        val otherRoot = "/workspace/project-two"
        val bindings = AndroidProjectChatBindings(context)
        val first = bindings.reserveNewSession(root)
        val second = bindings.reserveNewSession(root)
        val other = bindings.reserveNewSession(otherRoot)
        assertNotEquals(first, second)
        val reloaded = AndroidProjectChatBindings(context)
        assertEquals(second, reloaded.sessionIdFor(root))
        assertEquals(root, reloaded.workspaceFor(first))
        assertEquals(root, reloaded.workspaceFor(second))
        assertEquals(otherRoot, reloaded.workspaceFor(other))
        assertNull(reloaded.workspaceFor("ordinary-chat"))
    }
}
