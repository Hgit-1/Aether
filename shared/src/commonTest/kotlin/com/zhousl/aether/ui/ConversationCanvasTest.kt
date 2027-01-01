package com.zhousl.aether.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ConversationCanvasTest {
    @Test fun undoRedoAndNewEditsPreserveOriginal() {
        val doc = CanvasDocument("answer", "original")
        doc.edit(TextFieldValue("new version"))
        doc.move(undo = true)
        assertEquals("original", doc.value.text)
        doc.move(undo = false)
        assertEquals("new version", doc.value.text)
        doc.move(undo = true)
        doc.edit(TextFieldValue("branch"))
        assertFalse(doc.canRedo)
        assertEquals("original", doc.original)
    }

    @Test fun selectionOnlyDoesNotCreateUndoOrOverwriteComposer() {
        val doc = CanvasDocument("answer", "Hello 新世界")
        doc.edit(TextFieldValue(doc.original, TextRange(9, 6)))
        assertFalse(doc.canUndo)
        assertEquals("新世界", doc.excerpt)
        assertEquals("解释\n\n新世界", appendCanvasDraft("解释", doc.excerpt))
        assertEquals("新世界", appendCanvasDraft("", doc.excerpt))
    }
}
