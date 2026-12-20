package com.zhousl.aether.ui

import com.zhousl.aether.termux.TermuxContract
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = android.app.Application::class)
class GeneratedDocumentCardsTest {
    @Test fun inlineLinksBackticksChineseQuotesAndPlainNamesCanBecomeCards() {
        val reply = "文件已经整理好：[看报告](<reports/研究 报告.docx>)、`研究笔记整理.md`，还有「财务 汇总.xlsx」和 summary.pdf。"
        val items = candidateGeneratedDocuments("/workspace/Project", listOf(reply,"请见 `研究笔记整理.md`"),emptyList())
        assertEquals(setOf("reports/研究 报告.docx","研究笔记整理.md","财务 汇总.xlsx","summary.pdf"),
            items.map { it.relative }.toSet())
        assertEquals(4,items.size)
    }

    @Test fun onlyKnownSuccessAndInScopePathsCanBecomeCandidates() {
        fun result(path: String, stdout: String, running: Boolean = false) = ChatToolInvocation(path,"write",
            """{"path":"$path"}""",stdout,running)
        val tools = listOf(result("bad.md","Error: not written"),result("pending.md","Successfully wrote 4 bytes",true),
            result("/workspace/Other/secret.md","Successfully wrote 12 bytes"),
            result("reports/result.md","Successfully wrote 30 bytes"))
        val reply = "[外网](https://example.test/root/remote.pdf) https://example.test/remote2.pdf\n" +
            "~~~sh\ncat simulated.md\n~~~\n" +
            "`../../escape.pdf` [隐藏](.private/settings.json)\n" +
            "[外部](file:///data/local/tmp/injected.pdf)"
        assertEquals(listOf("reports/result.md"),candidateGeneratedDocuments("/workspace/Project",listOf(reply),tools).map { it.relative })
    }

    @Test fun termuxSupportsOnlyTheActiveAetherRoot() {
        val home = TermuxContract.HomeDirectory
        val root = "$home/.aether/workspaces/chat-a"
        val local = checkNotNull(scopedWorkspaceDocument(root,"notes.md"))
        assertTrue(local.isTermux)
        assertEquals("$root/notes.md",local.absolutePath)
        assertNull(scopedWorkspaceDocument(root,"$home/.aether/workspaces/chat-b/notes.md"))
        assertNull(scopedWorkspaceDocument("$home/other","notes.md"))
    }
}
