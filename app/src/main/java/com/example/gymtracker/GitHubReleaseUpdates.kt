package com.example.gymtracker

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/*
 * Mises à jour via les releases GitHub du dépôt de l'app.
 *
 * Une release publiée (ni brouillon, ni pré-release) dont le tag est une version (v1.2, 1.2.3…)
 * et qui contient un fichier .apk est proposée aux utilisateurs :
 *   - tag      → version cible
 *   - titre    → titre de la fenêtre de mise à jour
 *   - texte    → « Quoi de neuf ? »
 *   - un commentaire HTML invisible sur GitHub porte les réglages (facultatif) :
 *       <!-- track-update {"mandatory":true,"reminderDays":3,"message":"…"} -->
 *     Sans ce commentaire, la mise à jour est recommandée (rappel tous les 3 jours).
 *     « [obligatoire] » dans le titre rend aussi la mise à jour bloquante.
 *
 * Ce fichier n'utilise aucune API Android pour rester testable sur la JVM.
 */

private const val GITHUB_API = "https://api.github.com"
private const val GITHUB_API_VERSION_HEADER = "2022-11-28"
private const val METADATA_PREFIX = "<!-- track-update "
private const val METADATA_SUFFIX = " -->"
private const val MANDATORY_TITLE_MARKER = "[obligatoire]"
internal const val DEFAULT_UPDATE_TITLE = "Mise à jour disponible"
internal const val DEFAULT_UPDATE_MESSAGE = "Une nouvelle version est disponible."
internal const val DEFAULT_REMINDER_DAYS = 3

internal data class ReleaseUpdateSettings(
    val mandatory: Boolean = false,
    val reminderDays: Int = DEFAULT_REMINDER_DAYS,
    val message: String = "",
    /** Lien explicite vers un APK hébergé ailleurs (sinon : premier .apk de la release). */
    val downloadUrl: String = ""
)

internal data class GitHubReleaseApk(val id: Long, val name: String, val downloadUrl: String)

/** Préfixe des tags des releases de l'application PC (`pc-v2.0.0`), ignorées par l'app Android. */
internal const val DESKTOP_RELEASE_TAG_PREFIX = "pc-"

internal fun isDesktopReleaseTag(tag: String): Boolean = tag.trim().startsWith(DESKTOP_RELEASE_TAG_PREFIX, ignoreCase = true)

internal data class GitHubRelease(
    val id: Long,
    val tag: String,
    val name: String,
    val notes: String,
    val settings: ReleaseUpdateSettings,
    val draft: Boolean,
    val prerelease: Boolean,
    val apks: List<GitHubReleaseApk>
) {
    val title: String get() = name.replace(MANDATORY_TITLE_MARKER, "", ignoreCase = true).trim()
    val mandatory: Boolean get() = settings.mandatory || name.contains(MANDATORY_TITLE_MARKER, ignoreCase = true)
    val apkUrl: String get() = settings.downloadUrl.ifBlank { apks.firstOrNull()?.downloadUrl.orEmpty() }
}

/** "owner/repo" → paire validée, ou null si le format est invalide. */
internal fun parseGitHubRepo(raw: String): Pair<String, String>? {
    val parts = raw.trim().removeSuffix("/").removeSuffix(".git").split('/')
    if (parts.size != 2) return null
    val valid = Regex("^[A-Za-z0-9_.-]+$")
    return if (parts.all { it.isNotBlank() && valid.matches(it) }) parts[0] to parts[1] else null
}

internal fun splitReleaseBody(body: String): Pair<String, ReleaseUpdateSettings> {
    val start = body.indexOf(METADATA_PREFIX)
    if (start < 0) return body.trim() to ReleaseUpdateSettings()
    val end = body.indexOf(METADATA_SUFFIX, start + METADATA_PREFIX.length)
    if (end < 0) return body.trim() to ReleaseUpdateSettings()
    val notes = (body.substring(0, start) + body.substring(end + METADATA_SUFFIX.length)).trim()
    val settings = runCatchingCancellable {
        val json = JSONObject(body.substring(start + METADATA_PREFIX.length, end))
        ReleaseUpdateSettings(
            mandatory = json.optBoolean("mandatory", false),
            reminderDays = json.optInt("reminderDays", DEFAULT_REMINDER_DAYS).coerceAtLeast(1),
            message = json.optString("message", ""),
            downloadUrl = json.optString("downloadUrl", "")
        )
    }.getOrDefault(ReleaseUpdateSettings())
    return notes to settings
}

