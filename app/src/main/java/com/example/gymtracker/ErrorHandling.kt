package com.example.gymtracker

import kotlinx.coroutines.CancellationException

/**
 * Comme `runCatching`, mais relance `CancellationException` : dans une coroutine,
 * l'intercepter casse l'annulation structurée (écran fermé, compte changé…).
 */
internal inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}

/** Message compréhensible pour une erreur technique, sans détail interne. */
internal fun userMessage(error: Throwable, fallback: String): String = when (error) {
    is java.net.UnknownHostException, is java.net.ConnectException -> tr("Pas de connexion Internet. Réessaie plus tard.")
    is java.net.SocketTimeoutException -> tr("La connexion est trop lente. Réessaie plus tard.")
    is com.google.firebase.firestore.FirebaseFirestoreException -> when (error.code) {
        com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE,
        com.google.firebase.firestore.FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> tr("Le cloud est injoignable. Réessaie plus tard.")
        com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED,
        com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAUTHENTICATED -> tr("Accès au cloud refusé. Déconnecte-toi puis reconnecte-toi.")
        com.google.firebase.firestore.FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED -> tr("Le cloud est saturé pour le moment. Réessaie plus tard.")
        else -> fallback
    }
    is com.google.firebase.FirebaseNetworkException -> tr("Pas de connexion Internet. Réessaie plus tard.")
    is android.database.sqlite.SQLiteFullException -> tr("Le stockage du téléphone est plein. Libère de l’espace puis réessaie.")
    else -> error.localizedMessage?.takeIf { it.isNotBlank() && it.length < 200 } ?: fallback
}
