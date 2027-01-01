package com.zhousl.aether.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhousl.aether.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class ChangeFileGroup {
    Staged, Unstaged, Untracked, Other;

    val label: Int
        get() = when (this) {
            Staged -> R.string.project_changes_group_staged
            Unstaged -> R.string.project_changes_group_unstaged
            Untracked -> R.string.project_changes_group_untracked
            Other -> R.string.project_changes_group_other
        }
}

private fun ProjectChangedFile.group(): ChangeFileGroup = when {
    isUntracked -> ChangeFileGroup.Untracked
    hasStaged -> ChangeFileGroup.Staged
    hasUnstaged -> ChangeFileGroup.Unstaged
    else -> ChangeFileGroup.Other
}

@Composable
internal fun ProjectChangesView(changes: ProjectChanges, onAskAgent: (() -> Unit)? = null) {
    var selectedPath by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var phoneFilesOpen by rememberSaveable { mutableStateOf(true) }
    var wideFilesOpen by rememberSaveable { mutableStateOf(true) }
    var splitOnWide by rememberSaveable { mutableStateOf(true) }
    val filtered = remember(changes, query) {
        val terms = query.trim().split(' ').filter { it.isNotEmpty() }
        changes.files.filter { file ->
            terms.all { file.path.contains(it, ignoreCase = true) || file.oldPath?.contains(it, ignoreCase = true) == true }
        }
    }
    val selected = filtered.firstOrNull { it.path == selectedPath } ?: filtered.firstOrNull()
    val totalAdded = remember(changes) { changes.files.sumOf { it.added } }
    val totalRemoved = remember(changes) { changes.files.sumOf { it.removed } }
    val grouped = remember(filtered) {
        ChangeFileGroup.entries.map { group -> group to filtered.filter { it.group() == group } }
            .filter { it.second.isNotEmpty() }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 700.dp
        val showFiles = if (wide) wideFilesOpen else phoneFilesOpen
        val selectFile = { path: String ->
            selectedPath = path
            if (!wide) phoneFilesOpen = false
        }
        val selectedIndex = filtered.indexOfFirst { it.path == selected?.path }
        val moveSelection = { delta: Int ->
            if (selectedIndex >= 0) filtered.getOrNull((selectedIndex + delta).coerceIn(0, filtered.lastIndex))?.let {
                selectFile(it.path)
            }
        }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(
                        stringResource(R.string.project_changes_title),
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (changes.files.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("+$totalAdded", color = ChangeAdditionColor(), style = MaterialTheme.typography.labelSmall)
                        Text("−$totalRemoved", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (onAskAgent != null) IconButton(onClick = onAskAgent, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        stringResource(R.string.project_changes_ask_agent),
                        Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                if (wide && selected != null) {
                    TextButton(onClick = { splitOnWide = !splitOnWide }) {
                        Text(stringResource(if (splitOnWide) R.string.project_changes_use_unified else R.string.project_changes_use_split))
                    }
                }
                TextButton(onClick = {
                    if (wide) wideFilesOpen = !wideFilesOpen else phoneFilesOpen = !phoneFilesOpen
                }) {
                    Icon(Icons.Rounded.Folder, null, Modifier.size(15.dp))
                    Text(
                        stringResource(R.string.project_changes_files, changes.files.size),
                        Modifier.padding(start = 5.dp),
                    )
                }
            }
            HorizontalDivider()
            if (changes.limited) {
                Text(
                    stringResource(R.string.project_changes_limited),
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (selected == null) {
                ChangesMessage(R.string.project_changes_empty)
            } else if (wide) {
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    key(selected.path) {
                        ChangedFileContent(
                            selected, splitOnWide, Modifier.weight(1f),
                            onPrevious = if (selectedIndex > 0) ({ moveSelection(-1) }) else null,
                            onNext = if (selectedIndex in 0 until filtered.lastIndex) ({ moveSelection(1) }) else null,
                        )
                    }
                    if (showFiles) {
                        VerticalDivider()
                        ChangedFileNavigator(grouped, selected.path, query, { query = it }, selectFile, Modifier.width(250.dp))
                    }
                }
            } else {
                if (showFiles) {
                    ChangedFileNavigator(
                        grouped, selected.path, query, { query = it }, selectFile,
                        Modifier.fillMaxWidth().heightIn(max = 190.dp),
                    )
                    HorizontalDivider()
                }
                key(selected.path) {
                    ChangedFileContent(
                        selected, false, Modifier.fillMaxWidth().weight(1f),
                        onPrevious = if (selectedIndex > 0) ({ moveSelection(-1) }) else null,
                        onNext = if (selectedIndex in 0 until filtered.lastIndex) ({ moveSelection(1) }) else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChangedFileNavigator(
    groups: List<Pair<ChangeFileGroup, List<ProjectChangedFile>>>,
    selected: String,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelect: (String) -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val searchLabel = stringResource(R.string.project_changes_filter)
    Column(modifier) {
        BasicTextField(
            value = query,
            onValueChange = { onQueryChange(it.take(256)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(12.dp)).background(colors.surfaceVariant.copy(alpha = 0.45f))
                .semantics { contentDescription = searchLabel }.padding(horizontal = 10.dp, vertical = 8.dp),
            textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            decorationBox = { field ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                    Box(Modifier.weight(1f).padding(start = 6.dp)) {
                        if (query.isEmpty()) Text(searchLabel, style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant, maxLines = 1)
                        field()
                    }
                }
            },
        )
        if (groups.isEmpty()) {
            ChangesMessage(R.string.project_changes_no_matches)
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).selectableGroup()) {
                groups.forEach { (group, files) ->
                    item(key = "header:${group.name}") {
                        Text(
                            "${stringResource(group.label)} · ${files.size}",
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                        )
                    }
                    items(files, key = { "${group.name}:${it.path}" }) { file ->
                        val isSelected = file.path == selected
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 5.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) colors.secondaryContainer else Color.Transparent)
                                .selectable(isSelected, role = Role.Tab) { onSelect(file.path) }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 4.dp)) {
                                Text(
                                    file.path,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                if (file.isPartiallyStaged) Text(
                                    stringResource(R.string.project_changes_partially_staged),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.tertiary,
                                )
                            }
                            ChangeCounts(file)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChangedFileContent(
    file: ProjectChangedFile,
    split: Boolean,
    modifier: Modifier,
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
) {
    val splitRows by key(file.path, file.lines, split) {
        produceState<List<ProjectSplitLine>?>(null) {
            if (split) value = withContext(Dispatchers.Default) { splitProjectChanges(file.lines) }
        }
    }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 4.dp)) {
                Text(file.path, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall)
                if (file.oldPath != null) Text(
                    stringResource(R.string.project_changes_previous_path, file.oldPath),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            ChangeCounts(file)
            if (onPrevious != null || onNext != null) {
                IconButton(onClick = { onPrevious?.invoke() }, enabled = onPrevious != null, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        stringResource(R.string.project_changes_previous_file),
                        Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = { onNext?.invoke() }, enabled = onNext != null, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        stringResource(R.string.project_changes_next_file),
                        Modifier.size(20.dp),
                    )
                }
            }
        }
        HorizontalDivider()
        if (file.lines.isEmpty()) {
            ChangesMessage(if (file.status == "??") R.string.project_changes_untracked else R.string.project_changes_no_hunk)
            return
        }
        if (split) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp)) {
                Text(stringResource(R.string.project_changes_before), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                Text(stringResource(R.string.project_changes_after), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
            }
        }
        if (split && splitRows == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp))
            }
            return
        }
        SelectionContainer(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (split) {
                    items(splitRows.orEmpty()) { pair ->
                        val fullWidth = pair.old?.takeIf { it.kind == ProjectChangeKind.Hunk || it.kind == ProjectChangeKind.Note }
                        if (fullWidth != null) ChangedCodeCell(fullWidth, null, true, Modifier.fillMaxWidth())
                        else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                            ChangedCodeCell(pair.old, pair.old?.oldLine, false, Modifier.weight(1f).fillMaxHeight())
                            VerticalDivider()
                            ChangedCodeCell(pair.new, pair.new?.newLine, false, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                } else {
                    items(file.lines) { line ->
                        ChangedCodeCell(line, null, true, Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun ChangedCodeCell(line: ProjectChangeLine?, sideLine: Int?, unified: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val codeStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val added = ChangeAdditionColor()
    val removed = colors.error
    val tint = when (line?.kind) {
        ProjectChangeKind.Added -> added.copy(alpha = 0.12f)
        ProjectChangeKind.Removed -> removed.copy(alpha = 0.10f)
        ProjectChangeKind.Hunk, ProjectChangeKind.Note -> colors.surfaceVariant.copy(alpha = 0.55f)
        null -> colors.surfaceVariant.copy(alpha = 0.28f)
        ProjectChangeKind.Context -> Color.Transparent
    }
    Row(modifier.background(tint).heightIn(min = 23.dp).padding(horizontal = 5.dp, vertical = 3.dp)) {
        if (line?.kind == ProjectChangeKind.Hunk || line?.kind == ProjectChangeKind.Note) {
            Text(line.text, Modifier.weight(1f), style = codeStyle, color = colors.onSurfaceVariant)
        } else {
            if (unified) {
                ChangeLineNumber(line?.oldLine)
                ChangeLineNumber(line?.newLine)
            } else ChangeLineNumber(sideLine)
            val sign = when (line?.kind) {
                ProjectChangeKind.Added -> "+"
                ProjectChangeKind.Removed -> "−"
                else -> ""
            }
            Text(sign, Modifier.width(13.dp), style = codeStyle,
                color = if (line?.kind == ProjectChangeKind.Added) added else removed)
            if (line != null) Text(line.text, Modifier.weight(1f), style = codeStyle)
        }
    }
}

@Composable
private fun ChangeLineNumber(line: Int?) {
    Text(
        line?.toString().orEmpty(), Modifier.width(42.dp).padding(end = 4.dp),
        textAlign = TextAlign.End,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ChangeCounts(file: ProjectChangedFile) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        val style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
        if (file.added > 0) Text("+${file.added}", color = ChangeAdditionColor(), style = style)
        if (file.removed > 0) Text("−${file.removed}", color = MaterialTheme.colorScheme.error, style = style)
        if (file.added == 0 && file.removed == 0 && file.status != null) {
            Text(file.status, color = MaterialTheme.colorScheme.onSurfaceVariant, style = style)
        }
    }
}

@Composable
private fun ChangeAdditionColor(): Color =
    if (androidx.compose.foundation.isSystemInDarkTheme()) Color(0xff78dba1) else Color(0xff176638)

@Composable
private fun ChangesMessage(label: Int) {
    Text(
        stringResource(label), Modifier.padding(14.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}
