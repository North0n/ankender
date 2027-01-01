package com.north0n.ankender.update

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

private const val REPO = "North0n/ankender"
private const val MAX_APK_SIZE = 128L * 1024 * 1024
private const val MAX_METADATA_SIZE = 512 * 1024
private val digestFormat = Regex("sha256:[a-f0-9]{64}")
private val versionFormat = Regex("""[0-9]{1,9}\.[0-9]{1,9}\.[0-9]{1,9}""")

internal data class Release(val version: String, val size: Long, val digest: String) {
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
    val release = Release(version, apk.optLong("size"), apk.optString("digest"))
    return release.takeIf {
        apk.optString("state") == "uploaded" && apk.optString("browser_download_url") == it.url &&
            it.size in 1..MAX_APK_SIZE && it.digest.matches(digestFormat)
    }
}

internal fun latestUpdate(installed: String): Release? =
    fetch("https://api.github.com/repos/$REPO/releases/latest") { input ->
        val json = input.bufferedReader().use { reader ->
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
        newerRelease(json, installed)
    }

// Only GitHub's asset CDN may receive a redirected request. Never forward credentials.
private inline fun <T> fetch(address: String, read: (InputStream) -> T): T {
    var url = URL(address)
    repeat(4) {
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "Ankender")
            when (connection.responseCode) {
                200 -> return connection.inputStream.use { read(it) }
                301, 302, 303, 307, 308 -> {
                    url = URL(url, connection.getHeaderField("Location"))
                    check(url.protocol == "https" && url.port in listOf(-1, 443) && url.userInfo == null)
                    check(url.host == "release-assets.githubusercontent.com" || url.host == "objects.githubusercontent.com")
                }
                else -> error("GitHub request failed")
            }
        } finally {
            connection.disconnect()
        }
    }
    error("Too many redirects")
}

internal suspend fun downloadUpdate(release: Release, destination: File) {
    fetch(release.url) { input ->
        destination.outputStream().use { output -> copyVerified(release, input, output) }
    }
}

internal suspend fun copyVerified(release: Release, input: InputStream, output: OutputStream) {
    val hash = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(32 * 1024)
    var received = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count == -1) break
        received += count
        check(received <= release.size)
        hash.update(buffer, 0, count)
        output.write(buffer, 0, count)
    }
    check(received == release.size)
    val hex = hash.digest().joinToString("") { "%02x".format(it) }
    check("sha256:$hex" == release.digest)
}
