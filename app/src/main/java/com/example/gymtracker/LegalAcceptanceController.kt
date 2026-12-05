package com.example.gymtracker

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.edit
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

private const val LEGAL_PREFS = "legal_acceptance"
private const val KEY_PUBLISHED = "published_json"
private const val KEY_LAST_REFRESH = "last_refresh_at"
private const val KEY_LAST_OWNER = "last_refresh_owner"
private const val KEY_LOGIN_PENDING = "login_pending"
private const val KEY_DISMISSED_NOTICE = "dismissed_notice"
private const val MAX_LEGAL_FILE_BYTES = 64 * 1024

private fun acceptanceKey(owner: String) = "accepted:$owner"

/** Efface l'acceptation mise en cache pour un compte supprimé (le document Firestore part avec le compte). */
internal fun forgetLegalAcceptance(context: Context, uid: String) {
    context.getSharedPreferences(LEGAL_PREFS, Context.MODE_PRIVATE).edit { remove(acceptanceKey(uid)) }
}

/**
 * Mémorise la version des conditions acceptée et décide s'il faut redemander l'accord (issue #40).
 *
 * - Invité : l'acceptation reste dans les préférences locales (`accepted:guest`).
 * - Compte Google : la valeur du cloud (`users/{uid}.legal_acceptance`) fait foi ; elle est
 *   copiée localement pour fonctionner hors ligne. Une acceptation faite hors ligne, ou cochée
 *   sur l'écran de connexion avant de connaître le compte, est envoyée dès que possible.
 * - Le site n'est lu qu'une fois par jour ; hors ligne ou fichier illisible : rien ne bloque.
 */
