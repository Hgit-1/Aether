package com.zhousl.aether.data

import kotlin.test.Test
import kotlin.test.assertEquals

class PiCatalogRowsTest {
    @Test fun currentCatalogUsesValidatedNpmPathsOnly() {
        val row = """<li class="package_rows_row"><a href="/packages/@org/tool" class="package_rows_name">tool</a>
            <span title="1,203 downloads last month"></span><p class="package_rows_description">A &amp; B</p>
            <div class="package_rows_meta"><span>Extension · Skill</span><span>alice</span></div></li>"""
        val item = parsePiCatalogRows(row + row + row.replace("@org/tool", "bad;cmd")).single()
        assertEquals("npm:@org/tool", item.source)
        assertEquals("A & B", item.description)
        assertEquals(1203L, item.monthlyDownloads)
        assertEquals("alice", item.author)
        assertEquals(listOf("extension", "skill"), item.types)
    }
}
