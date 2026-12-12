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
import androidx.compose.ui.graphics.Color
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
 * Fin de service de l'application « com.example.gymtracker ».
 *
 * Cette version est la dernière publiée sous cet identifiant. Track est désormais publiée sous
 * l'identifiant « app.track.android » : Android la considère comme une autre application, donc la
 * mise à jour intégrée ne peut pas remplacer celle-ci (elle refuse une APK d'un autre paquet).
 * Il faut installer Track à côté, puis récupérer ses données depuis le cloud.
 *
 * Au démarrage, un écran explique pourquoi, ce qui arrive à cette application, ce que deviennent
 * les données et comment passer à Track ; un bandeau le rappelle ensuite tant que l'ancienne
 * application reste utilisée (par exemple pour sauvegarder ses données).
 */

/** Identifiant (applicationId) de la nouvelle application. */
internal const val NEW_APP_PACKAGE = "app.track.android"

/** Page de téléchargement de la nouvelle application (dernière release du dépôt). */
internal const val NEW_APP_DOWNLOAD_URL = "https://github.com/" + BuildConfig.UPDATE_GITHUB_REPO + "/releases/latest"

/** Vrai pour cette branche : l'app n'est plus maintenue, les mises à jour automatiques sont coupées. */
internal const val APP_DEPRECATED = true

/** Étapes de migration, dans l'ordre (textes français, traduits par [tr]). */
internal val MIGRATION_STEPS: List<String> = listOf(
    trKey("Si tu es connecté avec Google, sauvegarde une dernière fois : Profil › Paramètres › « Sauvegarder maintenant »."),
    trKey("Installe Track avec le bouton ci-dessous. Android peut te demander d'autoriser l'installation depuis ton navigateur : c'est normal."),
    trKey("Ouvre la nouvelle application Track et connecte-toi avec le même compte Google. Si tes séances n'apparaissent pas, va dans Profil › Paramètres › « Récupérer du cloud »."),
    trKey("Vérifie que tout est bien présent dans la nouvelle application, puis désinstalle celle-ci.")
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

/** Encadré titré de l'écran de fin de service. */
@Composable
private fun DeprecationSection(title: String, accent: Color, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .border(1.dp, accent, RoundedCornerShape(12.dp))
            .background(CardBg, RoundedCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = accent, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        content()
    }
}

/** Écran plein affiché à chaque lancement : pourquoi, ce qui change, les données, la migration. */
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
            tr("Fin de service de cette version de Track"),
            color = TextWhite, fontSize = 24.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            tr("Track continue, mais dans une nouvelle application. Celle-ci ne recevra plus de mise à jour : il faut installer la nouvelle à côté, puis y récupérer tes données."),
            color = TextGray
        )

        DeprecationSection(tr("Pourquoi une nouvelle application ?"), NeonBlue) {
            Text(
                tr("Pour être publiée correctement, Track change d'identifiant Android (app.track.android). Android la considère donc comme une autre application : elle ne peut pas remplacer celle-ci par une simple mise à jour."),
                color = TextWhite
            )
            Text(
                tr("Après l'installation, tu verras deux icônes Track sur ton téléphone. C'est normal jusqu'à ce que tu désinstalles l'ancienne."),
                color = TextGray, fontSize = 14.sp
            )
        }

        DeprecationSection(tr("Ce qui arrive à cette application"), NeonOrange) {
            Text(
                tr("Cette version est la dernière. Elle ne recevra plus aucune mise à jour : ni nouvelle fonction, ni correctif, ni recherche de mise à jour automatique."),
                color = TextWhite
            )
            Text(
                tr("Elle reste utilisable pour l'instant, mais nous ne pouvons pas garantir qu'elle continuera à fonctionner (connexion Google, sauvegarde cloud, nouvelles versions d'Android). Passe à la nouvelle application dès que possible."),
                color = TextWhite
            )
        }

        DeprecationSection(tr("Et tes données ?"), NeonGreen) {
            Text(
                tr("Connecté avec Google : tes séances, records et objectifs sont sauvegardés dans le cloud. Connecte-toi à la nouvelle application avec le même compte pour les retrouver."),
                color = TextWhite
            )
            Text(
                tr("Mode invité : tes données sont seulement sur ce téléphone et ne peuvent pas être transférées. Garde cette application tant que tu veux les consulter."),
                color = TextWhite
            )
        }

        Text(
            tr("Comment passer à la nouvelle application"),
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
            Text(if (newAppInstalled) tr("Ouvrir la nouvelle application") else tr("Télécharger la nouvelle application"), fontWeight = FontWeight.Bold)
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
            Text(tr("Ancienne version, plus mise à jour"), color = NeonOrange, fontWeight = FontWeight.Bold)
            Text(tr("Son bon fonctionnement n'est plus garanti. Installe la nouvelle application Track et connecte-toi avec le même compte Google."), color = TextWhite, fontSize = 14.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onShowDetails) { Text(tr("Pourquoi et comment"), color = TextGray) }
                TextButton(onClick = { context.openOrDownloadNewApp() }) {
                    Text(if (newAppInstalled) tr("Ouvrir") else tr("Télécharger"), color = NeonBlue)
                }
            }
        }
    }
}