internal class LegalAcceptanceController(
    private val context: Context,
    private val firestore: () -> FirebaseFirestore,
    private val websiteUrl: String = TRACK_WEBSITE_URL,
    private val today: () -> LocalDate = { LocalDate.now() },
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    private val prefs: SharedPreferences = context.getSharedPreferences(LEGAL_PREFS, Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private var confirmedOnline = false

    private val _status = mutableStateOf<LegalStatus>(LegalStatus.UpToDate)
    val status: State<LegalStatus> = _status

    private val _noticeDismissed = mutableStateOf(prefs.getString(KEY_DISMISSED_NOTICE, null))
    /** Clé du bandeau fermé par l'utilisateur (il ne revient qu'à la publication suivante). */
    val noticeDismissed: State<String?> = _noticeDismissed

    private val cachedPublished: PublishedLegalVersion?
        get() = prefs.getString(KEY_PUBLISHED, null)?.let(::parsePublishedLegalVersion)

    private fun stored(owner: String): StoredLegalAcceptance? = parseStoredLegalAcceptance(prefs.getString(acceptanceKey(owner), null))

    private fun store(owner: String, acceptance: LegalAcceptance, synced: Boolean) {
        prefs.edit { putString(acceptanceKey(owner), acceptance.toJson(synced)) }
    }

    private fun newAcceptance(): LegalAcceptance {
        val (terms, privacy) = legalVersionsToAccept(cachedPublished)
        return LegalAcceptance(terms, privacy, now(), context.installedAppVersionCompat())
    }

    /**
     * Case « J'accepte » de l'écran de connexion. En invité, l'acceptation est enregistrée tout de
     * suite ; pour Google, elle attend de connaître le compte (fusionnée au prochain [refresh]).
     */
    fun recordLoginAcceptance(guest: Boolean) {
        val acceptance = newAcceptance()
        if (guest) {
            store(GUEST_ACCOUNT, newestLegalAcceptance(stored(GUEST_ACCOUNT)?.acceptance, acceptance)!!, synced = true)
        } else {
            prefs.edit { putString(KEY_LOGIN_PENDING, acceptance.toJson(synced = false)) }
        }
    }

    /** Acceptation depuis le bandeau ou l'écran bloquant. */
    suspend fun accept(owner: String) = mutex.withLock {
        val acceptance = newAcceptance()
        val isGuest = owner == GUEST_ACCOUNT
        store(owner, acceptance, synced = isGuest)
        _status.value = LegalStatus.UpToDate
        if (!isGuest) upload(owner, acceptance)
        recompute(owner)
    }

    fun dismissNotice(notice: LegalStatus.Notice) {
        val key = noticeKey(notice)
        prefs.edit { putString(KEY_DISMISSED_NOTICE, key) }
        _noticeDismissed.value = key
    }

    /** Fermé avant l'entrée en vigueur, le bandeau réapparaît une fois les conditions en vigueur. */
    fun noticeKey(notice: LegalStatus.Notice): String =
        "${notice.published.requiredVersions()}@${notice.published.effectiveAt}:${notice.inForce}"

    /**
     * À appeler au démarrage, au changement de compte et au retour au premier plan. Le site et le
     * cloud ne sont relus qu'une fois par jour par compte ; entre-temps, seule la date est réévaluée
     * (passage de `effectiveAt`).
     */
    suspend fun refresh(owner: String, force: Boolean = false) = mutex.withLock {
        try {
            val ownerChanged = prefs.getString(KEY_LAST_OWNER, null) != owner
            mergeLoginAcceptance(owner)
            if (shouldRefreshLegalVersion(prefs.getLong(KEY_LAST_REFRESH, 0L), now(), force || ownerChanged)) {
                confirmedOnline = fetchPublished()
                if (owner != GUEST_ACCOUNT) syncWithCloud(owner)
                prefs.edit { putLong(KEY_LAST_REFRESH, now()); putString(KEY_LAST_OWNER, owner) }
            } else if (owner != GUEST_ACCOUNT && stored(owner)?.synced == false) {
                syncWithCloud(owner)
            }
            recompute(owner)
            // Avant de bloquer sur une lecture ancienne, on confirme avec le site : hors ligne,
            // on reste sur le bandeau.
            if (_status.value is LegalStatus.Notice && (_status.value as LegalStatus.Notice).inForce && !confirmedOnline) {
                confirmedOnline = fetchPublished()
                if (confirmedOnline && owner != GUEST_ACCOUNT) syncWithCloud(owner)
                recompute(owner)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("GymTracker", "Vérification des conditions impossible", e)
        }
    }

    private fun recompute(owner: String) {
        _status.value = legalStatus(cachedPublished, stored(owner)?.acceptance, today(), confirmedOnline)
    }

    /**
     * Coche de l'écran de connexion Google, ou acceptation du mode invité quand on se connecte
     * depuis le profil invité : rattachée au premier compte réel ouvert ensuite.
     */
    private fun mergeLoginAcceptance(owner: String) {
        val pending = acceptanceToAttach(
            owner = owner,
            loginPending = parseStoredLegalAcceptance(prefs.getString(KEY_LOGIN_PENDING, null))?.acceptance,
            previousOwner = prefs.getString(KEY_LAST_OWNER, null),
            guestAcceptance = stored(GUEST_ACCOUNT)?.acceptance
        ) ?: return
        val current = stored(owner)
        if (isNewerLegalAcceptance(pending, current?.acceptance) || current == null) store(owner, pending, synced = false)
        prefs.edit { remove(KEY_LOGIN_PENDING) }
    }

    /** Lit le fichier du site ; garde la dernière version connue si la lecture échoue. */
    private suspend fun fetchPublished(): Boolean = withContext(Dispatchers.IO) {
        if (!websiteUrl.startsWith("https://") || websiteUrl.contains("example.invalid")) return@withContext false
        val raw = runCatchingCancellable {
            val connection = URL(websiteUrl + LEGAL_VERSION_FILE).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.useCaches = false
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("Cache-Control", "no-cache")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatchingCancellable null
                connection.inputStream.use { input ->
                    val bytes = input.readNBytesCompat(MAX_LEGAL_FILE_BYTES + 1)
                    if (bytes.size > MAX_LEGAL_FILE_BYTES) null else String(bytes, Charsets.UTF_8)
                }
            } finally {
                connection.disconnect()
            }
        }.getOrNull() ?: return@withContext false
        if (parsePublishedLegalVersion(raw) == null) return@withContext false
        prefs.edit { putString(KEY_PUBLISHED, raw) }
        true
    }

    /** La valeur du cloud fait foi ; une acceptation locale plus récente non envoyée y est publiée. */
    private suspend fun syncWithCloud(uid: String) {
        val local = stored(uid)
        val document = withTimeoutOrNull(10_000L) {
            firestore().collection("users").document(uid).get().await()
        } ?: return
        val cloud = parseCloudLegalAcceptance(
            document.get(LEGAL_ACCEPTANCE_FIELD),
            document.getTimestamp("$LEGAL_ACCEPTANCE_FIELD.accepted_at")?.toDate()?.time
        )
        when {
            local != null && !local.synced && isNewerLegalAcceptance(local.acceptance, cloud) -> upload(uid, local.acceptance)
            cloud != null -> store(uid, cloud, synced = true)
            // Absente du serveur (données du compte effacées) : la copie locale ne vaut plus.
            // Une lecture servie par le cache hors ligne ne prouve rien : on la garde.
            local != null && !document.metadata.isFromCache -> prefs.edit { remove(acceptanceKey(uid)) }
        }
    }

    private suspend fun upload(uid: String, acceptance: LegalAcceptance) {
        val fields = acceptance.cloudFields() + ("accepted_at" to FieldValue.serverTimestamp())
        val sent = try {
            withTimeoutOrNull(15_000L) {
                firestore().collection("users").document(uid)
                    .set(mapOf(LEGAL_ACCEPTANCE_FIELD to fields), SetOptions.merge()).await()
                true
            } ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("GymTracker", "Envoi de l'acceptation des conditions impossible", e)
            false
        }
        // Non envoyée : elle reste « à envoyer » et sera retentée au prochain démarrage.
        if (sent && stored(uid)?.acceptance == acceptance) store(uid, acceptance, synced = true)
    }
}

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (out.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}
