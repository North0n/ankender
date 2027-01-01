package com.north0n.ankender.update

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.north0n.ankender.BuildConfig
import java.io.File
import java.time.Clock
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun isDeferred(version: String, deferred: String?, since: Long, now: Long): Boolean =
    version == deferred && now - since in 0 until TimeUnit.DAYS.toMillis(1)

internal sealed interface UpdatePrompt {
    val release: Release
    data class Offer(override val release: Release, val failed: Boolean = false) : UpdatePrompt
    data class Downloading(override val release: Release) : UpdatePrompt
    data class Ready(override val release: Release, val apk: File) : UpdatePrompt
}

internal class UpdateViewModel(private val app: Application) : AndroidViewModel(app) {
    private val preferences = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val folder = File(app.cacheDir, "updates")
    private val clock = Clock.systemUTC()
    private var nextCheck = 0L
    private var download: Job? = null
    var prompt by mutableStateOf<UpdatePrompt?>(null)
        private set

    fun checkOnLaunch() {
        // Debug builds are signed with a different key. Avoid repeated requests on rotation
        // and when returning from Android's settings or package installer.
        val now = SystemClock.elapsedRealtime()
        if (BuildConfig.DEBUG || prompt != null || now < nextCheck) return
        nextCheck = now + TimeUnit.MINUTES.toMillis(1)
        viewModelScope.launch {
            val release = try {
                withContext(Dispatchers.IO) {
                    val staleBefore = clock.millis() - TimeUnit.DAYS.toMillis(1)
                    folder.listFiles()?.filter { it.lastModified() < staleBefore }?.forEach { it.delete() }
                    latestUpdate(BuildConfig.VERSION_NAME)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The editor must remain usable offline and when GitHub rate-limits requests.
                null
            } ?: return@launch
            val deferred = isDeferred(
                release.version,
                preferences.getString("deferredVersion", null),
                preferences.getLong("deferredAt", 0L),
                clock.millis(),
            )
            if (!deferred && prompt == null) prompt = UpdatePrompt.Offer(release)
        }
    }

    fun later() {
        val offer = prompt as? UpdatePrompt.Offer ?: return
        preferences.edit()
            .putString("deferredVersion", offer.release.version)
            .putLong("deferredAt", clock.millis())
            .apply()
        prompt = null
    }

    fun download() {
        val release = (prompt as? UpdatePrompt.Offer)?.release ?: return
        prompt = UpdatePrompt.Downloading(release)
        download = viewModelScope.launch {
            var apk: File? = null
            try {
                val verified = withContext(Dispatchers.IO) {
                    folder.mkdirs()
                    val file = File.createTempFile("ankender-", ".apk", folder)
                    apk = file
                    downloadUpdate(release, file)
                    app.verifyUpdate(file, release)
                    file
                }
                prompt = UpdatePrompt.Ready(release, verified)
            } catch (cancelled: CancellationException) {
                apk?.delete()
                throw cancelled
            } catch (_: Exception) {
                apk?.delete()
                // A blocking read may fail after the user has cancelled the download.
                ensureActive()
                prompt = UpdatePrompt.Offer(release, failed = true)
            }
        }
    }

    fun cancelDownload() {
        download?.cancel()
        prompt = null
    }

    fun installFailed() {
        val current = prompt ?: return
        if (current is UpdatePrompt.Ready) current.apk.delete()
        prompt = UpdatePrompt.Offer(current.release, failed = true)
    }

    fun installerOpened() {
        nextCheck = SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(1)
        prompt = null
    }
}
