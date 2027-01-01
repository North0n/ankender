package com.north0n.ankender.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.north0n.ankender.BuildConfig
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
    val candidate = packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
        ?: throw InvalidUpdate(Check.PACKAGE)
    if (candidate.packageName != packageName) throw InvalidUpdate(Check.PACKAGE)
    if (candidate.versionName != release.version ||
        PackageInfoCompat.getLongVersionCode(candidate) <= PackageInfoCompat.getLongVersionCode(installed)
    ) throw InvalidUpdate(Check.VERSION)
    val trusted = installed.signers()
    if (trusted.isEmpty() || candidate.signers() != trusted) throw InvalidUpdate(Check.SIGNER)
}

internal fun Context.openInstaller(apk: File) {
    val uri = FileProvider.getUriForFile(this, "$packageName.updates", apk)
    startActivity(
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )
}

internal fun Context.shareUpdateReport(release: Release, report: String) {
    val folder = File(cacheDir, "updates").apply { mkdirs() }
    val file = File.createTempFile("ankender-update-", ".txt", folder)
    file.writeText(
        "Ankender ${BuildConfig.VERSION_NAME} -> ${release.version}\n" +
            "Android API ${Build.VERSION.SDK_INT}, expected_bytes=${release.size}\n$report\n",
    )
    val uri = FileProvider.getUriForFile(this, "$packageName.updates", file)
    val share = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(share, null))
}
