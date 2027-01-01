package com.north0n.ankender.update

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTransferTest {
    private val release = Release(
        "0.2.7", 3, "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", 42,
    )

    @Test
    fun reportsActualBytesAndResetsOnTheAlternateRoute() = runBlocking {
        val transfer = UpdateTransfer(release)
        val requests = mutableListOf<String>()
        transfer.download { url ->
            requests.add(url)
            val attempt = transfer.progress.value.attempt
            assertEquals(0L, transfer.progress.value.received)
            if (attempt == 1) {
                transfer.received(2)
                throw SocketTimeoutException()
            }
            copyVerified(release, "abc".byteInputStream(), ByteArrayOutputStream(), transfer::received)
        }
        assertEquals(listOf(release.url, "https://api.github.com/repos/North0n/ankender/releases/assets/42"), requests)
        assertEquals(3L, transfer.progress.value.received)
        assertEquals(Step.DOWNLOADING, transfer.progress.value.step)
        transfer.verifying()
        assertEquals(Step.VERIFYING, transfer.progress.value.step)
    }

    @Test
    fun deadlineCoversTheWholeTransferEvenWhenBytesKeepArriving() {
        val transfer = UpdateTransfer(release)
        assertThrows(TimeoutCancellationException::class.java) {
            runBlocking {
                transfer.download(timeoutMillis = 100) {
                    var bytes = 0L
                    while (true) {
                        transfer.received(++bytes)
                        delay(10)
                    }
                }
            }
        }
        assertEquals(1, transfer.progress.value.attempt)
    }

    @Test
    fun invalidPayloadReportsWhichCheckFailedWithoutRetrying() {
        for ((body, failure) in listOf("ab" to Check.SIZE, "abcd" to Check.SIZE, "bad" to Check.DIGEST)) {
            val transfer = UpdateTransfer(release)
            val error = assertThrows(InvalidUpdate::class.java) {
                runBlocking {
                    transfer.download {
                        copyVerified(release, body.byteInputStream(), ByteArrayOutputStream(), transfer::received)
                    }
                }
            }
            assertEquals(failure, error.failed)
            assertEquals(1, transfer.progress.value.attempt)
        }
    }

    @Test
    fun cancellationAndVerificationFailuresNeverTriggerAnotherRequest() {
        for (error in listOf(CancellationException(), SSLHandshakeException("TLS"), IllegalStateException())) {
            val transfer = UpdateTransfer(release)
            assertThrows(error.javaClass) { runBlocking { transfer.download { throw error } } }
            assertEquals(1, transfer.progress.value.attempt)
        }
    }

    @Test
    fun failureReportOmitsSensitiveMessagesAndIncludesBothAttempts() {
        val transfer = UpdateTransfer(release)
        val error = assertThrows(IOException::class.java) {
            runBlocking {
                transfer.download {
                    transfer.connecting("release-assets.githubusercontent.com")
                    transfer.response(200)
                    transfer.received(2)
                    throw IOException("https://untrusted.example.com/?token=SECRET private text")
                }
            }
        }
        val report = transfer.report(error)
        assertEquals(2, report.lines().size)
        for ((i, line) in report.lines().withIndex()) {
            assertTrue(line.contains("attempt=${i + 1} "))
            assertTrue(line.contains("step=DOWNLOADING"))
            assertTrue(line.contains("http=200 received=2 error=IOException"))
        }
        assertFalse(report.contains("SECRET"))
        assertFalse(report.contains("private"))
        assertFalse(report.contains("untrusted"))
    }

    @Test
    fun redirectsStayOnTheHttpsAssetHosts() {
        val from = release.url.toHttpUrl()
        val cdn = "https://release-assets.githubusercontent.com/1234"
        assertEquals(cdn.toHttpUrl(), assetRedirect(from, cdn))
        for (url in listOf(
            "http://objects.githubusercontent.com/file",
            "https://release-assets.githubusercontent.com.invalid/file",
            "https://objects.githubusercontent.com:8443/file",
            "https://user@objects.githubusercontent.com/file",
            "/redirect-to-another-release",
        )) {
            assertThrows(IllegalStateException::class.java) { assetRedirect(from, url) }
        }
    }
}
