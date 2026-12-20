package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectCodeSyntaxTest {
    @Test fun commonExtensionsAndSpecialFilenamesResolve() {
        mapOf(
            "src/App.KT" to ProjectCodeDialect.Kotlin,
            "settings.gradle.kts" to ProjectCodeDialect.Kotlin,
            "src/app.tsx" to ProjectCodeDialect.TypeScript,
            "index.mjs" to ProjectCodeDialect.JavaScript,
            "helper.py" to ProjectCodeDialect.Python,
            "src/lib.rs" to ProjectCodeDialect.Rust,
            "config.yml" to ProjectCodeDialect.Yaml,
            "src/palette.scss" to ProjectCodeDialect.Scss,
            "schema.sql" to ProjectCodeDialect.Sql,
            "docker/Dockerfile.dev" to ProjectCodeDialect.Docker,
            "CMakeLists.txt" to ProjectCodeDialect.Cmake,
            "/root/.env.local" to ProjectCodeDialect.Ini,
            "tsconfig.json" to ProjectCodeDialect.Jsonc,
        ).forEach { (name, dialect) -> assertEquals(name, dialect, projectCodeDialect(name)) }
        assertNull(projectCodeDialect("logs/output.bin"))
        assertNull(projectCodeDialect(""))
    }

    @Test fun codeDistinguishesSyntaxAndRetainsMultilineCommentState() {
        val lines = listOf("/* first", " val ignored = 7 */", "fun greet(s: String) = \"hi // there\" + 42")
        val all = projectSyntaxSpans(ProjectCodeDialect.Kotlin, lines)
        assertEquals(listOf(ProjectSyntaxToken.Comment), all[0].map { it.token })
        assertEquals(listOf(ProjectSyntaxToken.Comment), all[1].map { it.token })
        val tokens = all[2].associate { lines[2].substring(it.start, it.endExclusive) to it.token }
        assertEquals(ProjectSyntaxToken.Keyword, tokens["fun"])
        assertEquals(ProjectSyntaxToken.FunctionName, tokens["greet"])
        assertEquals(ProjectSyntaxToken.Type, tokens["String"])
        assertEquals(ProjectSyntaxToken.StringLiteral, tokens["\"hi // there\""])
        assertEquals(ProjectSyntaxToken.Number, tokens["42"])
    }

    @Test fun dataMarkupAndSqlTokenCategories() {
        fun tokens(path: String, line: String) = projectSyntaxSpans(projectCodeDialect(path), listOf(line)).single()
            .map { line.substring(it.start, it.endExclusive) to it.token }
        assertTrue("\"a\"" to ProjectSyntaxToken.Property in tokens("a.json", """{"a": 3}"""))
        assertTrue("value" to ProjectSyntaxToken.Property in tokens("a.yml", "value: true"))
        assertTrue("color" to ProjectSyntaxToken.Property in tokens("x.css", "p{color:red;}"))
        assertTrue("div" to ProjectSyntaxToken.Tag in tokens("x.html", "<div id=\"x\">visible</div>"))
        assertTrue("id" to ProjectSyntaxToken.Property in tokens("x.html", "<div id=\"x\">visible</div>"))
        assertTrue("SELECT" to ProjectSyntaxToken.Keyword in tokens("x.sql", "SELECT * FROM members -- comment"))
    }

    @Test fun budgetsAndUnknownDialectsOnlyOmitColor() {
        val lines = listOf("val x = 1", "x".repeat(67_000), "fun rest()")
        val spans = projectSyntaxSpans(ProjectCodeDialect.Kotlin, lines)
        assertEquals(lines.size, spans.size)
        assertFalse(spans[0].isEmpty())
        assertTrue(spans[1].isEmpty())
        assertTrue(spans[2].isEmpty())
        assertTrue(projectSyntaxSpans(null, lines).all(List<ProjectSyntaxSpan>::isEmpty))
        assertTrue(projectSyntaxSpans(ProjectCodeDialect.Kotlin, listOf("let ".repeat(12_000))).sumOf { it.size } <= 8_192)
    }
}
