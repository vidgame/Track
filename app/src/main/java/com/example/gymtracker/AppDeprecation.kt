package com.example.gymtracker

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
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
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/*
 * Fin de service de l'application « com.example.gymtracker » (branche gymtracker-depreciated, basée sur la v1.2).
 *
 * Track est désormais publiée sous l'identifiant « app.track.android » : Android la considère comme une autre
 * application, donc la mise à jour intégrée ne peut pas remplacer celle-ci. Cette version fonctionne normalement
 * jusqu'à ce que l'interrupteur en ligne soit activé (fichier config/gymtracker-migration.json de la branche main
 * du dépôt, {"migrationRequired": true}). Dès qu'elle le lit :
 *  - un écran explique la migration à chaque lancement, puis un bandeau la rappelle ;
 *  - la recherche de mises à jour s'arrête pour de bon (les releases du dépôt deviennent celles de app.track.android).
 * L'état est retenu sur le téléphone : le message reste affiché hors ligne.
 */

/** Identifiant (applicationId) de la nouvelle application. */
internal const val NEW_APP_PACKAGE = "app.track.android"

/** Interrupteur en ligne, lu sans jeton (dépôt public). Absent (404) : rien ne change. */
internal const val MIGRATION_FLAG_URL =
    "https://raw.githubusercontent.com/" + BuildConfig.UPDATE_GITHUB_REPO + "/main/config/gymtracker-migration.json"

/** Page de téléchargement par défaut de la nouvelle application. */
internal const val NEW_APP_DEFAULT_DOWNLOAD_URL = "https://github.com/" + BuildConfig.UPDATE_GITHUB_REPO + "/releases/latest"

private const val PREF_MIGRATION_REQUIRED = "gymtracker_migration_required"
private const val PREF_MIGRATION_DOWNLOAD_URL = "gymtracker_migration_download_url"

/** Contenu de l'interrupteur en ligne. */
internal sealed interface MigrationFlag {
    /** Migration demandée ; [downloadUrl] remplace la page de téléchargement par défaut s'il est donné. */
    data class Required(val downloadUrl: String?) : MigrationFlag
    /** Fichier présent avec « migrationRequired » à false : annule une migration déclenchée par erreur. */
    data object NotRequired : MigrationFlag
    /** Pas de fichier : l'interrupteur n'a jamais été posé. */
    data object Absent : MigrationFlag
}

internal fun parseMigrationFlag(json: String): MigrationFlag {
    val root = JSONObject(json)
    if (!root.optBoolean("migrationRequired", false)) return MigrationFlag.NotRequired
    val url = root.optString("downloadUrl", "").trim().takeIf { it.startsWith("https://") && it.length <= 500 }
    return MigrationFlag.Required(url)
}

