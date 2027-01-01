package com.zhousl.aether.ui

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "en-w320dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConversationSessionStatsLayoutTest {
    private val longSession = ConversationSessionStats(11, 416, 1015.5, 19_000_000, 0.938, 100)

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h640dp-mdpi")
    fun chineseLongSessionFitsOnOneLine() {
        val centers = measureStats(longSession, width = 360, fontScale = 1f)
        assertEquals(centers.getValue("100%"), centers.centerOf("1015.5 tok/s"), 1f)
        assertEquals(centers.getValue("100%"), centers.centerOf("93.8%"), 1f)
    }

    @Test
    fun wrappedUsageKeepsContextBesideCache() {
        val centers = measureStats(longSession, width = 280, fontScale = 1f)
        assertTrue(centers.centerOf("1015.5 tok/s") < centers.centerOf("93.8%"))
        assertEquals(centers.centerOf("93.8%"), centers.getValue("100%"), 1f)
    }

    @Test
    fun narrowScreenAndLargeTextKeepAllStatisticsVisible() {
        val centers = measureStats(
            ConversationSessionStats(1, 6, 104.5, 694_200, 0.649, 100),
            width = 320,
            fontScale = 2f,
        )
        val texts = centers.keys
        assertTrue(texts.toString(), texts.any { "104.5 tok/s" in it })
        assertTrue(texts.toString(), texts.any { "694.2K" in it && "64.9%" in it })
        assertTrue(texts.toString(), "100% full context" in texts)
        assertEquals(centers.centerOf("64.9%"), centers.getValue("100%"), 1f)
    }

    private fun Map<String, Float>.centerOf(part: String) = entries.single { part in it.key }.value

    private fun measureStats(
        stats: ConversationSessionStats,
        width: Int,
        fontScale: Float,
    ): Map<String, Float> {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            val view = ComposeView(activity)
            activity.setContentView(view)
            view.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                    MaterialTheme { ConversationSessionStatsRow(stats) }
                }
            }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
            view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.AT_MOST),
            )
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            val root = (view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode
            val centers = mutableMapOf<String, Float>()
            fun checkNode(node: SemanticsNode) {
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.let { getLayout ->
                    val layouts = mutableListOf<TextLayoutResult>()
                    assertTrue(getLayout(layouts))
                    for (layout in layouts) {
                        val text = layout.layoutInput.text.text
                        centers[text] = node.boundsInRoot.center.y
                        // Compose can measure a paragraph at the entire available width even
                        // when its glyphs occupy a much narrower box. Check the rendered lines.
                        val bounds = node.boundsInRoot
                        assertTrue(text, bounds.left >= 0f && bounds.right <= width)
                        assertTrue(text, bounds.height >= layout.size.height)
                        assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
                        for (line in 0 until layout.lineCount) {
                            assertTrue(text, layout.getLineLeft(line) >= 0f)
                            assertTrue(text, layout.getLineRight(line) <= bounds.width + 1f)
                        }
                    }
                }
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.forEach {
                    centers[it] = node.boundsInRoot.center.y
                }
                node.children.forEach(::checkNode)
            }
            checkNode(root)
            return centers
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
