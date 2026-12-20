package com.zhousl.aether.ui

import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [32])
class OfficeDocumentReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private val word = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private val sheet = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private val presentation = "http://schemas.openxmlformats.org/presentationml/2006/main"
    private val drawing = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private val relation = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private val packageRelation = "http://schemas.openxmlformats.org/package/2006/relationships"

    private fun file(vararg entries: Pair<String, String>): File = tmp.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((path, xml) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(xml.toByteArray())
                zip.closeEntry()
            }
        }
    }

    @Test fun wordShowsParagraphsWithoutShowingMarkupOrReadingAuxiliaryParts() {
        val doc = readOfficeDocument(file("word/document.xml" to """
            <w:document xmlns:w="$word"><w:body>
              <w:p><w:r><w:t>研究 &amp; 分析</w:t><w:br/><w:t>第二行</w:t></w:r></w:p>
              <w:tbl><w:tr><w:tc><w:p><w:r><w:t>表格文字</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
            </w:body></w:document>
        """.trimIndent(), "word/unused.xml" to "<other>Do not read</other>"), OfficeKind.WORD)
        assertEquals(listOf("研究 & 分析\n第二行", "表格文字"), doc.sections.single().lines)
        assertFalse(doc.limited)
    }

    @Test fun spreadsheetUsesWorkbookOrderAndSharedStringsAndCachedFormulaValues() {
        val doc = readOfficeDocument(file(
            "xl/workbook.xml" to """<workbook xmlns="$sheet" xmlns:r="$relation"><sheets><sheet name="二" r:id="r2"/><sheet name="一" r:id="r1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships xmlns="$packageRelation"><Relationship Id="r1" Type="$relation/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="r2" Type="$relation/worksheet" Target="/xl/worksheets/sheet2.xml"/></Relationships>""",
            "xl/sharedStrings.xml" to """<sst xmlns="$sheet"><si><r><t>一</t></r><r><t>致</t></r></si></sst>""",
            "xl/worksheets/sheet1.xml" to """<worksheet xmlns="$sheet"><sheetData><row><c r="A1" t="inlineStr"><is><t>明细</t></is></c></row></sheetData></worksheet>""",
            "xl/worksheets/sheet2.xml" to """<worksheet xmlns="$sheet"><sheetData><row><c r="A1" t="s"><v>0</v></c><c r="C1"><f>2+2</f><v>4</v></c></row></sheetData></worksheet>""",
        ), OfficeKind.SHEET)
        assertEquals(listOf("二","一"), doc.sections.map { it.name })
        assertEquals(listOf("一致", "", "4"), doc.sections.first().rows.single())
        assertEquals(listOf("明细"), doc.sections.last().rows.single())
    }

    @Test fun slidesPreservePresentationOrderAndNeverFollowAnExternalPart() {
        val doc = readOfficeDocument(file(
            "ppt/presentation.xml" to """<p:presentation xmlns:p="$presentation" xmlns:r="$relation"><p:sldIdLst><p:sldId r:id="r2"/><p:sldId r:id="external"/><p:sldId r:id="r1"/></p:sldIdLst></p:presentation>""",
            "ppt/_rels/presentation.xml.rels" to """<Relationships xmlns="$packageRelation"><Relationship Id="r1" Type="$relation/slide" Target="slides/slide1.xml"/><Relationship Id="external" Type="$relation/slide" TargetMode="External" Target="https://example.invalid/slide.xml"/><Relationship Id="r2" Type="$relation/slide" Target="slides/slide2.xml"/></Relationships>""",
            "ppt/slides/slide1.xml" to """<p:sld xmlns:p="$presentation" xmlns:a="$drawing"><a:p><a:r><a:t>一</a:t></a:r></a:p></p:sld>""",
            "ppt/slides/slide2.xml" to """<p:sld xmlns:p="$presentation" xmlns:a="$drawing"><a:p><a:r><a:t>二</a:t></a:r></a:p></p:sld>""",
        ), OfficeKind.SLIDES)
        assertEquals(listOf(listOf("二"),listOf("一")), doc.sections.map { it.lines })
        assertTrue(doc.limited)
    }

    @Test fun refusesDocumentEntitiesAndOversizedCompressedParts() {
        assertThrows(IOException::class.java) {
            readOfficeDocument(file("word/document.xml" to """<!DOCTYPE w:document [<!ENTITY entity SYSTEM "file:///private">]><w:document xmlns:w="$word"><w:p><w:t>&entity;</w:t></w:p></w:document>"""), OfficeKind.WORD)
        }
        assertThrows(IOException::class.java) {
            readOfficeDocument(file("word/document.xml" to "z".repeat(2 * 1024 * 1024 + 1)), OfficeKind.WORD)
        }
    }

    @Test fun cardLinksStayInCurrentProjectAndDoNotCaptureExternalUrls() {
        val root = "/workspace/MineAstr"
        assertEquals("reports/研究计划.docx", scopedWorkspaceDocument(root, "reports/研究计划.docx")?.relative)
        assertEquals("报告.pdf", scopedWorkspaceDocument(root, "file:///workspace/MineAstr/%E6%8A%A5%E5%91%8A.pdf")?.name)
        assertNull(scopedWorkspaceDocument(root, "/workspace/sibling/other.md"))
        assertNull(scopedWorkspaceDocument(root, "../other.md"))
        assertNull(scopedWorkspaceDocument(root, "https://example.invalid/file.pdf"))
        assertNull(scopedWorkspaceDocument(root, ".git/secrets.txt"))
        assertNull(scopedWorkspaceDocument(root, "install.apk"))
    }
}
