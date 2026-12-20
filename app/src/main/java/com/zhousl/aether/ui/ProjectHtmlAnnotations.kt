package com.zhousl.aether.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhousl.aether.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import kotlin.math.roundToInt

private const val HtmlInputLimit = 256_000
private const val HtmlNodeLimit = 4_000
private const val HtmlTargetLimit = 160
private const val AnnotationLimit = 12
private const val CommentLimit = 600
private val UnusableContainers = setOf(
    "script", "style", "template", "noscript", "iframe", "object", "embed",
    "svg", "math", "canvas", "audio", "video", "head", "link", "meta",
)
private val StructuralTargets = setOf(
    "main", "section", "article", "aside", "header", "footer", "nav", "form", "figure",
)
private val EmptyTargets = setOf("img", "input", "textarea", "select", "button")
private val HtmlTagName = Regex("[a-z][a-z0-9-]{0,39}")
private val HiddenInline = Regex(
    "(?:^|;)\\s*(?:display\\s*:\\s*none|visibility\\s*:\\s*hidden)\\s*(?:!important\\s*)?(?:;|$)",
    RegexOption.IGNORE_CASE,
)
private val UnsafeInvisible = Regex("[\\p{Cc}\\p{Cf}]")
private val Whitespace = Regex("\\s+")

internal data class HtmlAnnotationTarget(
    val selector: String,
    val tag: String,
    val text: String,
    val depth: Int,
)
internal data class HtmlAnnotationDocument(
    val targets: List<HtmlAnnotationTarget>,
    val limited: Boolean,
)

/** Jsoup is used only as a bounded data parser. Nothing is evaluated, fetched or interpreted as markup in Compose. */
internal fun parseHtmlAnnotationTargets(html: String): HtmlAnnotationDocument {
    val body = Jsoup.parse(html.take(HtmlInputLimit)).body()
    data class Node(val element: Element, val selector: String, val depth: Int)
    val stack = ArrayDeque<Node>()
    val targets = mutableListOf<HtmlAnnotationTarget>()
    var visited = 0
    var limited = html.length > HtmlInputLimit
    fun addChildren(parent: Element, selector: String, depth: Int) {
        if (depth > 22) {
            if (parent.childrenSize() > 0) limited = true
            return
        }
        val occurrences = mutableMapOf<String, Int>()
        val children = ArrayList<Node>()
        for (child in parent.children()) {
            if (++visited > HtmlNodeLimit) {
                limited = true
                break
            }
            val name = child.normalName()
            if (!HtmlTagName.matches(name)) continue
            val index = (occurrences[name] ?: 0) + 1
            occurrences[name] = index
            if (
                name in UnusableContainers || child.hasAttr("hidden") ||
                child.attr("aria-hidden").equals("true", ignoreCase = true) ||
                (name == "input" && child.attr("type").equals("hidden", ignoreCase = true)) ||
                HiddenInline.containsMatchIn(child.attr("style").take(800))
            ) continue
            val path = "$selector > $name:nth-of-type($index)"
            if (path.length <= 500) children += Node(child, path, depth) else limited = true
        }
        children.asReversed().forEach(stack::addLast)
    }
    addChildren(body, "body", 0)
    while (stack.isNotEmpty() && targets.size < HtmlTargetLimit) {
        val (element, selector, depth) = stack.removeLast()
        val tag = element.normalName()
        val text = when (tag) {
            "img" -> element.attr("alt")
            "input" -> element.attr("aria-label").ifBlank { element.attr("placeholder") }
            "button", "a" -> element.text()
            else -> element.ownText().ifBlank { element.attr("aria-label") }
        }.take(480).replace(UnsafeInvisible, " ").replace(Whitespace, " ").trim().take(180)
        if (text.isNotEmpty() || tag in EmptyTargets || tag in StructuralTargets) {
            targets += HtmlAnnotationTarget(selector, tag, text, depth)
        }
        // Button/link text is rendered as one target. No children need to be clickable independently
        // unless they have semantic meaning (a separately annotated image is still useful).
        addChildren(element, selector, depth + 1)
    }
    return HtmlAnnotationDocument(targets, limited || stack.isNotEmpty())
}

