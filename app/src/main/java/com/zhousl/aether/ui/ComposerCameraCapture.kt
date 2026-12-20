package com.zhousl.aether.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.UUID

private const val CameraOutputDirectory = "composer-camera"
private const val MaxCameraPhotoBytes = 48L * 1024 * 1024
private const val MaxCameraPhotoPixels = 160_000_000L
private val CameraOutputName = Regex("camera-[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}\\.jpg")

internal fun isComposerCameraFilename(name: String) = CameraOutputName.matches(name)

internal fun validComposerCaptureMetadata(bytes: Long, width: Int, height: Int, mime: String?): Boolean =
    bytes in 1..MaxCameraPhotoBytes && width > 0 && height > 0 &&
        width.toLong() * height.toLong() <= MaxCameraPhotoPixels && mime == "image/jpeg"

internal fun composerCameraFile(context: Context, name: String): File? {
    if (!isComposerCameraFilename(name)) return null
    val folder = File(context.cacheDir, CameraOutputDirectory)
    return File(folder, name)
}

internal fun prepareComposerCameraFile(context: Context): File {
    val name = "camera-" + UUID.randomUUID() + ".jpg"
    val output = requireNotNull(composerCameraFile(context, name))
    val folder = requireNotNull(output.parentFile)
    if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("Cannot prepare camera output")
    if (!output.createNewFile()) throw IOException("Cannot prepare camera output")
    return output
}

internal fun composerCameraUri(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)

internal fun composerCameraIntent(context: Context, output: Uri): Intent =
    Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
        putExtra(MediaStore.EXTRA_OUTPUT, output)
        clipData = ClipData.newUri(context.contentResolver, "camera output", output)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

internal fun verifyComposerCameraFile(file: File): Boolean {
    val size = file.length()
    if (size !in 1..MaxCameraPhotoBytes) return false
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    return validComposerCaptureMetadata(size, options.outWidth, options.outHeight, options.outMimeType)
}


internal data class ComposerCameraTarget(val workspaceId: String, val editingMessageId: String?)

internal fun composerCameraTargetMatches(expected: ComposerCameraTarget, current: ComposerCameraTarget?): Boolean =
    current == expected
