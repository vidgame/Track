package com.example.gymtracker

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/*
 * Fin de service de l'application « com.example.gymtracker » (branche gymtracker-depreciated, basée sur la v1.2).
 *
 * Track est désormais publiée sous l'identifiant « app.track.android » : Android la considère comme une autre
 * application, donc la mise à jour intégrée ne peut pas remplacer celle-ci. Cette version fonctionne normalement
 * jusqu'à ce que l'interrupteur en ligne soit activé (fichier config/gymtracker-migration.json de la branche main
 * du dépôt, {"migrationRequired": true}). Dès qu'elle le lit :
 *  - un écran propose de sauvegarder / exporter les données et installe la nouvelle application, puis un bandeau
 *    le rappelle ; le logo de l'app passe en gris ;
 *  - la recherche de mises à jour s'arrête pour de bon (les releases du dépôt deviennent celles de app.track.android).
 * L'état est retenu sur le téléphone : le message reste affiché hors ligne.
 */

/** Identifiant (applicationId) de la nouvelle application. */
internal const val NEW_APP_PACKAGE = "app.track.android"

/** Certificat SHA-256 de la clé de release de la nouvelle application (track-release.jks, alias « track »). */
internal const val NEW_APP_CERT_SHA256 = "67bce6e930fb9beca32fb918e2c2c8c1753e3df962c334e3c9c44ed9947347cf"

/**
 * Interrupteur en ligne, lu sans jeton (dépôt public). Absent (404) : rien ne change. Lu d'abord par l'API GitHub,
 * à jour en une minute au plus ; raw.githubusercontent.com garde le fichier en cache jusqu'à 5 minutes (sans tenir
 * compte des paramètres d'URL) et ne sert qu'en secours, par exemple si la limite de l'API (60 requêtes/heure par
 * adresse IP) est atteinte.
 */
internal const val MIGRATION_FLAG_API_URL =
    "https://api.github.com/repos/" + BuildConfig.UPDATE_GITHUB_REPO + "/contents/config/gymtracker-migration.json?ref=main"
internal const val MIGRATION_FLAG_RAW_URL =
    "https://raw.githubusercontent.com/" + BuildConfig.UPDATE_GITHUB_REPO + "/main/config/gymtracker-migration.json"

/** Page de téléchargement par défaut de la nouvelle application (secours si l'installation intégrée échoue). */
internal const val NEW_APP_DEFAULT_DOWNLOAD_URL = "https://github.com/" + BuildConfig.UPDATE_GITHUB_REPO + "/releases/latest"

private const val PREF_MIGRATION_REQUIRED = "gymtracker_migration_required"
private const val PREF_MIGRATION_DOWNLOAD_URL = "gymtracker_migration_download_url"
private const val PREF_MIGRATION_APK_URL = "gymtracker_migration_apk_url"

/** Contenu de l'interrupteur en ligne. */
internal sealed interface MigrationFlag {
    /**
     * Migration demandée. [downloadUrl] remplace la page de téléchargement de secours, [apkUrl] l'APK installé
     * depuis l'app (sinon : APK de la dernière release Android du dépôt).
     */
    data class Required(val downloadUrl: String? = null, val apkUrl: String? = null) : MigrationFlag
    /** Fichier présent avec « migrationRequired » à false : annule une migration déclenchée par erreur. */
    data object NotRequired : MigrationFlag
    /** Pas de fichier : l'interrupteur n'a jamais été posé. */
    data object Absent : MigrationFlag
}

private fun JSONObject.httpsUrl(key: String): String? =
    optString(key, "").trim().takeIf { it.startsWith("https://") && it.length <= 500 }

internal fun parseMigrationFlag(json: String): MigrationFlag {
    val root = JSONObject(json)
    if (!root.optBoolean("migrationRequired", false)) return MigrationFlag.NotRequired
    return MigrationFlag.Required(downloadUrl = root.httpsUrl("downloadUrl"), apkUrl = root.httpsUrl("apkUrl"))
}

/** Lit l'interrupteur en ligne. Lève une exception si aucune réponse n'est exploitable (réseau, erreur serveur). */
internal fun fetchMigrationFlag(): MigrationFlag =
    try {
        fetchMigrationFlagFrom(MIGRATION_FLAG_API_URL, "application/vnd.github.raw")
    } catch (_: Exception) {
        fetchMigrationFlagFrom(MIGRATION_FLAG_RAW_URL, null)
    }

