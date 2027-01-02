package com.zhousl.aether.ui

import kotlinx.serialization.json.*
import kotlin.math.*

/** Shared by chat providers. This is a data format, not a script or an extension action. */
const val InteractiveAnswerInstructions = """
Aether renders interactive answers inline. Be proactively visual: for math, physics, data analysis, comparisons, algorithms, timelines, learning concepts, or any question where a chart, diagram, interactive parameter, or simulation makes the answer clearer, include a fenced `aether-ui` block by default—even if the user did not explicitly ask for a chart. Keep prose concise and tell the user what to try. For simple facts or casual conversation, prefer plain text. Include one strict JSON object, close the fence before further text, and do not put scripts, tool calls, or URLs inside. Never invent data or claim access to user state.
Example:
```aether-ui
{"id":"cost","title":"Plan comparison","controls":[{"id":"n","label":"People","min":1,"max":150,"step":1,"value":50},{"id":"m","label":"Months","type":"number","min":1,"max":36,"value":12}],"metrics":[{"label":"A","expr":"30*n*m"},{"label":"B","expr":"6000+20*n*m"},{"label":"Break-even people","expr":"6000/(10*m)"}],"plot":{"type":"line","x":[1,150],"xLabel":"People","animate":true,"series":[{"name":"A","expr":"30*x*m"},{"name":"B","expr":"6000+20*x*m"}]},"sections":[{"title":"Method","text":"Compare total cost."}]}
```
Fields (only id and title are required; include at least one content section; localize labels):
- controls, max 6: type "slider" (default) or "number" (exact entry) with min/max/step/value/unit; or type "choice" with options:[strings] and integer value. Ids match [A-Za-z][A-Za-z0-9_]*.
- metrics, max 6: {label, expr, unit}.
- plot: {type: line|scatter|bar|pie, x:[min,max], xLabel, animate, time:[from,to], labels, series}. Series: {name, expr} (formula in x) or {name, values:[...], xs:[...]}; max 4 series, 120 points; pie takes one series of non-negative values. Series may set `color` (red, green, blue, orange, purple, gray, black or hex #RRGGBB/#RGB). Data series may set `colors`/`pointColors` per point (length = values.length) and line series may set `segmentColors` for arbitrary per-segment line colors (length = values.length - 1, same color names/hex, e.g. green for rising and red for falling stock segments). For line series a length-(values.length - 1) `colors` array is also accepted as segment colors; if segmentColors is omitted, segment i uses point color i. With animate:true, formulas may use t (default time [0,1]) for continuous motion; xExpr gives horizontal position.
- table: {columns:[...], rows:[[...]]}, max 8 columns and 40 rows; strings, numbers, or booleans; tapping a header sorts.
- tabs:[{label, text}] max 6; sections:[{title, text}] collapsible, max 8; carousel:[{title, body}] max 8.
- steps:[{title, detail}] checkable, max 12; timeline:[{time, title, detail}] max 12; facts:[{label, value}] max 12.
- rating: {label, max<=10, value}; timer: {label, seconds, countdown:true|false}.
- checklist:[strings] max 24; cards:[{question, choices:[strings], answer, explanation}] (omit choices and answer for flashcards; front/back accepted as aliases).
- nodes:[{label, detail, x, y}] with 0..100 positions and edges:[[a,b]] for a tappable diagram.
Math in expr: control ids (including t when declared as a control), pi, + - * / ^ (), sin cos tan sqrt abs exp log (radians), x in plots; t is the animation time only when no control with id t is declared and animate is true.
"""

internal const val MaxInteractiveAnswerChars = 65536
internal enum class AnswerControlKind { Slider, Number, Choice }

internal data class AnswerControl(
    val id: String, val label: String, val unit: String, val low: Double, val high: Double,
    val initial: Double, val step: Double?, val options: List<String>,
    val kind: AnswerControlKind = if (options.isNotEmpty()) AnswerControlKind.Choice else AnswerControlKind.Slider,
) {
    fun clamp(value: Double): Double {
        val bounded = value.coerceIn(low, high)
        if (kind == AnswerControlKind.Choice) return round(bounded).coerceIn(low, high)
        return if (step == null) bounded else (low + round((bounded - low) / step) * step).coerceIn(low, high)
    }
    fun display(value: Double) = options.getOrNull(value.roundToInt()) ?: (answerNumber(value) + unit)
}

