package com.zhousl.aether.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhousl.aether.platform.SharedApplicationLifecycle
import com.zhousl.aether.shared.resources.*
import com.zhousl.aether.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.time.TimeSource

internal class AnswerState(initial: AnswerSpec) {
    var spec by mutableStateOf(initial)
        private set
    private var touched = setOf<String>()
    var inputs by mutableStateOf(initial.controls.map { it.initial }.toDoubleArray())
    var checked by mutableStateOf(setOf<Int>())
    var answers by mutableStateOf(mapOf<Int, Int>())
    var card by mutableIntStateOf(0)
    var node by mutableIntStateOf(0)
    var hidden by mutableStateOf(setOf<Int>())
    var selected by mutableIntStateOf(-1)
    var frame by mutableIntStateOf(120)
    var playing by mutableStateOf(false)
    var sortColumn by mutableIntStateOf(-1)
    var sortAscending by mutableStateOf(true)
    var tab by mutableIntStateOf(0)
    var rating by mutableIntStateOf(initial.rating?.initial ?: 0)
    var openSections by mutableStateOf(setOf<Int>())
    var stepsDone by mutableStateOf(setOf<Int>())
    var carousel by mutableIntStateOf(0)
    var timerRunning by mutableStateOf(false)
    var timerElapsedMs by mutableLongStateOf(0L)
    fun set(index: Int, n: Double) {
        if (!n.isFinite()) return
        val control = spec.controls[index]
        val next = control.clamp(n)
        touched = touched + control.id
        if (inputs[index] != next) inputs = inputs.copyOf().also { it[index] = next }
    }
    fun updateSpec(next: AnswerSpec) {
        val previous = spec
        spec = next
        touched = touched.filterTo(linkedSetOf()) { id -> next.controls.any { it.id == id } }
        inputs = next.controls.mapIndexed { i, control ->
            if (control.id !in touched) control.initial
            else control.clamp(inputs[previous.controls.indexOfFirst { it.id == control.id }.coerceAtLeast(0)])
        }.toDoubleArray()
        checked = checked.filterTo(linkedSetOf()) { it in next.checklist.indices }
        answers = answers.filter { (index, answer) ->
            val oldCard = previous.cards.getOrNull(index)
            val newCard = next.cards.getOrNull(index)
            newCard != null && oldCard == newCard &&
                (if (newCard.choices.isEmpty()) answer == -1 else answer in newCard.choices.indices)
        }
        card = card.coerceIn(0, (next.cards.size - 1).coerceAtLeast(0))
        node = node.coerceIn(0, (next.nodes.size - 1).coerceAtLeast(0))
        hidden = hidden.filterTo(linkedSetOf()) { next.plot?.series?.indices?.contains(it) == true }
        if (selected < -1 || selected > (next.plot?.linesHint() ?: -1)) selected = -1
        if (next.plot?.animate != true) playing = false
        if (sortColumn !in (next.table?.columns?.indices ?: IntRange.EMPTY)) sortColumn = -1
        tab = tab.coerceIn(0, (next.tabs.size - 1).coerceAtLeast(0))
        rating = when {
            next.rating == null -> 0
            rating > next.rating.max -> next.rating.initial
            else -> rating
        }
        openSections = openSections.filterTo(linkedSetOf()) { it in next.sections.indices }
        stepsDone = stepsDone.filterTo(linkedSetOf()) { it in next.steps.indices }
        carousel = carousel.coerceIn(0, (next.carousel.size - 1).coerceAtLeast(0))
        if (next.timer == null || next.timer.seconds * 1000L < timerElapsedMs) {
            timerRunning = false; timerElapsedMs = 0L
        }
    }
    fun updatePlotExpression(seriesIndex: Int, source: String): Boolean {
        val plot = spec.plot ?: return false
        val series = plot.series.getOrNull(seriesIndex) ?: return false
        if (series.expr == null) return false
        return try {
            val parsed = AnswerExpression(source, spec.controls.map { it.id }, allowX = true, allowT = plot.animate)
            val updated = plot.series.toMutableList().apply {
                set(seriesIndex, series.copy(expr = parsed, exprSource = source.trim()))
            }
            spec = spec.copy(
                plot = plot.copy(
                    series = updated,
                    usesTime = updated.any { it.expr?.usesTime == true || it.xExpr?.usesTime == true },
                ),
            )
            selected = -1
            playing = false
            true
        } catch (_: Exception) {
            false
        }
    }
    fun addPlotExpression(source: String = "sin(x)"): Boolean {
        val plot = spec.plot ?: return false
        if (plot.series.size >= 4) return false
        return try {
            val parsed = AnswerExpression(source, spec.controls.map { it.id }, allowX = true, allowT = plot.animate)
            val usedNames = plot.series.mapTo(mutableSetOf()) { it.name }
            var index = 1
            while ("f$index(x)" in usedNames) index++
            val added = AnswerSeries(
                name = "f$index(x)", expr = parsed, xExpr = null,
                values = emptyList(), xs = emptyList(), exprSource = source.trim(),
            )
            val updated = plot.series + added
            spec = spec.copy(
                plot = plot.copy(
                    series = updated,
                    usesTime = updated.any { it.expr?.usesTime == true || it.xExpr?.usesTime == true },
                ),
            )
            true
        } catch (_: Exception) {
            false
        }
    }
    fun updatePlotDomain(min: Double, max: Double): Boolean {
        val plot = spec.plot ?: return false
        if (!min.isFinite() || !max.isFinite() || max <= min) return false
        spec = spec.copy(plot = plot.copy(domain = listOf(min, max)))
        selected = -1
        return true
    }
    fun toggleStep(index: Int) {
        if (index !in spec.steps.indices) return
        stepsDone = if (index in stepsDone) stepsDone - index else stepsDone + index
    }
    val quizTotal: Int get() = spec.cards.count { it.choices.isNotEmpty() }
    fun quizScore(): Int = spec.cards.withIndex().count { (index, card) ->
        card.choices.isNotEmpty() && answers[index] == card.answer
    }
    fun answerCard(index: Int, choice: Int) {
        if (index !in spec.cards.indices) return
        val card = spec.cards[index]
        if (card.choices.isEmpty() || choice !in card.choices.indices) return
        if (index in answers) return
        answers = answers + (index to choice)
    }
    fun toggleFlashcard(index: Int) {
        if (index !in spec.cards.indices || spec.cards[index].choices.isNotEmpty()) return
        answers = if (index in answers) answers - index else answers + (index to -1)
    }
    fun retryCard(index: Int) {
        if (index in spec.cards.indices && spec.cards[index].choices.isNotEmpty()) answers = answers - index
    }
    fun resetDeck() {
        answers = emptyMap()
        card = 0
    }
    fun sortBy(column: Int) {
        if (column !in (spec.table?.columns?.indices ?: IntRange.EMPTY)) return
        if (sortColumn == column) sortAscending = !sortAscending else { sortColumn = column; sortAscending = true }
    }
    fun sortedRows(table: AnswerTable): List<List<String>> {
        val column = sortColumn
        if (column !in table.columns.indices) return table.rows
        return table.rows.sortedWith { a, b ->
            val x = a[column]
            val y = b[column]
            val nx = x.toDoubleOrNull()
            val ny = y.toDoubleOrNull()
            val order = if (nx != null && ny != null) nx.compareTo(ny) else x.compareTo(y, ignoreCase = true)
            if (sortAscending) order else -order
        }
    }
    fun reset() {
        inputs = spec.controls.map { it.initial }.toDoubleArray()
        touched = emptySet()
        checked = emptySet(); answers = emptyMap(); card = 0; node = 0
        hidden = emptySet(); selected = -1; frame = 120; playing = false
        sortColumn = -1; sortAscending = true
        tab = 0; rating = spec.rating?.initial ?: 0; openSections = emptySet(); stepsDone = emptySet()
        carousel = 0; timerRunning = false; timerElapsedMs = 0L
    }
    fun summary(): String = buildString {
        appendLine(spec.title)
        spec.controls.forEachIndexed { index, control -> appendLine("${control.label}: ${control.display(inputs[index])}") }
        spec.metrics.forEach { appendLine("${it.label}: ${answerNumber(it.expr.eval(inputs))}${it.unit}") }
        spec.plot?.let { chart ->
            val lines = chart.sample(inputs, 1.0)
            lines.forEachIndexed { i, line ->
                if (i !in hidden) {
                    val index = if (selected >= 0) selected else (line.lastIndex * frame / 120)
                    (line.getOrNull(index) ?: line.lastOrNull())?.let { p ->
                        val label = chart.labels.getOrNull(index) ?: answerNumber(p.x)
                        appendLine("${chart.series[i].name} · $label: ${answerNumber(p.y)}")
                    }
                }
            }
        }
        spec.table?.let { table ->
            appendLine("| ${table.columns.joinToString(" | ")} |")
            appendLine("| ${table.columns.joinToString(" | ") { "---" }} |")
            sortedRows(table).forEach { row -> appendLine("| ${row.joinToString(" | ")} |") }
        }
        spec.facts.forEach { appendLine("${it.label}: ${it.value}") }
        spec.rating?.let { r ->
            if (rating > 0) appendLine("${r.label}: $rating/${r.max}")
        }
        spec.timer?.let { t ->
            val total = t.seconds * 1000L
            val shown = if (t.countdown) (total - timerElapsedMs).coerceAtLeast(0L) else timerElapsedMs
            appendLine("${t.label}: ${formatAnswerTimer(shown)}")
        }
        spec.steps.forEachIndexed { i, step ->
            appendLine("${i + 1}. [${if (i in stepsDone) "x" else " "}] ${step.title}${if (step.detail.isNotBlank()) " — ${step.detail}" else ""}")
        }
        spec.timeline.forEach { appendLine("${it.time} · ${it.title}${if (it.detail.isNotBlank()) " — ${it.detail}" else ""}") }
        spec.tabs.getOrNull(tab)?.let { t -> appendLine("${t.label}: ${t.text}") }
        spec.sections.forEach { s -> appendLine("${s.title}: ${s.text}") }
        spec.carousel.getOrNull(carousel)?.let { c -> appendLine("${c.title}: ${c.body}") }
        spec.nodes.getOrNull(node)?.let { appendLine("${it.label}: ${it.detail}") }
        spec.checklist.forEachIndexed { i, label -> appendLine("- [${if (i in checked) "x" else " "}] $label") }
        spec.cards.forEachIndexed { index, cardItem ->
            appendLine("${index + 1}. ${cardItem.question}")
            val chosen = answers[index]
            when {
                cardItem.choices.isEmpty() -> if (chosen != null && cardItem.explanation.isNotBlank()) {
                    appendLine(cardItem.explanation)
                }
                chosen == null -> appendLine("—")
                else -> {
                    val label = cardItem.choices.getOrNull(chosen).orEmpty()
                    appendLine("$label ${if (chosen == cardItem.answer) "✓" else "✗"}")
                    if (chosen != cardItem.answer) {
                        cardItem.choices.getOrNull(cardItem.answer ?: -1)?.let { appendLine("✓ $it") }
                    }
                    if (cardItem.explanation.isNotBlank()) appendLine(cardItem.explanation)
                }
            }
        }
    }.trimEnd()
}

