package com.zhousl.aether.ui

import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zhousl.aether.R
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext

internal enum class ProjectWorkspaceMediaKind {
    PNG, JPEG, WEBP, GIF, MP4, WEBM;

    val isVideo get() = this == MP4 || this == WEBM
    val maxBytes get() = (if (isVideo) 96L else 20L) * 1024 * 1024
}

internal fun projectWorkspaceMediaKind(path: String): ProjectWorkspaceMediaKind? =
    when (path.substringAfterLast('/').substringAfterLast('.', "").lowercase()) {
        "png" -> ProjectWorkspaceMediaKind.PNG
        "jpg", "jpeg" -> ProjectWorkspaceMediaKind.JPEG
        "webp" -> ProjectWorkspaceMediaKind.WEBP
        "gif" -> ProjectWorkspaceMediaKind.GIF
        "mp4", "m4v" -> ProjectWorkspaceMediaKind.MP4
        "webm" -> ProjectWorkspaceMediaKind.WEBM
        else -> null
    }

internal fun ProjectWorkspaceMediaKind.matchesHeader(bytes: ByteArray): Boolean {
    fun at(offset: Int, vararg signature: Int): Boolean = bytes.size >= offset + signature.size &&
        signature.indices.all { (bytes[offset + it].toInt() and 255) == signature[it] }
    return when (this) {
        ProjectWorkspaceMediaKind.PNG -> at(0, 137, 80, 78, 71, 13, 10, 26, 10)
        ProjectWorkspaceMediaKind.JPEG -> at(0, 255, 216, 255)
        ProjectWorkspaceMediaKind.WEBP -> at(0, 82, 73, 70, 70) && at(8, 87, 69, 66, 80)
        ProjectWorkspaceMediaKind.GIF -> at(0, 71, 73, 70, 56) && (at(4, 55, 97) || at(4, 57, 97))
        ProjectWorkspaceMediaKind.MP4 -> at(4, 102, 116, 121, 112)
        ProjectWorkspaceMediaKind.WEBM -> at(0, 26, 69, 223, 163) &&
            (4 until minOf(bytes.size, 128)).any { at(it, 0x42, 0x82, 0x84, 0x77, 0x65, 0x62, 0x6d) }
    }
}

/** Copy to an app-owned cache file; never send a project path or URL to Android media playback. */
internal fun exportProjectWorkspaceMedia(file: File, destination: File, kind: ProjectWorkspaceMediaKind, checkActive: () -> Unit) {
    val fd = Os.open(file.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or
        OsConstants.O_NONBLOCK or OsConstants.O_CLOEXEC, 0)
    try {
        val descriptor = ParcelFileDescriptor.dup(fd)
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
            val stat = Os.fstat(descriptor.fileDescriptor)
            // Verify the open inode, including possible ancestor changes since path resolution.
            if (!OsConstants.S_ISREG(stat.st_mode) || stat.st_size !in 1L..kind.maxBytes ||
                Os.readlink("/proc/self/fd/${descriptor.fd}") != file.path
            ) throw IOException("Not a supported project media file.")
            val header = ByteArray(minOf(stat.st_size, 128).toInt())
            DataInputStream(input).readFully(header)
            if (!kind.matchesHeader(header)) throw IOException("Media does not match its extension.")
            destination.outputStream().use { output ->
                output.write(header)
                var total = header.size.toLong()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    checkActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > kind.maxBytes) throw IOException("Media exceeds the preview size limit.")
                    output.write(buffer, 0, count)
                }
            }
        }
    } finally {
        Os.close(fd)
    }
}

private sealed interface LoadedProjectMedia {
    data class Picture(val bitmap: ImageBitmap) : LoadedProjectMedia
    data class Movie(val file: File) : LoadedProjectMedia
    data object Failed : LoadedProjectMedia
}

internal fun decodeBoundedProjectImage(file: File, maxDimension: Int = 2048): ImageBitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val width = bounds.outWidth
    val height = bounds.outHeight
    require(width > 0 && height > 0 && width.toLong() * height <= 100_000_000L)
    var sample = 1
    while (width / sample > maxDimension || height / sample > maxDimension) sample *= 2
    return checkNotNull(BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
        inSampleSize = sample
    })).asImageBitmap()
}

@Composable
internal fun ProjectWorkspaceMedia(source: ProjectViewerSource, path: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    var media by remember(source, path) { mutableStateOf<LoadedProjectMedia?>(null) }
    LaunchedEffect(source, path, context) {
        var cached: File? = null
        try {
            val kind = checkNotNull(projectWorkspaceMediaKind(path))
            withContext(Dispatchers.IO) {
                // Assign in the IO block so a cancelled dispatcher switch still cleans the file.
                cached = File.createTempFile("aether-preview-", ".${kind.name.lowercase()}", context.cacheDir)
            }
            val copy = checkNotNull(cached)
            source.exportMedia(path, copy)
            media = if (kind.isVideo) LoadedProjectMedia.Movie(copy)
            else LoadedProjectMedia.Picture(withContext(Dispatchers.IO) { decodeBoundedProjectImage(copy) })
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            media = LoadedProjectMedia.Failed
        } finally {
            cached?.delete()
        }
    }
    Box(modifier.fillMaxWidth().heightIn(min = 140.dp), contentAlignment = Alignment.Center) {
        when (val loaded = media) {
            null -> CircularProgressIndicator()
            LoadedProjectMedia.Failed -> Text(stringResource(R.string.project_media_error))
            is LoadedProjectMedia.Picture -> Image(loaded.bitmap, path.substringAfterLast('/'),
                Modifier.fillMaxWidth().heightIn(max = 420.dp))
            is LoadedProjectMedia.Movie -> key(loaded.file) { ProjectMovie(loaded.file) }
        }
    }
}

@Composable
private fun ProjectMovie(file: File) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var player by remember { mutableStateOf<VideoView?>(null) }
    var ready by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                if (playing) player?.pause()
                playing = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player?.stopPlayback()
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().height(240.dp),
            factory = { context ->
                VideoView(context).apply {
                    setOnPreparedListener { ready = true }
                    setOnCompletionListener { playing = false }
                    setOnErrorListener { _, _, _ ->
                        ready = false
                        playing = false
                        error = true
                        true
                    }
                    setVideoPath(file.absolutePath)
                    player = this
                }
            },
        )
        if (error) Text(stringResource(R.string.project_media_error))
        TextButton(enabled = ready && !error, onClick = {
            if (playing) player?.pause() else player?.start()
            playing = !playing
        }) { Text(stringResource(if (playing) R.string.project_media_pause else R.string.project_media_play)) }
    }
}
