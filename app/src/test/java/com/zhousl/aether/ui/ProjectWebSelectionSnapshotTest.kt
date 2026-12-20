package com.zhousl.aether.ui

import android.content.Context
import android.graphics.Rect
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = android.app.Application::class)
class ProjectWebSelectionSnapshotTest {
    private val element = ProjectExternalElement("button", "html:nth-child(1) > button:nth-child(1)", 0.3f, 0.2f, 0.1f, 0.05f)

    @Test fun cropIsAroundTapAndCapped() {
        val crop = checkNotNull(webSelectionCrop(1080, 1600, .5f, .5f, 2f, element))
        assertEquals(Rect(324, 648, 756, 952), crop)
        val huge = element.copy(width = .99f, height = .99f)
        val area = checkNotNull(webSelectionCrop(1080, 1600, .5f, .5f, 1f, huge))
        assertEquals(428, area.width())
        assertEquals(312, area.height())
        assertTrue(area.contains(540, 800))
    }

    @Test fun cropIsClampedToWebviewEvenAtAnEdge() {
        val crop = checkNotNull(webSelectionCrop(700, 400, .999f, 0f, 2f, element))
        assertEquals(700, crop.right)
        assertEquals(0, crop.top)
        assertTrue(Rect(0, 0, 700, 400).contains(crop))
        assertNull(webSelectionCrop(0, 400, .5f, .5f, 2f, element))
        assertNull(webSelectionCrop(700, 400, Float.NaN, .5f, 2f, element))
        assertNull(webSelectionCrop(700, 400, -.1f, .5f, 2f, element))
    }

    @Test fun onlyAppOwnedScreenshotNamesAreAccepted() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val valid = "web-area-1bc229d3-d879-4066-8f30-c71a3949590b.jpg"
        val candidate = checkNotNull(webSelectionFile(ctx, valid))
        assertEquals(ctx.cacheDir.resolve("web-selection").resolve(valid), candidate)
        for (invalid in listOf("../$valid", "/sdcard/$valid", "file://$valid", valid.removeSuffix(".jpg") + ".png")) {
            assertNull(webSelectionFile(ctx, invalid))
        }
        assertNull(webSelectionUri(ctx, valid))
    }

    @Test fun annotationIsAppendedToTheExistingDraft() {
        assertEquals("草稿\n\n网页批注", joinWebAnnotationDraft("草稿 ", "网页批注"))
        assertEquals("网页批注", joinWebAnnotationDraft("   ", "网页批注"))
    }
}