private data class AnswerKey(val message: String, val id: String)
internal class AnswerStore {
    private val recent = mutableMapOf<AnswerKey, AnswerState>()
    fun state(message: String, spec: AnswerSpec): AnswerState {
        val key = AnswerKey(message, spec.id)
        val state = recent.remove(key)?.also { it.updateSpec(spec) } ?: AnswerState(spec)
        recent[key] = state
        if (recent.size > 48) recent.remove(recent.keys.first())
        return state
    }
}
private fun AnswerPlot.linesHint(): Int = if (series.any { it.expr != null }) 120 else (series.firstOrNull()?.values?.lastIndex ?: 0)
internal val LocalAnswerStore = staticCompositionLocalOf<AnswerStore?> { null }
private val LocalAnswerMessage = compositionLocalOf<String?> { null }
private val LocalAnswerStreaming = compositionLocalOf { false }

@Composable
fun InteractiveAnswerScope(message: String, streaming: Boolean = false, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAnswerMessage provides message, LocalAnswerStreaming provides streaming, content = content)
}

/** Only enabled for assistant messages and explicit Canvas previews. Ordinary fences stay ordinary code. */
@Composable
fun InteractiveAnswerFence(raw: String, closed: Boolean, fallback: @Composable () -> Unit) {
    val message = LocalAnswerMessage.current
    val store = LocalAnswerStore.current
    if (message == null || store == null || raw.length > MaxInteractiveAnswerChars) { fallback(); return }
    val spec = remember(raw, closed) { if (closed) parseAnswerSpec(raw) else parsePartialAnswerSpec(raw) }
    if (spec == null) {
        if (!closed && LocalAnswerStreaming.current) {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AetherPrimary)
                Text(stringResource(Res.string.visual_preparing), Modifier.padding(start = 10.dp),
                    style = MaterialTheme.typography.bodySmall, color = AetherOnSurfaceVariant)
            }
        } else fallback()
        return
    }
    val state = remember(store, message, spec.id) { store.state(message, spec) }
    SideEffect { if (state.spec !== spec) state.updateSpec(spec) }
    key(state) {
        var expanded by remember { mutableStateOf(false) }
        var code by remember { mutableStateOf(false) }
        val open = LocalOpenCanvas.current
        val appendDraft = LocalAnswerDraft.current
        val edit = if (open == null) null else ({
            expanded = false
            open("visual:$message:${spec.id}", "```aether-ui\n$raw\n```")
        })
        val share: () -> Unit = {
            expanded = false
            appendDraft?.invoke(state.summary())
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = AetherSurface,
            border = BorderStroke(1.dp, AetherOnSurface.copy(alpha = .10f))) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                AnswerHeader(state, expanded = false, onExpand = { expanded = true }, onCode = { code = !code })
                if (code) fallback() else {
                    AnswerBody(state, large = false, active = !expanded)
                    AnswerFooter(edit, share)
                }
            }
        }
        if (expanded) Dialog(onDismissRequest = { expanded = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = AetherSurface) {
                Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
                    AnswerHeader(state, expanded = true, onExpand = { expanded = false }, onCode = null)
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        AnswerBody(state, large = true, active = true)
                    }
                    AnswerFooter(edit, share)
                }
            }
        }
        DisposableEffect(state) { onDispose { state.playing = false } }
    }
}