internal data class HtmlAnnotationStyle(
    val color: String? = null,
    val backgroundColor: String? = null,
    val fontSizeSp: Int? = null,
    val fontWeight: Int? = null,
    val opacityPercent: Int? = null,
) {
    fun properties(): List<Pair<String, String>> = buildList {
        val hex = Regex("#[0-9a-fA-F]{6}")
        color?.takeIf(hex::matches)?.let { add("color" to it.lowercase()) }
        backgroundColor?.takeIf(hex::matches)?.let { add("background-color" to it.lowercase()) }
        fontSizeSp?.takeIf { it in 10..42 }?.let { add("font-size" to "${it}px") }
        fontWeight?.takeIf { it in setOf(400, 600, 700) }?.let { add("font-weight" to it.toString()) }
        opacityPercent?.takeIf { it in 20..100 }?.let { add("opacity" to (it / 100.0).toString()) }
    }
}

internal data class HtmlAnnotationNote(
    val id: Int,
    val target: HtmlAnnotationTarget,
    val edit: Boolean,
    val comment: String,
    val style: HtmlAnnotationStyle,
)

internal fun buildHtmlAnnotationDraft(filePath: String, notes: List<HtmlAnnotationNote>): String = buildString {
    // Omit detached page text, attributes, source and external URLs entirely. Only generated structural
    // locators and the user's own input become part of the reviewable chat draft.
    appendLine("本地 HTML 批注 · " + filePath.take(500).replace(UnsafeInvisible, " "))
    notes.take(AnnotationLimit).forEachIndexed { i, note ->
        appendLine(
            "${i + 1}. " + (if (note.edit) "请求修改" else "提问") +
                " · <${note.target.tag}> · ${note.target.selector}",
        )
        note.comment.trim().take(CommentLimit).takeIf(String::isNotEmpty)?.lineSequence()?.forEach { line ->
            appendLine("   $line")
        }
        if (note.edit) note.style.properties().forEach { (property, value) ->
            appendLine("   样式建议：$property: $value")
        }
    }
}.trimEnd()

@Composable
internal fun ProjectHtmlAnnotations(html: String, filePath: String, onSend: (String) -> Unit) =
    ProjectHtmlAnnotations(html, filePath, useEmbeddedSurface = false, onSend = onSend)

