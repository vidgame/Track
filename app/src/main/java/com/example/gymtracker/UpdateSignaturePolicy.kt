package com.example.gymtracker

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Uses the installed certificate, never a new signing key or a developer-specific pin. */
internal fun validateUpdateSignature(context: Context, apkPath: String) {
    @Suppress("DEPRECATION")
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    @Suppress("DEPRECATION")
    val installed = context.packageManager.getPackageInfo(context.packageName, flags)
    @Suppress("DEPRECATION")
    val incoming = context.packageManager.getPackageArchiveInfo(apkPath, flags) ?: error(tr("Signature APK illisible."))
    @Suppress("DEPRECATION")
    val compatible = if (Build.VERSION.SDK_INT >= 28) {
        val current = installed.signingInfo ?: error(tr("Signature installée indisponible."))
        val next = incoming.signingInfo ?: error(tr("Signature APK indisponible."))
        if (current.hasMultipleSigners() || next.hasMultipleSigners()) {
            current.apkContentsSigners.toSet() == next.apkContentsSigners.toSet()
        } else {
            // Android validates the signed lineage while parsing the archive.
            next.signingCertificateHistory.orEmpty().contains(current.apkContentsSigners.single())
        }
    } else installed.signatures.orEmpty().toSet().let { it.isNotEmpty() && it == incoming.signatures.orEmpty().toSet() }
    check(compatible) { tr("L'APK n'est pas signé par une clé compatible avec Track installé. L'installation est bloquée.") }
}
