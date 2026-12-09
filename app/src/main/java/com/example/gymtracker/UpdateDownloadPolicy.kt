package com.example.gymtracker

import java.net.URI

internal const val MAX_UPDATE_APK_BYTES = 512L * 1024 * 1024

internal fun validateUpdateDownloadUrl(raw: String) {
    val uri = URI(raw)
    require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
        tr("Le téléchargement de la mise à jour nécessite un lien HTTPS valide.")
    }
}

internal fun validateUpdateDownloadSize(bytes: Long) {
    require(bytes <= MAX_UPDATE_APK_BYTES) { tr("Mise à jour trop volumineuse (maximum 512 Mo).") }
}

/** A mandatory update is only enforced when its APK can actually be downloaded. */
internal fun isUsableUpdateUrl(raw: String): Boolean = raw.isNotBlank() && runCatchingCancellable { validateUpdateDownloadUrl(raw) }.isSuccess
