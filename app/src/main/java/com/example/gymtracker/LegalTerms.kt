package com.example.gymtracker

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/*
 * Versions des conditions d'utilisation et de la politique de confidentialité (issue #40).
 *
 * Le site publie `legal-version.json` (dépôt track-site) :
 *   {
 *     "schema": 1,
 *     "terms": "2.0", "privacy": "2.0",                 ← versions en ligne
 *     "requiredTerms": "2.0", "requiredPrivacy": "2.0", ← versions minimales à avoir acceptées
 *     "major": true,                                    ← la dernière modification impose un nouvel accord
 *     "termsUpdatedAt": "2026-12-04",
 *     "effectiveAt": "2027-01-03",                      ← avant : bandeau ; à partir de : écran bloquant
 *     "summary": ["…", "…"]                             ← résumé affiché sur l'écran bloquant
 *   }
 *
 * Une version mineure (coquille, précision) avance `terms` sans toucher à `requiredTerms` :
 * elle ne redemande rien. Sans `requiredTerms`, `major: true` exige la version en ligne et
 * `major: false` n'exige rien.
 *
 * Ce fichier n'utilise aucune API Android pour rester testable sur la JVM.
 */

internal const val LEGAL_VERSION_FILE = "legal-version.json"

/** Versions affichées par l'app quand le site n'a encore jamais été lu (premier lancement hors ligne). */
internal const val BUNDLED_TERMS_VERSION = "2.0"
internal const val BUNDLED_PRIVACY_VERSION = "2.0"

internal const val LEGAL_REFRESH_INTERVAL_MS = 24L * 60L * 60L * 1000L

private val LEGAL_VERSION_PATTERN = Regex("^[0-9]{1,4}([.][0-9]{1,4}){0,2}$")
private const val MAX_SUMMARY_ITEMS = 12
private const val MAX_SUMMARY_LENGTH = 400

internal data class PublishedLegalVersion(
    val terms: String,
    val privacy: String,
    val requiredTerms: String?,
    val requiredPrivacy: String?,
    val major: Boolean,
    val updatedAt: LocalDate?,
    val effectiveAt: LocalDate?,
    val summary: List<String>
)

/** Ce que l'utilisateur a accepté. [acceptedAtMillis] est l'heure de l'appareil au moment du clic. */
internal data class LegalAcceptance(
    val terms: String,
    val privacy: String,
    val acceptedAtMillis: Long,
    val appVersion: String
)

internal sealed class LegalStatus {
    /** Rien à faire : version acceptée suffisante, site jamais lu, ou fichier illisible. */
    object UpToDate : LegalStatus()

    /**
     * Bandeau d'information. [inForce] : la date d'entrée en vigueur est passée, mais l'écran
     * bloquant n'a pas pu être confirmé par une lecture du site (hors ligne) : on ne bloque pas.
     */
    data class Notice(val published: PublishedLegalVersion, val inForce: Boolean) : LegalStatus()

    /** Écran bloquant : nouvel accord nécessaire. */
    data class Required(val published: PublishedLegalVersion) : LegalStatus()
}

internal fun isValidLegalVersion(raw: String?): Boolean = raw != null && LEGAL_VERSION_PATTERN.matches(raw)

/** Compare « 2 », « 2.0 », « 2.1.3 » numériquement (2 == 2.0, 2.10 > 2.9). */
internal fun compareLegalVersions(left: String, right: String): Int {
    val a = left.trim().split('.').map { it.toIntOrNull() ?: 0 }
    val b = right.trim().split('.').map { it.toIntOrNull() ?: 0 }
    for (index in 0 until maxOf(a.size, b.size)) {
        val diff = a.getOrElse(index) { 0 }.compareTo(b.getOrElse(index) { 0 })
        if (diff != 0) return diff
    }
    return 0
}

private fun parseLegalDate(raw: String?): LocalDate? =
    raw?.takeIf { it.isNotBlank() }?.let { runCatchingCancellable { LocalDate.parse(it.trim()) }.getOrNull() }