@Composable
internal fun ProjectHtmlAnnotations(
    html: String,
    filePath: String,
    useEmbeddedSurface: Boolean,
    onSend: (String) -> Unit,
) {
    var document by remember(html) { mutableStateOf<HtmlAnnotationDocument?>(null) }
    LaunchedEffect(html) {
        document = withContext(Dispatchers.Default) {
            runCatching { parseHtmlAnnotationTargets(html) }.getOrDefault(HtmlAnnotationDocument(emptyList(), false))
        }
    }
    var picking by remember(filePath, html) { mutableStateOf(false) }
    var target by remember(filePath, html) { mutableStateOf<HtmlAnnotationTarget?>(null) }
    var editingId by remember(filePath, html) { mutableStateOf<Int?>(null) }
    var queue by remember(filePath, html) { mutableStateOf(emptyList<HtmlAnnotationNote>()) }
    var sequence by remember(filePath, html) { mutableIntStateOf(0) }
    var edit by remember(filePath, html) { mutableStateOf(false) }
    var comment by remember(filePath, html) { mutableStateOf("") }
    var style by remember(filePath, html) { mutableStateOf(HtmlAnnotationStyle()) }
    var review by remember(filePath, html) { mutableStateOf(false) }
    fun select(item: HtmlAnnotationTarget, note: HtmlAnnotationNote? = null) {
        target = item
        editingId = note?.id
        edit = note?.edit ?: false
        comment = note?.comment.orEmpty()
        style = note?.style ?: HtmlAnnotationStyle()
        review = false
    }
    val parsed = document
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                stringResource(R.string.html_ann_inert),
                Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
            )
            TextButton(
                enabled = parsed?.targets?.isNotEmpty() == true,
                onClick = { picking = !picking; target = null },
            ) { Text(stringResource(if (picking) R.string.html_ann_done else R.string.html_ann_pick)) }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (parsed == null) {
                item { Text(stringResource(R.string.html_ann_loading)) }
            } else if (parsed.targets.isEmpty()) {
                item { Text(stringResource(R.string.html_ann_empty)) }
            } else {
                if (picking) item { Text(stringResource(R.string.html_ann_hint), style = MaterialTheme.typography.bodySmall) }
                items(parsed.targets, key = { it.selector }) { row ->
                    val isActive = target?.selector == row.selector
                    val marked = queue.filter { it.target.selector == row.selector }
                    val overrides = if (isActive && edit) style else marked.lastOrNull { it.edit }?.style ?: HtmlAnnotationStyle()
                    HtmlAnnotationTile(row, isActive, picking, marked.size, overrides) {
                        if (picking) select(row) else marked.lastOrNull()?.let { picking = true; select(row, it) }
                    }
                }
                if (parsed.limited) item { Text(stringResource(R.string.html_ann_truncated), style = MaterialTheme.typography.bodySmall) }
            }
        }
        if (queue.isNotEmpty()) Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = { review = true }) {
                Text(stringResource(R.string.html_ann_queue, queue.size))
            }
            Button(onClick = {
                val draft = buildHtmlAnnotationDraft(filePath, queue)
                onSend(draft)
                queue = emptyList()
                picking = false
                target = null
            }) { Text(stringResource(R.string.html_ann_send)) }
        }
    }

    target?.let { selected ->
        val title = stringResource(R.string.html_ann_editor)
        val close = { target = null }
        val editor: @Composable () -> Unit = {
            val base = Modifier.fillMaxWidth()
            Column(
                if (useEmbeddedSurface) base else base.heightIn(max = 390.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !edit, onClick = { edit = false }, label = { Text(stringResource(R.string.html_ann_ask)) })
                    FilterChip(selected = edit, onClick = { edit = true }, label = { Text(stringResource(R.string.html_ann_edit)) })
                }
                HtmlAnnotationTile(selected, true, false, 0, if (edit) style else HtmlAnnotationStyle()) {}
                OutlinedTextField(
                    value = comment, onValueChange = { comment = it.take(CommentLimit) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(if (edit) R.string.html_ann_changes else R.string.html_ann_question)) },
                    maxLines = 5,
                )
                if (edit) HtmlAnnotationStyleControls(selected, style) { style = it }
            }
        }
        val save: @Composable () -> Unit = {
            TextButton(
                enabled = (editingId != null || queue.size < AnnotationLimit) &&
                    (comment.isNotBlank() || (edit && style.properties().isNotEmpty())),
                onClick = {
                    val previous = editingId
                    val id = previous ?: (++sequence)
                    val note = HtmlAnnotationNote(id, selected, edit, comment, if (edit) style else HtmlAnnotationStyle())
                    queue = if (previous == null) queue + note else queue.map { if (it.id == id) note else it }
                    target = null
                },
            ) { Text(stringResource(R.string.html_ann_save)) }
        }
        val cancel: @Composable () -> Unit = { TextButton(onClick = close) { Text(stringResource(R.string.html_ann_cancel)) } }
        if (useEmbeddedSurface) ProjectWebInlinePanel(title, close, actions = { cancel(); save() }, body = editor)
        else AlertDialog(
            onDismissRequest = close,
            title = { Text(title) },
            text = editor,
            confirmButton = save,
            dismissButton = cancel,
        )
    }
    if (review) {
        val title = stringResource(R.string.html_ann_review)
        val close = { review = false }
        val content: @Composable () -> Unit = {
            val base = Modifier.fillMaxWidth()
            Column(
                if (useEmbeddedSurface) base else base.heightIn(max = 335.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                queue.forEach { note ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            modifier = Modifier.weight(1f),
                            onClick = { picking = true; select(note.target, note) },
                        ) {
                            Text(
                                stringResource(if (note.edit) R.string.html_ann_edit else R.string.html_ann_ask) +
                                    " · <${note.target.tag}>" +
                                    (note.comment.trim().takeIf(String::isNotEmpty)?.let { " · $it" } ?: ""),
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { queue = queue.filterNot { it.id == note.id }; if (queue.isEmpty()) review = false }) {
                            Text(stringResource(R.string.html_ann_remove))
                        }
                    }
                }
            }
        }
        val done: @Composable () -> Unit = { TextButton(onClick = close) { Text(stringResource(R.string.html_ann_done)) } }
        if (useEmbeddedSurface) ProjectWebInlinePanel(title, close, actions = done, body = content)
        else AlertDialog(onDismissRequest = close, title = { Text(title) }, text = content, confirmButton = done)
    }
    }
}

private fun defaultHtmlSize(target: HtmlAnnotationTarget): Int = when (target.tag) {
    "h1" -> 28
    "h2" -> 23
    "h3", "h4", "h5", "h6" -> 19
    else -> 15
}

private fun String?.safePreviewColor(): Color? = this?.let { value ->
    if (value.matches(Regex("#[0-9a-fA-F]{6}"))) Color(0xFF000000L or value.drop(1).toLong(16)) else null
}

