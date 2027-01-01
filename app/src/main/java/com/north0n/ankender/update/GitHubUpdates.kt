package com.north0n.ankender.update

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

private const val REPO = "North0n/ankender"
private const val MAX_APK_SIZE = 128L * 1024 * 1024
private const val MAX_METADATA_SIZE = 512 * 1024
private val digestFormat = Regex("sha256:[a-f0-9]{64}")
private val versionFormat = Regex("""[0-9]{1,9}\.[0-9]{1,9}\.[0-9]{1,9}""")

internal data class Release(val version: String, val size: Long, val digest: String, val assetId: Long? = null) {
    val apiUrl get() = assetId?.let { "https://api.github.com/repos/$REPO/releases/assets/$it" }
    val url get() = "https://github.com/$REPO/releases/download/v$version/ankender.apk"
}

internal fun newerRelease(json: String, installed: String): Release? {
    val data = JSONObject(json)
    if (data.getBoolean("draft") || data.getBoolean("prerelease")) return null
    val tag = data.getString("tag_name")
    val version = tag.removePrefix("v")
    if (version == tag || !version.matches(versionFormat) || !installed.matches(versionFormat)) return null
    val next = version.split('.').map(String::toInt)
    val current = installed.split('.').map(String::toInt)
    val firstChange = next.indices.firstOrNull { next[it] != current[it] } ?: return null
    if (next[firstChange] < current[firstChange]) return null

    val assets = data.getJSONArray("assets")
    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
        .singleOrNull { it.optString("name") == "ankender.apk" } ?: return null
    val release = Release(
        version, apk.optLong("size"), apk.optString("digest"), apk.optLong("id").takeIf { it > 0 },
    )
    return release.takeIf {
        apk.optString("state") == "uploaded" && apk.optString("browser_download_url") == it.url &&
            it.size in 1..MAX_APK_SIZE && it.digest.matches(digestFormat)
    }
}

internal suspend fun latestUpdate(installed: String): Release? {
    val json = fetch("https://api.github.com/repos/$REPO/releases/latest") { input ->
        input.bufferedReader().use { reader ->
            val chunk = CharArray(8192)
            buildString {
                while (true) {
                    val count = reader.read(chunk)
                    if (count == -1) break
                    check(length + count <= MAX_METADATA_SIZE)
                    append(chunk, 0, count)
                }
            }
        }
    }
    return newerRelease(json, installed)
}

private val client by lazy {
    OkHttpClient.Builder()
        .followRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .build()
}

internal fun assetRedirect(from: HttpUrl, location: String): HttpUrl {
    val url = checkNotNull(from.resolve(location))
    check(url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty())
    check(url.host == "release-assets.githubusercontent.com" || url.host == "objects.githubusercontent.com")
    return url
}

// Keep cancellation connected to the socket until the entire body has been read.
// Redirects are checked before sending a request, including on the alternate route.
private suspend fun <T : Any> fetch(
    address: String,
    transfer: UpdateTransfer? = null,
    read: (InputStream) -> T,
): T {
    var url = address.toHttpUrl()
    repeat(4) {
        val request = Request.Builder().url(url).header("User-Agent", "Ankender").apply {
            if (transfer != null) header("Accept", "application/octet-stream")
        }.build()
        transfer?.connecting(url.host)
        val call = client.newCall(request)
        var redirect: HttpUrl? = null
        val result = suspendCancellableCoroutine<T?> { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val value = response.use {
                            transfer?.response(it.code)
                            when (it.code) {
                                200 -> read(it.body.byteStream())
                                301, 302, 303, 307, 308 -> {
                                    redirect = assetRedirect(url, checkNotNull(it.header("Location")))
                                    null
                                }
                                else -> throw IOException("GitHub HTTP ${it.code}")
                            }
                        }
                        continuation.resume(value)
                    } catch (e: Exception) {
                        continuation.resumeWithException(e)
                    }
                }
            })
        }
        if (result != null) return result
        url = checkNotNull(redirect)
    }
    error("Too many redirects")
}

internal suspend fun downloadUpdate(transfer: UpdateTransfer, destination: File) {
    transfer.download { url ->
        destination.outputStream().buffered().use { output ->
            fetch(url, transfer) { input ->
                copyVerified(transfer.release, input, output, transfer::received)
            }
        }
    }
}

internal fun copyVerified(
    release: Release,
    input: InputStream,
    output: OutputStream,
    onProgress: (Long) -> Unit = {},
) {
    val hash = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(32 * 1024)
    var received = 0L
    while (true) {
        val count = input.read(buffer)
        if (count == -1) break
        check(count > 0) { "Empty read" }
        received += count
        if (received > release.size) throw InvalidUpdate(Check.SIZE)
        hash.update(buffer, 0, count)
        output.write(buffer, 0, count)
        onProgress(received)
    }
    if (received != release.size) throw InvalidUpdate(Check.SIZE)
    val hex = hash.digest().joinToString("") { "%02x".format(it) }
    if ("sha256:$hex" != release.digest) throw InvalidUpdate(Check.DIGEST)
}