@Composable
private fun AnswerHeader(state: AnswerState, expanded: Boolean, onExpand: () -> Unit, onCode: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(state.spec.title, Modifier.weight(1f), color = AetherOnSurface, fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (onCode != null) IconButton(onClick = onCode, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Rounded.Code, stringResource(Res.string.visual_source), Modifier.size(18.dp), tint = AetherOnSurfaceVariant)
        }
        IconButton(onClick = state::reset, modifier = Modifier.size(36.dp)) {
            Icon(LucideIcons.RotateCcw, stringResource(Res.string.visual_reset), Modifier.size(16.dp), tint = AetherOnSurfaceVariant)
        }
        IconButton(onClick = onExpand, modifier = Modifier.size(36.dp)) {
            Icon(if (expanded) LucideIcons.X else Icons.Rounded.Fullscreen,
                stringResource(if (expanded) Res.string.common_close else Res.string.visual_expand), Modifier.size(20.dp), tint = AetherOnSurface)
        }
    }
}

@Composable
private fun AnswerFooter(edit: (() -> Unit)?, share: () -> Unit) {
    HorizontalDivider(Modifier.padding(top = 10.dp), color = AetherOnSurface.copy(alpha = .08f))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (edit != null) TextButton(onClick = edit) {
            Icon(LucideIcons.SquarePen, null, Modifier.size(15.dp)); Spacer(Modifier.width(5.dp)); Text("Canvas")
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = share) { Text(stringResource(Res.string.canvas_draft)) }
    }
}