private fun fetchMigrationFlagFrom(url: String, accept: String?): MigrationFlag {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8_000
        readTimeout = 8_000
        useCaches = false
        setRequestProperty("Cache-Control", "no-cache")
        setRequestProperty("User-Agent", "Track-Update")
        accept?.let { setRequestProperty("Accept", it) }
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

/**
 * Échéance intégrée : à partir de ce jour (heure du téléphone), la migration est active pour de bon, même sans
 * interrupteur en ligne (fichier retiré, dépôt déplacé, pas de réseau) et sans pouvoir être annulée par
 * « migrationRequired: false ». Les téléphones restés sur cette version ne dépendent donc plus de GitHub.
 */
internal val MIGRATION_DEADLINE: java.time.LocalDate = java.time.LocalDate.of(2027, 1, 1)

internal fun migrationDeadlineReached(today: java.time.LocalDate = java.time.LocalDate.now()): Boolean =
    !today.isBefore(MIGRATION_DEADLINE)

/** État de la migration, retenu dans les préférences pour rester affiché hors ligne. */
internal object GymtrackerMigration {
    private val _required = mutableStateOf(false)
    val required: State<Boolean> = _required
    var downloadUrl: String? = null
        private set
    var apkUrl: String? = null
        private set

    fun load(prefs: SharedPreferences) {
        _required.value = prefs.getBoolean(PREF_MIGRATION_REQUIRED, false)
        downloadUrl = prefs.getString(PREF_MIGRATION_DOWNLOAD_URL, null)
        apkUrl = prefs.getString(PREF_MIGRATION_APK_URL, null)
        enforceDeadline(prefs)
    }

    /** Passé l'échéance ([MIGRATION_DEADLINE]), active la migration si elle ne l'est pas déjà. */
    fun enforceDeadline(prefs: SharedPreferences, today: java.time.LocalDate = java.time.LocalDate.now()) {
        if (!_required.value && migrationDeadlineReached(today)) activate(prefs)
    }

    /**
     * Applique la réponse de l'interrupteur. Absent : on garde l'état retenu. Passé l'échéance, la migration reste
     * active quelle que soit la réponse.
     */
    fun apply(prefs: SharedPreferences, flag: MigrationFlag, today: java.time.LocalDate = java.time.LocalDate.now()) {
        when (flag) {
            is MigrationFlag.Required -> activate(prefs, flag)
            MigrationFlag.NotRequired -> if (!migrationDeadlineReached(today)) {
                prefs.edit { remove(PREF_MIGRATION_REQUIRED); remove(PREF_MIGRATION_DOWNLOAD_URL); remove(PREF_MIGRATION_APK_URL) }
                downloadUrl = null
                apkUrl = null
                _required.value = false
            }
            MigrationFlag.Absent -> Unit
        }
        enforceDeadline(prefs, today)
    }

    fun activate(prefs: SharedPreferences, flag: MigrationFlag.Required = MigrationFlag.Required()) {
        prefs.edit {
            putBoolean(PREF_MIGRATION_REQUIRED, true)
            flag.downloadUrl?.let { putString(PREF_MIGRATION_DOWNLOAD_URL, it) }
            flag.apkUrl?.let { putString(PREF_MIGRATION_APK_URL, it) }
        }
        flag.downloadUrl?.let { downloadUrl = it }
        flag.apkUrl?.let { apkUrl = it }
        _required.value = true
    }
}

/** Extra posé sur le relancement qui suit un changement d'icône : empêche toute boucle de relance. */
internal const val EXTRA_LAUNCHER_SWITCHED = "com.example.gymtracker.LAUNCHER_SWITCHED"

/** Entrées du lanceur (alias de MainActivity, AndroidManifest.xml) : celle à activer, celle à désactiver. */
private fun Context.launcherEntries(migrated: Boolean): Pair<android.content.ComponentName, android.content.ComponentName> {
    val default = android.content.ComponentName(this, "$packageName.LauncherDefault")
    val grey = android.content.ComponentName(this, "$packageName.LauncherMigrated")
    return if (migrated) grey to default else default to grey
}

/** Vrai si l'icône active du lanceur correspond déjà à l'état de migration. */
internal fun Context.launcherIconMatches(migrated: Boolean): Boolean {
    val (on, off) = launcherEntries(migrated)
    fun enabled(component: android.content.ComponentName, byDefault: Boolean) =
        when (packageManager.getComponentEnabledSetting(component)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> byDefault
            else -> false
        }
    val onByDefault = !migrated // seul LauncherDefault est actif par défaut
    return enabled(on, onByDefault) && !enabled(off, !onByDefault)
}

/**
 * Icône grise dans le lanceur une fois la migration déclenchée (normale si elle est annulée). Android ferme la tâche
 * lancée par une entrée qu'on désactive : l'app se relance donc d'abord par la nouvelle entrée, puis désactive
 * l'ancienne. Renvoie vrai si un relancement est en cours (l'activité appelante va être fermée).
 */
internal fun android.app.Activity.switchLauncherIcon(migrated: Boolean): Boolean {
    if (launcherIconMatches(migrated)) return false
    val (on, off) = launcherEntries(migrated)
    return runCatching {
        packageManager.setComponentEnabledSetting(on, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        // L'ancienne tâche est d'abord retirée : sinon Android remet la demande à l'activité déjà affichée
        // (singleTop) au lieu d'ouvrir une nouvelle tâche, ou réutilise une tâche dont le point d'entrée est
        // l'ancienne entrée, fermée avec elle. La nouvelle tâche part de la nouvelle entrée.
        val relaunch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(on)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        intent?.extras?.let { relaunch.putExtras(it) }
        relaunch.putExtra(EXTRA_LAUNCHER_SWITCHED, true)
        finishAndRemoveTask()
        applicationContext.startActivity(relaunch)
        packageManager.setComponentEnabledSetting(off, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        true
    }.getOrDefault(false)
}

/** Filtre « sans couleur » appliqué au logo une fois la migration déclenchée. */
internal val MigratedLogoFilter: ColorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** Intent qui ouvre la nouvelle application, ou null si elle n'est pas installée. */
internal fun Context.newAppLaunchIntent(): Intent? =
    runCatching { packageManager.getLaunchIntentForPackage(NEW_APP_PACKAGE) }.getOrNull()
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** Page de téléchargement dans le navigateur (secours). */
internal fun Context.openNewAppDownloadPage() {
    val url = GymtrackerMigration.downloadUrl ?: NEW_APP_DEFAULT_DOWNLOAD_URL
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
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

// --- Installation de la nouvelle application depuis celle-ci ----------------------------------------------------

internal sealed interface NewAppInstallState {
    data object Idle : NewAppInstallState
    data class Downloading(val progress: Float?) : NewAppInstallState
    /** L'installateur Android est ouvert ; l'utilisateur confirme l'installation. */
    data object Installing : NewAppInstallState
    data class Failed(val message: String) : NewAppInstallState
}

/** Empreintes SHA-256 (hexadécimal) des certificats qui signent l'APK, vide s'il est illisible. */
private fun apkSignerSha256(context: Context, apkPath: String): List<String> {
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

/**
 * Télécharge l'APK de la nouvelle application et ouvre l'installateur Android. L'APK n'est installé que s'il
 * s'agit bien de app.track.android signée par la clé de release de Track.
 */
internal object NewAppInstaller {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    var state by mutableStateOf<NewAppInstallState>(NewAppInstallState.Idle)
        private set

    fun start(context: Context) {
        if (state is NewAppInstallState.Downloading) return
        val appContext = context.applicationContext
        state = NewAppInstallState.Downloading(null)
        scope.launch {
            val result = runCatching {
                val file = download(appContext, resolveApkUrl(appContext))
                try {
                    validate(appContext, file)
                } catch (e: Exception) {
                    file.delete()
                    throw e
                }
                file
            }
            withContext(Dispatchers.Main) {
                result.onSuccess { file ->
                    state = runCatching { openInstaller(appContext, file) }
                        .fold({ NewAppInstallState.Installing }, { NewAppInstallState.Failed(it.localizedMessage ?: "Impossible d'ouvrir l'installation.") })
                }.onFailure {
                    state = NewAppInstallState.Failed(it.localizedMessage ?: "Échec du téléchargement.")
                }
            }
        }
    }

    /** APK donné par l'interrupteur, sinon celui de la release Android la plus récente du dépôt. */
    private fun resolveApkUrl(context: Context): String {
        GymtrackerMigration.apkUrl?.let { return it }
        val installed = context.installedAppVersionCompat()
        val release = GitHubReleasesClient(BuildConfig.UPDATE_GITHUB_REPO).releases().firstOrNull { release ->
            !release.draft && !release.prerelease && release.apks.isNotEmpty() &&
                !release.tag.startsWith("pc", ignoreCase = true) &&
                isSupportedAppVersion(release.tag) && compareAppVersionLabels(release.tag, installed) > 0
        } ?: throw IllegalStateException("La nouvelle application n'est pas encore disponible. Réessaie plus tard.")
        return release.apks.first().downloadUrl
    }

    private suspend fun download(context: Context, url: String): File {
        validateUpdateDownloadUrl(url)
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "track_nouvelle_application.apk")
        val temp = File(dir, "${target.name}.part")
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("User-Agent", "Track-Update")
        }
        try {
            connection.connect()
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("Téléchargement impossible (${connection.responseCode}).")
            }
            val total = connection.contentLengthLong
            validateUpdateDownloadSize(total)
            var done = 0L
            var lastProgressAt = 0L
            connection.inputStream.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        validateUpdateDownloadSize(done + read)
                        output.write(buffer, 0, read)
                        done += read
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastProgressAt >= 150L) {
                            lastProgressAt = now
                            val progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
                            withContext(Dispatchers.Main) { state = NewAppInstallState.Downloading(progress) }
                        }
                    }
                }
            }
            check(total < 0 || done == total) { "Téléchargement incomplet. Réessaie." }
        } catch (e: Exception) {
            temp.delete()
            throw e
        } finally {
            connection.disconnect()
        }
        if (target.exists()) target.delete()
        check(temp.renameTo(target)) { "Impossible de finaliser le fichier téléchargé." }
        return target
    }

    private fun validate(context: Context, apk: File) {
        @Suppress("DEPRECATION")
        val archive = context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
            ?: error("Le fichier téléchargé n'est pas un APK valide.")
        check(archive.packageName == NEW_APP_PACKAGE) { "La nouvelle application n'est pas encore disponible. Réessaie plus tard." }
        check(apkSignerSha256(context, apk.absolutePath).singleOrNull() == NEW_APP_CERT_SHA256) {
            "Le fichier téléchargé n'est pas signé par Track. Installation bloquée."
        }
    }

    private fun openInstaller(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            throw IllegalStateException("Aucun installateur Android n'a été trouvé.", e)
        }
    }
}

