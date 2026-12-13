package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class AppVersionTest {
    @Test fun labelsAreNormalizedWithASingleLowercasePrefix() {
        assertEquals("v1.2", normalizeAppVersionLabel("1.2"))
        assertEquals("v1.2", normalizeAppVersionLabel(" v1.2 "))
        assertEquals("v1.2", normalizeAppVersionLabel("V1.2"))
        assertEquals("v1.2", normalizeAppVersionLabel("v 1.2"))
        assertEquals("v0", normalizeAppVersionLabel(""))
        assertEquals("v0", normalizeAppVersionLabel("   "))
    }

    @Test fun versionsAreComparedNumericallyNotAlphabetically() {
        assertTrue(compareAppVersionLabels("v1.10", "v1.9") > 0)
        assertTrue(compareAppVersionLabels("1.9", "v1.10") < 0)
        assertTrue(compareAppVersionLabels("v2", "v1.99.99") > 0)
        assertEquals(0, compareAppVersionLabels("v1.2", "1.2.0"))
        assertEquals(0, compareAppVersionLabels("V1.2.0", "v1.2"))
        assertTrue(compareAppVersionLabels("v1.2.1", "v1.2") > 0)
    }

    @Test fun suffixesAndPrefixesAroundTheNumberAreIgnored() {
        assertEquals(0, compareAppVersionLabels("v1.4-beta", "v1.4"))
        assertTrue(compareAppVersionLabels("Track 1.5 (42)", "v1.4") > 0)
        assertTrue(isSupportedAppVersion("v3"))
        assertTrue(isSupportedAppVersion("release-1.0"))
        assertFalse(isSupportedAppVersion("beta"))
        assertFalse(isSupportedAppVersion(""))
    }

    @Test fun comparisonIsAntisymmetricAndConsistent() {
        val labels = listOf("v0.9", "v1", "v1.0.1", "v1.2", "v1.10", "v2.0", "v10")
        for (i in labels.indices) for (j in labels.indices) {
            val forward = compareAppVersionLabels(labels[i], labels[j])
            assertEquals("${labels[i]} / ${labels[j]}", Integer.signum(i.compareTo(j)), Integer.signum(forward))
            assertEquals(-Integer.signum(forward), Integer.signum(compareAppVersionLabels(labels[j], labels[i])))
        }
    }

    @Test fun unsupportedLabelsFallBackToATextComparisonWithoutCrashing() {
        assertEquals(0, compareAppVersionLabels("dev", "dev"))
        assertNotEquals(0, compareAppVersionLabels("dev", "v1.0"))
    }
}
