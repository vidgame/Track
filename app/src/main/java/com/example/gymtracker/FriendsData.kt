package com.example.gymtracker

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

// Fonction Amis, sans serveur : l'application écrit directement dans Firestore et les règles
// (firestore.rules, section « Fonction Amis ») vérifient chaque lot d'écritures :
//
//   social/{uid}                       code ami actif et pseudo (propriétaire seul)
//   social/{uid}/friends/{ami}         amis ; créés seulement en acceptant une demande
//   social/{uid}/blocked/{compte}      comptes bloqués
//   friend_codes/{code}                code ami → uid (lu un par un, jamais parcouru)
//   friend_requests/{de}_{à}           demandes ; exigent le code ami du destinataire
//   pr_shares/{uid}                    records partagés, lisibles par les seuls amis
//   social_reports/{de}_{signalé}      signalements, lus par les administrateurs
//   social_bans/{uid}                  exclusions décidées par un administrateur (AdminModeration.kt)
//
// Aucun texte libre n'est échangé : un pseudo et des noms d'exercices, nettoyés et censurés
// avant l'envoi puis de nouveau à l'affichage (SocialModeration.kt).

internal const val SOCIAL_MAX_FRIENDS = 50
internal const val SOCIAL_PSEUDO_LENGTH = 24
internal const val SOCIAL_NAME_LENGTH = 40
private const val SOCIAL_MAX_RECORDS = 300
private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
private const val CODE_LENGTH = 10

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

/** Erreur métier, traduite par [socialErrorMessage]. */
internal class SocialException(val reason: String) : Exception(reason)

private val random = SecureRandom()

internal fun newFriendCode(): String = buildString { repeat(CODE_LENGTH) { append(CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)]) } }

internal fun formatFriendCode(code: String): String =
    if (code.length == CODE_LENGTH) "TRK-${code.take(5)}-${code.drop(5)}" else code

/** Saisie d'un code ami : majuscules, lettres, chiffres et tirets seulement. */
internal fun cleanFriendCodeInput(input: String): String =
    input.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it == '-' }.take(CODE_LENGTH + 5)

/** « trk-7qf4m-2xa9b » → « 7QF4M2XA9B » ; null si ce n'est pas un code valide. */
internal fun parseFriendCode(input: String): String? {
    var code = input.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
    if (code.length == CODE_LENGTH + 3 && code.startsWith("TRK")) code = code.drop(3)
    return code.takeIf { it.length == CODE_LENGTH && it.all { c -> c in CODE_ALPHABET } }
}

internal fun millis(value: Any?): Long = when (value) {
    is com.google.firebase.Timestamp -> value.toDate().time
    is Number -> value.toLong()
    else -> 0L
}

// Records partagés : une seule chaîne, un record par entrée « nom|catégorie|0/1|charge|reps|date; ».
// Une liste ne peut pas être vérifiée élément par élément par les règles Firestore ; cette chaîne
// l'est en entier par une expression régulière (validRecords dans firestore.rules), qui borne
// chaque nom et n'admet aucun autre texte. Les noms nettoyés ne contiennent ni « | » ni « ; ».
private const val FIELD_SEPARATOR = '|'
private const val RECORD_END = ';'
private const val MAX_SHARED_WEIGHT = 99_999.99
private const val MAX_SHARED_REPS = 9_999

/** Charge écrite avec deux décimales au plus (« 102.5 », « -10 ») ; null si hors bornes. */
internal fun formatSharedWeight(weight: Float): String? {
    if (!weight.isFinite() || kotlin.math.abs(weight.toDouble()) > MAX_SHARED_WEIGHT) return null
    return java.math.BigDecimal(weight.toString()).setScale(2, java.math.RoundingMode.HALF_UP)
        .stripTrailingZeros().toPlainString().removePrefix("-").let { if (weight < 0 && it != "0") "-$it" else it }
}

