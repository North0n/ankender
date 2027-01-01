package com.north0n.ankender.update

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.north0n.ankender.BuildConfig
import com.north0n.ankender.R

@Composable
internal fun UpdateDialog(updates: UpdateViewModel) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Android's unknown-sources settings do not return a result code.
        if (context.packageManager.canRequestPackageInstalls()) updates.download()
    }
    when (val prompt = updates.prompt) {
        null -> Unit
        is UpdatePrompt.Offer -> {
            val needsPermission = !context.packageManager.canRequestPackageInstalls()
            AlertDialog(
                onDismissRequest = updates::later,
                title = { Text(stringResource(R.string.update_title)) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(stringResource(R.string.update_versions, BuildConfig.VERSION_NAME, prompt.release.version))
                        if (needsPermission) Text(stringResource(R.string.update_permission))
                        if (prompt.failure != null) UpdateFailure(prompt)
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        if (context.packageManager.canRequestPackageInstalls()) {
                            updates.download()
                        } else {
                            try {
                                settings.launch(
                                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")),
                                )
                            } catch (e: RuntimeException) {
                                updates.installFailed(e)
                            }
                        }
                    }) {
                        Text(stringResource(if (prompt.failure != null) R.string.update_retry else R.string.refresh))
                    }
                },
                dismissButton = {
                    TextButton(onClick = updates::later) { Text(stringResource(R.string.update_later)) }
                },
            )
        }
        is UpdatePrompt.Downloading -> {
            val progress by prompt.transfer.progress.collectAsState()
            val title = when (progress.step) {
                Step.VERIFYING -> R.string.update_verifying
                Step.CONNECTING -> R.string.update_connecting
                else -> R.string.update_download
            }
            AlertDialog(
                onDismissRequest = updates::cancelDownload,
                title = { Text(stringResource(title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (progress.attempt > 1 && progress.step != Step.VERIFYING) {
                            Text(stringResource(R.string.update_reconnecting))
                        }
                        if (progress.step == Step.DOWNLOADING) {
                            LinearProgressIndicator(
                                progress = { progress.received.toFloat() / prompt.release.size },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(stringResource(
                                R.string.update_progress, progress.received / 1e6, prompt.release.size / 1e6,
                            ))
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = updates::cancelDownload) { Text(stringResource(R.string.cancel)) }
                },
            )
        }
        is UpdatePrompt.Ready -> LaunchedEffect(prompt) {
            lifecycle.withResumed {
                if (updates.prompt == prompt) {
                    try {
                        context.openInstaller(prompt.apk)
                        updates.installerOpened()
                    } catch (e: RuntimeException) {
                        updates.installFailed(e)
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateFailure(prompt: UpdatePrompt.Offer) {
    val context = LocalContext.current
    val error = when (prompt.failure) {
        Step.VERIFYING -> R.string.update_invalid
        Step.INSTALLER -> R.string.update_install_failed
        else -> R.string.update_failed
    }
    Text(stringResource(error), color = MaterialTheme.colorScheme.error)
    if (prompt.failure != Step.VERIFYING) {
        TextButton(onClick = {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(prompt.release.url)))
            } catch (_: RuntimeException) {
                Toast.makeText(context, R.string.update_no_browser, Toast.LENGTH_SHORT).show()
            }
        }) { Text(stringResource(R.string.update_browser)) }
    }
    prompt.report?.let { report ->
        TextButton(onClick = {
            try {
                context.shareUpdateReport(prompt.release, report)
            } catch (_: Exception) {
                Toast.makeText(context, R.string.update_share_failed, Toast.LENGTH_SHORT).show()
            }
        }) { Text(stringResource(R.string.update_share)) }
    }
}
