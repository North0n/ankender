package com.north0n.ankender.update

import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubUpdatesTest {
    private val release = Release(
        "0.2.10", 3, "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
    )

    private fun metadata(version: String = release.version): JSONObject {
        val asset = JSONObject()
            .put("name", "ankender.apk")
            .put("state", "uploaded")
            .put("size", release.size)
            .put("digest", release.digest)
            .put("browser_download_url", "https://github.com/North0n/ankender/releases/download/v$version/ankender.apk")
        return JSONObject()
            .put("draft", false)
            .put("prerelease", false)
            .put("tag_name", "v$version")
            .put("assets", JSONArray().put(asset))
    }

    @Test
    fun comparesStableVersionsNumerically() {
        val json = metadata().toString()
        assertEquals(release, newerRelease(json, "0.2.9"))
        assertNull(newerRelease(json, "0.2.10"))
        assertNull(newerRelease(json, "0.3.0"))
        assertNull(newerRelease(json, "1.0.0"))
        assertEquals("1.0.0", newerRelease(metadata("1.0.0").toString(), "0.99.99")?.version)
    }

    @Test
    fun ignoresUnpublishedOrUnrecognizedReleases() {
        for (key in listOf("draft", "prerelease")) {
            assertNull(newerRelease(metadata().put(key, true).toString(), "0.2.4"))
        }
        for (version in listOf("1.0.0-rc1", "beta", "2", "1.2.3/extra", "4.0.1234567890")) {
            assertNull(newerRelease(metadata(version).toString(), "0.2.4"))
        }
    }

    @Test
    fun acceptsOnlyOneUploadedApkFromTheVersionedRepositoryUrlWithADigest() {
        val bad = listOf(
            "name" to "other.apk",
            "state" to "starter",
            "size" to 0,
            "size" to 1024L * 1024 * 1024,
            "digest" to "",
            "digest" to JSONObject.NULL,
            "browser_download_url" to "https://example.com/ankender.apk",
            "browser_download_url" to release.url.replace("v0.2.10", "v0.2.3"),
        )
        for ((key, value) in bad) {
            val data = metadata()
            data.getJSONArray("assets").getJSONObject(0).put(key, value)
            assertNull(newerRelease(data.toString(), "0.2.4"))
        }
        val data = metadata()
        val assets = data.getJSONArray("assets")
        assets.put(assets.getJSONObject(0))
        assertNull(newerRelease(data.toString(), "0.2.4"))
        assertNull(newerRelease(data.put("assets", JSONArray()).toString(), "0.2.4"))
    }

    @Test
    fun buildsTheAlternateDownloadUrlFromTheVerifiedAssetIdOnly() {
        val data = metadata()
        val asset = data.getJSONArray("assets").getJSONObject(0)
        asset.put("id", 9876543210L)
        asset.put("url", "https://example.com/untrusted")
        assertEquals(
            "https://api.github.com/repos/North0n/ankender/releases/assets/9876543210",
            newerRelease(data.toString(), "0.2.5")?.apiUrl,
        )
        asset.put("id", -1)
        assertNull(newerRelease(data.toString(), "0.2.5")?.apiUrl)
    }

    @Test
    fun laterDefersJustThatVersionForOneDay() {
        val day = TimeUnit.DAYS.toMillis(1)
        assertTrue(isDeferred("0.2.5", "0.2.5", 10, day + 9))
        assertFalse(isDeferred("0.2.5", "0.2.5", 10, day + 10))
        assertFalse(isDeferred("0.2.6", "0.2.5", 10, 20))
        assertFalse(isDeferred("0.2.5", "0.2.5", 20, 10))
    }

    @Test
    fun rejectsCorruptTruncatedAndOversizedDownloads() {
        val bytes = "abc".toByteArray()
        val output = ByteArrayOutputStream()
        runBlocking { copyVerified(release, bytes.inputStream(), output) }
        assertArrayEquals(bytes, output.toByteArray())
        for (bad in listOf("xyz", "ab", "abcd")) {
            assertThrows(IllegalStateException::class.java) {
                runBlocking { copyVerified(release, bad.byteInputStream(), ByteArrayOutputStream()) }
            }
        }
    }
}