internal fun encodeFriendRecords(records: List<FriendRecord>): String = buildString {
    records.take(SOCIAL_MAX_RECORDS).forEach { r ->
        val weight = formatSharedWeight(r.weight) ?: return@forEach
        if (r.name.isBlank() || r.reps !in 1..MAX_SHARED_REPS || r.date < 0) return@forEach
        if (r.name.any { it == FIELD_SEPARATOR || it == RECORD_END }) return@forEach
        listOf(r.name.take(SOCIAL_NAME_LENGTH), r.category, if (r.bodyweight) "1" else "0", weight, r.reps, r.date)
            .joinTo(this, FIELD_SEPARATOR.toString())
        append(RECORD_END)
    }
}

internal fun decodeFriendRecords(value: Any?): List<FriendRecord> =
    (value as? String).orEmpty().split(RECORD_END).asSequence().filter { it.isNotEmpty() }.take(SOCIAL_MAX_RECORDS)
        .mapNotNull { entry ->
            val f = entry.split(FIELD_SEPARATOR)
            if (f.size != 6 || f[0].isBlank()) return@mapNotNull null
            FriendRecord(
                name = f[0],
                category = f[1],
                bodyweight = f[2] == "1",
                weight = f[3].toFloatOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null,
                reps = f[4].toIntOrNull()?.takeIf { it in 1..MAX_SHARED_REPS } ?: return@mapNotNull null,
                date = f[5].toLongOrNull() ?: 0L,
            )
        }.toList()

internal fun parseFriendShare(data: Map<String, Any?>): FriendShare = FriendShare(
    pseudo = data["pseudo"] as? String ?: "",
    updatedAt = millis(data["updatedAt"]),
    records = decodeFriendRecords(data["records"]),
)

/** Noms d'exercices joints dans un signalement : « nom;nom; » (validReport dans firestore.rules). */
internal fun encodeReportNames(names: List<String>): String =
    names.asSequence().map { it.take(SOCIAL_NAME_LENGTH) }
        .filter { it.isNotBlank() && RECORD_END !in it }
        .take(SOCIAL_MAX_RECORDS).joinToString("") { "$it$RECORD_END" }

internal fun decodeReportNames(value: Any?): List<String> =
    (value as? String).orEmpty().split(RECORD_END).filter { it.isNotBlank() }.take(SOCIAL_MAX_RECORDS)

/**
 * Ce qui est publié pour les amis : le meilleur record de chaque exercice, réduit au nom,
 * à la catégorie, à la charge, aux répétitions et à la date. Ni note, ni média, ni poids
 * de corps (la charge d'un exercice au poids du corps est le lest seul). [clean] nettoie
 * et censure chaque nom (SocialModeration) ; les noms vides après nettoyage sont omis.
 */
internal fun friendSharePayload(
    exerciseRecords: List<Triple<Exercise, Record?, Int>>,
    clean: (String) -> String = { it.trim().take(SOCIAL_NAME_LENGTH) },
): List<FriendRecord> =
    exerciseRecords.mapNotNull { (exercise, record, _) ->
        if (record == null || record.reps !in 1..MAX_SHARED_REPS || formatSharedWeight(record.weight) == null) null
        else exercise to record
    }
        .sortedByDescending { (exercise, record) -> calculatePerformance(exercise, record) }
        .take(SOCIAL_MAX_RECORDS)
        .mapNotNull { (exercise, record) ->
            val name = clean(exercise.name).ifBlank { return@mapNotNull null }
            FriendRecord(
                name = name,
                // Catégories de l'application seulement ; les autres s'affichent dans « Autres ».
                category = exercise.category.takeIf { category -> CATEGORIES.any { it.name == category } }.orEmpty(),
                bodyweight = exercise.isBodyweight,
                weight = record.weight,
                reps = record.reps,
                date = record.date.coerceAtLeast(0L),
            )
        }

/** Classement des records d'un ami, comme dans « Mes records » (sans poids de corps). */
internal fun groupFriendRecords(records: List<FriendRecord>): List<Pair<String, List<FriendRecord>>> =
    records.groupBy { it.category }.entries
        .sortedBy { entry -> CATEGORIES.indexOfFirst { it.name == entry.key }.let { if (it == -1) Int.MAX_VALUE else it } }
        .map { (category, list) -> category to list.sortedByDescending { calculatePerformance(it.asExercise(), it.asRecord()) } }

