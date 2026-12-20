package com.zhousl.aether.ui

import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

private const val ProjectStaticHtmlByteLimit = 256_000L

internal data class ProjectExternalStaticHtml(val source: String, val label: String)

internal enum class ProjectExternalStaticHtmlRejection {
    InvalidAddress, Redirect, LoginRequired, HttpStatus, NotHtml, Compressed, TooLarge, Connection,
}

internal class ProjectExternalStaticHtmlException(
    val reason: ProjectExternalStaticHtmlRejection,
) : IOException("Static HTML request rejected: ${reason.name}")

private fun rejectStaticHtml(reason: ProjectExternalStaticHtmlRejection): Nothing =
    throw ProjectExternalStaticHtmlException(reason)

private val projectStaticHtmlClient by lazy {
    OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .authenticator(Authenticator.NONE)
        .proxyAuthenticator(Authenticator.NONE)
        .proxy(Proxy.NO_PROXY)
        .cache(null)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()
}

private fun staticHtmlLabel(address: HttpUrl): String {
    // HttpUrl canonicalizes the host and keeps path control characters percent encoded.
    // Never include user queries, fragments or the raw request URL in annotation drafts.
    val host = if (':' in address.host) "[${address.host}]" else address.host
    return (host + address.encodedPath).take(500)
}

private fun readProjectStaticHtml(response: Response, address: HttpUrl): ProjectExternalStaticHtml {
    when (response.code) {
        in 300..399 -> rejectStaticHtml(ProjectExternalStaticHtmlRejection.Redirect)
        401, 407 -> rejectStaticHtml(ProjectExternalStaticHtmlRejection.LoginRequired)
        !in 200..299 -> rejectStaticHtml(ProjectExternalStaticHtmlRejection.HttpStatus)
    }
    val mediaType = response.headers.values("Content-Type").singleOrNull()?.toMediaTypeOrNull()
        ?: rejectStaticHtml(ProjectExternalStaticHtmlRejection.NotHtml)
    if ((mediaType.type != "text" || mediaType.subtype != "html") &&
        (mediaType.type != "application" || mediaType.subtype != "xhtml+xml")
    ) rejectStaticHtml(ProjectExternalStaticHtmlRejection.NotHtml)
    if (response.headers.values("Content-Encoding").any { !it.trim().equals("identity", ignoreCase = true) }) {
        rejectStaticHtml(ProjectExternalStaticHtmlRejection.Compressed)
    }
    val body = response.body ?: rejectStaticHtml(ProjectExternalStaticHtmlRejection.NotHtml)
    if (body.contentLength() > ProjectStaticHtmlByteLimit) {
        rejectStaticHtml(ProjectExternalStaticHtmlRejection.TooLarge)
    }
    val stream = body.source()
    if (stream.request(ProjectStaticHtmlByteLimit + 1)) {
        rejectStaticHtml(ProjectExternalStaticHtmlRejection.TooLarge)
    }
    val bytes = stream.readByteArray()
    val content = String(bytes, mediaType.charset(Charsets.UTF_8) ?: Charsets.UTF_8).trimStart('\uFEFF')
    return ProjectExternalStaticHtml(content, staticHtmlLabel(address))
}

/** One explicit address-bar document request for off-line structural inspection. It never renders markup. */
internal suspend fun loadProjectExternalStaticHtml(url: String): ProjectExternalStaticHtml {
    val address = verifiedProjectWebUrl(url)?.toHttpUrlOrNull()?.newBuilder()?.fragment(null)?.build()
        ?: rejectStaticHtml(ProjectExternalStaticHtmlRejection.InvalidAddress)
    val request = Request.Builder().url(address).get()
        .header("Accept", "text/html, application/xhtml+xml")
        .header("Accept-Encoding", "identity")
        .build()
    return suspendCancellableCoroutine { continuation ->
        val call = projectStaticHtmlClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(
                    ProjectExternalStaticHtmlException(ProjectExternalStaticHtmlRejection.Connection),
                )
            }

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use { readProjectStaticHtml(it, address) }
                } catch (e: ProjectExternalStaticHtmlException) {
                    continuation.resumeWithException(e)
                    return
                } catch (_: Exception) {
                    continuation.resumeWithException(
                        ProjectExternalStaticHtmlException(ProjectExternalStaticHtmlRejection.Connection),
                    )
                    return
                }
                continuation.resume(result)
            }
        })
    }
}
