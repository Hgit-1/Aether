package com.zhousl.aether.ui

import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

internal enum class OfficeKind(val maxBytes: Long) {
    PDF(48L shl 20), WORD(24L shl 20), SHEET(24L shl 20), SLIDES(24L shl 20);
}

internal val OfficeKind.isZip get() = this != OfficeKind.PDF

internal fun officeDocumentKind(name: String): OfficeKind? = when (name.substringAfterLast('.', "").lowercase()) {
    "pdf" -> OfficeKind.PDF
    "docx" -> OfficeKind.WORD
    "xlsx" -> OfficeKind.SHEET
    "pptx" -> OfficeKind.SLIDES
    else -> null
}

internal data class OfficeSection(val name: String = "", val lines: List<String>, val rows: List<List<String>> = emptyList())
internal data class OfficeDocument(val sections: List<OfficeSection>, val limited: Boolean)

private const val XML_LIMIT = 2 * 1024 * 1024
private const val MAX_SECTIONS = 20
private const val MAX_ROWS = 120
private const val MAX_COLS = 24
private const val MAX_CHARS = 160_000
private val wordNamespaces = setOf("http://schemas.openxmlformats.org/wordprocessingml/2006/main", "http://purl.oclc.org/ooxml/wordprocessingml/main")
private val sheetNamespaces = setOf("http://schemas.openxmlformats.org/spreadsheetml/2006/main", "http://purl.oclc.org/ooxml/spreadsheetml/main")
private val slideNamespaces = setOf("http://schemas.openxmlformats.org/presentationml/2006/main", "http://purl.oclc.org/ooxml/presentationml/main")
private val drawingNamespaces = setOf("http://schemas.openxmlformats.org/drawingml/2006/main", "http://purl.oclc.org/ooxml/drawingml/main")
private val relationNamespaces = setOf("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "http://purl.oclc.org/ooxml/officeDocument/relationships")

internal fun readOfficeDocument(file: File, kind: OfficeKind, checkActive: () -> Unit = {}): OfficeDocument =
    ZipFile(file).use { zip ->
        require(kind.isZip && file.length() in 1..kind.maxBytes && zip.size() <= 8_000)
        OfficePackage(zip, checkActive).read(kind)
    }

private class OfficePackage(private val zip: ZipFile, private val check: () -> Unit) {
    var limited = false
    var remaining = MAX_CHARS

    private fun part(path: String, optional: Boolean = false, event: (XmlPullParser, Int) -> Unit) {
        val entry = zip.getEntry(path)
        if (entry == null && optional) return
        require(entry != null && !entry.isDirectory)
        if (entry.size !in 0..XML_LIMIT.toLong()) throw IOException("Document XML part exceeds the preview limit")
        val bytes = zip.getInputStream(entry).use { input ->
            val out = java.io.ByteArrayOutputStream(minOf(entry.size.toInt(), 32_768))
            val chunk = ByteArray(8192)
            while (true) {
                check()
                val size = input.read(chunk)
                if (size < 0) break
                require(out.size() + size <= XML_LIMIT)
                out.write(chunk, 0, size)
            }
            out.toByteArray()
        }
        val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        parser.setInput(bytes.inputStream(), null)
        var count = 0
        while (true) {
            if (++count % 128 == 0) check()
            when (val token = parser.nextToken()) {
                XmlPullParser.END_DOCUMENT -> break
                XmlPullParser.DOCDECL -> throw IOException("DOCTYPE is not allowed in an Office preview")
                else -> {
                    require(parser.depth <= 96 && count <= 400_000)
                    event(parser, token)
                }
            }
        }
    }

    private fun append(builder: StringBuilder, value: String, limit: Int = 8_000) {
        val available = minOf(limit - builder.length, remaining).coerceAtLeast(0)
        if (value.length > available) limited = true
        val take = minOf(value.length, available)
        builder.append(value, 0, take)
        remaining -= take
    }

    private fun text(p: XmlPullParser, event: Int) = when (event) {
        XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF,
        XmlPullParser.IGNORABLE_WHITESPACE -> p.text.orEmpty()
        else -> null
    }

    private fun paragraphs(partName: String, namespaces: Set<String>, word: Boolean): List<String> {
        val lines = mutableListOf<String>()
        var paragraph = -1
        var textDepth = -1
        val line = StringBuilder()
        part(partName) { p, e ->
            if (e == XmlPullParser.START_TAG && p.namespace in namespaces) {
                when (p.name) {
                    "p" -> if (paragraph < 0) { paragraph = p.depth; line.clear() }
                    "t" -> if (paragraph >= 0) textDepth = p.depth
                    "br", "cr" -> if (paragraph >= 0) append(line, "\n")
                    "tab" -> if (word && paragraph >= 0) append(line, "\t")
                }
            } else if (e == XmlPullParser.END_TAG) {
                if (p.depth == textDepth) textDepth = -1
                if (p.depth == paragraph) {
                    if (line.isNotBlank()) {
                        if (lines.size < 1_500) lines += line.toString() else limited = true
                    }
                    paragraph = -1
                }
            } else if (textDepth >= 0) text(p, e)?.let { append(line, it) }
        }
        return lines
    }

    /** Only known internal part types can be resolved; external links are never opened. */
    private fun relationships(file: String, folder: String, kind: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        part(file) { p, e ->
            if (e != XmlPullParser.START_TAG || p.name != "Relationship" ||
                p.namespace != "http://schemas.openxmlformats.org/package/2006/relationships") return@part
            if (p.getAttributeValue(null, "TargetMode") == "External") return@part
            val type = p.getAttributeValue(null, "Type") ?: return@part
            if (!relationNamespaces.any { type == "$it/$kind" }) return@part
            val id = p.getAttributeValue(null, "Id") ?: return@part
            val target = p.getAttributeValue(null, "Target") ?: return@part
            val candidate = if (target.startsWith('/')) target.drop(1) else "$folder/$target"
            val prefix = if (kind == "worksheet") "xl/worksheets/" else "ppt/slides/"
            if (candidate.startsWith(prefix) && candidate.endsWith(".xml") &&
                candidate.removePrefix(prefix).matches(Regex("[A-Za-z0-9_.-]+[.]xml"))) {
                require(result.size < 4_000)
                result[id] = candidate
            }
        }
        return result
    }

    private fun id(p: XmlPullParser): String? = relationNamespaces.firstNotNullOfOrNull { p.getAttributeValue(it, "id") }

    private fun workbook(): List<OfficeSection> {
        val names = mutableListOf<Pair<String, String>>()
        part("xl/workbook.xml") { p, e ->
            if (e == XmlPullParser.START_TAG && p.name == "sheet" && p.namespace in sheetNamespaces) {
                id(p)?.let {
                    if (names.size < MAX_SECTIONS) names += it to p.getAttributeValue(null, "name").orEmpty().take(120)
                    else limited = true
                }
            }
        }
        val paths = relationships("xl/_rels/workbook.xml.rels", "xl", "worksheet")
        val strings = mutableListOf<String>()
        var sharedDepth = -1
        var textDepth = -1
        val shared = StringBuilder()
        part("xl/sharedStrings.xml", optional = true) { p, e ->
            if (e == XmlPullParser.START_TAG && p.namespace in sheetNamespaces) when (p.name) {
                "si" -> { sharedDepth = p.depth; shared.clear() }
                "t" -> if (sharedDepth >= 0 && strings.size < 10_000) textDepth = p.depth
            } else if (e == XmlPullParser.END_TAG) {
                if (p.depth == textDepth) textDepth = -1
                if (p.depth == sharedDepth) {
                    if (strings.size < 10_000) strings += shared.toString() else limited = true
                    sharedDepth = -1
                }
            } else if (textDepth >= 0) text(p, e)?.let { append(shared, it, 800) }
        }
        return names.mapNotNull { (id, name) ->
            val path = paths[id] ?: run { limited = true; return@mapNotNull null }
            val rows = mutableListOf<List<String>>()
            var row = mutableListOf<String>()
            var rowDepth = -1
            var cellDepth = -1
            var valueDepth = -1
            var column = 0
            var type = ""
            val value = StringBuilder()
            part(path) { p, e ->
                if (e == XmlPullParser.START_TAG && p.namespace in sheetNamespaces) when (p.name) {
                    "row" -> {
                        rowDepth = p.depth
                        row = mutableListOf()
                    }
                    "c" -> if (rowDepth >= 0 && rows.size < MAX_ROWS) {
                        cellDepth = p.depth
                        val label = p.getAttributeValue(null, "r")?.takeWhile { it in 'A'..'Z' }.orEmpty()
                        column = if (label.isEmpty()) row.size else label.take(4).fold(0) { n, c -> n * 26 + (c - 'A' + 1) } - 1
                        type = p.getAttributeValue(null, "t").orEmpty()
                        value.clear()
                        if (column >= MAX_COLS) limited = true
                    }
                    "v" -> if (cellDepth >= 0 && column < MAX_COLS) valueDepth = p.depth
                    "t" -> if (cellDepth >= 0 && column < MAX_COLS && type == "inlineStr") valueDepth = p.depth
                } else if (e == XmlPullParser.END_TAG) {
                    if (p.depth == valueDepth) valueDepth = -1
                    if (p.depth == cellDepth) {
                        if (column in 0 until MAX_COLS) {
                            while (row.size <= column) row += ""
                            row[column] = when (type) {
                                "s" -> {
                                    val resolved = value.toString().toIntOrNull()?.let(strings::getOrNull)
                                    if (resolved == null) { limited = true; "" }
                                    else StringBuilder().also { append(it, resolved, 800) }.toString()
                                }
                                "b" -> if (value.toString() == "1") "TRUE" else "FALSE"
                                else -> value.toString()
                            }
                        }
                        cellDepth = -1
                    }
                    if (p.depth == rowDepth) {
                        if (rows.size < MAX_ROWS) rows += row else limited = true
                        rowDepth = -1
                    }
                } else if (valueDepth >= 0) text(p, e)?.let { append(value, it, 800) }
            }
            OfficeSection(name, emptyList(), rows)
        }
    }

    private fun slides(): List<OfficeSection> {
        val ids = mutableListOf<String>()
        part("ppt/presentation.xml") { p, e ->
            if (e == XmlPullParser.START_TAG && p.name == "sldId" && p.namespace in slideNamespaces) {
                id(p)?.let { if (ids.size < MAX_SECTIONS) ids += it else limited = true }
            }
        }
        val paths = relationships("ppt/_rels/presentation.xml.rels", "ppt", "slide")
        return ids.mapNotNull { slide ->
            paths[slide]?.let { OfficeSection(lines = paragraphs(it, drawingNamespaces, word = false)) }
                ?: run { limited = true; null }
        }
    }

    fun read(kind: OfficeKind): OfficeDocument {
        val sections = when (kind) {
            OfficeKind.WORD -> listOf(OfficeSection(lines = paragraphs("word/document.xml", wordNamespaces, word = true)))
            OfficeKind.SHEET -> workbook()
            OfficeKind.SLIDES -> slides()
            OfficeKind.PDF -> error("PDF uses Android's renderer")
        }
        require(sections.isNotEmpty())
        return OfficeDocument(sections, limited)
    }
}