/** Lit `legal-version.json`. Un fichier illisible ou incohérent donne null (on ne bloque jamais dessus). */
internal fun parsePublishedLegalVersion(raw: String): PublishedLegalVersion? = runCatchingCancellable {
    val json = JSONObject(raw)
    if (json.optInt("schema", 1) != 1) return null
    val terms = json.optString("terms").trim()
    val privacy = json.optString("privacy").trim()
    if (!isValidLegalVersion(terms) || !isValidLegalVersion(privacy)) return null
    fun optVersion(key: String): String? {
        if (!json.has(key) || json.isNull(key)) return null
        val value = json.optString(key).trim()
        require(isValidLegalVersion(value)) { tr("Version invalide : %s", key) }
        return value
    }
    val requiredTerms = optVersion("requiredTerms")
    val requiredPrivacy = optVersion("requiredPrivacy")
    // Une version exigée ne peut pas être plus récente que la version en ligne.
    if (requiredTerms != null && compareLegalVersions(requiredTerms, terms) > 0) return null
    if (requiredPrivacy != null && compareLegalVersions(requiredPrivacy, privacy) > 0) return null
    val effectiveRaw = if (json.isNull("effectiveAt")) null else json.optString("effectiveAt", "")
    val effectiveAt = parseLegalDate(effectiveRaw)
    // Une date présente mais illisible : on ne sait pas quand bloquer, on ignore le fichier.
    if (!effectiveRaw.isNullOrBlank() && effectiveAt == null) return null
    val summary = json.optJSONArray("summary") ?: JSONArray()
    PublishedLegalVersion(
        terms = terms,
        privacy = privacy,
        requiredTerms = requiredTerms,
        requiredPrivacy = requiredPrivacy,
        major = json.optBoolean("major", false),
        updatedAt = parseLegalDate(if (json.isNull("termsUpdatedAt")) null else json.optString("termsUpdatedAt")),
        effectiveAt = effectiveAt,
        summary = (0 until summary.length())
            .mapNotNull { summary.optString(it, "").trim().takeIf(String::isNotEmpty)?.take(MAX_SUMMARY_LENGTH) }
            .take(MAX_SUMMARY_ITEMS)
    )
}.getOrNull()

/** Versions qu'il faut avoir acceptées, ou null si la publication n'impose rien. */
internal fun PublishedLegalVersion.requiredVersions(): Pair<String, String>? = when {
    requiredTerms != null || requiredPrivacy != null -> (requiredTerms ?: "0") to (requiredPrivacy ?: "0")
    major -> terms to privacy
    else -> null
}

internal fun LegalAcceptance?.covers(published: PublishedLegalVersion): Boolean {
    val (terms, privacy) = published.requiredVersions() ?: return true
    if (this == null) return false
    return compareLegalVersions(this.terms, terms) >= 0 && compareLegalVersions(this.privacy, privacy) >= 0
}

/**
 * Décide ce que l'app affiche.
 * [confirmedOnline] : le site vient d'être lu avec succès. Sans cette confirmation, on n'affiche
 * jamais l'écran bloquant (hors ligne, l'app ne bloque pas).
 */
internal fun legalStatus(
    published: PublishedLegalVersion?,
    accepted: LegalAcceptance?,
    today: LocalDate,
    confirmedOnline: Boolean
): LegalStatus {
    if (published == null || accepted.covers(published)) return LegalStatus.UpToDate
    val inForce = published.effectiveAt == null || !today.isBefore(published.effectiveAt)
    return if (inForce && confirmedOnline) LegalStatus.Required(published) else LegalStatus.Notice(published, inForce)
}

/** La plus récente des deux acceptations (versions d'abord, puis date). */
internal fun newestLegalAcceptance(first: LegalAcceptance?, second: LegalAcceptance?): LegalAcceptance? {
    if (first == null) return second
    if (second == null) return first
    val byTerms = compareLegalVersions(first.terms, second.terms)
    if (byTerms != 0) return if (byTerms > 0) first else second
    val byPrivacy = compareLegalVersions(first.privacy, second.privacy)
    if (byPrivacy != 0) return if (byPrivacy > 0) first else second
    return if (first.acceptedAtMillis >= second.acceptedAtMillis) first else second
}