// --- Écran et bandeau ---------------------------------------------------------------------------------------------

/** Bloc numéroté de l'écran de fin de service. */
@Composable
private fun MigrationStep(number: Int, title: String, accent: Color, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .border(1.dp, accent, RoundedCornerShape(12.dp))
            .background(CardBg, RoundedCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(28.dp).background(accent, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) { Text("$number", color = DarkBg, fontWeight = FontWeight.Bold) }
            Text(title, color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.semantics { heading() })
        }
        content()
    }
}

/** Bouton d'installation (ou d'ouverture) de la nouvelle application, avec la progression du téléchargement. */
@Composable
private fun NewAppInstallButton() {
    val context = LocalContext.current
    val installed = rememberNewAppInstalled()
    val state = NewAppInstaller.state
    if (installed) {
        Button(
            onClick = { context.newAppLaunchIntent()?.let { runCatching { context.startActivity(it) } } },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = NeonGreen, contentColor = DarkBg)
        ) { Text("Ouvrir la nouvelle application", fontWeight = FontWeight.Bold) }
        return
    }
    when (state) {
        is NewAppInstallState.Downloading -> {
            Text("Téléchargement de la nouvelle application…", color = TextGray, fontSize = 14.sp)
            val progress = state.progress
            if (progress != null) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = NeonBlue)
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = NeonBlue)
            }
        }
        else -> {
            Button(
                onClick = { NewAppInstaller.start(context) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = DarkBg)
            ) { Text("Installer la nouvelle application", fontWeight = FontWeight.Bold) }
            when (state) {
                NewAppInstallState.Installing -> Text(
                    "Confirme l'installation dans la fenêtre d'Android. S'il te demande d'autoriser cette source, accepte puis reviens ici.",
                    color = TextGray, fontSize = 14.sp
                )
                is NewAppInstallState.Failed -> {
                    Text(state.message, color = NeonOrange, fontSize = 14.sp)
                    TextButton(onClick = { context.openNewAppDownloadPage() }) {
                        Text("Télécharger depuis le navigateur", color = NeonBlue)
                    }
                }
                else -> Unit
            }
        }
    }
}

