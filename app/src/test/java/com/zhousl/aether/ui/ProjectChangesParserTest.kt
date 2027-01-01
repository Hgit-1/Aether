package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectChangesParserTest {
    @Test
    fun associatesStatusFilesWithTheirChangesAndAlignsSplitRows() {
        val fixture = """
            | M styles.css
            | M README.md
            |?? local notes.md
            |diff --git a/styles.css b/styles.css
            |index 01..02 100644
            |--- a/styles.css
            |+++ b/styles.css
            |@@ -1,3 +1,4 @@
            | main {
            |-  width: 480px;
            |+  width: 640px;
            |+  margin: auto;
            | }
            |diff --git a/README.md b/README.md
            |--- a/README.md
            |+++ b/README.md
            |@@ -9 +10 @@
            |--- a header-like content line
            |+++ a header-like content line
        """.trimMargin()
        val result = parseProjectChanges(fixture)
        assertFalse(result.limited)
        assertEquals(listOf("styles.css", "README.md", "local notes.md"), result.files.map { it.path })
        val css = result.files.first()
        assertEquals(2, css.added)
        assertEquals(1, css.removed)
        val rows = splitProjectChanges(css.lines).drop(1)
        assertEquals(1, rows[0].old?.oldLine)
        assertEquals(1, rows[0].new?.newLine)
        assertEquals(2, rows[1].old?.oldLine)
        assertEquals(2, rows[1].new?.newLine)
        assertNull(rows[2].old)
        assertEquals(3, rows[2].new?.newLine)
        assertEquals(3, rows[3].old?.oldLine)
        assertEquals(4, rows[3].new?.newLine)
        val readme = result.files[1]
        assertEquals(9, readme.lines[1].oldLine)
        assertEquals(10, readme.lines[2].newLine)
        assertEquals("-- a header-like content line", readme.lines[1].text)
        assertEquals("??", result.files.last().status)
        assertTrue(result.files.last().lines.isEmpty())
    }

    @Test
    fun preservesStagedAndUnstagedStatusForGrouping() {
        val fixture = """
            |M  staged.kt
            | M unstaged.kt
            |MM both.kt
            |?? new.kt
        """.trimMargin()
        val files = parseProjectChanges(fixture).files
        assertEquals(listOf("staged.kt", "unstaged.kt", "both.kt", "new.kt"), files.map { it.path })
        assertTrue(files[0].hasStaged)
        assertFalse(files[0].hasUnstaged)
        assertFalse(files[1].hasStaged)
        assertTrue(files[1].hasUnstaged)
        assertTrue(files[2].hasStaged && files[2].hasUnstaged && files[2].isPartiallyStaged)
        assertTrue(files[3].isUntracked)
        assertFalse(files[3].hasStaged)
    }

    @Test
    fun supportsRenamesOctalQuotedPathsDeletedFilesAndBinaryNotes() {
        val fixture = """
            |R  before.md -> "\346\226\260 \346\226\207\344\273\266.md"
            | D old.txt
            | M asset with spaces.png
            |diff --git a/before.md "b/\346\226\260 \346\226\207\344\273\266.md"
            |similarity index 100%
            |rename from before.md
            |rename to "\346\226\260 \346\226\207\344\273\266.md"
            |diff --git a/old.txt b/old.txt
            |deleted file mode 100644
            |--- a/old.txt
            |+++ /dev/null
            |@@ -1 +0,0 @@
            |-gone
            |\ No newline at end of file
            |diff --git a/asset with spaces.png b/asset with spaces.png
            |Binary files a/asset with spaces.png and b/asset with spaces.png differ
        """.trimMargin()
        val files = parseProjectChanges(fixture).files
        assertEquals(listOf("新 文件.md", "old.txt", "asset with spaces.png"), files.map { it.path })
        assertEquals("before.md", files[0].oldPath)
        assertEquals("R", files[0].status)
        assertEquals(1, files[1].removed)
        assertNull(files[1].lines.first { it.kind == ProjectChangeKind.Removed }.newLine)
        assertEquals(ProjectChangeKind.Note, files[1].lines.last().kind)
        assertEquals(ProjectChangeKind.Note, files[2].lines.single().kind)
    }

    @Test
    fun capsInputAndFlagsTruncatedPatchOrFileList() {
        val many = (1..320).joinToString("\n") { "?? $it.txt" }
        assertTrue(parseProjectChanges(many).limited)
        assertEquals(256, parseProjectChanges(many).files.size)
        val short = parseProjectChanges(
            """
            |diff --git a/f b/f
            |--- a/f
            |+++ b/f
            |@@ -1 +1,3 @@
            |-old
            |+new\u202e
            |
            |[Preview limited; open files for details.]
            """.trimMargin().replace("\\u202e", "\u202e")
        )
        assertTrue(short.limited)
        assertEquals("new�", short.files.single().lines.last().text)
        assertEquals(1, short.files.single().added)
    }
}