/** Vrai si [candidate] apporte des versions plus récentes que [reference] (donc à envoyer au cloud). */
internal fun isNewerLegalAcceptance(candidate: LegalAcceptance?, reference: LegalAcceptance?): Boolean {
    if (candidate == null) return false
    if (reference == null) return true
    return compareLegalVersions(candidate.terms, reference.terms) > 0 ||
        (compareLegalVersions(candidate.terms, reference.terms) == 0 && compareLegalVersions(candidate.privacy, reference.privacy) > 0)
}

/** Une lecture du site par jour au plus, sauf demande explicite ou horloge revenue en arrière. */
internal fun shouldRefreshLegalVersion(lastRefreshMillis: Long, nowMillis: Long, force: Boolean): Boolean =
    force || lastRefreshMillis <= 0L || nowMillis < lastRefreshMillis || nowMillis - lastRefreshMillis >= LEGAL_REFRESH_INTERVAL_MS

/**
 * Acceptation à rattacher au compte réel [owner] qui vient de s'ouvrir : la case cochée sur
 * l'écran de connexion, sinon, si l'on vient du mode invité (bouton « Se connecter » du profil,
 * qui ne repasse pas par cet écran), l'acceptation donnée en invité.
 */
internal fun acceptanceToAttach(
    owner: String,
    loginPending: LegalAcceptance?,
    previousOwner: String?,
    guestAcceptance: LegalAcceptance?
): LegalAcceptance? = when {
    owner == GUEST_ACCOUNT -> null
    loginPending != null -> loginPending
    previousOwner == GUEST_ACCOUNT -> guestAcceptance
    else -> null
}

/** Versions à enregistrer quand l'utilisateur coche « J'accepte » : celles du site, sinon celles de l'app. */
internal fun legalVersionsToAccept(published: PublishedLegalVersion?): Pair<String, String> =
    published?.let { it.terms to it.privacy } ?: (BUNDLED_TERMS_VERSION to BUNDLED_PRIVACY_VERSION)

// --- Stockage local (préférences) -------------------------------------------------------

internal fun LegalAcceptance.toJson(synced: Boolean): String = JSONObject()
    .put("terms_version", terms)
    .put("privacy_version", privacy)
    .put("accepted_at", acceptedAtMillis)
    .put("app_version", appVersion)
    .put("synced", synced)
    .toString()

internal data class StoredLegalAcceptance(val acceptance: LegalAcceptance, val synced: Boolean)

internal fun parseStoredLegalAcceptance(raw: String?): StoredLegalAcceptance? = runCatchingCancellable {
    val json = JSONObject(raw ?: return null)
    val terms = json.getString("terms_version")
    val privacy = json.getString("privacy_version")
    if (!isValidLegalVersion(terms) || !isValidLegalVersion(privacy)) return null
    StoredLegalAcceptance(
        LegalAcceptance(terms, privacy, json.optLong("accepted_at", 0L), json.optString("app_version", "")),
        json.optBoolean("synced", false)
    )
}.getOrNull()

// --- Champ Firestore `users/{uid}.legal_acceptance` ----------------------------------------

internal const val LEGAL_ACCEPTANCE_FIELD = "legal_acceptance"

/**
 * Champs envoyés au cloud, hors `accepted_at` (horodatage serveur ajouté par l'appelant,
 * imposé par les règles Firestore). `client_accepted_at` garde l'heure réelle du clic,
 * utile quand l'acceptation a été faite hors ligne ou en mode invité.
 */
internal fun LegalAcceptance.cloudFields(): Map<String, Any> = mapOf(
    "terms_version" to terms,
    "privacy_version" to privacy,
    "app_version" to appVersion.take(32),
    "client_accepted_at" to acceptedAtMillis
)

/** Lit `legal_acceptance` depuis le document `users/{uid}` ; [acceptedAtMillis] = horodatage serveur converti. */
internal fun parseCloudLegalAcceptance(value: Any?, serverAcceptedAtMillis: Long?): LegalAcceptance? {
    val map = value as? Map<*, *> ?: return null
    val terms = map["terms_version"] as? String
    val privacy = map["privacy_version"] as? String
    if (!isValidLegalVersion(terms) || !isValidLegalVersion(privacy)) return null
    val clientAt = (map["client_accepted_at"] as? Number)?.toLong()
    return LegalAcceptance(terms!!, privacy!!, serverAcceptedAtMillis ?: clientAt ?: 0L, map["app_version"] as? String ?: "")
}