@Composable
private fun HtmlAnnotationTile(
    target: HtmlAnnotationTarget,
    selected: Boolean,
    picking: Boolean,
    marked: Int,
    style: HtmlAnnotationStyle,
    onSelect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(9.dp)
    val foreground = style.color.safePreviewColor() ?: if (target.tag == "a" || target.tag == "button") colors.primary else colors.onSurface
    val background = style.backgroundColor.safePreviewColor() ?: when (target.tag) {
        "button" -> colors.secondaryContainer
        "a", "img", "input", "code", "pre" -> colors.surfaceVariant
        else -> colors.surface
    }
    val action = if (picking || marked > 0) Modifier.clickable(role = Role.Button, onClick = onSelect) else Modifier
    Column(
        Modifier.fillMaxWidth().padding(start = (target.depth.coerceAtMost(3) * 5).dp).clip(shape)
            .background(background)
            .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
            .then(action).padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "<${target.tag}>", Modifier.weight(1f), fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall, color = foreground,
            )
            if (marked > 0) Text(stringResource(R.string.html_ann_queue, marked), style = MaterialTheme.typography.labelSmall, color = foreground)
        }
        if (target.text.isNotEmpty()) Text(
            target.text,
            Modifier.graphicsLayer { alpha = ((style.opacityPercent ?: 100).coerceIn(20, 100) / 100f) },
            fontSize = (style.fontSizeSp ?: defaultHtmlSize(target)).coerceIn(10, 42).sp,
            fontWeight = FontWeight((style.fontWeight ?: if (target.tag.startsWith("h") && target.tag.length == 2) 700 else 400).coerceIn(400, 700)),
            color = foreground, maxLines = 4, overflow = TextOverflow.Ellipsis,
        )
    }
}

private val AnnotationPalette = listOf("#18181B", "#FFFFFF", "#4338CA", "#9F1239", "#E0E7FF", "#FDE68A")

@Composable
private fun HtmlAnnotationStyleControls(target: HtmlAnnotationTarget, style: HtmlAnnotationStyle, onChange: (HtmlAnnotationStyle) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HtmlColorChoices(stringResource(R.string.html_ann_fg), style.color) { onChange(style.copy(color = it)) }
        HtmlColorChoices(stringResource(R.string.html_ann_bg), style.backgroundColor) { onChange(style.copy(backgroundColor = it)) }
        val size = style.fontSizeSp ?: defaultHtmlSize(target)
        Text(stringResource(R.string.html_ann_font_size, size), style = MaterialTheme.typography.labelMedium)
        Slider(value = size.toFloat(), onValueChange = { onChange(style.copy(fontSizeSp = it.roundToInt())) }, valueRange = 10f..42f)
        Text(stringResource(R.string.html_ann_weight), style = MaterialTheme.typography.labelMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(400 to R.string.html_ann_normal, 600 to R.string.html_ann_medium, 700 to R.string.html_ann_bold).forEach { (weight, label) ->
                FilterChip(selected = style.fontWeight == weight, onClick = { onChange(style.copy(fontWeight = weight)) }, label = { Text(stringResource(label)) })
            }
        }
        val opacity = style.opacityPercent ?: 100
        Text(stringResource(R.string.html_ann_opacity, opacity), style = MaterialTheme.typography.labelMedium)
        Slider(value = opacity.toFloat(), onValueChange = { onChange(style.copy(opacityPercent = it.roundToInt())) }, valueRange = 20f..100f)
        Text(
            stringResource(R.string.html_ann_style_only),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { onChange(HtmlAnnotationStyle()) }) { Text(stringResource(R.string.html_ann_clear)) }
    }
}

@Composable
private fun HtmlColorChoices(label: String, value: String?, onSelect: (String?) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        // Text/semantics keeps the palette usable with a screen reader and avoids arbitrary CSS entry.
        AnnotationPalette.forEach { color ->
            val swatch = color.safePreviewColor() ?: Color.Transparent
            val shape = RoundedCornerShape(6.dp)
            val description = "$label $color"
            Box(
                Modifier.size(42.dp).clip(shape).background(swatch)
                    .border(if (value == color) 3.dp else 1.dp, MaterialTheme.colorScheme.outline, shape)
                    .semantics { contentDescription = description }
                    .clickable(role = Role.Button) { onSelect(if (value == color) null else color) },
            )
        }
    }
}
