package com.north0n.ankender.update

import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeout

internal enum class Step { CONNECTING, DOWNLOADING, VERIFYING, INSTALLER }

internal enum class Check { SIZE, DIGEST, PACKAGE, VERSION, SIGNER }

internal class InvalidUpdate(val failed: Check) : IllegalStateException()

internal data class TransferProgress(
    val step: Step = Step.CONNECTING,
    val received: Long = 0,
    val attempt: Int = 1,
    val host: String = "",
    val status: Int? = null,
)

internal class UpdateTransfer(val release: Release) {
    private val started = System.nanoTime()
    private var previousFailure: String? = null
    val progress = MutableStateFlow(TransferProgress())

    fun connecting(host: String) {
        progress.value = TransferProgress(host = host, attempt = progress.value.attempt)
    }

    fun response(code: Int) {
        progress.value = progress.value.copy(status = code)
    }

    fun received(bytes: Long) {
        progress.value = progress.value.copy(step = Step.DOWNLOADING, received = bytes)
    }

    fun verifying() {
        progress.value = progress.value.copy(step = Step.VERIFYING)
    }

    // Both paths use the same validated GitHub asset and the same size, digest
    // and signer checks. Never retry a verification failure as a network error.
    suspend fun download(timeoutMillis: Long = 90_000L, fetch: suspend (String) -> Unit) {
        withTimeout(timeoutMillis) {
            try {
                fetch(release.url)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (e is SSLException) throw e
                previousFailure = snapshot(e)
                progress.value = TransferProgress(attempt = 2)
                fetch(release.apiUrl ?: release.url)
            }
        }
    }

    // No exception messages, request headers, signed CDN URLs or editor state.
    private fun snapshot(error: Throwable): String {
        val p = progress.value
        val ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        val reason = if (error is InvalidUpdate) error.failed.name else error.javaClass.simpleName
        return "attempt=${p.attempt} elapsed_ms=$ms step=${p.step} host=${p.host} " +
            "http=${p.status ?: "-"} received=${p.received} error=$reason"
    }

    fun report(error: Throwable) = listOfNotNull(previousFailure, snapshot(error)).joinToString("\n")
}