/** Lit l'interrupteur en ligne. Lève une exception si la réponse n'est pas exploitable (réseau, erreur serveur). */
internal fun fetchMigrationFlag(url: String = MIGRATION_FLAG_URL): MigrationFlag {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8_000
        readTimeout = 8_000
        useCaches = false
        setRequestProperty("Cache-Control", "no-cache")
    }
    try {
        return when (val code = connection.responseCode) {
            HttpURLConnection.HTTP_NOT_FOUND -> MigrationFlag.Absent
            HttpURLConnection.HTTP_OK -> {
                val body = connection.inputStream.use { input ->
                    val bytes = input.readNBytesCompat(16 * 1024)
                    String(bytes, Charsets.UTF_8)
                }
                parseMigrationFlag(body)
            }
            else -> throw IOException("Interrupteur de migration indisponible (HTTP $code)")
        }
    } finally {
        connection.disconnect()
    }
}

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (out.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

/** État de la migration, retenu dans les préférences pour rester affiché hors ligne. */
internal object GymtrackerMigration {
    private val _required = mutableStateOf(false)
    val required: State<Boolean> = _required
    private val _downloadUrl = mutableStateOf<String?>(null)
    val downloadUrl: State<String?> = _downloadUrl

    fun load(prefs: SharedPreferences) {
        _required.value = prefs.getBoolean(PREF_MIGRATION_REQUIRED, false)
        _downloadUrl.value = prefs.getString(PREF_MIGRATION_DOWNLOAD_URL, null)
    }

    /** Applique la réponse de l'interrupteur. Absent : on garde l'état retenu. */
    fun apply(prefs: SharedPreferences, flag: MigrationFlag) {
        when (flag) {
            is MigrationFlag.Required -> activate(prefs, flag.downloadUrl)
            MigrationFlag.NotRequired -> {
                prefs.edit { remove(PREF_MIGRATION_REQUIRED); remove(PREF_MIGRATION_DOWNLOAD_URL) }
                _required.value = false
                _downloadUrl.value = null
            }
            MigrationFlag.Absent -> Unit
        }
    }

    fun activate(prefs: SharedPreferences, downloadUrl: String?) {
        prefs.edit {
            putBoolean(PREF_MIGRATION_REQUIRED, true)
            if (downloadUrl != null) putString(PREF_MIGRATION_DOWNLOAD_URL, downloadUrl)
        }
        _required.value = true
        if (downloadUrl != null) _downloadUrl.value = downloadUrl
    }
}

/** Étapes de migration, dans l'ordre. */
internal val MIGRATION_STEPS: List<String> = listOf(
    "Si tu es connecté avec Google, sauvegarde une dernière fois : Profil › Paramètres › « Sauvegarder maintenant ».",
    "Installe la nouvelle application Track avec le bouton ci-dessous. Android peut te demander d'autoriser l'installation depuis ton navigateur : c'est normal.",
    "Ouvre la nouvelle application et connecte-toi avec le même compte Google. Si tes séances n'apparaissent pas, va dans Profil › Paramètres › « Récupérer du cloud ».",
    "Vérifie que tout est bien présent dans la nouvelle application, puis désinstalle celle-ci."
)

/** Intent qui ouvre la nouvelle application, ou null si elle n'est pas installée. */
internal fun Context.newAppLaunchIntent(): Intent? =
    runCatching { packageManager.getLaunchIntentForPackage(NEW_APP_PACKAGE) }.getOrNull()
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** Ouvre la nouvelle application si elle est installée, sinon sa page de téléchargement. */
internal fun Context.openOrDownloadNewApp() {
    val url = GymtrackerMigration.downloadUrl.value ?: NEW_APP_DEFAULT_DOWNLOAD_URL
    runCatching {
        startActivity(newAppLaunchIntent() ?: Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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

/** Écran plein affiché à chaque lancement une fois la migration déclenchée. */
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
            "Track passe dans une nouvelle application",
            color = TextWhite, fontSize = 24.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            "Track continue, mais dans une nouvelle application. Celle-ci ne recevra plus de mise à jour : installe la nouvelle à côté, puis récupères-y tes données.",
            color = TextGray
        )

        DeprecationSection("Pourquoi une nouvelle application ?", NeonBlue) {
            Text(
                "Pour être publiée correctement, Track change d'identifiant Android (app.track.android). Android la considère donc comme une autre application : elle ne peut pas remplacer celle-ci par une simple mise à jour.",
                color = TextWhite
            )
            Text(
                "Après l'installation, tu verras deux icônes Track sur ton téléphone. C'est normal jusqu'à ce que tu désinstalles l'ancienne.",
                color = TextGray, fontSize = 14.sp
            )
        }

        DeprecationSection("Ce qui arrive à cette application", NeonOrange) {
            Text(
                "Cette version est la dernière. Elle ne recevra plus aucune mise à jour : ni nouvelle fonction, ni correctif.",
                color = TextWhite
            )
            Text(
                "Elle reste utilisable pour l'instant, mais nous ne pouvons pas garantir qu'elle continuera à fonctionner (connexion Google, sauvegarde cloud, nouvelles versions d'Android). Passe à la nouvelle application dès que possible.",
                color = TextWhite
            )
        }

        DeprecationSection("Et tes données ?", NeonGreen) {
            Text(
                "Connecté avec Google : tes séances, records et objectifs sont sauvegardés dans le cloud. Connecte-toi à la nouvelle application avec le même compte pour les retrouver.",
                color = TextWhite
            )
            Text(
                "Mode invité : tes données sont seulement sur ce téléphone et ne peuvent pas être transférées. Garde cette application tant que tu veux les consulter.",
                color = TextWhite
            )
        }

        Text(
            "Comment passer à la nouvelle application",
            color = TextWhite, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        MIGRATION_STEPS.forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(28.dp).background(NeonBlue, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) { Text("${index + 1}", color = DarkBg, fontWeight = FontWeight.Bold) }
                Text(step, color = TextWhite, modifier = Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { context.openOrDownloadNewApp() },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = DarkBg)
        ) {
            Text(if (newAppInstalled) "Ouvrir la nouvelle application" else "Télécharger la nouvelle application", fontWeight = FontWeight.Bold)
        }
        OutlinedButton(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
            Text("Continuer avec l'ancienne application", color = TextGray)
        }
    }
}

/** Bandeau rappelant la migration, une fois l'écran de démarrage passé. */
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
            Text("Ancienne version, plus mise à jour", color = NeonOrange, fontWeight = FontWeight.Bold)
            Text(
                "Son bon fonctionnement n'est plus garanti. Installe la nouvelle application Track et connecte-toi avec le même compte Google.",
                color = TextWhite, fontSize = 14.sp
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onShowDetails) { Text("Pourquoi et comment", color = TextGray) }
                TextButton(onClick = { context.openOrDownloadNewApp() }) {
                    Text(if (newAppInstalled) "Ouvrir" else "Télécharger", color = NeonBlue)
                }
            }
        }
    }
}