@Composable
private fun AnswerBody(state: AnswerState, large: Boolean, active: Boolean) {
    val spec = state.spec
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (spec.metrics.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth()) {
            val count = when { maxWidth >= 520.dp -> 3; maxWidth >= 240.dp -> 2; else -> 1 }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                spec.metrics.chunked(count).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        group.forEach { metric ->
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(AetherSurfaceHigh).padding(10.dp)) {
                                Text(metric.label, style = MaterialTheme.typography.labelMedium, color = AetherOnSurfaceVariant)
                                Text(answerNumber(metric.expr.eval(state.inputs)) + metric.unit,
                                    style = MaterialTheme.typography.titleMedium, color = AetherOnSurface, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
        spec.plot?.let { InteractivePlot(state, it, large, active) }
        spec.table?.let { InteractiveTable(state, it) }
        spec.controls.forEachIndexed { index, control ->
            val value = state.inputs[index]
            if (control.kind == AnswerControlKind.Number) {
                AnswerNumberControl(control, value) { state.set(index, it) }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(control.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = AetherOnSurface)
                    Text(control.display(value), color = AetherPrimary, style = MaterialTheme.typography.labelLarge)
                }
                if (control.kind == AnswerControlKind.Choice) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        control.options.forEachIndexed { i, label ->
                            FilterChip(selected = i == value.toInt(), onClick = { state.set(index, i.toDouble()) }, label = { Text(label) })
                        }
                    }
                } else {
                    val range = control.high - control.low
                    Slider(value = ((value - control.low) / range).toFloat(),
                        onValueChange = { state.set(index, control.low + range * it) },
                        colors = SliderDefaults.colors(thumbColor = AetherPrimary, activeTrackColor = AetherPrimary))
                }
            }
        }
        if (spec.facts.isNotEmpty()) AnswerFacts(spec.facts)
        spec.rating?.let { AnswerRating(state, it) }
        spec.timer?.let { AnswerTimer(state, it) }
        if (spec.steps.isNotEmpty()) AnswerSteps(state, spec.steps)
        if (spec.timeline.isNotEmpty()) AnswerTimeline(spec.timeline)
        if (spec.tabs.isNotEmpty()) AnswerTabs(state, spec.tabs)
        if (spec.sections.isNotEmpty()) AnswerSections(state, spec.sections)
        if (spec.carousel.isNotEmpty()) AnswerCarousel(state, spec.carousel)
        if (spec.nodes.isNotEmpty()) AnswerDiagram(state, large)
        if (spec.checklist.isNotEmpty()) {
            LinearProgressIndicator(progress = { state.checked.size.toFloat() / spec.checklist.size },
                modifier = Modifier.fillMaxWidth(), color = AetherPrimary)
            spec.checklist.forEachIndexed { i, label ->
                val done = i in state.checked
                Row(Modifier.fillMaxWidth()
                    .toggleable(value = done, role = Role.Checkbox) {
                        state.checked = if (done) state.checked - i else state.checked + i
                    }
                    .heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(done, onCheckedChange = null)
                    Text(label, Modifier.padding(start = 10.dp), color = if (done) AetherOnSurfaceVariant else AetherOnSurface)
                }
            }
        }
        if (spec.cards.isNotEmpty()) AnswerPractice(state)
    }
}

