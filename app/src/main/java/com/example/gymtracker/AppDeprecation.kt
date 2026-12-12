package com.example.gymtracker

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/*
 * Fin de vie de l'application « com.example.gymtracker ».
 *
 * Cette version est la dernière publiée sous cet identifiant : l'application est remplacée par
 * Track (identifiant « track.android »). Au démarrage, un écran explique comment passer à la
 * nouvelle application et prévient que celle-ci ne sera plus mise à jour ; un bandeau le rappelle
 * ensuite tant que l'ancienne application reste utilisée (pour sauvegarder ou exporter ses données).
 */

/** Identifiant (applicationId) de la nouvelle application. */
internal const val NEW_APP_PACKAGE = "track.android"

/** Page de téléchargement de la nouvelle application (dernière release du dépôt). */
internal const val NEW_APP_DOWNLOAD_URL = "https://github.com/" + BuildConfig.UPDATE_GITHUB_REPO + "/releases/latest"

/** Vrai pour cette branche : l'app n'est plus maintenue, les mises à jour automatiques sont coupées. */
internal const val APP_DEPRECATED = true

/** Étapes de migration, dans l'ordre (textes français, traduits par [tr]). */
internal val MIGRATION_STEPS: List<String> = listOf(
    trKey("Sauvegarde tes données : ouvre ton Profil, puis « Sauvegarder maintenant » si tu es connecté avec Google, ou « Exporter mes données » si tu utilises le mode invité."),
    trKey("Installe la nouvelle application Track (track.android) avec le bouton ci-dessous."),
    trKey("Ouvre Track et connecte-toi avec le même compte Google : tes séances, records et objectifs sauvegardés dans le cloud seront récupérés."),
    trKey("Vérifie que tout est bien présent dans Track, puis désinstalle cette ancienne application.")
)

/** Intent qui ouvre la nouvelle application, ou null si elle n'est pas installée. */
internal fun Context.newAppLaunchIntent(): Intent? =
    runCatching { packageManager.getLaunchIntentForPackage(NEW_APP_PACKAGE) }.getOrNull()
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** Ouvre Track si elle est installée, sinon sa page de téléchargement. */
internal fun Context.openOrDownloadNewApp() {
    val launch = newAppLaunchIntent()
    runCatching {
        startActivity(
            launch ?: Intent(Intent.ACTION_VIEW, Uri.parse(NEW_APP_DOWNLOAD_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/** Vrai si la nouvelle application est installée ; relu à chaque retour au premier plan. */
@Composable
internal fun rememberNewAppInstalled(): Boolean {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var installed by remember(context) { mutableStateOf(context.newAppLaunchIntent() != null) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) installed = context.newAppLaunchIntent() != null
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return installed
}

/** Écran plein affiché à chaque lancement : nouvelle app, migration, fin des mises à jour. */
@Composable
internal fun AppDeprecationScreen(onContinue: () -> Unit) {
    val context = LocalContext.current
    val newAppInstalled = rememberNewAppInstalled()
    Column(
        Modifier.fillMaxSize().background(DarkBg).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(Icons.Rounded.Warning, contentDescription = null, tint = NeonOrange, modifier = Modifier.size(48.dp))
        Text(
            tr("Cette application est remplacée par Track"),
            color = TextWhite, fontSize = 24.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            tr("Une nouvelle application, Track, prend la relève. Elle reprend toutes les fonctions de celle-ci et continuera d'être améliorée."),
            color = TextGray
        )

        // Avertissement : fin des mises à jour et aucune garantie de fonctionnement.
        Column(
            Modifier.fillMaxWidth()
                .border(1.dp, NeonOrange, RoundedCornerShape(12.dp))
                .background(CardBg, RoundedCornerShape(12.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(tr("Cette application ne sera plus mise à jour"), color = NeonOrange, fontWeight = FontWeight.Bold)
            Text(
                tr("Elle ne recevra plus aucune mise à jour, ni nouvelle fonction ni correctif. Nous ne pouvons pas garantir qu'elle continuera à fonctionner correctement : passe à Track dès que possible."),
                color = TextWhite
            )
        }

        Text(
            tr("Comment passer à Track"),
            color = TextWhite, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        MIGRATION_STEPS.forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(28.dp).background(NeonBlue, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) { Text("${index + 1}", color = DarkBg, fontWeight = FontWeight.Bold) }
                Text(tr(step), color = TextWhite, modifier = Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { context.openOrDownloadNewApp() },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = DarkBg)
        ) {
            Text(if (newAppInstalled) tr("Ouvrir Track") else tr("Télécharger Track"), fontWeight = FontWeight.Bold)
        }
        OutlinedButton(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
            Text(tr("Continuer avec l'ancienne application"), color = TextGray)
        }
    }
}

/** Bandeau rappelant la migration dans l'app, une fois l'écran de démarrage passé. */
@Composable
internal fun AppDeprecationBanner(onShowDetails: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val newAppInstalled = rememberNewAppInstalled()
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("Application plus mise à jour"), color = NeonOrange, fontWeight = FontWeight.Bold)
            Text(tr("Son bon fonctionnement n'est plus garanti. Passe à la nouvelle application Track."), color = TextWhite, fontSize = 14.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onShowDetails) { Text(tr("Comment migrer"), color = TextGray) }
                TextButton(onClick = { context.openOrDownloadNewApp() }) {
                    Text(if (newAppInstalled) tr("Ouvrir Track") else tr("Télécharger Track"), color = NeonBlue)
                }
            }
        }
    }
}
