package com.example.gymtracker

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * Certificat SHA-256 de la clé de release de Track (track-release.jks, alias « track »), le même que
 * tools/TrackPublisher.ps1. L'outil admin n'envoie que des APK signés par elle : l'ancienne clé
 * (TrackApkKey.jks) ne sert plus qu'à la dernière mise à jour de com.example.gymtracker, hors de l'app.
 */
internal const val TRACK_RELEASE_CERT_SHA256 = "67bce6e930fb9beca32fb918e2c2c8c1753e3df962c334e3c9c44ed9947347cf"

/** Vrai si l'APK a un seul signataire et que c'est la clé de release de Track. */
internal fun isTrackReleaseSigner(signerSha256: List<String>): Boolean =
    signerSha256.singleOrNull()?.lowercase()?.replace(":", "") == TRACK_RELEASE_CERT_SHA256

/** Empreintes SHA-256 (hexadécimal) des certificats qui signent l'APK, vide s'il est illisible. */
internal fun apkSignerSha256(context: Context, apkPath: String): List<String> {
    @Suppress("DEPRECATION")
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    @Suppress("DEPRECATION")
    val info = context.packageManager.getPackageArchiveInfo(apkPath, flags) ?: return emptyList()
    @Suppress("DEPRECATION")
    val signers = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
    return signers.orEmpty().map { signature ->
        MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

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
