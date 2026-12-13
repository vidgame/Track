package com.example.gymtracker

import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.firebase.Firebase
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.firestore
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.functions.functions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

// Fonction Amis : voir functions/social.js pour le modèle et les garanties côté serveur.
// L'application lit son profil social et les records de ses amis dans Firestore, et passe
// par les Cloud Functions pour toute écriture. Aucun texte libre n'est échangé.

internal const val SOCIAL_MAX_FRIENDS = 50
private const val SOCIAL_MAX_RECORDS = 300
private const val SOCIAL_NAME_LENGTH = 40
private const val FUNCTIONS_REGION = "europe-west1"

internal data class SocialPerson(val uid: String, val pseudo: String, val since: Long)

internal data class SocialProfile(
    val code: String,
    val pseudo: String,
    val sharing: Boolean,
    val friends: List<SocialPerson>,
    val incoming: List<SocialPerson>,
    val outgoing: List<SocialPerson>,
)

internal data class FriendRecord(
    val name: String,
    val category: String,
    val bodyweight: Boolean,
    val weight: Float,
    val reps: Int,
    val date: Long,
) {
    /** Exercice et série reconstitués pour réutiliser les cartes de « Mes records ». */
    fun asExercise() = Exercise(id = 0, name = name, category = category, isBodyweight = bodyweight)
    fun asRecord() = Record(id = 0, exerciseId = 0, date = date, weight = weight, reps = reps)
}

internal data class FriendShare(val pseudo: String, val updatedAt: Long, val records: List<FriendRecord>)

/** Raisons de signalement : une liste fermée, jamais de texte libre. */
internal enum class ReportReason(val key: String, val label: String) {
    Insult("insult", trKey("Insultes")),
    Threat("threat", trKey("Menaces")),
    Name("inappropriate_name", trKey("Nom ou pseudo inapproprié")),
    Spam("spam", trKey("Spam ou faux compte")),
    Other("other", trKey("Autre raison")),
}

internal fun formatFriendCode(code: String): String =
    if (code.length == 8) "TRK-${code.take(4)}-${code.drop(4)}" else code

/** Saisie d'un code ami : majuscules, lettres, chiffres et tirets seulement. */
internal fun cleanFriendCodeInput(input: String): String =
    input.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it == '-' }.take(13)

private fun persons(value: Any?): List<SocialPerson> =
    (value as? Map<*, *>).orEmpty().mapNotNull { (key, entry) ->
        val uid = key as? String ?: return@mapNotNull null
        val data = entry as? Map<*, *>
        SocialPerson(uid, data?.get("pseudo") as? String ?: "",
            ((data?.get("since") ?: data?.get("at")) as? Number)?.toLong() ?: 0L)
    }.sortedBy { it.pseudo.lowercase() }

internal fun parseSocialProfile(data: Map<String, Any?>): SocialProfile = SocialProfile(
    code = data["code"] as? String ?: "",
    pseudo = data["pseudo"] as? String ?: "",
    sharing = data["sharing"] == true,
    friends = persons(data["friends"]),
    incoming = persons(data["incoming"]),
    outgoing = persons(data["outgoing"]),
)

internal fun parseFriendShare(data: Map<String, Any?>): FriendShare = FriendShare(
    pseudo = data["pseudo"] as? String ?: "",
    updatedAt = (data["updatedAt"] as? Number)?.toLong() ?: 0L,
    records = (data["records"] as? List<*>).orEmpty().mapNotNull { raw ->
        val r = raw as? Map<*, *> ?: return@mapNotNull null
        val weight = (r["w"] as? Number)?.toFloat() ?: return@mapNotNull null
        val reps = (r["r"] as? Number)?.toInt() ?: return@mapNotNull null
        FriendRecord(
            name = r["n"] as? String ?: return@mapNotNull null,
            category = r["c"] as? String ?: "",
            bodyweight = r["b"] == true,
            weight = weight,
            reps = reps,
            date = (r["d"] as? Number)?.toLong() ?: 0L,
        )
    },
)

/**
 * Ce qui est publié pour les amis : le meilleur record de chaque exercice, réduit au nom,
 * à la catégorie, à la charge, aux répétitions et à la date. Ni note, ni média, ni poids
 * de corps (la charge d'un exercice au poids du corps est le lest seul).
 */
internal fun friendSharePayload(exerciseRecords: List<Triple<Exercise, Record?, Int>>): List<Map<String, Any>> =
    exerciseRecords.mapNotNull { (exercise, record, _) ->
        if (record == null || record.reps < 1 || !record.weight.isFinite()) null else exercise to record
    }
        .sortedByDescending { (exercise, record) -> calculatePerformance(exercise, record) }
        .take(SOCIAL_MAX_RECORDS)
        .map { (exercise, record) ->
            mapOf(
                "n" to exercise.name.trim().take(SOCIAL_NAME_LENGTH),
                "c" to exercise.category,
                "b" to exercise.isBodyweight,
                "w" to record.weight.toDouble(),
                "r" to record.reps,
                "d" to record.date,
            )
        }