internal fun answerNumber(value: Double): String {
    if (!value.isFinite()) return "—"
    if (value == 0.0) return "0"
    if (abs(value) >= 1e9 || abs(value) < 0.0001) {
        val exponent = floor(log10(abs(value))).toInt().coerceIn(-308, 308)
        return (round(value / 10.0.pow(exponent) * 1000) / 1000).toString().removeSuffix(".0") + "e" + exponent
    }
    return (round(value * 10000) / 10000).toString().removeSuffix(".0")
}

private val namedAnswerColors: Map<String, Long> = mapOf(
    "red" to 0xFFD64545, "红" to 0xFFD64545, "红色" to 0xFFD64545,
    "green" to 0xFF16A34A, "绿" to 0xFF16A34A, "绿色" to 0xFF16A34A,
    "blue" to 0xFF2563EB, "蓝" to 0xFF2563EB, "蓝色" to 0xFF2563EB,
    "orange" to 0xFFD97706, "橙" to 0xFFD97706, "橙色" to 0xFFD97706,
    "purple" to 0xFF7C3AED, "紫" to 0xFF7C3AED, "紫色" to 0xFF7C3AED,
    "teal" to 0xFF0D9488, "cyan" to 0xFF0891B2, "青" to 0xFF0891B2,
    "gray" to 0xFF667085, "grey" to 0xFF667085, "灰" to 0xFF667085, "灰色" to 0xFF667085,
    "black" to 0xFF111827, "黑" to 0xFF111827, "黑色" to 0xFF111827,
    "white" to 0xFFFFFFFF, "白" to 0xFFFFFFFF, "白色" to 0xFFFFFFFF,
    "yellow" to 0xFFD4A000, "黄" to 0xFFD4A000, "黄色" to 0xFFD4A000,
    "pink" to 0xFFDB2777, "粉" to 0xFFDB2777, "粉色" to 0xFFDB2777,
    "brown" to 0xFF92400E, "棕" to 0xFF92400E, "棕色" to 0xFF92400E,
    "gold" to 0xFFD4A000, "lime" to 0xFF65A30D, "navy" to 0xFF1E3A8A,
    "transparent" to 0x00000000,
)

/** Parse named or CSS-like colors into ARGB; invalid values fall back to the theme palette. */
internal fun parseAnswerColor(raw: String?): Long? {
    val value = raw?.trim()?.lowercase().orEmpty()
    if (value.isEmpty()) return null
    namedAnswerColors[value]?.let { return it }
    if (value.startsWith("#")) {
        val hex = value.substring(1)
        return when (hex.length) {
            3 -> {
                val r = hex[0].digitToIntOrNull(16) ?: return null
                val g = hex[1].digitToIntOrNull(16) ?: return null
                val b = hex[2].digitToIntOrNull(16) ?: return null
                0xFF000000L or ((r * 17).toLong() shl 16) or ((g * 17).toLong() shl 8) or (b * 17).toLong()
            }
            6 -> hex.toLongOrNull(16)?.let { 0xFF000000L or it }
            8 -> hex.toLongOrNull(16)
            else -> null
        }
    }
    if (value.startsWith("rgb(") || value.startsWith("rgba(")) {
        val inside = value.substringAfter('(').substringBefore(')')
        val parts = inside.split(',').map { it.trim() }
        if (parts.size != 3 && parts.size != 4) return null
        val channels = parts.take(3).map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return null }
        val alpha = if (parts.size == 4) {
            (parts[3].toDoubleOrNull()?.coerceIn(0.0, 1.0)?.times(255)?.toLong()) ?: return null
        } else 255L
        return (alpha shl 24) or (channels[0].toLong() shl 16) or (channels[1].toLong() shl 8) or channels[2].toLong()
    }
    return null
}

