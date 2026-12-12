package com.example.gymtracker

import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ErrorHandlingTest {
    @Test fun networkErrorsGetAFriendlyMessage() {
        val offline = userMessage(UnknownHostException("firestore.googleapis.com"), "repli")
        assertFalse(offline.contains("googleapis"))
        assertEquals(offline, userMessage(ConnectException("refused"), "repli"))
        val slow = userMessage(SocketTimeoutException("timeout"), "repli")
        assertNotEquals(offline, slow)
        assertNotEquals("repli", slow)
    }

    @Test fun otherErrorsShowTheirShortMessageOrTheFallback() {
        assertEquals("Fichier invalide", userMessage(IllegalArgumentException("Fichier invalide"), "repli"))
        assertEquals("repli", userMessage(IllegalStateException(), "repli"))
        assertEquals("repli", userMessage(IllegalStateException("   "), "repli"))
        assertEquals("trace trop longue masquée", "repli", userMessage(IllegalStateException("x".repeat(200)), "repli"))
    }

    @Test fun cancellationIsNeverSwallowed() {
        assertThrows(CancellationException::class.java) {
            runCatchingCancellable { throw CancellationException("écran fermé") }
        }
        val failure = runCatchingCancellable { error("boom") }
        assertTrue(failure.isFailure)
        assertEquals("boom", failure.exceptionOrNull()?.message)
        assertEquals(4, runCatchingCancellable { 2 + 2 }.getOrNull())
    }
}
