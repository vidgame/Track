package com.example.gymtracker

import org.junit.Assert.assertThrows
import org.junit.Test

class UpdateDownloadPolicyTest {
    @Test fun acceptsSecureDownloadLinks() {
        validateUpdateDownloadUrl("https://github.com/owner/repo/releases/download/v1/track.apk?download=1")
    }

    @Test fun rejectsInsecureLocalAndCredentialBearingLinks() {
        listOf("http://example.com/track.apk", "file:///tmp/track.apk", "https:///track.apk", "https://user:secret@example.com/track.apk").forEach {
            assertThrows(IllegalArgumentException::class.java) { validateUpdateDownloadUrl(it) }
        }
    }

    @Test fun boundsDeclaredAndStreamedBytesIncludingUnknownContentLength() {
        validateUpdateDownloadSize(-1L)
        validateUpdateDownloadSize(MAX_UPDATE_APK_BYTES)
        assertThrows(IllegalArgumentException::class.java) { validateUpdateDownloadSize(MAX_UPDATE_APK_BYTES + 1L) }
        // Chunked responses must be stopped even without a declared Content-Length.
        val previousBytes = MAX_UPDATE_APK_BYTES - 10L
        assertThrows(IllegalArgumentException::class.java) { validateUpdateDownloadSize(previousBytes + 11L) }
    }
}