internal data class AnswerMetric(val label: String, val expr: AnswerExpression, val unit: String)
internal data class AnswerNode(val label: String, val detail: String, val x: Float, val y: Float)
internal data class AnswerCard(val question: String, val choices: List<String>, val answer: Int?, val explanation: String)
internal data class AnswerSeries(
    val name: String, val expr: AnswerExpression?, val xExpr: AnswerExpression?,
    val values: List<Double>, val xs: List<Double>,
    val color: Long? = null, val pointColors: List<Long?> = emptyList(),
    val segmentColors: List<Long?> = emptyList(),
    val exprSource: String? = null,
)
internal data class AnswerPoint(val x: Double, val y: Double)
internal data class AnswerPlot(
    val type: String, val series: List<AnswerSeries>, val labels: List<String>, val xLabel: String,
    val domain: List<Double>, val animate: Boolean,
    val timeRange: List<Double> = listOf(0.0, 1.0), val usesTime: Boolean = false,
) {
    fun sample(inputs: DoubleArray, progress: Double = 1.0): List<List<AnswerPoint>> {
        val t = timeRange[0] + (timeRange[1] - timeRange[0]) * progress.coerceIn(0.0, 1.0)
        return series.map { line ->
            if (line.expr == null) line.values.mapIndexed { i, y -> AnswerPoint(line.xs.getOrNull(i) ?: i.toDouble(), y) }
            else List(121) { i ->
                val x = domain[0] + (domain[1] - domain[0]) * i / 120.0
                AnswerPoint(line.xExpr?.eval(inputs, x, t) ?: x, line.expr.eval(inputs, x, t))
            }
        }
    }
}
internal data class AnswerTable(val columns: List<String>, val rows: List<List<String>>)
internal data class AnswerTab(val label: String, val text: String)
internal data class AnswerSection(val title: String, val text: String)
internal data class AnswerStep(val title: String, val detail: String)
internal data class AnswerTimelineItem(val time: String, val title: String, val detail: String)
internal data class AnswerFact(val label: String, val value: String)
internal data class AnswerRating(val label: String, val max: Int, val initial: Int)
internal data class AnswerTimer(val label: String, val seconds: Int, val countdown: Boolean)
internal data class AnswerCarouselItem(val title: String, val body: String)
internal data class AnswerSpec(
    val id: String, val title: String, val controls: List<AnswerControl>, val metrics: List<AnswerMetric>,
    val plot: AnswerPlot?, val table: AnswerTable?, val checklist: List<String>, val cards: List<AnswerCard>,
    val nodes: List<AnswerNode>, val edges: List<Pair<Int, Int>>,
    val tabs: List<AnswerTab> = emptyList(), val sections: List<AnswerSection> = emptyList(),
    val steps: List<AnswerStep> = emptyList(), val timeline: List<AnswerTimelineItem> = emptyList(),
    val facts: List<AnswerFact> = emptyList(), val rating: AnswerRating? = null,
    val timer: AnswerTimer? = null, val carousel: List<AnswerCarouselItem> = emptyList(),
)

private fun JsonObject.text(key: String, default: String? = null, max: Int = 100): String {
    val value = get(key) ?: return requireNotNull(default)
    return value.jsonPrimitive.let { require(it.isString && it.content.length <= max); it.content.trim() }
}
private fun JsonElement.number(): Double = jsonPrimitive.let {
    require(!it.isString)
    it.double.also { n -> require(n.isFinite() && abs(n) <= 1e12) }
}
private fun JsonObject.list(key: String, max: Int): List<JsonElement> =
    get(key)?.jsonArray.orEmpty().also { require(it.size <= max) }
private fun JsonElement.scalar(): String {
    val item = jsonPrimitive
    require(!item.isString || item.content.length <= 160)
    return when {
        item.isString -> item.content.trim()
        item.content == "true" || item.content == "false" -> item.content
        else -> item.doubleOrNull?.takeIf { it.isFinite() }?.let(::answerNumber) ?: error("Unsupported scalar")
    }
}
private fun JsonObject.pairs(key: String, max: Int, first: List<String>, second: List<String>): List<Pair<String, String>> =
    list(key, max).map { entry ->
        val row = entry.jsonObject
        row.text(first[0], max = 240).also { require(it.isNotBlank()) } to
            (second.firstOrNull { row.containsKey(it) }?.let { row.text(it, max = 1200) } ?: "")
    }
private fun JsonObject.strings(key: String, limit: Int) = list(key, limit).map { value ->
    val item = value.jsonPrimitive
    require(item.isString && item.content.isNotBlank() && item.content.length <= 240)
    item.content
}
private val answerIdentifier = Regex("[a-zA-Z][a-zA-Z0-9_]{0,31}")

// Limit nesting before parsing, including on native targets with small stacks.
private fun safeAnswerSize(raw: String): Boolean {
    if (raw.length !in 2..MaxInteractiveAnswerChars) return false
    var depth = 0
    var quoted = false
    var escaped = false
    for (c in raw) {
        if (escaped) { escaped = false; continue }
        if (quoted && c == '\\') escaped = true
        else if (c == '"') quoted = !quoted
        else if (!quoted) when (c) {
            '[', '{' -> if (++depth > 12) return false
            ']', '}' -> if (--depth < 0) return false
        }
    }
    return depth == 0 && !quoted
}

