package com.zhousl.aether.data

/** The current pi.dev catalogue uses list rows instead of the legacy install-command cards. */
data class PiCatalogRow(
    val name: String,
    val description: String,
    val author: String,
    val monthlyDownloads: Long,
    val types: List<String>,
) {
    val source get() = "npm:$name"
    val packageUrl get() = "https://pi.dev/packages/$name"
    val npmUrl get() = "https://www.npmjs.com/package/$name"
}

private val rowLink = Regex("""<a\b[^>]*\bhref=["']/packages/((?:@[a-z0-9][a-z0-9._-]*/)?[a-z0-9][a-z0-9._-]*)["'][^>]*>""", RegexOption.IGNORE_CASE)
private val rowDescription = Regex("""<p\b[^>]*package_rows_description[^>]*>([\s\S]*?)</p>""")
private val rowSpan = Regex("""<span\b[^>]*>([^<]*)</span>""")
private val rowDownloads = Regex("""title=["']([0-9,]+) downloads?""")
private val tags = Regex("<[^>]*>")
private fun String.catalogText() = replace(tags, "").trim().replace("&#x27;", "'").replace("&#39;", "'")
    .replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

fun parsePiCatalogRows(html: String): List<PiCatalogRow> {
    if ("package_rows_row" !in html) return emptyList()
    return html.splitToSequence("</li>").mapNotNull { item ->
        if ("package_rows_name" !in item) return@mapNotNull null
        val name = rowLink.find(item)?.groupValues?.get(1)?.takeIf { it.length <= 214 } ?: return@mapNotNull null
        val meta = rowSpan.findAll(item.substringAfter("package_rows_meta", "")).take(2)
            .map { it.groupValues[1].catalogText() }.toList()
        val kinds = meta.firstOrNull().orEmpty().split('·').map { it.trim().lowercase() }
            .filterNot { it.isBlank() || it == "package" }.map { if (it == "prompt template") "prompt" else it }
        PiCatalogRow(
            name, rowDescription.find(item)?.groupValues?.get(1).orEmpty().catalogText(),
            meta.getOrNull(1).orEmpty(),
            rowDownloads.find(item)?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull() ?: 0,
            kinds,
        )
    }.distinctBy { it.name }.toList()
}