internal fun socialErrorMessage(reason: String?): String = when (reason) {
    "invalid-code" -> tr("Code ami introuvable. Vérifie-le et réessaie.")
    "self" -> tr("C'est ton propre code ami.")
    "already-friends" -> tr("Vous êtes déjà amis.")
    "friends-full" -> tr("Tu as atteint la limite de %s amis.", SOCIAL_MAX_FRIENDS)
    "refused" -> tr("Impossible d'envoyer une demande à ce compte.")
    "no-profile" -> tr("Active d'abord la fonction Amis.")
    "signed-out" -> tr("Connecte-toi avec ton compte Google.")
    else -> tr("Action impossible pour le moment. Vérifie ta connexion et réessaie.")
}

private class ProfileParts(
    val code: String? = null,
    val pseudo: String = "",
    val exists: Boolean = false,
    val sharing: Boolean = false,
    val friends: List<SocialPerson> = emptyList(),
    val incoming: List<SocialPerson> = emptyList(),
    val outgoing: List<SocialPerson> = emptyList(),
)

/**
 * État de la fonction Amis pour le compte connecté. Branché par l'interface sur le compte
 * actif ([attach]) ; republie automatiquement les records quand le partage est actif.
 */
@OptIn(FlowPreview::class)
internal class FriendsController(
    private val scope: CoroutineScope,
    private val exerciseRecords: StateFlow<List<Triple<Exercise, Record?, Int>>>,
    private val prefs: SharedPreferences,
    private val context: Context?,
) {
    private val db: FirebaseFirestore by lazy { Firebase.firestore }

    private val _uid = MutableStateFlow<String?>(null)
    val uid: StateFlow<String?> = _uid.asStateFlow()
    private val _profile = MutableStateFlow<SocialProfile?>(null)
    val profile: StateFlow<SocialProfile?> = _profile.asStateFlow()
    private val _loaded = MutableStateFlow(true)
    /** Faux tant que le premier état du profil n'est pas arrivé. */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()
    private val _banned = MutableStateFlow(false)
    /** Vrai si un administrateur a exclu ce compte de la fonction Amis. */
    val banned: StateFlow<Boolean> = _banned.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var parts = ProfileParts()
    private val listeners = mutableListOf<ListenerRegistration>()
    private var publishJob: Job? = null
    private var pseudoJob: Job? = null

    // Pseudo de l'application (Profil) : son changement relance la synchronisation du pseudo.
    // Les SharedPreferences ne gardent qu'une référence faible au listener : on le garde ici.
    private val localPseudo = MutableStateFlow(prefs.getString("local_pseudo", "").orEmpty())
    private val pseudoListener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
        if (key == "local_pseudo") localPseudo.value = p.getString("local_pseudo", "").orEmpty()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(pseudoListener)
    }

    fun consumeMessage() { _message.value = null }

    private fun profileRef(uid: String) = db.document("social/$uid")
    private fun friendRef(owner: String, friend: String) = db.document("social/$owner/friends/$friend")
    private fun requestRef(from: String, to: String) = db.document("friend_requests/${from}_$to")
    private fun shareRef(uid: String) = db.document("pr_shares/$uid")

    private fun cleanName(text: String, max: Int): String =
        context?.let { SocialModeration.cleanName(it, text, max) } ?: ""

    private fun myPseudo(): String =
        cleanName(prefs.getString("local_pseudo", "").orEmpty(), SOCIAL_PSEUDO_LENGTH)
            .ifBlank { cleanName(tr("Athlète"), SOCIAL_PSEUDO_LENGTH) }.ifBlank { "Athlete" }

    private fun payload(): String = encodeFriendRecords(friendSharePayload(exerciseRecords.value) { cleanName(it, SOCIAL_NAME_LENGTH) })

    /** uid du compte Google connecté, ou null en mode invité. */
    fun attach(uid: String?) {
        if (uid == _uid.value) return
        listeners.forEach { it.remove() }
        listeners.clear()
        publishJob?.cancel()
        pseudoJob?.cancel()
        _uid.value = uid
        parts = ProfileParts()
        _profile.value = null
        _banned.value = false
        _loaded.value = uid == null
        if (uid == null) return

        fun update(change: (ProfileParts) -> ProfileParts) {
            if (_uid.value != uid) return
            parts = change(parts)
            val p = parts
            _profile.value = if (!p.exists || p.code == null) null else SocialProfile(
                p.code, p.pseudo, p.sharing, p.friends, p.incoming, p.outgoing)
        }
        fun people(query: Query, person: (com.google.firebase.firestore.DocumentSnapshot) -> SocialPerson?, set: (ProfileParts, List<SocialPerson>) -> ProfileParts) {
            listeners += query.addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                update { set(it, snapshot.documents.mapNotNull(person).sortedBy { p -> p.pseudo.lowercase() }) }
            }
        }

        listeners += profileRef(uid).addSnapshotListener { snapshot, error ->
            if (error == null && snapshot != null) update {
                ProfileParts(snapshot.getString("code"), snapshot.getString("pseudo").orEmpty(), snapshot.exists(),
                    it.sharing, it.friends, it.incoming, it.outgoing)
            }
            if (_uid.value == uid) _loaded.value = true
        }
        listeners += db.document("social_bans/$uid").addSnapshotListener { snapshot, error ->
            if (error == null && snapshot != null && _uid.value == uid) _banned.value = snapshot.exists()
        }
        listeners += shareRef(uid).addSnapshotListener { snapshot, error ->
            if (error == null && snapshot != null) update {
                ProfileParts(it.code, it.pseudo, it.exists, snapshot.exists(), it.friends, it.incoming, it.outgoing)
            }
        }
        people(db.collection("social/$uid/friends"), { d ->
            SocialPerson(d.id, d.getString("pseudo").orEmpty(), millis(d.get("since")))
        }) { p, list -> ProfileParts(p.code, p.pseudo, p.exists, p.sharing, list, p.incoming, p.outgoing) }
        people(db.collection("friend_requests").whereEqualTo("to", uid), { d ->
            d.getString("from")?.let { SocialPerson(it, d.getString("pseudo").orEmpty(), millis(d.get("at"))) }
        }) { p, list -> ProfileParts(p.code, p.pseudo, p.exists, p.sharing, p.friends, list, p.outgoing) }
        people(db.collection("friend_requests").whereEqualTo("from", uid), { d ->
            // Le pseudo du destinataire n'est pas lisible avant qu'il accepte : on montre son code.
            d.getString("to")?.let { SocialPerson(it, formatFriendCode(d.getString("code").orEmpty()), millis(d.get("at"))) }
        }) { p, list -> ProfileParts(p.code, p.pseudo, p.exists, p.sharing, p.friends, p.incoming, list) }

        publishJob = scope.launch {
            // Nettoyage et censure de tous les noms : hors du fil principal.
            combine(exerciseRecords, _profile) { _, profile -> if (profile?.sharing == true) payload() else null }
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .debounce(5_000)
                .collect { records ->
                    if (records != null && _uid.value == uid && !_banned.value && fingerprint(records) != prefs.getString(publishedKey(uid), null)) {
                        runCatchingCancellable { publish(uid, records) }
                    }
                }
        }
        pseudoJob = scope.launch {
            combine(_profile, localPseudo) { profile, _ -> profile }
                .collect { profile -> if (profile != null && _uid.value == uid) syncPseudo(uid, profile) }
        }
    }

    private fun publishedKey(uid: String) = "social_published_$uid"
    private fun fingerprint(payload: String) = (myPseudo() + "\n" + payload).hashCode().toString()

    private suspend fun publish(uid: String, records: String) {
        shareRef(uid).set(mapOf("pseudo" to myPseudo(), "records" to records, "updatedAt" to FieldValue.serverTimestamp())).await()
        prefs.edit { putString(publishedKey(uid), fingerprint(records)) }
    }

    /** Le pseudo suit celui de l'application : profil, listes de mes amis et records partagés. */
    private var syncingPseudo = false
    private suspend fun syncPseudo(uid: String, profile: SocialProfile) {
        val pseudo = myPseudo()
        if (profile.pseudo == pseudo || syncingPseudo) return
        syncingPseudo = true
        try {
            runCatchingCancellable {
                val batch = db.batch()
                batch.update(profileRef(uid), "pseudo", pseudo)
                if (profile.sharing) batch.update(shareRef(uid), mapOf("pseudo" to pseudo, "updatedAt" to FieldValue.serverTimestamp()))
                batch.commit().await()
            }
            // Une par une : une entrée absente chez un ami ne doit pas bloquer les autres.
            profile.friends.forEach { friend ->
                runCatchingCancellable { friendRef(friend.uid, uid).update("pseudo", pseudo).await() }
            }
        } finally {
            syncingPseudo = false
        }
    }

    private fun action(success: ((Map<String, Any?>) -> String?)? = null, block: suspend (String) -> Map<String, Any?>) {
        val uid = _uid.value ?: run { _message.value = socialErrorMessage("signed-out"); return }
        if (_busy.value) return
        _busy.value = true
        scope.launch {
            try {
                val result = block(uid)
                success?.invoke(result)?.let { _message.value = it }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SocialException) {
                _message.value = socialErrorMessage(e.reason)
            } catch (e: Exception) {
                _message.value = socialErrorMessage(null)
            } finally {
                _busy.value = false
            }
        }
    }

    private suspend fun commit(build: (WriteBatch) -> Unit) {
        val batch = db.batch()
        build(batch)
        batch.commit().await()
    }

    /** Crée le profil et un code ami ; un code déjà pris est refusé par les règles : on en tire un autre. */
    fun enable() = action({ tr("Fonction Amis activée. Partage ton code à tes amis.") }) { uid ->
        // Le profil local peut être vide sans l'être sur le serveur (cache vide hors ligne, erreur
        // de lecture) : on ne crée un code que s'il n'y a vraiment pas de profil, sinon l'ancien
        // code resterait actif.
        val existing = profileRef(uid).get(Source.SERVER).await()
        if (!existing.exists() || existing.getString("code") == null) writeNewCode(uid, oldCode = null)
        emptyMap()
    }

    fun regenerateCode() = action({ tr("Nouveau code créé. L'ancien ne fonctionne plus.") }) { uid ->
        val old = _profile.value?.code ?: throw SocialException("no-profile")
        writeNewCode(uid, old)
        emptyMap()
    }

    private suspend fun writeNewCode(uid: String, oldCode: String?) {
        var lastError: Exception? = null
        repeat(3) {
            val code = newFriendCode()
            try {
                commit { batch ->
                    batch.set(profileRef(uid), mapOf("code" to code, "pseudo" to myPseudo()))
                    batch.set(db.document("friend_codes/$code"), mapOf("uid" to uid))
                    if (oldCode != null) batch.delete(db.document("friend_codes/$oldCode"))
                }
                return
            } catch (e: FirebaseFirestoreException) {
                if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
                lastError = e
            }
        }
        throw lastError ?: SocialException("internal")
    }

    /** Désactive tout : profil, code, amis (des deux côtés), demandes, blocages, records publiés. */
    fun disable() = action({ tr("Fonction Amis désactivée. Tes données sociales sont effacées.") }) { uid ->
        leaveAll(uid)
        emptyMap()
    }

    fun setSharing(enabled: Boolean) = action({
        if (enabled) tr("Tes records sont visibles par tes amis.") else tr("Tes records ne sont plus partagés.")
    }) { uid ->
        if (enabled) publish(uid, payload()) else {
            shareRef(uid).delete().await()
            prefs.edit { remove(publishedKey(uid)) }
        }
        emptyMap()
    }

    fun sendRequest(input: String) = action({ result ->
        if (result["status"] == "friends") tr("Vous êtes maintenant amis !") else tr("Demande envoyée.")
    }) { uid ->
        val profile = _profile.value ?: throw SocialException("no-profile")
        val code = parseFriendCode(input) ?: throw SocialException("invalid-code")
        if (code == profile.code) throw SocialException("self")
        val target = try {
            db.document("friend_codes/$code").get().await().getString("uid")
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) null else throw e
        } ?: throw SocialException("invalid-code")
        if (target == uid) throw SocialException("self")
        if (profile.friends.any { it.uid == target }) throw SocialException("already-friends")
        profile.incoming.firstOrNull { it.uid == target }?.let { request ->
            accept(uid, profile, request)
            return@action mapOf("status" to "friends")
        }
        if (profile.outgoing.any { it.uid == target }) return@action mapOf("status" to "pending")
        if (profile.friends.size >= SOCIAL_MAX_FRIENDS) throw SocialException("friends-full")
        try {
            requestRef(uid, target).set(mapOf("from" to uid, "to" to target, "code" to code, "pseudo" to myPseudo(),
                "at" to FieldValue.serverTimestamp())).await()
        } catch (e: FirebaseFirestoreException) {
            // Refus des règles : ce compte nous a bloqués.
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) throw SocialException("refused") else throw e
        }
        mapOf("status" to "pending")
    }

    private suspend fun accept(uid: String, profile: SocialProfile, person: SocialPerson) {
        if (profile.friends.size >= SOCIAL_MAX_FRIENDS) throw SocialException("friends-full")
        commit { batch ->
            batch.set(friendRef(uid, person.uid), mapOf("pseudo" to cleanName(person.pseudo, SOCIAL_PSEUDO_LENGTH),
                "since" to FieldValue.serverTimestamp()))
            batch.set(friendRef(person.uid, uid), mapOf("pseudo" to myPseudo(), "since" to FieldValue.serverTimestamp()))
            batch.delete(requestRef(person.uid, uid))
            if (profile.outgoing.any { it.uid == person.uid }) batch.delete(requestRef(uid, person.uid))
        }
    }

    fun respond(person: SocialPerson, accept: Boolean) = action({
        if (accept) tr("%s fait maintenant partie de tes amis.", context?.let { SocialModeration.displayName(it, person.pseudo, SOCIAL_PSEUDO_LENGTH) } ?: person.pseudo) else null
    }) { uid ->
        val profile = _profile.value ?: throw SocialException("no-profile")
        if (accept) accept(uid, profile, person) else requestRef(person.uid, uid).delete().await()
        emptyMap()
    }

    /** Écritures qui rompent toute relation avec [other] (amitié des deux côtés, demandes). */
    private fun cut(batch: WriteBatch, uid: String, profile: SocialProfile, other: String) {
        if (profile.friends.any { it.uid == other }) {
            batch.delete(friendRef(uid, other))
            batch.delete(friendRef(other, uid))
        }
        if (profile.incoming.any { it.uid == other }) batch.delete(requestRef(other, uid))
        if (profile.outgoing.any { it.uid == other }) batch.delete(requestRef(uid, other))
    }

    /** Retire un ami, annule une demande envoyée ou refuse une demande reçue. */
    fun remove(person: SocialPerson) = action { uid ->
        val profile = _profile.value ?: throw SocialException("no-profile")
        commit { cut(it, uid, profile, person.uid) }
        emptyMap()
    }

    fun report(person: SocialPerson, reason: ReportReason, block: Boolean) = action({ result ->
        when {
            result["status"] == "already-reviewed" && block -> tr("Ce profil vient d'être signalé et examiné. Il est bloqué et retiré.")
            result["status"] == "already-reviewed" -> tr("Ce profil vient d'être examiné par l'équipe Track. Si le problème continue, signale-le de nouveau demain.")
            block -> tr("Signalement envoyé. Ce profil est bloqué et retiré.")
            else -> tr("Signalement envoyé. Merci.")
        }
    }) { uid ->
        val profile = _profile.value ?: throw SocialException("no-profile")
        val names = if (profile.friends.any { it.uid == person.uid }) {
            loadShare(person.uid).getOrNull()?.records?.map { it.name }.orEmpty()
        } else emptyList()
        fun blockWrites(batch: WriteBatch) {
            cut(batch, uid, profile, person.uid)
            batch.set(db.document("social/$uid/blocked/${person.uid}"), mapOf("at" to FieldValue.serverTimestamp()))
        }
        try {
            commit { batch ->
                batch.set(db.document("social_reports/${uid}_${person.uid}"), mapOf(
                    "reporter" to uid,
                    "reported" to person.uid,
                    "reason" to reason.key,
                    "at" to FieldValue.serverTimestamp(),
                    "status" to "open",
                    "pseudo" to person.pseudo.take(SOCIAL_PSEUDO_LENGTH),
                    "names" to encodeReportNames(names),
                ))
                if (block) blockWrites(batch)
            }
        } catch (e: FirebaseFirestoreException) {
            if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            // Un signalement traité par un administrateur ne peut être rouvert que 24 heures après
            // le précédent. Tout autre refus (relation rompue entre-temps, compte exclu) est une vraie erreur.
            if (!alreadyReviewed(uid, person.uid)) throw e
            if (block) commit(::blockWrites)
            return@action mapOf("status" to "already-reviewed")
        }
        emptyMap()
    }

    /** Vrai si notre signalement de [other] existe et a été traité (lisible par son seul auteur). */
    private suspend fun alreadyReviewed(uid: String, other: String): Boolean = try {
        val report = db.document("social_reports/${uid}_$other").get(Source.SERVER).await()
        report.exists() && report.getString("status") != "open"
    } catch (e: FirebaseFirestoreException) {
        if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) false else throw e
    }

    /** Records partagés par un ami ; null s'il ne partage pas (ou plus) avec nous. */
    suspend fun loadShare(friendUid: String): Result<FriendShare?> = runCatchingCancellable {
        try {
            shareRef(friendUid).get().await().data?.let(::parseFriendShare)
        } catch (e: FirebaseFirestoreException) {
            // Les règles refusent la lecture si l'on n'est plus dans la liste d'amis.
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) null else throw e
        }
    }

    /**
     * Efface toute trace sociale du compte, relue depuis Firestore : amis (des deux côtés),
     * demandes, blocages, code, records partagés et profil. Sans profil social, ne fait rien.
     */
    private suspend fun leaveAll(uid: String) {
        val profile = profileRef(uid).get().await()
        if (!profile.exists()) {
            // Records publiés sans profil (cas improbable) : on les retire quand même.
            runCatchingCancellable { shareRef(uid).delete().await() }
            return
        }
        val friends = db.collection("social/$uid/friends").get().await().documents.map { it.id }
        val blocked = db.collection("social/$uid/blocked").get().await().documents.map { it.id }
        val incoming = db.collection("friend_requests").whereEqualTo("to", uid).get().await().documents.map { it.reference }
        val outgoing = db.collection("friend_requests").whereEqualTo("from", uid).get().await().documents.map { it.reference }
        val writes = buildList<(WriteBatch) -> Unit> {
            friends.forEach { other ->
                add { it.delete(friendRef(uid, other)) }
                add { it.delete(friendRef(other, uid)) }
            }
            blocked.forEach { other -> add { it.delete(db.document("social/$uid/blocked/$other")) } }
            (incoming + outgoing).forEach { ref: DocumentReference -> add { it.delete(ref) } }
        }
        // Lots de 400 écritures au plus (limite Firestore : 500).
        writes.chunked(400).forEach { chunk -> commit { batch -> chunk.forEach { it(batch) } } }
        // Le code n'est supprimé que s'il existe encore et nous appartient : les règles refusent
        // la suppression d'un code absent, ce qui ferait échouer tout le lot (et la suppression du compte).
        val code = profile.getString("code")?.takeIf { c ->
            runCatchingCancellable { db.document("friend_codes/$c").get(Source.SERVER).await().getString("uid") == uid }.getOrDefault(false)
        }
        commit { batch ->
            batch.delete(shareRef(uid))
            if (code != null) batch.delete(db.document("friend_codes/$code"))
            batch.delete(profileRef(uid))
        }
        prefs.edit { remove(publishedKey(uid)) }
    }

    /**
     * Avant la suppression du compte : efface toute trace sociale, et les signalements envoyés
     * par ce compte (même sans profil Amis). Les signalements qui le visent et une éventuelle
     * exclusion restent, pour la modération. Lève une exception en cas d'échec (la suppression
     * du compte est alors annulée). Le compte est détaché pour que rien ne soit republié : en
     * cas d'échec de la suite de la suppression, l'appelant le rattache avec [attach].
     */
    suspend fun leaveBeforeAccountDeletion(uid: String) {
        leaveAll(uid)
        val reports = db.collection("social_reports").whereEqualTo("reporter", uid).get(Source.SERVER).await()
            .documents.map { it.reference }
        reports.chunked(400).forEach { chunk -> commit { batch -> chunk.forEach { batch.delete(it) } } }
        if (_uid.value == uid) attach(null)
    }
}