internal fun parseAnswerSpec(raw: String): AnswerSpec? {
    if (!safeAnswerSize(raw)) return null
    return try { decodeAnswer(Json.parseToJsonElement(raw).jsonObject) } catch (_: IllegalArgumentException) { null }
    catch (_: IllegalStateException) { null }
}

/** Stream an open fence only when its complete prefix already forms a valid component. */
internal fun parsePartialAnswerSpec(raw: String): AnswerSpec? {
    if (raw.length !in 2..MaxInteractiveAnswerChars) return null
    val full = StringBuilder(raw)
    var quoted = false
    var escaped = false
    val open = mutableListOf<Char>()
    for (c in raw) {
        if (quoted) {
            if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') quoted = false
        } else if (c == '"') quoted = true
        else if (c == '{') open += '}'
        else if (c == '[') open += ']'
        else if (c == '}' || c == ']') { if (open.isEmpty()) return null else open.removeAt(open.lastIndex) }
    }
    if (escaped) full.setLength(full.length - 1)
    if (quoted) full.append('"')
    for (closing in open.asReversed()) {
        // A provider can pause immediately after a comma or object inside an open array.
        var end = full.length - 1
        while (end >= 0 && full[end].isWhitespace()) end--
        if (end >= 0 && full[end] == ',') full.delete(end, full.length)
        full.append(closing)
    }
    val closed = full.toString()
    if (!safeAnswerSize(closed)) return null
    return try { decodeAnswer(Json.parseToJsonElement(closed).jsonObject) } catch (_: IllegalArgumentException) { null }
    catch (_: IllegalStateException) { null }
}

/** Accept common fence spellings models emit for the same payload. */
fun isInteractiveAnswerFenceLanguage(language: String): Boolean {
    val normalized = language.trim().lowercase().substringBefore(' ').substringBefore('{')
    return normalized in setOf("aether-ui", "aether_ui", "aetherui")
}

/** JSON and unlabeled fences may contain an interactive answer; only valid payloads are rendered. */
fun isInteractiveJsonFenceLanguage(language: String): Boolean {
    val normalized = language.trim().lowercase().substringBefore(' ').substringBefore('{')
    return normalized in setOf("", "json", "json5")
}

/** True only when the payload already parses into a safe interactive component. */
fun isInteractiveAnswerPayload(raw: String, closed: Boolean = true): Boolean =
    if (closed) parseAnswerSpec(raw) != null else parsePartialAnswerSpec(raw) != null

