package com.example.gymtracker

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.tasks.await

/**
 * Session d'authentification vue par le ViewModel. L'implémentation de production délègue à
 * Firebase Auth ; les tests JVM injectent une doublure (voir GymViewModelOrchestrationTest).
 */
internal interface AuthSession {
    val currentUid: String?
    val currentEmail: String?
    /** Connexion Firebase avec un jeton Google ; renvoie l'uid et l'e-mail du compte. */
    suspend fun signInWithGoogle(idToken: String): Pair<String, String?>
    fun signOut()
}

internal object FirebaseAuthSession : AuthSession {
    override val currentUid: String? get() = FirebaseAuth.getInstance().currentUser?.uid
    override val currentEmail: String? get() = FirebaseAuth.getInstance().currentUser?.email
    override suspend fun signInWithGoogle(idToken: String): Pair<String, String?> {
        val user = FirebaseAuth.getInstance().signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await().user
            ?: error(tr("Compte Firebase absent"))
        return user.uid to user.email
    }
    override fun signOut() = FirebaseAuth.getInstance().signOut()
}

/** Sauvegarde cloud vue par le ViewModel ; implémentée par [CloudBackupStore] (Firestore). */
internal interface CloudStore {
    suspend fun readRoot(uid: String): CloudRootRevision
    suspend fun readWithRoot(uid: String): Pair<CloudRootRevision, CloudBackup>
    suspend fun publish(uid: String, data: WorkoutSnapshot, expected: CloudBackup): PublishedBackup
    suspend fun reclaimRetiredBackups(uid: String)
    suspend fun deleteAccountData(uid: String)
    /** Documents lus depuis la création du store (mesure du coût d'une synchronisation, #3). */
    fun documentReads(): Long = 0
}
