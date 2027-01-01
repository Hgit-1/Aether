package com.zhousl.aether.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhousl.aether.shared.resources.*
import com.zhousl.aether.ui.theme.AetherOnSurface
import com.zhousl.aether.ui.theme.AetherOnSurfaceVariant
import com.zhousl.aether.ui.theme.AetherPrimary
import com.zhousl.aether.ui.theme.AetherSurface
import com.zhousl.aether.ui.theme.AetherSurfaceHigh
import kotlin.time.TimeSource
import org.jetbrains.compose.resources.stringResource

internal val LocalOpenCanvas = staticCompositionLocalOf<((String, String) -> Unit)?> { null }
internal val LocalAnswerDraft = staticCompositionLocalOf<((String) -> Unit)?> { null }

/** Drafts are scoped to this chat, not to recycled lazy-list cells or the original transcript. */
@Composable
fun ConversationCanvasHost(
    session: String,
    draft: () -> String,
    onDraft: (String) -> Unit,
    preview: @Composable (String) -> Unit,
    content: @Composable () -> Unit,
) {
    val documents = remember(session) { mutableMapOf<String, CanvasDocument>() }
    var active by remember(session) { mutableStateOf<CanvasDocument?>(null) }
    val store = remember(session) { AnswerStore() }
    val currentDraft by rememberUpdatedState(draft)
    val currentDraftUpdate by rememberUpdatedState(onDraft)
    val share: (String) -> Unit = remember {
        { text -> currentDraftUpdate(appendCanvasDraft(currentDraft(), text)) }
    }
    val open = remember(session) {
        { id: String, text: String ->
            val existing = documents[id]?.takeIf { it.original == text }
            active = existing ?: CanvasDocument(id, text)
        }
    }
    CompositionLocalProvider(
        LocalOpenCanvas provides open,
        LocalAnswerStore provides store,
        LocalAnswerDraft provides share,
    ) {
    content()
    active?.let { document ->
        fun close() {
            if (document.value.text == document.original) documents.remove(document.id)
            else documents[document.id] = document
            active = null
        }
        CanvasEditor(document, preview, ::close) { selection ->
            currentDraftUpdate(appendCanvasDraft(currentDraft(), selection))
            close()
        }
    }
    }
}

@Composable
fun CanvasReplyAction(id: String, source: () -> String) {
    val open = LocalOpenCanvas.current ?: return
    Box(Modifier.size(24.dp).clickable { open(id, source()) }, contentAlignment = Alignment.Center) {
        Icon(LucideIcons.SquarePen, stringResource(Res.string.canvas_open), Modifier.size(14.dp), tint = AetherOnSurfaceVariant)
    }
}

internal fun appendCanvasDraft(draft: String, text: String): String =
    if (draft.isBlank()) text else "$draft\n\n$text"

internal class CanvasDocument(val id: String, val original: String) {
    var value by mutableStateOf(TextFieldValue(original))
        private set
    private val past = mutableStateListOf<TextFieldValue>()
    private val future = mutableStateListOf<TextFieldValue>()
    private val clock = TimeSource.Monotonic.markNow()
    private var checkpoint: Long? = null
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    val excerpt get() = value.selection.let { range ->
        if (range.collapsed) value.text else value.text.substring(range.min, range.max)
    }

    fun edit(next: TextFieldValue) {
        if (next.text != value.text) {
            val now = clock.elapsedNow().inWholeMilliseconds
            val bulk = kotlin.math.abs(next.text.length - value.text.length) > 1 || !value.selection.collapsed
            val last = checkpoint
            if (bulk || last == null || now - last >= 700) {
                past.add(value.copy(composition = null))
                while (past.size > 1 && (past.size > 40 || past.sumOf { it.text.length.toLong() } > 1_000_000L)) {
                    past.removeAt(0)
                }
                checkpoint = if (bulk) null else now
            }
            future.clear()
        } else if (next.selection != value.selection) checkpoint = null
        value = next
    }

    fun move(undo: Boolean) {
        val from = if (undo) past else future
        if (from.isEmpty()) return
        (if (undo) future else past).add(value.copy(composition = null))
        value = from.removeAt(from.lastIndex)
        checkpoint = null
    }
}

@Composable
private fun CanvasEditor(
    document: CanvasDocument,
    preview: @Composable (String) -> Unit,
    close: () -> Unit,
    sendToDraft: (String) -> Unit,
) {
    var mode by remember(document) { mutableIntStateOf(0) }
    val clipboard = LocalClipboardManager.current
    val tabs = listOf(stringResource(Res.string.canvas_edit), stringResource(Res.string.canvas_preview),
        stringResource(Res.string.canvas_original))
    fun back() { if (mode != 0) mode = 0 else close() }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = AetherSurface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = close) { Icon(LucideIcons.X, stringResource(Res.string.common_close)) }
                    Text("Canvas", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = AetherOnSurface)
                    IconButton(enabled = document.canUndo && mode == 0, onClick = { document.move(true) }) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(Res.string.canvas_undo))
                    }
                    IconButton(enabled = document.canRedo && mode == 0, onClick = { document.move(false) }) {
                        Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(Res.string.canvas_redo))
                    }
                    IconButton(onClick = {
                        clipboard.setText(AnnotatedString(if (mode == 2) document.original else document.value.text))
                    }) { Icon(LucideIcons.Copy, stringResource(Res.string.common_copy)) }
                }
                Surface(Modifier.fillMaxWidth().padding(horizontal = 14.dp), shape = RoundedCornerShape(14.dp), color = AetherSurfaceHigh) {
                    Row(Modifier.padding(3.dp)) {
                        tabs.forEachIndexed { index, title ->
                            Surface(onClick = { mode = index }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(11.dp),
                                color = if (mode == index) AetherSurface else AetherSurfaceHigh) {
                                Box(Modifier.heightIn(min = 38.dp), contentAlignment = Alignment.Center) {
                                    Text(title, color = if (mode == index) AetherPrimary else AetherOnSurfaceVariant,
                                        style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp)) {
                    if (mode == 0) {
                        BasicTextField(value = document.value, onValueChange = document::edit,
                            modifier = Modifier.fillMaxSize(), cursorBrush = SolidColor(AetherPrimary),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = AetherOnSurface, fontFamily = FontFamily.Monospace))
                    } else key(mode) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            if (mode == 1) InteractiveAnswerScope("canvas:${document.id}") { preview(document.value.text) }
                            else SelectionContainer { Text(document.original, color = AetherOnSurface, fontFamily = FontFamily.Monospace) }
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.canvas_hint), Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall, color = AetherOnSurfaceVariant)
                    val selected = mode == 0 && !document.value.selection.collapsed
                    Button(onClick = { sendToDraft(if (selected) document.excerpt else document.value.text) },
                        enabled = mode != 2 && document.value.text.isNotBlank()) {
                        Text(stringResource(if (selected) Res.string.canvas_selection else Res.string.canvas_draft))
                    }
                }
            }
        }
    }
}