private fun decodeAnswer(root: JsonObject): AnswerSpec {
    val id = root.text("id", "visual", 48)
    val title = root.text("title").also { require(it.isNotBlank()) }
    val controls = root.list("controls", 6).map { element ->
        val row = element.jsonObject
        val key = row.text("id").also {
            require(answerIdentifier.matches(it) && it !in setOf("x", "pi"))
        }
        val options = row.strings("options", 8)
        val requested = row["type"]?.let { row.text("type") } ?: ""
        val kind = when {
            requested == "choice" || options.isNotEmpty() -> {
                require(options.size >= 2); AnswerControlKind.Choice
            }
            requested == "number" -> AnswerControlKind.Number
            requested == "slider" || requested.isBlank() -> AnswerControlKind.Slider
            else -> error("Unsupported control type")
        }
        val choice = kind == AnswerControlKind.Choice
        val low = if (choice) 0.0 else row["min"]?.number() ?: if (kind == AnswerControlKind.Number) -1e9 else error("Missing min")
        val high = if (choice) options.lastIndex.toDouble() else row["max"]?.number() ?: if (kind == AnswerControlKind.Number) 1e9 else error("Missing max")
        val step = if (choice) 1.0 else row["step"]?.number()?.takeIf { it != 0.0 }
        require(high > low && (step == null || step > 0 && step <= high - low && (high - low) / step <= 1e8))
        val initial = row["value"]?.number() ?: if (kind == AnswerControlKind.Number) 0.0 else low
        require(initial in low..high && (!choice || initial % 1 == 0.0))
        AnswerControl(key, row.text("label", key), row.text("unit", "", 20), low, high, initial, step, options, kind)
    }
    val names = controls.map { it.id }
    require(names.distinct().size == names.size)
    val metrics = root.list("metrics", 6).map {
        val row = it.jsonObject
        AnswerMetric(row.text("label"), AnswerExpression(row.text("expr", max = 240), names), row.text("unit", "", 20))
    }
    val plot = root["plot"]?.jsonObject?.let { data ->
        val requestedType = data.text("type", "line").lowercase()
        val type = when (requestedType) {
            "area" -> "line"
            "column" -> "bar"
            "doughnut", "donut" -> "pie"
            else -> requestedType
        }
        require(type in setOf("line", "scatter", "bar", "pie"))
        val domain = data.list("x", 2).map { it.number() }.ifEmpty { listOf(-10.0, 10.0) }
        require(domain.size == 2 && domain[1] > domain[0])
        val animate = data["animate"]?.jsonPrimitive?.boolean == true
        val timeRange = data.list("time", 2).map { it.number() }.ifEmpty { listOf(0.0, 1.0) }
        require(timeRange.size == 2 && abs(timeRange[1] - timeRange[0]) > 1e-12)
        val labels = data.strings("labels", 120)
        val lines = data.list("series", if (type == "pie") 1 else 4).mapIndexed { i, entry ->
            val line = entry.jsonObject
            val values = line.list("values", if (type == "pie") 20 else 120).map { element ->
                if (element is JsonNull) Double.NaN else element.number()
            }
            val xs = line.list("xs", 120).map { it.number() }
            val exprSource = line["expr"]?.let { line.text("expr", max = 240) }
            val expr = exprSource?.let { AnswerExpression(it, names, true, animate) }
            val xExpr = line["xExpr"]?.let { AnswerExpression(line.text("xExpr", max = 240), names, true, animate) }
            require((expr != null) == values.isEmpty())
            require(xExpr == null || expr != null)
            require(xs.isEmpty() || (xs.size == values.size && type in setOf("line", "scatter")))
            if (type == "bar" || type == "pie") require(values.isNotEmpty())
            if (type == "pie") require(values.all { it >= 0 } && values.sum() > 0)
            val color = (line["color"] ?: line["lineColor"] ?: line["stroke"])?.takeIf { it !is JsonNull }?.let { raw ->
                parseAnswerColor(raw.jsonPrimitive.contentOrNull ?: raw.toString())
            }
            fun parseColorEntries(entries: List<kotlinx.serialization.json.JsonElement>): List<Long?> =
                entries.map { entry ->
                    if (entry is JsonNull) null else parseAnswerColor(entry.jsonPrimitive.contentOrNull ?: entry.toString())
                }
            val colorArray = line["colors"] ?: line["pointColors"] ?: line["point_colors"]
            var pointColors: List<Long?> = emptyList()
            var segmentColors: List<Long?> = emptyList()
            colorArray?.takeIf { it !is JsonNull }?.jsonArray?.let { entries ->
                require(values.isNotEmpty()) { "Colors require data values" }
                when {
                    entries.size == values.size -> pointColors = parseColorEntries(entries)
                    type == "line" && entries.size == values.size - 1 -> segmentColors = parseColorEntries(entries)
                    else -> error("Colors must match values or line segments")
                }
            }
            (line["segmentColors"] ?: line["segment_colors"] ?: line["lineColors"])?.takeIf { it !is JsonNull }?.jsonArray?.let { entries ->
                require(type == "line" && values.size >= 2 && entries.size == values.size - 1) {
                    "Segment colors must match adjacent line points"
                }
                segmentColors = parseColorEntries(entries)
            }
            AnswerSeries(
                line.text("name", (i + 1).toString()), expr, xExpr, values, xs, color,
                pointColors, segmentColors, exprSource,
            )
        }
        require(lines.isNotEmpty())
        // Moving averages and other overlays often start later than the primary series.
        val maxDataLength = lines.filter { it.expr == null }.maxOfOrNull { it.values.size } ?: 0
        require(labels.isEmpty() || labels.size == maxDataLength)
        AnswerPlot(
            type, lines, labels, data.text("xLabel", ""), domain, animate, timeRange,
            usesTime = lines.any { it.expr?.usesTime == true || it.xExpr?.usesTime == true },
        )
    }
    val table = root["table"]?.jsonObject?.let { data ->
        val columns = data.strings("columns", 8)
        require(columns.isNotEmpty())
        val rows = data.list("rows", 40).map { entry ->
            val cells = entry.jsonArray
            require(cells.size == columns.size)
            cells.map { cell -> cell.scalar() }
        }
        require(rows.isNotEmpty())
        AnswerTable(columns, rows)
    }
    val tabs = root.list("tabs", 6).map { entry ->
        val row = entry.jsonObject
        AnswerTab(row.text("label", max = 60).also { require(it.isNotBlank()) }, row.text("text", "", 1600))
    }
    val sections = root.pairs("sections", 8, listOf("title"), listOf("text"))
        .map { AnswerSection(it.first, it.second) }
    val steps = root.pairs("steps", 12, listOf("title"), listOf("detail"))
        .map { AnswerStep(it.first, it.second) }
    val timeline = root.list("timeline", 12).map { entry ->
        val row = entry.jsonObject
        AnswerTimelineItem(
            row.text("time", "", 40), row.text("title", max = 180).also { require(it.isNotBlank()) },
            row.text("detail", "", 600),
        )
    }
    val facts = root.list("facts", 12).map { entry ->
        val row = entry.jsonObject
        val label = row.text("label", max = 80).also { require(it.isNotBlank()) }
        val value = row["value"]?.scalar()?.takeIf { it.isNotBlank() } ?: error("Missing fact value")
        AnswerFact(label, value)
    }
    val rating = root["rating"]?.jsonObject?.let { row ->
        val max = row["max"]?.jsonPrimitive?.int ?: 5
        require(max in 2..10)
        val initial = row["value"]?.jsonPrimitive?.int ?: 0
        require(initial in 0..max)
        AnswerRating(row.text("label", "", 80), max, initial)
    }
    val timer = root["timer"]?.jsonObject?.let { row ->
        val seconds = row["seconds"]?.jsonPrimitive?.int ?: error("Missing timer seconds")
        require(seconds in 1..86_400)
        AnswerTimer(row.text("label", "", 80), seconds, row["countdown"]?.jsonPrimitive?.boolean == true)
    }
    val carousel = root.list("carousel", 8).map { entry ->
        val row = entry.jsonObject
        AnswerCarouselItem(row.text("title", max = 120), row.text("body", "", 900))
    }
    val checklist = root.strings("checklist", 24)
    val cards = root.list("cards", 16).map { entry ->
        val row = entry.jsonObject
        val options = if (row.containsKey("choices")) row.strings("choices", 8) else row.strings("options", 8)
        val correct = row["answer"]?.jsonPrimitive?.int ?: row["correct"]?.jsonPrimitive?.int
        require(if (options.isEmpty()) correct == null else options.size >= 2 && correct != null && correct in options.indices)
        val question = when {
            row.containsKey("question") -> row.text("question", max = 480)
            row.containsKey("front") -> row.text("front", max = 480)
            else -> error("Missing card question")
        }
        val explanation = when {
            row.containsKey("explanation") -> row.text("explanation", "", 1000)
            row.containsKey("back") -> row.text("back", "", 1000)
            else -> ""
        }
        AnswerCard(question, options, correct, explanation)
    }
    val nodes = root.list("nodes", 20).map { entry ->
        val row = entry.jsonObject
        fun coordinate(key: String) = requireNotNull(row[key]).number().also { require(it in 0.0..100.0) }.toFloat() / 100f
        AnswerNode(row.text("label"), row.text("detail", "", 900), coordinate("x"), coordinate("y"))
    }
    val edges = root.list("edges", 50).map { entry ->
        val pair = entry.jsonArray
        require(pair.size == 2)
        val a = pair[0].jsonPrimitive.int
        val b = pair[1].jsonPrimitive.int
        require(a in nodes.indices && b in nodes.indices && a != b)
        a to b
    }
    require(
        metrics.isNotEmpty() || plot != null || table != null || checklist.isNotEmpty() || cards.isNotEmpty() ||
            nodes.isNotEmpty() || tabs.any { it.text.isNotBlank() } || sections.isNotEmpty() || steps.isNotEmpty() ||
            timeline.isNotEmpty() || facts.isNotEmpty() || rating != null || timer != null || carousel.isNotEmpty()
    )
    return AnswerSpec(
        id, title, controls, metrics, plot, table, checklist, cards, nodes, edges,
        tabs, sections, steps, timeline, facts, rating, timer, carousel,
    )
}