@Composable
private fun InteractiveTable(state: AnswerState, table: AnswerTable) {
    val widths = remember(table) {
        table.columns.mapIndexed { index, column ->
            val longest = maxOf(column.length, table.rows.maxOfOrNull { it.getOrNull(index)?.length ?: 0 } ?: 0)
            (longest * 7.5 + 32).coerceIn(96.0, 208.0).dp
        }
    }
    val rows = state.sortedRows(table)
    val ink = AetherOnSurface
    val meta = AetherOnSurfaceVariant
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AetherSurfaceHigh)
            .horizontalScroll(rememberScrollState()),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            table.columns.forEachIndexed { index, column ->
                val active = state.sortColumn == index
                Row(
                    Modifier.width(widths[index]).clickable(role = Role.Button) { state.sortBy(index) }
                        .padding(horizontal = 10.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(column, Modifier.weight(1f, fill = false), color = if (active) AetherPrimary else ink,
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 2)
                    if (active) Text(if (state.sortAscending) " ↑" else " ↓", color = AetherPrimary,
                        style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        HorizontalDivider(color = ink.copy(alpha = .10f))
        rows.forEachIndexed { rowIndex, row ->
            Row(
                Modifier.fillMaxWidth().then(if (rowIndex % 2 == 1) Modifier.background(AetherSurface.copy(alpha = .45f)) else Modifier),
                verticalAlignment = Alignment.Top,
            ) {
                row.forEachIndexed { index, value ->
                    Text(
                        value,
                        modifier = Modifier.width(widths[index]).padding(horizontal = 10.dp, vertical = 9.dp),
                        color = ink,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun AnswerPractice(state: AnswerState) {
    val cards = state.spec.cards
    val index = state.card.coerceIn(0, cards.lastIndex)
    val card = cards[index]
    val selected = state.answers[index]
    val isFlashcard = card.choices.isEmpty()
    val revealed = isFlashcard && selected != null
    val ink = AetherOnSurface
    val meta = AetherOnSurfaceVariant
    val success = AetherPrimary
    val error = MaterialTheme.colorScheme.error
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AetherSurfaceHigh)
            .border(1.dp, ink.copy(alpha = .09f), RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${index + 1} / ${cards.size}", style = MaterialTheme.typography.labelMedium, color = meta)
            Spacer(Modifier.weight(1f))
            if (state.quizTotal > 0) {
                Text(
                    stringResource(Res.string.visual_card_score, state.quizScore(), state.quizTotal),
                    style = MaterialTheme.typography.labelMedium,
                    color = meta,
                )
            }
        }
        LinearProgressIndicator(
            progress = { state.answers.size.toFloat() / cards.size },
            modifier = Modifier.fillMaxWidth(),
            color = AetherPrimary,
        )
        Text(card.question, color = ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (isFlashcard) {
            if (revealed) {
                HorizontalDivider(color = ink.copy(alpha = .08f))
                if (card.explanation.isNotBlank()) {
                    Text(stringResource(Res.string.visual_explanation), color = meta, style = MaterialTheme.typography.labelMedium)
                    Text(card.explanation, color = ink, style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            card.choices.forEachIndexed { choiceIndex, choice ->
                val answered = selected != null
                val correctChoice = choiceIndex == card.answer
                val chosen = selected == choiceIndex
                val tint = when {
                    !answered -> ink
                    correctChoice -> success
                    chosen -> error
                    else -> meta
                }
                val background = when {
                    answered && correctChoice -> tint.copy(alpha = .10f)
                    answered && chosen -> tint.copy(alpha = .08f)
                    else -> AetherSurface
                }
                Surface(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .then(if (!answered) Modifier.clickable(role = Role.Button) {
                            state.answerCard(index, choiceIndex)
                        } else Modifier),
                    color = background,
                    border = BorderStroke(
                        1.dp,
                        if (answered && (correctChoice || chosen)) tint.copy(alpha = .35f) else ink.copy(alpha = .10f),
                    ),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(choice, Modifier.weight(1f), color = tint, style = MaterialTheme.typography.bodyMedium)
                        if (answered && correctChoice) {
                            Icon(Icons.Rounded.Check, stringResource(Res.string.visual_correct),
                                Modifier.size(17.dp), tint = tint)
                        } else if (answered && chosen) {
                            Icon(Icons.Rounded.Close, stringResource(Res.string.visual_incorrect),
                                Modifier.size(17.dp), tint = tint)
                        }
                    }
                }
            }
            if (selected != null) {
                val isCorrect = selected == card.answer
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(if (isCorrect) Icons.Rounded.Check else Icons.Rounded.Close, null,
                        Modifier.size(16.dp), tint = if (isCorrect) success else error)
                    Text(stringResource(if (isCorrect) Res.string.visual_correct else Res.string.visual_incorrect),
                        color = if (isCorrect) success else error, style = MaterialTheme.typography.labelLarge)
                }
                if (card.explanation.isNotBlank()) {
                    Text(stringResource(Res.string.visual_explanation), color = meta, style = MaterialTheme.typography.labelMedium)
                    Text(card.explanation, color = ink, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(enabled = index > 0, onClick = { state.card = (index - 1).coerceAtLeast(0) }) {
                Icon(Icons.Rounded.ChevronLeft, stringResource(Res.string.common_back))
            }
            Spacer(Modifier.weight(1f))
            if (isFlashcard) {
                TextButton(onClick = { state.toggleFlashcard(index) }) {
                    Text(stringResource(if (revealed) Res.string.visual_hide_answer else Res.string.visual_flip))
                }
            } else if (selected != null) {
                TextButton(onClick = { state.retryCard(index) }) {
                    Text(stringResource(Res.string.visual_retry))
                }
            }
            Spacer(Modifier.weight(1f))
            IconButton(enabled = index < cards.lastIndex, onClick = { state.card = (index + 1).coerceAtMost(cards.lastIndex) }) {
                Icon(Icons.Rounded.ChevronRight, stringResource(Res.string.visual_next))
            }
        }
        if (state.answers.size == cards.size) {
            TextButton(onClick = state::resetDeck, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(Res.string.visual_restart_cards))
            }
        }
    }
}

internal fun formatAnswerTimer(millis: Long): String {
    val seconds = millis.coerceAtLeast(0L) / 1000L
    val hours = seconds / 3600L
    val minutes = (seconds % 3600L) / 60L
    val rest = seconds % 60L
    fun two(value: Long) = if (value < 10L) "0$value" else value.toString()
    return if (hours > 0L) "$hours:${two(minutes)}:${two(rest)}" else "${two(minutes)}:${two(rest)}"
}

@Composable
private fun AnswerParagraphs(text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        text.split('\n').forEach { line -> if (line.isNotBlank())
            Text(line.trimEnd(), color = AetherOnSurface, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun AnswerNumberControl(control: AnswerControl, value: Double, onChange: (Double) -> Unit) {
    var focused by remember(control.id) { mutableStateOf(false) }
    var text by remember(control.id) { mutableStateOf(answerNumber(value)) }
    LaunchedEffect(value, focused) { if (!focused) text = answerNumber(value) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(control.label, Modifier.weight(1f), color = AetherOnSurface, style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = text,
            onValueChange = { raw ->
                val cleaned = raw.filter { it.isDigit() || it == '.' || it == '-' || it == '+' || it == 'e' || it == 'E' }.take(16)
                text = cleaned
                cleaned.toDoubleOrNull()?.takeIf { it.isFinite() }?.let(onChange)
            },
            modifier = Modifier.width(124.dp).onFocusChanged { focused = it.isFocused },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            suffix = if (control.unit.isBlank()) null else { { Text(control.unit, style = MaterialTheme.typography.labelMedium) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            shape = RoundedCornerShape(12.dp),
        )
    }
}

@Composable
private fun AnswerFacts(facts: List<AnswerFact>) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AetherSurfaceHigh)) {
        facts.forEachIndexed { i, fact ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = AetherOnSurface.copy(alpha = .08f))
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp)) {
                Text(fact.label, Modifier.weight(0.42f), color = AetherOnSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Text(fact.value, Modifier.weight(0.58f), color = AetherOnSurface,
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun AnswerRating(state: AnswerState, rating: AnswerRating) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (rating.label.isNotBlank()) Text(rating.label, color = AetherOnSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            for (i in 1..rating.max) {
                val active = i <= state.rating
                Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button) {
                        state.rating = if (state.rating == i) 0 else i
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (active) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "${rating.label} $i/${rating.max}".trim(),
                        modifier = Modifier.size(23.dp),
                        tint = if (active) AetherPrimary else AetherOnSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun AnswerTimer(state: AnswerState, timer: AnswerTimer) {
    val background by SharedApplicationLifecycle.backgrounded.collectAsState()
    val focused = LocalWindowInfo.current.isWindowFocused
    val limit = timer.seconds * 1000L
    LaunchedEffect(state.timerRunning, background, focused, timer.seconds, timer.countdown) {
        if (!state.timerRunning) return@LaunchedEffect
        if (background || !focused) { state.timerRunning = false; return@LaunchedEffect }
        val base = state.timerElapsedMs
        val mark = TimeSource.Monotonic.markNow()
        while (state.timerRunning) {
            val elapsed = base + mark.elapsedNow().inWholeMilliseconds
            if (timer.countdown && elapsed >= limit) {
                state.timerElapsedMs = limit
                state.timerRunning = false
            } else state.timerElapsedMs = elapsed
            delay(100)
        }
    }
    val remaining = if (timer.countdown) (limit - state.timerElapsedMs).coerceAtLeast(0L) else state.timerElapsedMs
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AetherSurfaceHigh).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (timer.label.isNotBlank()) Text(timer.label, Modifier.weight(1f), color = AetherOnSurface,
                style = MaterialTheme.typography.bodyMedium)
            Text(formatAnswerTimer(remaining), color = AetherOnSurface,
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        }
        if (timer.countdown) LinearProgressIndicator(
            progress = { (state.timerElapsedMs.toFloat() / limit).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(), color = AetherPrimary,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            val done = timer.countdown && state.timerElapsedMs >= limit
            IconButton(onClick = {
                if (done) { state.timerElapsedMs = 0L; state.timerRunning = true }
                else state.timerRunning = !state.timerRunning
            }) {
                Icon(if (state.timerRunning) Icons.Rounded.Pause else if (done) Icons.Rounded.Replay else Icons.Rounded.PlayArrow,
                    stringResource(if (state.timerRunning) Res.string.visual_pause else Res.string.visual_play), tint = AetherPrimary)
            }
            IconButton(onClick = { state.timerRunning = false; state.timerElapsedMs = 0L }) {
                Icon(LucideIcons.RotateCcw, stringResource(Res.string.visual_reset), Modifier.size(18.dp), tint = AetherOnSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AnswerSteps(state: AnswerState, steps: List<AnswerStep>) {
    val done = state.stepsDone.size
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("$done/${steps.size}", style = MaterialTheme.typography.labelMedium, color = AetherOnSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        LinearProgressIndicator(progress = { done.toFloat() / steps.size },
            modifier = Modifier.weight(1f), color = AetherPrimary)
    }
    steps.forEachIndexed { i, step ->
        val finished = i in state.stepsDone
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AetherSurfaceHigh)
                .toggleable(value = finished, role = Role.Checkbox) { state.toggleStep(i) }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).clip(CircleShape)
                    .background(if (finished) AetherPrimary else AetherOnSurface.copy(alpha = .10f)),
                    contentAlignment = Alignment.Center) {
                    if (finished) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = AetherOnPrimary)
                    else Text("${i + 1}", color = AetherOnSurface, style = MaterialTheme.typography.labelMedium)
                }
                Text(step.title, Modifier.padding(start = 10.dp), color = AetherOnSurface,
                    fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium,
                    textDecoration = if (finished) TextDecoration.LineThrough else null)
            }
            if (step.detail.isNotBlank()) Text(step.detail, Modifier.padding(start = 34.dp),
                color = AetherOnSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun AnswerTimeline(items: List<AnswerTimelineItem>) {
    val track = AetherOnSurface.copy(alpha = .25f)
    items.forEachIndexed { i, item ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Text(item.time, Modifier.width(62.dp).padding(top = 2.dp), color = AetherPrimary,
                style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End)
            Box(Modifier.width(22.dp).fillMaxHeight()) {
                Canvas(Modifier.align(Alignment.TopCenter).width(12.dp).fillMaxHeight()) {
                    if (i < items.lastIndex) drawLine(track, Offset(size.width / 2, 12.dp.toPx()),
                        Offset(size.width / 2, size.height), 1.5.dp.toPx())
                }
                Box(Modifier.align(Alignment.TopCenter).offset(y = 4.dp).size(9.dp).clip(CircleShape).background(AetherPrimary))
            }
            Column(Modifier.weight(1f).padding(start = 4.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.title, color = AetherOnSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (item.detail.isNotBlank()) Text(item.detail, color = AetherOnSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun AnswerTabs(state: AnswerState, tabs: List<AnswerTab>) {
    val selected = state.tab.coerceIn(0, tabs.lastIndex)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        .clip(RoundedCornerShape(12.dp)).background(AetherSurfaceHigh).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        tabs.forEachIndexed { i, tab ->
            val active = i == selected
            Box(Modifier.clip(RoundedCornerShape(10.dp)).background(if (active) AetherSurface else Color.Transparent)
                .selectable(selected = active, role = Role.Tab) { state.tab = i }
                .padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(tab.label, color = if (active) AetherPrimary else AetherOnSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
    AnswerParagraphs(tabs[selected].text)
}

@Composable
private fun AnswerSections(state: AnswerState, sections: List<AnswerSection>) {
    sections.forEachIndexed { i, section ->
        val open = i in state.openSections
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(AetherSurfaceHigh)) {
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                state.openSections = if (open) state.openSections - i else state.openSections + i
            }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(section.title, Modifier.weight(1f), color = AetherOnSurface, style = MaterialTheme.typography.labelLarge)
                Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
                    Modifier.size(18.dp), tint = AetherOnSurfaceVariant)
            }
            AnimatedVisibility(visible = open) {
                Box(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) { AnswerParagraphs(section.text) }
            }
        }
    }
}

@Composable
private fun AnswerCarousel(state: AnswerState, items: List<AnswerCarouselItem>) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(listState, items.size) {
        snapshotFlow { listState.firstVisibleItemIndex }.collect { state.carousel = it.coerceIn(0, items.lastIndex) }
    }
    LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        itemsIndexed(items) { _, item ->
            Column(Modifier.width(232.dp).clip(RoundedCornerShape(14.dp)).background(AetherSurfaceHigh).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, color = AetherOnSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                AnswerParagraphs(item.body)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(enabled = state.carousel > 0, onClick = {
            scope.launch { listState.animateScrollToItem((state.carousel - 1).coerceAtLeast(0)) }
        }) { Icon(Icons.Rounded.ChevronLeft, stringResource(Res.string.common_back)) }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
            items.forEachIndexed { i, _ ->
                Box(Modifier.padding(horizontal = 3.dp).size(if (i == state.carousel) 8.dp else 6.dp).clip(CircleShape)
                    .background(if (i == state.carousel) AetherPrimary else AetherOnSurface.copy(alpha = .22f)))
            }
        }
        IconButton(enabled = state.carousel < items.lastIndex, onClick = {
            scope.launch { listState.animateScrollToItem((state.carousel + 1).coerceAtMost(items.lastIndex)) }
        }) { Icon(Icons.Rounded.ChevronRight, stringResource(Res.string.visual_next)) }
    }
}
