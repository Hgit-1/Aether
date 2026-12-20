package com.zhousl.aether.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhousl.aether.R
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal fun copyPreviewFile(input: InputStream, file: File, limit: Long, check: () -> Unit) {
    file.outputStream().use { out ->
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            check()
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) throw IOException("File exceeds the preview limit")
            out.write(buffer, 0, n)
        }
    }
}

private sealed interface OfficeContent {
    data object Error : OfficeContent
    data class Pdf(val file: File, val pageCount: Int) : OfficeContent
    data class Structure(val document: OfficeDocument) : OfficeContent
}

private inline fun <T> renderPdfFile(file: File, action: (PdfRenderer) -> T): T {
    val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    val renderer = try {
        PdfRenderer(fd)
    } catch (e: Exception) {
        fd.close()
        throw e
    }
    return renderer.use(action)
}

@Composable
internal fun OfficeDocumentPreview(kind: OfficeKind, fileKey: Any, load: suspend (File) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    var content by remember(fileKey, kind) { mutableStateOf<OfficeContent?>(null) }
    val currentLoad by rememberUpdatedState(load)
    LaunchedEffect(fileKey, kind) {
        var cache: File? = null
        try {
            val file = withContext(Dispatchers.IO) {
                File.createTempFile("aether-office-", ".preview", context.cacheDir).also { cache = it }
            }
            currentLoad(file)
            content = withContext(Dispatchers.IO) {
                require(file.length() in 1..kind.maxBytes)
                when (kind) {
                    OfficeKind.PDF -> OfficeContent.Pdf(file, renderPdfFile(file) { it.pageCount }.also { require(it > 0) })
                    else -> OfficeContent.Structure(readOfficeDocument(file, kind) { ensureActive() })
                }
            }
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            content = OfficeContent.Error
        } finally {
            cache?.delete()
        }
    }
    Box(modifier.fillMaxWidth().heightIn(min = 140.dp), contentAlignment = Alignment.Center) {
        when (val result = content) {
            null -> CircularProgressIndicator()
            OfficeContent.Error -> Text(stringResource(R.string.office_preview_failed), Modifier.padding(16.dp))
            is OfficeContent.Pdf -> PdfPreview(result.file, result.pageCount, fileKey)
            is OfficeContent.Structure -> StructuredOfficePreview(result.document, kind, fileKey)
        }
    }
}

@Composable
private fun PdfPreview(file: File, count: Int, fileKey: Any) {
    var page by rememberSaveable(fileKey.toString()) { mutableIntStateOf(0) }
    var zoom by rememberSaveable(fileKey.toString()) { mutableStateOf(false) }
    val index = page.coerceIn(0, count - 1)
    Column(Modifier.fillMaxSize()) {
        PreviewPaging(index, count, onPage = { page = it }) {
            TextButton(onClick = { zoom = !zoom }) {
                Text(stringResource(if (zoom) R.string.office_fit_width else R.string.office_zoom))
            }
        }
        key(file, index) {
            var image by remember { mutableStateOf<ImageBitmap?>(null) }
            var failed by remember { mutableStateOf(false) }
            LaunchedEffect(file, index) {
                try {
                    image = withContext(Dispatchers.IO) {
                        renderPdfFile(file) { renderer ->
                            renderer.openPage(index).use { pdf ->
                                require(pdf.width > 0 && pdf.height > 0)
                                val scale = 2048f / maxOf(pdf.width, pdf.height)
                                val width = (pdf.width * scale).toInt().coerceAtLeast(1)
                                val height = (pdf.height * scale).toInt().coerceAtLeast(1)
                                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                                try {
                                    bitmap.eraseColor(Color.WHITE)
                                    pdf.render(bitmap, null, Matrix().apply { setScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    bitmap.asImageBitmap()
                                } catch (e: Exception) {
                                    bitmap.recycle()
                                    throw e
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed = true
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
                val displayWidth = maxWidth * if (zoom) 1.65f else .98f
                val loaded = image
                when {
                    failed -> Text(stringResource(R.string.office_preview_failed), Modifier.padding(16.dp))
                    loaded == null -> CircularProgressIndicator(Modifier.padding(16.dp))
                    else -> Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())) {
                        Image(loaded, stringResource(R.string.office_preview_page, index + 1, count),
                            Modifier.width(displayWidth).aspectRatio(loaded.width.toFloat() / loaded.height))
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewPaging(index: Int, count: Int, onPage: (Int) -> Unit, extra: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = { onPage(index - 1) }, enabled = index > 0) { Text(stringResource(R.string.office_previous)) }
        Text(stringResource(R.string.office_preview_page, index + 1, count), style = MaterialTheme.typography.labelMedium)
        extra()
        TextButton(onClick = { onPage(index + 1) }, enabled = index + 1 < count) { Text(stringResource(R.string.office_next)) }
    }
}

@Composable
private fun StructuredOfficePreview(document: OfficeDocument, kind: OfficeKind, fileKey: Any) {
    var current by rememberSaveable(fileKey.toString()) { mutableIntStateOf(0) }
    val index = current.coerceIn(0, document.sections.lastIndex)
    val section = document.sections[index]
    Column(Modifier.fillMaxSize()) {
        Text(stringResource(R.string.office_preview_reflow), Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (document.sections.size > 1) PreviewPaging(index, document.sections.size, onPage = { current = it })
        if (section.name.isNotBlank()) Text(section.name, Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.titleSmall)
        key(index) {
            SelectionContainer(Modifier.weight(1f)) {
                if (kind == OfficeKind.SHEET && section.rows.any { it.isNotEmpty() }) {
                    val columns = section.rows.maxOf { it.size }
                    Box(Modifier.horizontalScroll(rememberScrollState())) {
                        LazyColumn(Modifier.width((columns * 130 + 10).dp)) {
                            items(section.rows) { row ->
                                Row {
                                    repeat(columns) { col ->
                                        Text(row.getOrElse(col) { "" }, Modifier.width(130.dp).padding(6.dp),
                                            style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (section.lines.isEmpty()) item { Text(stringResource(R.string.office_preview_no_text)) }
                        items(section.lines) { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
        if (document.limited) Text(stringResource(R.string.office_preview_limited), Modifier.padding(8.dp), style = MaterialTheme.typography.labelSmall)
    }
}
