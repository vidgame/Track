package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class DriveMediaPolicyTest {
    @Test fun videoPreferenceNeverExcludesPhotos() {
        assertTrue(driveMediaEligible(isVideo = false, includeVideos = false))
        assertTrue(driveMediaEligible(isVideo = false, includeVideos = true))
        assertFalse(driveMediaEligible(isVideo = true, includeVideos = false))
        assertTrue(driveMediaEligible(isVideo = true, includeVideos = true))
    }

    @Test fun restrictedNetworkMustBeUnmeteredAndNeitherCellularNorVpn() {
        assertTrue(driveNetworkEligible(isMetered = false, isCellular = false, isVpn = false))
        assertFalse(driveNetworkEligible(isMetered = true, isCellular = false, isVpn = false))
        assertFalse(driveNetworkEligible(isMetered = false, isCellular = true, isVpn = false))
        assertFalse(driveNetworkEligible(isMetered = false, isCellular = false, isVpn = true))
    }
}
