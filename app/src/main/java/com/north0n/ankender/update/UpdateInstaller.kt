package com.north0n.ankender.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File

class UpdateFileProvider : FileProvider()

@Suppress("DEPRECATION")
private fun PackageInfo.signers() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
    signingInfo?.apkContentsSigners
} else {
    signatures
}.orEmpty().toSet()

@Suppress("DEPRECATION")
internal fun Context.verifyUpdate(apk: File, release: Release) {
    val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        PackageManager.GET_SIGNATURES
    }
    val installed = packageManager.getPackageInfo(packageName, flags)
    val candidate = checkNotNull(packageManager.getPackageArchiveInfo(apk.absolutePath, flags))
    check(candidate.packageName == packageName && candidate.versionName == release.version)
    check(PackageInfoCompat.getLongVersionCode(candidate) > PackageInfoCompat.getLongVersionCode(installed))
    val trusted = installed.signers()
    check(trusted.isNotEmpty() && candidate.signers() == trusted)
}

internal fun Context.openInstaller(apk: File) {
    val uri = FileProvider.getUriForFile(this, "$packageName.updates", apk)
    startActivity(
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )
}
