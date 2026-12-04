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
    is java.net.UnknownHostException, is java.net.ConnectException -> "Pas de connexion Internet. Réessaie plus tard."
    is java.net.SocketTimeoutException -> "La connexion est trop lente. Réessaie plus tard."
    else -> error.localizedMessage?.takeIf { it.isNotBlank() && it.length < 200 } ?: fallback
}