/** Écran plein affiché à chaque lancement une fois la migration déclenchée. */
@Composable
internal fun AppDeprecationScreen(vm: GymViewModel, onContinue: () -> Unit) {
    val sessionReady by vm.sessionReady
    val syncState by vm.syncState
    val export = rememberDataExportAction(vm)
    var backupRequested by rememberSaveable { mutableStateOf(false) }
    // isRealAccount n'est pas un état Compose : on le relit ici, à chaque changement de sessionReady (fin de
    // connexion), pour que les deux blocs basculent ensemble en mode connecté.
    val isRealAccount = sessionReady.let { vm.isRealAccount }
    // Mode invité : même connexion Google que le profil ; les données invitées passent sur le compte.
    val context = LocalContext.current
    val googleWebClientId = stringResource(R.string.google_web_client_id)
    val googleClient = remember(googleWebClientId) {
        GoogleSignIn.getClient(context, GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestIdToken(googleWebClientId).requestEmail().build())
    }
    val googleSignIn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        try {
            GoogleSignIn.getSignedInAccountFromIntent(result.data).getResult(ApiException::class.java)
                ?.let { vm.loginUser(it.idToken, it.email ?: "email") }
        } catch (e: ApiException) {
            // 12501 : l'utilisateur a fermé le sélecteur de compte, pas une erreur.
            if (e.statusCode != 12501) android.util.Log.w("GymTracker", "Connexion Google impossible (${e.statusCode})", e)
        } catch (e: Exception) { android.util.Log.w("GymTracker", "Connexion Google impossible", e) }
    }
    DataExportFeedback(export)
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
            "Track change d'identifiant Android : la nouvelle version ne peut pas remplacer celle-ci par une mise à jour, elle s'installe à côté. Cette application ne recevra plus de mise à jour et son bon fonctionnement n'est plus garanti.",
            color = TextGray
        )

        MigrationStep(1, "Mets tes données à l'abri", NeonGreen) {
            if (isRealAccount) {
                Text("Envoie une dernière sauvegarde dans le cloud : tu la retrouveras en te connectant à la nouvelle application avec le même compte Google.", color = TextWhite)
                Button(
                    onClick = { backupRequested = true; vm.triggerSync() },
                    enabled = sessionReady,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonGreen, contentColor = DarkBg)
                ) { Text("Sauvegarder mes données", fontWeight = FontWeight.Bold) }
                if (backupRequested) Text("Sauvegarde : $syncState", color = TextGray, fontSize = 14.sp)
            } else {
                Text("Mode invité : tes données sont seulement sur ce téléphone et ne passent pas toutes seules dans la nouvelle application. Connecte-toi avec Google pour les sauvegarder dans le cloud et les retrouver dans la nouvelle application, ou exporte-les pour en garder une copie.", color = TextWhite)
                Button(
                    onClick = { googleSignIn.launch(googleClient.signInIntent) },
                    enabled = sessionReady,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonGreen, contentColor = DarkBg)
                ) { Text("Se connecter", fontWeight = FontWeight.Bold) }
                Text("ou", color = TextGray, fontSize = 14.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
            OutlinedButton(
                onClick = export.launch,
                enabled = sessionReady && !export.busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (export.busy) "Export en cours…" else "Exporter mes données (fichier)", color = TextWhite) }
        }

        MigrationStep(2, "Installe la nouvelle application", NeonBlue) {
            if (isRealAccount) {
                Text("Connecte-toi ensuite avec le même compte Google. Quand tout est là, tu peux désinstaller celle-ci.", color = TextWhite)
            } else {
                Text("Sans compte, la nouvelle application démarre vide. Garde celle-ci tant que tu veux consulter tes anciennes données.", color = TextWhite)
            }
            NewAppInstallButton()
        }

        OutlinedButton(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
            Text("Continuer avec l'ancienne application", color = TextGray)
        }
    }
}

/** Bandeau rappelant la migration, une fois l'écran de démarrage passé. */
@Composable
internal fun AppDeprecationBanner(onShowDetails: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Ancienne version, plus mise à jour", color = NeonOrange, fontWeight = FontWeight.Bold)
            Text(
                "Son bon fonctionnement n'est plus garanti. Passe à la nouvelle application Track.",
                color = TextWhite, fontSize = 14.sp
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onShowDetails) { Text("Sauvegarder et installer", color = NeonBlue) }
            }
        }
    }
}
