package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Garde-fous de la suppression de compte : aucune autre voie que
 * « Profil → Supprimer mon compte → Supprimer définitivement → verrouillage du téléphone ».
 *
 * La première partie teste les décisions. La seconde lit le code source de l'app : si quelqu'un
 * ajoute un autre appel qui efface un compte (ou retire une vérification), ces tests échouent.
 */
class AccountDeletionSafetyTest {

    // --- Décisions ---------------------------------------------------------------------------

    @Test fun onlyTheSignedInRealAccountThatIsLoadedCanBeDeleted() {
        assertEquals("uid-1", accountDeletionTarget(true, "uid-1", "uid-1"))
    }

    @Test fun nothingIsDeletedWithoutARealSignedInAccount() {
        assertNull(accountDeletionTarget(false, "uid-1", "uid-1"))  // invité, données pas prêtes...
        assertNull(accountDeletionTarget(true, null, "uid-1"))      // déconnecté de Firebase
        assertNull(accountDeletionTarget(true, "", ""))
        assertNull(accountDeletionTarget(true, "  ", "  "))
        assertNull(accountDeletionTarget(true, GUEST_ACCOUNT, GUEST_ACCOUNT))
    }

    @Test fun anotherAccountThanTheLoadedOneIsNeverDeleted() {
        assertNull(accountDeletionTarget(true, "uid-2", "uid-1"))
        assertNull(accountDeletionTarget(true, "uid-1", GUEST_ACCOUNT))
        assertNull(accountDeletionTarget(true, "UID-1", "uid-1"))
        assertNull(accountDeletionTarget(true, "uid-1 ", "uid-1"))
    }

    @Test fun onlyAnOkFromTheLockScreenConfirmsIdentity() {
        assertTrue(identityConfirmedByDeviceLock(-1)) // Activity.RESULT_OK
        for (code in listOf(0, 1, 2, -2, 42, Int.MIN_VALUE, Int.MAX_VALUE)) {
            assertFalse("code $code", identityConfirmedByDeviceLock(code))
        }
    }

    @Test fun theActiveBackupIsNeverReclaimed() {
        assertFalse(canReclaimBackup("b1", "b1", listOf("b1")))
        assertFalse(canReclaimBackup("b1", "b2", null))
        assertFalse(canReclaimBackup("b1", "b2", emptyList<String>()))
        assertFalse(canReclaimBackup("b1", "b2", listOf("b3")))
        assertFalse(canReclaimBackup("", null, listOf("")))
        assertTrue(canReclaimBackup("b1", "b2", listOf("b3", "b1")))
        assertTrue(canReclaimBackup("b1", null, listOf("b1")))
    }

    // --- Une seule voie dans le code ------------------------------------------------------------

    private val sources: Map<String, String> = File("src/main/java").walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .associate { it.name to it.readText().replace("\r\n", "\n") }

    private data class Site(val file: String, val at: Int) {
        fun line(text: String) = text.substring(text.lastIndexOf('\n', at) + 1, text.indexOf('\n', at).let { if (it < 0) text.length else it })
    }

    /** Appels (pas la définition `fun nom(`) dans tout le code de l'app. */
    private fun calls(pattern: String): List<Site> = sources.flatMap { (file, text) ->
        Regex(pattern).findAll(text).map { Site(file, it.range.first) }
            .filterNot { text.substring(maxOf(0, it.at - 4), it.at).endsWith("fun ") }.toList()
    }

    /** Plage [début, fin) du corps de `fun name(...)` dans un fichier. */
    private fun body(file: String, name: String): IntRange {
        val text = sources.getValue(file)
        val start = text.indexOf("fun $name(")
        assertTrue("fun $name introuvable dans $file", start >= 0)
        var i = text.indexOf('(', start)
        var depth = 0
        while (true) { when (text[i]) { '(' -> depth++; ')' -> if (--depth == 0) break }; i++ }
        i = text.indexOf('{', i)
        val open = i
        depth = 0
        while (true) { when (text[i]) { '{' -> depth++; '}' -> if (--depth == 0) break }; i++ }
        return open until i
    }

    private fun assertInside(site: Site, file: String, function: String) {
        assertEquals("$site doit être dans $file", file, site.file)
        assertTrue("$site doit être dans fun $function", site.at in body(file, function))
    }

    @Test fun theViewModelDeletionIsCalledFromOnePlaceOnly() {
        val sites = calls("""\bdeleteAccount\(""")
        assertEquals(sites.toString(), 1, sites.size)
        assertInside(sites.single(), "DashboardScreen.kt", "deleteAfterIdentityCheck")
    }

    @Test fun deletionStartsOnlyAfterTheLockScreenOrWhenThePhoneHasNoLock() {
        val text = sources.getValue("DashboardScreen.kt")
        val sites = calls("""\bdeleteAfterIdentityCheck\(""")
        assertEquals(sites.toString(), 2, sites.size)
        val lines = sites.map { it.line(text).trim() }.sorted()
        assertEquals(listOf(
            "if (identityConfirmedByDeviceLock(result.resultCode)) deleteAfterIdentityCheck(done)",
            "if (lockIntent == null) { deleteAfterIdentityCheck(done); return }"
        ), lines)
        // Le verrou n'est sauté que si le téléphone n'en a aucun.
        val confirm = text.substring(body("DashboardScreen.kt", "confirmIdentityThenDelete"))
        assertTrue(confirm.contains("takeIf { it.isDeviceSecure }?.createConfirmDeviceCredentialIntent("))
        assertTrue(confirm.indexOf("deviceLockLauncher.launch(lockIntent)") > confirm.indexOf("if (lockIntent == null)"))
    }