/** Classement des records d'un ami, comme dans « Mes records » (sans poids de corps). */
internal fun groupFriendRecords(records: List<FriendRecord>): List<Pair<String, List<FriendRecord>>> =
    records.groupBy { it.category }.entries
        .sortedBy { entry -> CATEGORIES.indexOfFirst { it.name == entry.key }.let { if (it == -1) Int.MAX_VALUE else it } }
        .map { (category, list) -> category to list.sortedByDescending { calculatePerformance(it.asExercise(), it.asRecord()) } }

/** Message d'erreur pour une raison renvoyée par les fonctions (details.reason). */
internal fun socialErrorMessage(reason: String?): String = when (reason) {
    "invalid-code" -> tr("Code ami introuvable. Vérifie-le et réessaie.")
    "self" -> tr("C'est ton propre code ami.")
    "already-friends" -> tr("Vous êtes déjà amis.")
    "rate-limited" -> tr("Trop d'essais. Réessaie plus tard.")
    "friends-full" -> tr("Tu as atteint la limite de %s amis.", SOCIAL_MAX_FRIENDS)
    "target-full" -> tr("La liste d'amis de cette personne est pleine.")
    "outgoing-full" -> tr("Trop de demandes en attente. Annule-en une d'abord.")
    "no-request" -> tr("Cette demande n'existe plus.")
    "no-profile" -> tr("Active d'abord la fonction Amis.")
    "no-relation" -> tr("Ce profil n'est plus dans ta liste.")
    "signed-out" -> tr("Connecte-toi avec ton compte Google.")
    else -> tr("Action impossible pour le moment. Vérifie ta connexion et réessaie.")
}

private fun reasonOf(error: Throwable): String? = when (error) {
    is FirebaseFunctionsException -> ((error.details as? Map<*, *>)?.get("reason") as? String)
        ?: error.message?.takeIf { it.matches(Regex("[a-z-]+")) }
    else -> null
}

/**
 * État de la fonction Amis pour le compte connecté. Branché par l'interface sur le compte
 * actif ([attach]) ; republie automatiquement les records quand le partage est actif.
 */
