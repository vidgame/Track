package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class LegalTermsTest {
    private val published20 = """
        { "schema": 1, "terms": "2.0", "privacy": "2.0", "termsUpdatedAt": "2026-12-04",
          "effectiveAt": "2027-01-03", "major": true, "summary": ["Mentions légales complètes", "  ", "Préavis de 30 jours"] }
    """.trimIndent()

    private fun published(json: String) = checkNotNull(parsePublishedLegalVersion(json))
    private fun accepted(terms: String, privacy: String = terms, at: Long = 1L) = LegalAcceptance(terms, privacy, at, "1.2")

    private val beforeEffective = LocalDate.of(2026, 12, 20)
    private val effectiveDay = LocalDate.of(2027, 1, 3)

    @Test fun versionsCompareNumerically() {
        assertEquals(0, compareLegalVersions("2", "2.0"))
        assertEquals(0, compareLegalVersions("2.0", "2.0.0"))
        assertTrue(compareLegalVersions("2.10", "2.9") > 0)
        assertTrue(compareLegalVersions("2.0.1", "2.0") > 0)
        assertTrue(compareLegalVersions("1.9", "2.0") < 0)
        assertTrue(compareLegalVersions("10.0", "9.99") > 0)
    }

    @Test fun versionFormatIsStrict() {
        assertTrue(isValidLegalVersion("2.0"))
        assertTrue(isValidLegalVersion("3"))
        assertTrue(isValidLegalVersion("2.1.4"))
        assertFalse(isValidLegalVersion("2.0-beta"))
        assertFalse(isValidLegalVersion("v2.0"))
        assertFalse(isValidLegalVersion(""))
        assertFalse(isValidLegalVersion("1.2.3.4"))
        assertFalse(isValidLegalVersion(null))
    }

    @Test fun parsesThePublishedFile() {
        val parsed = published(published20)
        assertEquals("2.0", parsed.terms)
        assertEquals(LocalDate.of(2027, 1, 3), parsed.effectiveAt)
        assertEquals(LocalDate.of(2026, 12, 4), parsed.updatedAt)
        assertTrue(parsed.major)
        assertEquals(listOf("Mentions légales complètes", "Préavis de 30 jours"), parsed.summary)
        assertEquals("2.0" to "2.0", parsed.requiredVersions())
    }

    @Test fun unreadableFilesAreIgnored() {
        assertNull(parsePublishedLegalVersion("<html>404</html>"))
        assertNull(parsePublishedLegalVersion("{}"))
        assertNull(parsePublishedLegalVersion("""{"terms":"2.0-beta","privacy":"2.0"}"""))
        assertNull(parsePublishedLegalVersion("""{"terms":"2.0","privacy":"2.0","effectiveAt":"03/01/2027"}"""))
        assertNull(parsePublishedLegalVersion("""{"terms":"2.0","privacy":"2.0","requiredTerms":"3.0"}"""))
        assertNull(parsePublishedLegalVersion("""{"schema":2,"terms":"2.0","privacy":"2.0"}"""))
        // Aucun fichier lu : rien ne bloque, même sans acceptation.
        assertEquals(LegalStatus.UpToDate, legalStatus(null, null, effectiveDay, confirmedOnline = true))
    }

    @Test fun upToDateAcceptanceShowsNothing() {
        assertEquals(LegalStatus.UpToDate, legalStatus(published(published20), accepted("2.0"), effectiveDay, true))
        assertEquals(LegalStatus.UpToDate, legalStatus(published(published20), accepted("2.1"), effectiveDay, true))
    }

    @Test fun majorChangeShowsBannerThenBlocksAtEffectiveDate() {
        val site = published(published20.replace("\"2.0\"", "\"2.1\""))
        val before = legalStatus(site, accepted("2.0"), beforeEffective, confirmedOnline = true)
        assertTrue(before is LegalStatus.Notice)
        assertFalse((before as LegalStatus.Notice).inForce)
        assertEquals(LegalStatus.Required(site), legalStatus(site, accepted("2.0"), effectiveDay, true))
        assertEquals(LegalStatus.Required(site), legalStatus(site, accepted("2.0"), effectiveDay.plusDays(40), true))
        // Une politique de confidentialité en retard suffit à redemander l'accord.
        assertTrue(legalStatus(site, accepted("2.1", "2.0"), effectiveDay, true) is LegalStatus.Required)
        assertEquals(LegalStatus.UpToDate, legalStatus(site, accepted("2.1"), effectiveDay, true))
    }

    @Test fun usersWithoutVersionedAcceptanceMustAcceptTheMajorVersion() {
        assertTrue(legalStatus(published(published20), null, beforeEffective, true) is LegalStatus.Notice)
        assertTrue(legalStatus(published(published20), null, effectiveDay, true) is LegalStatus.Required)
    }

    @Test fun minorVersionAsksNothing() {
        val minor = published("""{"terms":"2.1","privacy":"2.0","major":false,"effectiveAt":"2027-02-01"}""")
        assertNull(minor.requiredVersions())
        assertEquals(LegalStatus.UpToDate, legalStatus(minor, accepted("2.0"), LocalDate.of(2027, 3, 1), true))
        // La version exigée reste celle de la dernière modification importante.
        val minorAfterMajor = published("""{"terms":"2.1","privacy":"2.0","requiredTerms":"2.0","requiredPrivacy":"2.0","major":false,"effectiveAt":"2027-01-03"}""")
        assertEquals(LegalStatus.UpToDate, legalStatus(minorAfterMajor, accepted("2.0"), LocalDate.of(2027, 3, 1), true))
        // …mais un utilisateur resté en 1.0 doit toujours accepter la 2.0.
        assertTrue(legalStatus(minorAfterMajor, accepted("1.0"), LocalDate.of(2027, 3, 1), true) is LegalStatus.Required)
    }

    @Test fun offlineNeverBlocks() {
        val status = legalStatus(published(published20), accepted("1.0"), effectiveDay, confirmedOnline = false)
        assertTrue(status is LegalStatus.Notice)
        assertTrue((status as LegalStatus.Notice).inForce)
    }

    @Test fun noEffectiveDateMeansImmediatelyInForce() {
        val site = published("""{"terms":"3.0","privacy":"3.0","major":true}""")
        assertTrue(legalStatus(site, accepted("2.0"), beforeEffective, true) is LegalStatus.Required)
    }

    @Test fun newestAcceptanceWinsAcrossDevices() {
        val phone = accepted("2.1", at = 10)
        val pc = accepted("2.0", at = 20)
        assertEquals(phone, newestLegalAcceptance(phone, pc))
        assertEquals(phone, newestLegalAcceptance(pc, phone))
        assertEquals(pc, newestLegalAcceptance(null, pc))
        assertEquals(accepted("2.0", at = 30), newestLegalAcceptance(pc, accepted("2.0", at = 30)))
        assertTrue(isNewerLegalAcceptance(phone, pc))
        assertFalse(isNewerLegalAcceptance(pc, phone))
        assertFalse(isNewerLegalAcceptance(accepted("2.0", at = 99), pc))
        assertTrue(isNewerLegalAcceptance(accepted("2.0", "2.0.1"), pc))
        assertTrue(isNewerLegalAcceptance(pc, null))
        assertFalse(isNewerLegalAcceptance(null, pc))
    }

    @Test fun siteIsReadAtMostOncePerDay() {
        val day = LEGAL_REFRESH_INTERVAL_MS
        assertTrue(shouldRefreshLegalVersion(0L, 1_000L, force = false))
        assertFalse(shouldRefreshLegalVersion(1_000L, 1_000L + day - 1, force = false))
        assertTrue(shouldRefreshLegalVersion(1_000L, 1_000L + day, force = false))
        assertTrue(shouldRefreshLegalVersion(1_000L, 1_001L, force = true))
        // Horloge remise en arrière : on relit plutôt que d'attendre indéfiniment.
        assertTrue(shouldRefreshLegalVersion(5_000L, 1_000L, force = false))
    }

    @Test fun acceptsSiteVersionOrBundledVersionWhenOffline() {
        assertEquals(BUNDLED_TERMS_VERSION to BUNDLED_PRIVACY_VERSION, legalVersionsToAccept(null))
        assertEquals("2.1" to "2.0.1", legalVersionsToAccept(published("""{"terms":"2.1","privacy":"2.0.1"}""")))
    }

    @Test fun localStorageRoundTrips() {
        val acceptance = accepted("2.0", "2.0.1", at = 1234)
        assertEquals(StoredLegalAcceptance(acceptance, false), parseStoredLegalAcceptance(acceptance.toJson(synced = false)))
        assertEquals(true, parseStoredLegalAcceptance(acceptance.toJson(synced = true))?.synced)
        assertNull(parseStoredLegalAcceptance(null))
        assertNull(parseStoredLegalAcceptance("{"))
        assertNull(parseStoredLegalAcceptance("""{"terms_version":"x","privacy_version":"2.0"}"""))
    }

    @Test fun guestAcceptanceFollowsTheSignInFromTheGuestProfile() {
        val pending = accepted("2.0", at = 2)
        val guest = accepted("2.0", at = 1)
        // Case cochée sur l'écran de connexion : prioritaire.
        assertEquals(pending, acceptanceToAttach("uid", pending, GUEST_ACCOUNT, guest))
        // « Se connecter » depuis le profil invité : l'acceptation de l'invité suit.
        assertEquals(guest, acceptanceToAttach("uid", null, GUEST_ACCOUNT, guest))
        // Changement de compte réel : rien n'est reporté d'un compte à l'autre.
        assertNull(acceptanceToAttach("uid", null, "autre_uid", guest))
        assertNull(acceptanceToAttach("uid", null, null, guest))
        // Le mode invité garde sa propre acceptation.
        assertNull(acceptanceToAttach(GUEST_ACCOUNT, pending, GUEST_ACCOUNT, guest))
    }

    @Test fun cloudFieldsMatchTheFirestoreSchema() {
        val acceptance = LegalAcceptance("2.0", "2.0", 1234L, "1.2.3-" + "x".repeat(40))
        val fields = acceptance.cloudFields()
        assertEquals(setOf("terms_version", "privacy_version", "app_version", "client_accepted_at"), fields.keys)
        assertEquals(32, (fields["app_version"] as String).length)
        val read = parseCloudLegalAcceptance(fields + ("accepted_at" to "serveur"), serverAcceptedAtMillis = 5678L)
        assertEquals(LegalAcceptance("2.0", "2.0", 5678L, (fields["app_version"] as String)), read)
        assertEquals(1234L, parseCloudLegalAcceptance(fields, null)?.acceptedAtMillis)
        assertNull(parseCloudLegalAcceptance(null, null))
        assertNull(parseCloudLegalAcceptance(mapOf("terms_version" to "2.0"), null))
    }
}