    @Test fun theIdentityCheckIsOnlyStartedByTheDeleteButton() {
        val sites = calls("""\bconfirmIdentityThenDelete\(""")
        assertEquals(sites.toString(), 1, sites.size)
        assertEquals("onDeleteAccount = { done -> confirmIdentityThenDelete(done) }",
            sites.single().line(sources.getValue(sites.single().file)).trim())

        val main = sources.getValue("ProfileDialog.kt")
        val invocations = calls("""\bonDeleteAccount \{ error ->""")
        assertEquals(invocations.toString(), 1, invocations.size)
        val at = invocations.single().at
        assertEquals("ProfileDialog.kt", invocations.single().file)
        // Dans la boîte de confirmation, sous le bouton « Supprimer définitivement ».
        assertTrue(main.lastIndexOf("if (showDeleteAccountDialog) {", at) in (at - 3000) until at)
        assertTrue(main.indexOf("Supprimer définitivement", at) in at until at + 600)
        // La boîte ne s'ouvre que depuis le bouton du profil.
        assertEquals(1, Regex("""showDeleteAccountDialog = true""").findAll(main).count())
        assertTrue(main.contains("onDeleteAccount = { deleteAccountError = null; showDeleteAccountDialog = true }"))
    }

    @Test fun cloudDataIsErasedOnlyAfterTheAccountChecks() {
        val sites = calls("""\bdeleteAccountData\(""")
        assertEquals(sites.toString(), 1, sites.size)
        assertInside(sites.single(), "GymViewModel.kt", "deleteAccount")

        val text = sources.getValue("GymViewModel.kt")
        val range = body("GymViewModel.kt", "deleteAccount")
        val fn = text.substring(range)
        val target = fn.indexOf("accountDeletionTarget(isRealAccount, user?.uid, accountOwner)")
        val refuse = fn.indexOf("if (user == null || uid == null) {")
        val launch = fn.indexOf("viewModelScope.launch")
        val reauth = Regex("""if \(googleIdToken != null\) try \{\s*user\.reauthenticate\(GoogleAuthProvider\.getCredential\(googleIdToken, null\)\)\.await\(\)""")
            .find(fn)?.range?.first ?: -1
        val sameUser = fn.indexOf("check(FirebaseAuth.getInstance().currentUser?.uid == uid)")
        val erase = fn.indexOf("deleteAccountData(uid)")
        assertTrue(fn, listOf(target, refuse, launch, reauth, sameUser, erase).all { it >= 0 })
        assertTrue(target < refuse && refuse < launch && launch < reauth && reauth < sameUser && sameUser < erase)
        // Refus = sortie immédiate, avant toute suppression.
        assertTrue(fn.substring(refuse, launch).contains("return"))
    }

    @Test fun theLoginAccountIsDeletedFromOnePlaceOnlyAndOnlyIfItIsTheSameUser() {
        val sites = calls("""currentUser[^\n]*\.delete\(\)""")
        assertEquals(sites.toString(), 1, sites.size)
        assertInside(sites.single(), "GymViewModel.kt", "deleteAccount")
        assertTrue(sites.single().line(sources.getValue("GymViewModel.kt")).contains("currentUser?.takeIf { it.uid == uid }?.delete()"))
        for (forbidden in listOf("accounts:delete", "deleteUser(", "FirebaseUser.delete", "getAuth().delete")) {
            assertTrue(forbidden, sources.none { it.value.contains(forbidden) })
        }
    }

    @Test fun localAccountDataIsWipedOnlyByTheAccountDeletion() {
        val text = sources.getValue("GymViewModel.kt")
        val erase = text.indexOf("deleteAccountData(uid)")
        for (call in listOf("""\bremoveAccountArchives\(""", """\.deleteOwner\(""", """\.deleteOwnerPhotos\(""", """\bforgetAccount\(""", """\bforgetLegalAcceptance\(""")) {
            val sites = calls(call)
            assertEquals("$call : $sites", 1, sites.size)
            assertInside(sites.single(), "GymViewModel.kt", "deleteAccount")
            assertTrue("$call après l'effacement cloud", sites.single().at > erase)
        }
    }

    @Test fun cloudErasureOnlyTouchesTheGivenUser() {
        val store = sources.getValue("CloudBackupStore.kt")
        val fn = store.substring(body("CloudBackupStore.kt", "deleteAccountData"))
        assertEquals(1, Regex("""collection\("users"\)""").findAll(fn).count())
        assertTrue(fn.contains("""firestore.collection("users").document(uid)"""))
        for (forbidden in listOf("collectionGroup", "firestore.collection(\"users\").get", "document()")) {
            assertFalse(forbidden, fn.contains(forbidden))
        }
        // Nulle part l'app ne liste tous les utilisateurs ni ne fait de requête transversale.
        for ((file, text) in sources) {
            assertFalse(file, Regex("""collection\("users"\)\s*\.(get|limit|where|orderBy)""").containsMatchIn(text))
            assertFalse(file, text.contains("collectionGroup("))
        }
    }

    @Test fun oldBackupsAreReclaimedOnlyWhenRetiredAndInactive() {
        val store = sources.getValue("CloudBackupStore.kt")
        val fn = store.substring(body("CloudBackupStore.kt", "reclaimRetiredBackups"))
        assertEquals(3, Regex("""canReclaimBackup\(""").findAll(fn).count())
        // Chaque suppression se fait dans une transaction qui revérifie l'état du serveur.
        assertEquals(2, Regex("""check\(canReclaimBackup\(id, current\.getString\("active_backup"\)""").findAll(fn).count())
        assertTrue(fn.indexOf("transaction.delete(backup)") > fn.lastIndexOf("check(canReclaimBackup("))
        val sites = calls("""\breclaimRetiredBackups\(""")
        assertEquals(sites.toString(), 1, sites.size)
    }
}
