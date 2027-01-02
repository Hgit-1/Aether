package com.zhousl.aether.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InteractiveAnswerTest {
    private val cost = """{"id":"cost","title":"计划比较","controls":[{"id":"n","label":"人数","min":1,"max":150,"step":1,"value":50},{"id":"m","label":"月数","min":1,"max":36,"step":1,"value":12}],"metrics":[{"label":"A","expr":"30*n*m"},{"label":"B","expr":"6000+20*n*m"}],"plot":{"type":"line","x":[1,150],"series":[{"name":"A","expr":"30*x*m"},{"name":"B","expr":"6000+20*x*m"}]},"checklist":["核对单位"],"cards":[{"question":"交点？","choices":["50","100"],"answer":1}],"nodes":[{"label":"费用","detail":"按月计算","x":50,"y":50}]}"""

    @Test fun parsesInteractiveSpecAndComputesWithoutScripts() {
        val spec = assertNotNull(parseAnswerSpec(cost))
        val state = AnswerState(spec)
        assertEquals(18000.0, spec.metrics[0].expr.eval(state.inputs), .001)
        assertEquals(18000.0, spec.metrics[1].expr.eval(state.inputs), .001)
        state.set(0, 100.0)
        assertEquals(36000.0, spec.metrics[0].expr.eval(state.inputs), .001)
        assertEquals(30000.0, spec.metrics[1].expr.eval(state.inputs), .001)
        val lines = assertNotNull(spec.plot).sample(state.inputs)
        assertEquals(121, lines[0].size)
        assertEquals(42000.0, lines[1].maxBy { it.x }.y, .001)
    }

    @Test fun expressionExecutionIsBoundedToDeclaredInputsAndMath() {
        val expr = AnswerExpression("-2^2 + sqrt(4) + abs(-3)", emptyList())
        assertEquals(1.0, expr.eval(DoubleArray(0)), .001)
        val f = AnswerExpression("sin(pi/2)+x^2", listOf("x"), allowX = true)
        assertEquals(5.0, f.eval(DoubleArray(0), 2.0), .001)
        assertNull(parseAnswerSpec(cost.replace("30*n*m", "1;process.exit()")))
        assertNull(parseAnswerSpec(cost.replace("30*n*m", "unknown+1")))
        assertNull(parseAnswerSpec("{\"id\":\"a\",\"title\":\"a\",\"plot\":{\"type\":\"pie\",\"series\":[{\"values\":[1]},{\"values\":[2]}]}}"))
        assertNull(parseAnswerSpec("[[[[[[[[[[[[[[]]]]]]]]]]]]]]"))
    }

    @Test fun currentPartialFenceRendersAndRetainsUserInputAsMoreDataArrives() {
        val partial = cost.substring(0, cost.indexOf("\"plot\"") - 1) + "}"
        val first = assertNotNull(parsePartialAnswerSpec(partial))
        assertEquals("cost", first.id)
        val store = AnswerStore()
        val state = store.state("message", first)
        state.set(0, 100.0)
        val streaming = assertNotNull(parsePartialAnswerSpec(cost.substring(0, cost.indexOf("\"checklist\"") - 1) + "}"))
        assertEquals("A", streaming.metrics.first().label)
        val same = store.state("message", streaming)
        assertEquals(state, same)
        same.updateSpec(assertNotNull(parseAnswerSpec(cost)))
        assertEquals(100.0, same.inputs[0])
        assertEquals("nodes" in cost, same.spec.nodes.isNotEmpty())
        assertEquals(1, same.spec.cards.first().answer)
        assertEquals(50.0, AnswerExpression("6000/(10*m)", listOf("m")).eval(doubleArrayOf(12.0)), .001)
    }

    @Test fun timeAnimationRedrawsSamePlotAndRejectsUndeclaredTime() {
        val wave = """{"id":"wave","title":"波","plot":{"type":"line","x":[0,6.28],"animate":true,"time":[0,3.14],"series":[{"name":"y","expr":"sin(x-t)"}]}}"""
        val plot = assertNotNull(assertNotNull(parseAnswerSpec(wave)).plot)
        assertEquals(true, plot.usesTime)
        val before = plot.sample(DoubleArray(0), 0.0).single()[30].y
        val after = plot.sample(DoubleArray(0), 1.0).single()[30].y
        assertEquals(true, kotlin.math.abs(before - after) > 0.1)
        assertNull(parseAnswerSpec(wave.replace("\"animate\":true,", "")))
        assertNull(parseAnswerSpec(wave.replace("sin(x-t)", "sin(x-t)+unknown")))
    }

    @Test fun interactiveTableSortsNumbersNumericallyAndStringsSeparately() {
        val spec = assertNotNull(parseAnswerSpec("""{"id":"data","title":"数据","table":{"columns":["方案","价格"],"rows":[["A",100],["B",20],["C",3]]}}"""))
        val state = AnswerState(spec)
        val table = assertNotNull(spec.table)
        state.sortBy(1)
        assertEquals(listOf("C", "B", "A"), state.sortedRows(table).map { it[0] })
        state.sortBy(1)
        assertEquals(listOf("A", "B", "C"), state.sortedRows(table).map { it[0] })
        state.sortBy(0)
        assertEquals(listOf("A", "B", "C"), state.sortedRows(table).map { it[0] })
        assertEquals(true, state.summary().contains("| C | 3 |"))
    }

    @Test fun controlRoundingResetAndNoSpreadsheetInjection() {
        val spec = assertNotNull(parseAnswerSpec(cost))
        val state = AnswerState(spec)
        state.set(0, 50.6)
        assertEquals(51.0, state.inputs[0])
        state.checked = setOf(0)
        state.summary()
        state.reset()
        assertEquals(50.0, state.inputs[0])
        assertEquals(emptySet(), state.checked)
        assertEquals(30.0, spec.controls[0].high / 5.0, .001)
    }

    private val rich = """{"id":"rich","title":"学习工具","controls":[{"id":"n","label":"人数","type":"number","min":0,"max":1000,"value":25,"unit":"人"},{"id":"mode","label":"模式","type":"choice","options":["简单","详细"],"value":0}],"facts":[{"label":"总价","value":100},{"label":"免运费","value":true}],"tabs":[{"label":"概览","text":"第一页"},{"label":"细节","text":"第二页"}],"sections":[{"title":"假设","text":"固定价格"}],"steps":[{"title":"准备","detail":"检查数据"},{"title":"计算"}],"timeline":[{"time":"第1天","title":"开始"}],"rating":{"label":"掌握程度","max":5,"value":2},"timer":{"label":"练习","seconds":90,"countdown":true},"carousel":[{"title":"卡片1","body":"内容1"},{"title":"卡片2","body":"内容2"}]}"""

    @Test fun specializedComponentsParseAndKeepTheirOwnInteractionState() {
        val spec = assertNotNull(parseAnswerSpec(rich))
        val state = AnswerState(spec)
        assertEquals(AnswerControlKind.Number, spec.controls[0].kind)
        assertEquals("25人", spec.controls[0].display(state.inputs[0]))
        assertEquals(AnswerControlKind.Choice, spec.controls[1].kind)
        assertEquals("true", spec.facts[1].value)
        assertEquals(2, spec.tabs.size)
        assertEquals(2, spec.steps.size)
        assertEquals(1, spec.timeline.size)
        assertEquals(2, spec.rating?.initial)
        assertEquals(90, spec.timer?.seconds)
        assertEquals(2, spec.carousel.size)
        state.set(0, 26.4)
        assertEquals(26.4, state.inputs[0], .001)
        state.set(0, 1001.0)
        assertEquals(1000.0, state.inputs[0], .001)
        state.set(1, 1.3)
        assertEquals(1.0, state.inputs[1], .001)
        state.set(1, 9.0)
        assertEquals(1.0, state.inputs[1], .001)
        assertEquals("详细", spec.controls[1].display(state.inputs[1]))
        state.toggleStep(1)
        assertEquals(setOf(1), state.stepsDone)
        state.toggleStep(1)
        assertEquals(emptySet(), state.stepsDone)
        state.toggleStep(0)
        state.rating = 4
        state.openSections = setOf(0)
        state.tab = 1
        state.carousel = 1
        state.timerElapsedMs = 1500L
        val summary = state.summary()
        assertEquals(true, summary.contains("掌握程度: 4/5"))
        assertEquals(true, summary.contains("练习: 01:28"))
        assertEquals(true, summary.contains("第二页"))
        assertEquals(true, summary.contains("1. [x] 准备 — 检查数据"))
        assertEquals(true, summary.contains("卡片2: 内容2"))
        state.reset()
        assertEquals(25.0, state.inputs[0], .001)
        assertEquals(0.0, state.inputs[1], .001)
        assertEquals(2, state.rating)
        assertEquals(0, state.tab)
        assertEquals(0, state.carousel)
        assertEquals(0L, state.timerElapsedMs)
        assertEquals(emptySet(), state.stepsDone)
    }

    @Test fun richSpecsUpdateSafelyWhileStreaming() {
        val first = assertNotNull(parseAnswerSpec("""{"id":"rich","title":"学习工具","controls":[{"id":"n","type":"number","min":0,"max":100,"value":25},{"id":"mode","type":"choice","options":["简单","详细"],"value":0}],"facts":[{"label":"总价","value":100}]}"""))
        val state = AnswerState(first)
        state.set(0, 80.0)
        state.set(1, 1.0)
        val full = assertNotNull(parseAnswerSpec(rich))
        state.updateSpec(full)
        assertEquals(80.0, state.inputs[0], .001)
        assertEquals(1.0, state.inputs[1], .001)
        assertEquals("第二页", full.tabs[1].text)
        val partial = assertNotNull(parsePartialAnswerSpec("""{"id":"rich","title":"学习工具","controls":[{"id":"n","type":"number","min":0,"max":100,"value":25}],"facts":[{"label":"总价","value":100},"""))
        assertEquals(1, partial.facts.size)
    }

    private val deck = """{"id":"deck","title":"卡片练习","cards":[{"question":"2+2？","choices":["3","4"],"answer":1,"explanation":"两两相加。"},{"front":"水的化学式","back":"H₂O"},{"question":"3*3？","choices":["6","9"],"answer":1,"explanation":"三三得九。"}]}"""

    @Test fun cardDeckSupportsQuizLockingScoringAndFlashcardFlip() {
        val spec = assertNotNull(parseAnswerSpec(deck))
        assertEquals(3, spec.cards.size)
        assertEquals("水的化学式", spec.cards[1].question)
        assertEquals("H₂O", spec.cards[1].explanation)
        assertNull(spec.cards[1].answer)
        val state = AnswerState(spec)
        assertEquals(2, state.quizTotal)
        state.answerCard(0, 0)
        assertEquals(0, state.quizScore())
        state.answerCard(0, 1)
        assertEquals(0, state.answers[0], "answered quiz card stays locked until retry")
        state.retryCard(0)
        state.answerCard(0, 1)
        state.answerCard(2, 1)
        assertEquals(2, state.quizScore())
        state.toggleFlashcard(1)
        assertTrue(1 in state.answers)
        val summary = state.summary()
        assertTrue(summary.contains("4 ✓"))
        assertTrue(summary.contains("水的化学式"))
        assertTrue(summary.contains("H₂O"))
        state.toggleFlashcard(1)
        assertFalse(1 in state.answers)
        state.card = 2
        state.resetDeck()
        assertEquals(0, state.card)
        assertTrue(state.answers.isEmpty())
        assertEquals(0, state.quizScore())
    }

    @Test fun cardDeckUpdatesOnlyResetChangedCardsAndRejectMalformedCards() {
        val spec = assertNotNull(parseAnswerSpec(deck))
        val state = AnswerState(spec)
        state.answerCard(0, 1)
        state.toggleFlashcard(1)
        state.updateSpec(assertNotNull(parseAnswerSpec(deck)))
        assertEquals(1, state.answers[0])
        assertTrue(1 in state.answers)
        val changed = assertNotNull(parseAnswerSpec(deck.replace("2+2？", "2+3？")))
        state.updateSpec(changed)
        assertFalse(0 in state.answers, "stale answer must reset when a card changes")
        assertTrue(1 in state.answers, "unchanged flashcard keeps its state")
        assertNull(parseAnswerSpec("""{"id":"x","title":"x","cards":[{"question":"q","choices":["a"],"answer":0}]}"""))
        assertNull(parseAnswerSpec("""{"id":"x","title":"x","cards":[{"question":"q","choices":["a","b"]}]}"""))
        assertNull(parseAnswerSpec("""{"id":"x","title":"x","cards":[{"front":"f","back":"b","answer":0}]}"""))
        assertNull(parseAnswerSpec("""{"id":"x","title":"x","cards":[{"back":"b"}]}"""))
    }

    @Test fun chartSeriesAndPointColorsAcceptNamesAndHex() {
        assertEquals(0xFFD64545L, parseAnswerColor("red"))
        assertEquals(0xFF16A34AL, parseAnswerColor("绿色"))
        assertEquals(0xFFFF0000L, parseAnswerColor("#f00"))
        assertEquals(0xFF00FF00L, parseAnswerColor("#00FF00"))
        assertEquals(0xFF102030L, parseAnswerColor("rgb(16,32,48)"))
        assertNull(parseAnswerColor("not-a-color"))
        val payload = """{"id":"colors","title":"红绿线","plot":{"type":"line","x":[0,2],"series":[{"name":"red","values":[1,2,3],"color":"red","xs":[0,1,2]},{"name":"points","values":[2,3,4],"colors":["green","#ff0000",null],"xs":[0,1,2]}]}}"""
        val spec = assertNotNull(parseAnswerSpec(payload))
        val plot = assertNotNull(spec.plot)
        assertEquals(0xFFD64545L, plot.series[0].color)
        assertEquals(listOf<Long?>(0xFF16A34AL, 0xFFFF0000L, null), plot.series[1].pointColors)
        assertNull(parseAnswerSpec(payload.replace("\"green\",\"#ff0000\",null", "\"green\"")))
        assertTrue(InteractiveAnswerInstructions.contains("proactively", ignoreCase = true))
        assertTrue(InteractiveAnswerInstructions.contains("colors", ignoreCase = true))
    }

    @Test fun functionExpressionsCanBeParsedAndEditedInPlace() {
        val payload = """{"id":"fn","title":"函数图像","plot":{"type":"line","x":[-1,1],"series":[{"name":"f(x)","expr":"sin(x)","color":"blue"}]}}"""
        val spec = assertNotNull(parseAnswerSpec(payload))
        val state = AnswerState(spec)
        assertEquals(kotlin.math.sin(1.0), spec.plot!!.series[0].expr!!.eval(DoubleArray(0), 1.0), 1e-9)
        assertTrue(AnswerExpression("y = sin(x) + e^x", emptyList(), allowX = true).let { expr ->
            kotlin.math.abs(expr.eval(DoubleArray(0), 1.0) - (kotlin.math.sin(1.0) + kotlin.math.E)) < 1e-9
        })
        assertEquals(1.0, AnswerExpression("max(1,2)-min(1,2)", emptyList()).eval(DoubleArray(0)), 1e-9)
        assertEquals(2.0, AnswerExpression("log10(100)", emptyList()).eval(DoubleArray(0)), 1e-9)
        assertEquals(1.0, AnswerExpression("floor(1.9)", emptyList()).eval(DoubleArray(0)), 1e-9)
        assertTrue(state.updatePlotExpression(0, "y=x^2"))
        assertEquals(4.0, state.spec.plot!!.series[0].expr!!.eval(state.inputs, 2.0), 1e-9)
        assertEquals("y=x^2", state.spec.plot!!.series[0].exprSource)
        assertFalse(state.updatePlotExpression(0, "invalid("))
        assertEquals(4.0, state.spec.plot!!.series[0].expr!!.eval(state.inputs, 2.0), 1e-9)
        assertTrue(state.addPlotExpression("cos(x)"))
        assertEquals(2, state.spec.plot!!.series.size)
        assertTrue(state.updatePlotDomain(-2.0, 2.0))
        assertEquals(listOf(-2.0, 2.0), state.spec.plot!!.domain)
        assertFalse(state.updatePlotDomain(1.0, -1.0))
    }

    @Test fun controlNamedTWorksWithoutBeingMistakenForAnimationTime() {
        val payload = """{"id":"pyramid-bce","title":"四棱锥","controls":[{"id":"t","label":"t = BQ/BC","min":0,"max":1,"step":0.01,"value":0.5}],"metrics":[{"label":"sin","expr":"1/(sqrt(5)*sqrt(2+t^2))"},{"label":"t","expr":"t"}],"plot":{"type":"line","x":[0,1],"animate":false,"series":[{"name":"sin","expr":"1/(sqrt(5)*sqrt(2+x^2))","color":"#2f6fed"},{"name":"target","expr":"2*sqrt(5)/15","color":"red"},{"name":"point","values":[0.298142],"xs":[0.5],"color":"green"}]}}"""
        val spec = assertNotNull(parseAnswerSpec(payload))
        val state = AnswerState(spec)
        val input = doubleArrayOf(0.5)
        assertEquals(1.0 / (kotlin.math.sqrt(5.0) * kotlin.math.sqrt(2.25)), spec.metrics[0].expr.eval(input), 1e-9)
        assertEquals(0.5, spec.metrics[1].expr.eval(input), 1e-9)
        assertEquals(2.0 * kotlin.math.sqrt(5.0) / 15.0, spec.plot!!.series[1].expr!!.eval(input, 0.3), 1e-9)
        assertTrue(!spec.plot!!.usesTime)
        state.set(0, 0.5)
        assertEquals(0.5, state.inputs[0], 1e-9)
    }

    @Test fun lineSeriesSupportArbitrarySegmentColors() {
        val payload = """{"id":"stock","title":"红绿线段","plot":{"type":"line","x":[0,3],"series":[{"name":"price","values":[1,3,2,4],"segmentColors":["green","red","green"]},{"name":"fallback","values":[1,2,3,4],"colors":["red","green","#0000ff"]}]}}"""
        val spec = assertNotNull(parseAnswerSpec(payload))
        val plot = assertNotNull(spec.plot)
        assertEquals(listOf(0xFF16A34AL, 0xFFD64545L, 0xFF16A34AL), plot.series[0].segmentColors)
        assertEquals(listOf<Long?>(0xFFD64545L, 0xFF16A34AL, 0xFF0000FFL), plot.series[1].segmentColors)
        assertTrue(plot.series[1].pointColors.isEmpty())
        assertNull(parseAnswerSpec(payload.replace("\"green\",\"red\",\"green\"", "\"green\"")))
        assertTrue(InteractiveAnswerInstructions.contains("segmentColors"))
    }

    @Test fun variableLengthOverlaySeriesRenderWithoutLosingData() {
        val payload = """{"id":"nvda-longterm","title":"NVDA 十年走势","controls":[{"id":"invest","label":"投入","type":"slider","min":1000,"max":100000,"step":1000,"value":10000,"unit":"$"}],"metrics":[{"label":"年化","expr":"((134.85/2.67)^(1/10)-1)*100","unit":"%"},{"label":"期末价值","expr":"invest*134.85/2.67","unit":"USD"}],"plot":{"type":"line","x":[2017,2027],"xLabel":"年份","animate":true,"series":[{"name":"NVDA 月末收盘","xs":[2017.0,2017.083,2017.167,2017.25],"values":[2.73,2.54,2.72,2.61]},{"name":"12月均线","xs":[2017.0,2017.083,2017.167,2017.25],"values":[1.59,1.73,1.89,2.03]},{"name":"24月均线","xs":[2017.917,2018.0,2018.083],"values":[2.61,2.84,3.06]},{"name":"60月均线","xs":[2020.917,2021.0],"values":[5.1,5.3]}]},"facts":[{"label":"历史最高","value":"$243.37"}],"table":{"columns":["年份","年末收盘","年度涨跌"],"rows":[["2017",4.84,"+81.3%"]]},"timeline":[{"time":"2017–2021","title":"$2.67 → $29.41","detail":"上涨"}],"tabs":[{"label":"怎么读","text":"彩线为月末收盘价。"}],"sections":[{"title":"风险提示","text":"不构成投资建议。"}]}"""
        val spec = assertNotNull(parseAnswerSpec(payload))
        val plot = assertNotNull(spec.plot)
        assertEquals(true, plot.animate)
        assertEquals(listOf(4, 4, 3, 2), plot.sample(DoubleArray(1) { 10000.0 }).map { it.size })
        assertEquals(2, spec.metrics.size)
        assertEquals(134.85 / 2.67 * 10000.0, spec.metrics[1].expr.eval(doubleArrayOf(10000.0)), .01)
        val geometry = AnswerGeometry(plot.sample(DoubleArray(1) { 10000.0 }), plot.type)
        assertTrue(geometry.hasPoints)
        assertEquals(3, geometry.maxIndex)
        assertEquals("$243.37", spec.facts.single().value)
    }

    @Test fun acceptsJsonFenceRawPayloadAreaAliasAndNullableSeries() {
        val payload = """{"id":"nvda","title":"走势","metrics":[{"label":"最新收盘","expr":"134.85","unit":"USD"}],"plot":{"type":"area","x":[2017.0,2026.0],"series":[{"name":"price","values":[1,null,3]}]}}"""
        assertTrue(isInteractiveAnswerPayload(payload, closed = true))
        assertTrue(isInteractiveAnswerPayload(payload, closed = false))
        assertTrue(isInteractiveAnswerFenceLanguage("aether-ui"))
        assertTrue(isInteractiveAnswerFenceLanguage("AETHER_UI"))
        assertTrue(isInteractiveJsonFenceLanguage("json"))
        assertTrue(isInteractiveJsonFenceLanguage(""))
        assertFalse(isInteractiveAnswerFenceLanguage("json"))
        val spec = assertNotNull(parseAnswerSpec(payload))
        assertEquals("line", spec.plot?.type)
        assertTrue(spec.plot!!.sample(DoubleArray(0)).single()[1].y.isNaN())
        assertFalse(isInteractiveAnswerPayload("""{"foo":"bar"}""", closed = true))
        val padded = """{"id":"big","title":"Big","metrics":[{"label":"x","expr":"1"}],"padding":"${"a".repeat(30000)}"}"""
        assertNotNull(parseAnswerSpec(padded))
        assertNull(parseAnswerSpec(padded.replace("a".repeat(30000), "a".repeat(70000))))
    }

    @Test fun rejectsMalformedSpecializedFieldsAndFormatsTimer() {
        assertEquals("01:05", formatAnswerTimer(65_000L))
        assertEquals("1:01:01", formatAnswerTimer(3_661_000L))
        assertEquals("00:00", formatAnswerTimer(-1L))
        assertNull(parseAnswerSpec(rich.replace("\"max\":5", "\"max\":11")))
        assertNull(parseAnswerSpec(rich.replace("\"seconds\":90", "\"seconds\":0")))
        assertNull(parseAnswerSpec(rich.replace("\"options\":[\"简单\",\"详细\"]", "\"options\":[\"简单\"]")))
        assertNull(parseAnswerSpec(rich.replace("\"steps\":[{\"title\":\"准备\",\"detail\":\"检查数据\"},{\"title\":\"计算\"}]", "\"steps\":[{\"detail\":\"缺少标题\"}]")))
        assertNull(parseAnswerSpec(rich.replace("\"facts\":[{\"label\":\"总价\",\"value\":100},{\"label\":\"免运费\",\"value\":true}]", "\"facts\":[{\"label\":\"总价\",\"value\":null}]")))
    }
}