internal fun parseGitHubRelease(json: JSONObject): GitHubRelease {
    val (notes, settings) = splitReleaseBody(if (json.isNull("body")) "" else json.optString("body"))
    val assets = json.optJSONArray("assets") ?: JSONArray()
    val apks = (0 until assets.length()).mapNotNull { index ->
        val asset = assets.optJSONObject(index) ?: return@mapNotNull null
        val name = asset.optString("name")
        if (!name.endsWith(".apk", ignoreCase = true)) return@mapNotNull null
        GitHubReleaseApk(asset.optLong("id"), name, asset.optString("browser_download_url"))
    }
    return GitHubRelease(
        id = json.optLong("id"),
        tag = json.optString("tag_name"),
        name = if (json.isNull("name")) "" else json.optString("name"),
        notes = notes,
        settings = settings,
        draft = json.optBoolean("draft", false),
        prerelease = json.optBoolean("prerelease", false),
        apks = apks
    )
}

/** Convertit une release publiée en proposition de mise à jour, ou null si elle n'est pas exploitable. */
internal fun GitHubRelease.toAppUpdateInfo(): AppUpdateInfo? {
    if (draft || prerelease || !isSupportedAppVersion(tag) || apkUrl.isBlank()) return null
    return AppUpdateInfo(
        targetVersion = normalizeAppVersionLabel(tag),
        recommendedReminderDays = settings.reminderDays.coerceAtLeast(1),
        downloadUrl = apkUrl,
        title = title.ifBlank { tr("Mise à jour disponible") },
        message = settings.message.ifBlank { tr("Une nouvelle version est disponible.") },
        whatsNew = notes
    )
}

internal class GitHubHttpException(val code: Int, message: String) : IllegalStateException(message)

/**
 * Client GitHub en lecture seule et anonyme : l'application lit les releases publiques, elle
 * n'en publie jamais (publication : tools/TrackPublisher.ps1 ou GitHub, voir le README).
 */
internal class GitHubReleasesClient(
    repo: String,
    private val apiBase: String = GITHUB_API,
) {
    private val owner: String
    private val name: String

    init {
        val parsed = requireNotNull(parseGitHubRepo(repo)) { tr("Dépôt GitHub invalide : utilise le format owner/repo.") }
        owner = parsed.first
        name = parsed.second
    }

    private val repoUrl get() = "$apiBase/repos/${enc(owner)}/${enc(name)}"

    /**
     * Dernière release Android publiée, ou null si le dépôt n'en a aucune. Les releases de l'application PC
     * (tag `pc-…`) partagent le dépôt : si l'une d'elles est marquée « latest » par erreur, la release Android
     * la plus récente est cherchée dans la liste.
     */
    fun latestRelease(): GitHubRelease? {
        val latest = request("GET", "$repoUrl/releases/latest", allowNotFound = true)?.let { parseGitHubRelease(JSONObject(it)) }
        if (latest == null || !isDesktopReleaseTag(latest.tag)) return latest
        return releases()
            .filter { !it.draft && !it.prerelease && !isDesktopReleaseTag(it.tag) && isSupportedAppVersion(it.tag) }
            .maxWithOrNull { a, b -> compareAppVersionLabels(a.tag, b.tag) }
    }

    /** Releases publiques récentes. */
    fun releases(): List<GitHubRelease> {
        val body = request("GET", "$repoUrl/releases?per_page=50") ?: return emptyList()
        val array = JSONArray(body)
        return (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(::parseGitHubRelease) }
    }

    private fun request(method: String, url: String, allowNotFound: Boolean = false): String? {
        val connection = open(url).apply { requestMethod = method }
        try {
            val code = connection.responseCode
            val response = connection.readBody(code)
            return when {
                code in 200..299 -> response
                allowNotFound && code == 404 -> null
                else -> throw GitHubHttpException(code, describeError(code, response))
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", GITHUB_API_VERSION_HEADER)
            setRequestProperty("User-Agent", "Track-Update")
        }

    private fun HttpURLConnection.readBody(code: Int): String {
        val stream = if (code in 200..299) inputStream else errorStream
        return stream?.bufferedReader()?.use { it.readText() }.orEmpty()
    }

    private fun describeError(code: Int, body: String): String {
        val message = runCatchingCancellable { JSONObject(body).optString("message") }.getOrNull().orEmpty()
        return when {
            code == 404 -> tr("GitHub (404) : dépôt introuvable ou privé.")
            message.isNotBlank() -> tr("GitHub (%s) : %s", code, message)
            else -> "GitHub ($code)"
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
