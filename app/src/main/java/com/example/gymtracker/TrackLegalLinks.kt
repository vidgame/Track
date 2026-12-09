package com.example.gymtracker

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

internal const val TRACK_WEBSITE_URL = BuildConfig.TRACK_WEBSITE_URL
internal const val TRACK_PRIVACY_URL = BuildConfig.TRACK_WEBSITE_URL + "privacy.html"
internal const val TRACK_TERMS_URL = BuildConfig.TRACK_WEBSITE_URL + "terms.html"

internal fun openTrackWebPage(context: Context, url: String, onError: (String) -> Unit) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        onError(tr("Aucun navigateur disponible pour ouvrir cette page."))
    }
}

