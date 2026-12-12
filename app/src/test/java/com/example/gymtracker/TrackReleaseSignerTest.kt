package com.example.gymtracker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackReleaseSignerTest {
    private val oldKey = "fc3d365e90f30a2fc8e76e0cdb6c536b2aa3b78672801a597ad6d0fdcfc4c591"

    @Test fun newReleaseKeyIsAccepted() {
        assertTrue(isTrackReleaseSigner(listOf(TRACK_RELEASE_CERT_SHA256)))
        assertTrue(isTrackReleaseSigner(listOf("67:BC:E6:E9:30:FB:9B:EC:A3:2F:B9:18:E2:C2:C8:C1:75:3E:3D:F9:62:C3:34:E3:C9:C4:4E:D9:94:73:47:CF")))
    }

    @Test fun oldKeyUnsignedOrMultipleSignersAreRefused() {
        assertFalse("l'ancienne clé (TrackApkKey.jks) ne sert pas à l'outil admin", isTrackReleaseSigner(listOf(oldKey)))
        assertFalse(isTrackReleaseSigner(emptyList()))
        assertFalse(isTrackReleaseSigner(listOf(TRACK_RELEASE_CERT_SHA256, oldKey)))
    }
}
