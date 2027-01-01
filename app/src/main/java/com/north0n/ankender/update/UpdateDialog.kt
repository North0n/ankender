package com.north0n.ankender.update

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.update_versions, BuildConfig.VERSION_NAME, prompt.release.version))
                        if (needsPermission) Text(stringResource(R.string.update_permission))
                        if (prompt.failed) {
                            Text(stringResource(R.string.update_failed), color = MaterialTheme.colorScheme.error)
                        }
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
                            } catch (_: RuntimeException) {
                                updates.installFailed()
                            }
                        }
                    }) {
                        Text(stringResource(if (prompt.failed) R.string.update_retry else R.string.refresh))
                    }
                },
                dismissButton = {
                    TextButton(onClick = updates::later) { Text(stringResource(R.string.update_later)) }
                },
            )
        }
        is UpdatePrompt.Downloading -> AlertDialog(
            onDismissRequest = updates::cancelDownload,
            title = { Text(stringResource(R.string.update_download)) },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = updates::cancelDownload) { Text(stringResource(R.string.cancel)) }
            },
        )
        is UpdatePrompt.Ready -> LaunchedEffect(prompt) {
            lifecycle.withResumed {
                if (updates.prompt == prompt) {
                    try {
                        context.openInstaller(prompt.apk)
                        updates.installerOpened()
                    } catch (_: RuntimeException) {
                        updates.installFailed()
                    }
                }
            }
        }
    }
}
