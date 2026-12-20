package com.zhousl.aether.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ProjectWebDraft(val text: String, val screenshots: List<String> = emptyList())
internal data class ProjectWebPick(val url: String, val element: ProjectExternalElement, val region: Rect?)
private const val SnapshotFolder = "web-selection"
private const val MaxCropSide = 800
private val SnapshotName = Regex("web-area-[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}\\.jpg")

internal fun validWebSelectionName(raw: String) = SnapshotName.matches(raw)

internal fun webSelectionFile(context: Context, token: String): File? =
    token.takeIf(::validWebSelectionName)?.let { File(File(context.cacheDir, SnapshotFolder), it) }

internal fun webSelectionUri(context: Context, token: String): android.net.Uri? =
    webSelectionFile(context, token)?.takeIf { it.isFile && it.length() in 1..1_048_576L }?.let {
        runCatching { FileProvider.getUriForFile(context, context.packageName + ".fileprovider", it) }.getOrNull()
    }

internal fun webSelectionCrop(
    width: Int, height: Int, x: Float, y: Float, density: Float, element: ProjectExternalElement,
): Rect? {
    if (!validProjectWebSurfaceSize(width, height) || !density.isFinite() || density <= 0 ||
        !x.isFinite() || !y.isFinite() || x !in 0f..1f || y !in 0f..1f ||
        !element.width.isFinite() || !element.height.isFinite()) return null
    // Prefer to show the whole element when small; a page-sized element is cropped around the tap.
    val w = ((element.width * width + 72 * density).coerceIn(
        (216 * density).coerceAtMost(width.toFloat()), (428 * density).coerceAtMost(width.toFloat())
    )).roundToInt().coerceIn(1, width)
    val h = ((element.height * height + 72 * density).coerceIn(
        (152 * density).coerceAtMost(height.toFloat()), (312 * density).coerceAtMost(height.toFloat())
    )).roundToInt().coerceIn(1, height)
    val left = (x * width - w / 2f).roundToInt().coerceIn(0, width - w)
    val top = (y * height - h / 2f).roundToInt().coerceIn(0, height - h)
    return Rect(left, top, left + w, top + h)
}

internal fun webSelectionRegion(view: View?, element: ProjectExternalElement, x: Float, y: Float): Rect? {
    if (view == null || !view.isAttachedToWindow || !view.isShown) return null
    val dx = IntArray(2)
    view.getLocationInWindow(dx)
    return webSelectionCrop(view.width, view.height, x, y, view.resources.displayMetrics.density, element)
        ?.apply { offset(dx[0], dx[1]) }
}

private tailrec fun activityForWebCopy(context: Context): Activity? = when (context) {
    is Activity -> context
    is ContextWrapper -> if (context.baseContext === context) null else activityForWebCopy(context.baseContext)
    else -> null
}

internal fun requestWebWindowSelection(view: View?, region: Rect?, callback: (Bitmap?) -> Unit) {
    val activity = view?.context?.let(::activityForWebCopy)
    val decor = activity?.window?.decorView
    if (region == null || decor == null || !decor.hasWindowFocus() ||
        !Rect(0, 0, decor.width, decor.height).contains(region)) {
        callback(null)
        return
    }
    requestWebSelectionBitmap(region, callback) { area, buffer, response, handler ->
        PixelCopy.request(activity.window, area, buffer, response, handler)
    }
}

internal fun requestWebSelectionBitmap(
    region: Rect, callback: (Bitmap?) -> Unit,
    request: (Rect, Bitmap, PixelCopy.OnPixelCopyFinishedListener, Handler) -> Unit,
) {
    if (!validProjectWebSurfaceSize(region.width(), region.height())) { callback(null); return }
    val factor = minOf(1.0, MaxCropSide.toDouble() / maxOf(region.width(), region.height()))
    val bitmap = Bitmap.createBitmap((region.width() * factor).roundToInt().coerceAtLeast(1),
        (region.height() * factor).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val main = Handler(Looper.getMainLooper())
    var complete = false
    val expire = Runnable { if (!complete) { complete = true; callback(null) } }
    main.postDelayed(expire, 500)
    try {
        request(region, bitmap, PixelCopy.OnPixelCopyFinishedListener { status ->
            main.removeCallbacks(expire)
            if (complete) bitmap.recycle()
            else {
                complete = true
                if (status == PixelCopy.SUCCESS) callback(bitmap)
                else { bitmap.recycle(); callback(null) }
            }
        }, main)
    } catch (_: RuntimeException) {
        main.removeCallbacks(expire)
        bitmap.recycle()
        if (!complete) { complete = true; callback(null) }
    }
}

internal suspend fun persistWebSelection(context: Context, bitmap: Bitmap): String? {
    var pending: File? = null
    try {
        return withContext(Dispatchers.IO) {
            val token = "web-area-${UUID.randomUUID()}.jpg"
            val output = checkNotNull(webSelectionFile(context, token)).also { pending = it }
            val dir = checkNotNull(output.parentFile)
            if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) return@withContext null
            runCatching {
                output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
                token
            }.getOrElse { output.delete(); null }
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        pending?.delete()
        throw e
    }
}

internal suspend fun readWebSelection(context: Context, name: String): Bitmap? = withContext(Dispatchers.IO) {
    webSelectionFile(context, name)?.let { file ->
        if (file.length() !in 1..1_048_576L) return@let null
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, info)
        if (info.outWidth !in 1..MaxCropSide || info.outHeight !in 1..MaxCropSide || info.outMimeType != "image/jpeg") return@let null
        BitmapFactory.decodeFile(file.path)
    }
}

internal fun joinWebAnnotationDraft(existing: String, note: String): String =
    if (existing.isBlank()) note else existing.trimEnd() + "\n\n" + note