@OptIn(FlowPreview::class)
internal class FriendsController(
    private val scope: CoroutineScope,
    private val exerciseRecords: StateFlow<List<Triple<Exercise, Record?, Int>>>,
    private val prefs: SharedPreferences,
) {
    private val functions by lazy { Firebase.functions(FUNCTIONS_REGION) }
    private val firestore by lazy { Firebase.firestore }

    private val _uid = MutableStateFlow<String?>(null)
    val uid: StateFlow<String?> = _uid.asStateFlow()
    private val _profile = MutableStateFlow<SocialProfile?>(null)
    val profile: StateFlow<SocialProfile?> = _profile.asStateFlow()
    private val _loaded = MutableStateFlow(true)
    /** Faux tant que le premier état du profil n'est pas arrivé. */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var listener: ListenerRegistration? = null
    private var publishJob: Job? = null

    fun consumeMessage() { _message.value = null }

    /** uid du compte Google connecté, ou null en mode invité. */
    fun attach(uid: String?) {
        if (uid == _uid.value) return
        listener?.remove()
        listener = null
        publishJob?.cancel()
        _uid.value = uid
        _profile.value = null
        _loaded.value = uid == null
        if (uid == null) return
        listener = firestore.document("social/$uid").addSnapshotListener { snapshot, error ->
            if (_uid.value != uid) return@addSnapshotListener
            if (error == null) _profile.value = snapshot?.data?.let(::parseSocialProfile)
            _loaded.value = true
        }
        publishJob = scope.launch {
            combine(exerciseRecords, _profile) { records, profile -> if (profile?.sharing == true) friendSharePayload(records) else null }
                .distinctUntilChanged()
                .debounce(5_000)
                .collect { payload ->
                    if (payload != null && _uid.value == uid && fingerprint(payload) != prefs.getString(publishedKey(uid), null)) {
                        runCatching { publish(uid, true, payload) }
                    }
                }
        }
        scope.launch { syncPseudo(uid) }
    }

    private fun publishedKey(uid: String) = "social_published_$uid"
    private fun pseudoKey(uid: String) = "social_pseudo_$uid"
    private fun fingerprint(payload: List<Map<String, Any>>) = payload.toString().hashCode().toString()
    private fun localPseudo() = prefs.getString("local_pseudo", "")?.trim().orEmpty()

    private suspend fun call(name: String, data: Map<String, Any?> = emptyMap()): Map<*, *> =
        functions.getHttpsCallable(name).call(data).await().getData() as? Map<*, *> ?: emptyMap<String, Any>()

    private suspend fun publish(uid: String, enabled: Boolean, payload: List<Map<String, Any>>) {
        call("socialPublish", mapOf("enabled" to enabled, "records" to payload))
        prefs.edit { if (enabled) putString(publishedKey(uid), fingerprint(payload)) else remove(publishedKey(uid)) }
    }

    /** Le pseudo du profil suit celui de l'application (modéré par le serveur). */
    private suspend fun syncPseudo(uid: String) {
        val pseudo = localPseudo()
        if (prefs.getString(pseudoKey(uid), null) == pseudo) return
        // Sans profil social, rien à mettre à jour : socialSetup le créerait.
        val exists = runCatching { firestore.document("social/$uid").get().await().exists() }.getOrDefault(false)
        if (!exists || _uid.value != uid) return
        runCatching { call("socialSetup", mapOf("pseudo" to pseudo)) }
            .onSuccess { prefs.edit { putString(pseudoKey(uid), pseudo) } }
    }

    private fun action(success: ((Map<*, *>) -> String?)? = null, block: suspend (String) -> Map<*, *>) {
        val uid = _uid.value ?: run { _message.value = socialErrorMessage("signed-out"); return }
        if (_busy.value) return
        _busy.value = true
        scope.launch {
            try {
                val result = block(uid)
                success?.invoke(result)?.let { _message.value = it }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = socialErrorMessage(reasonOf(e))
            } finally {
                _busy.value = false
            }
        }
    }

    fun enable() = action({ tr("Fonction Amis activée. Partage ton code à tes amis.") }) { uid ->
        val pseudo = localPseudo()
        call("socialSetup", mapOf("pseudo" to pseudo)).also { prefs.edit { putString(pseudoKey(uid), pseudo) } }
    }

    /** Désactive tout : profil, code, amis, demandes et records publiés sont effacés. */
    fun disable() = action({ tr("Fonction Amis désactivée. Tes données sociales sont effacées.") }) { uid ->
        call("socialLeave").also { prefs.edit { remove(publishedKey(uid)); remove(pseudoKey(uid)) } }
    }

    fun setSharing(enabled: Boolean) = action({
        if (enabled) tr("Tes records sont visibles par tes amis.") else tr("Tes records ne sont plus partagés.")
    }) { uid ->
        publish(uid, enabled, if (enabled) friendSharePayload(exerciseRecords.value) else emptyList())
        emptyMap<String, Any>()
    }

    fun regenerateCode() = action({ tr("Nouveau code créé. L'ancien ne fonctionne plus.") }) { call("socialRegenerateCode") }

    fun sendRequest(code: String) = action({ result ->
        if (result["status"] == "friends") tr("Vous êtes maintenant amis !") else tr("Demande envoyée.")
    }) { call("socialSendRequest", mapOf("code" to code)) }

    fun respond(person: SocialPerson, accept: Boolean) = action({
        if (accept) tr("%s fait maintenant partie de tes amis.", person.pseudo) else null
    }) { call("socialRespond", mapOf("uid" to person.uid, "accept" to accept)) }

    /** Retire un ami, annule une demande envoyée ou refuse une demande reçue. */
    fun remove(person: SocialPerson) = action { call("socialRemove", mapOf("uid" to person.uid)) }

    fun report(person: SocialPerson, reason: ReportReason, block: Boolean) = action({
        if (block) tr("Signalement envoyé. Ce profil est bloqué et retiré.") else tr("Signalement envoyé. Merci.")
    }) { call("socialReport", mapOf("uid" to person.uid, "reason" to reason.key, "block" to block)) }

    /** Records partagés par un ami ; null s'il ne partage pas (ou plus) avec nous. */
    suspend fun loadShare(friendUid: String): Result<FriendShare?> = runCatching {
        try {
            firestore.document("pr_shares/$friendUid").get().await().data?.let(::parseFriendShare)
        } catch (e: FirebaseFirestoreException) {
            // Les règles refusent la lecture d'un partage absent ou dont on n'est pas lecteur.
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) null else throw e
        }
    }

    /**
     * Avant la suppression du compte : efface toute trace sociale. Lève une exception si le
     * compte a un profil social et que l'effacement échoue (la suppression est alors annulée).
     */
    suspend fun leaveBeforeAccountDeletion(uid: String) {
        val exists = firestore.document("social/$uid").get().await().exists()
        if (exists) functions.getHttpsCallable("socialLeave").call(emptyMap<String, Any>()).await()
        prefs.edit { remove(publishedKey(uid)); remove(pseudoKey(uid)) }
        if (_uid.value == uid) attach(null)
    }
}
