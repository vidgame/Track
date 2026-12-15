package com.example.gymtracker

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PhysiqueDriveSyncTest {
    private val a = "11111111-1111-1111-1111-111111111111"
    private val b = "22222222-2222-2222-2222-222222222222"
    private val c = "33333333-3333-3333-3333-333333333333"

    private fun local(id: String, uploaded: Boolean = false, pending: Boolean = false, takenAt: Long = 1_000L) =
        PhysiquePhoto(id, takenAt, takenAt, 100L, uploaded = uploaded, pendingDeletion = pending)

    private fun remote(id: String, fileId: String = "file-$id".take(20).replace('-', '_'), deleted: Boolean = false, takenAt: Long = 1_000L) =
        PhysiqueDriveFile(fileId, id, takenAt, fromImport = false, size = 100L, deleted = deleted)

    @Test fun newLocalPhotoIsUploaded() {
        val plan = planPhysiqueDriveSync(listOf(local(a)), emptyList())
        assertEquals(listOf(a), plan.upload.map { it.id })
        assertTrue(plan.download.isEmpty() && plan.removeLocal.isEmpty() && plan.trash.isEmpty())
    }

    @Test fun interruptedUploadIsRecognizedInsteadOfSentTwice() {
        val plan = planPhysiqueDriveSync(listOf(local(a)), listOf(remote(a)))
        assertTrue(plan.upload.isEmpty())
        assertEquals(setOf(a), plan.markUploaded)
    }

    @Test fun photoFromAnotherDeviceIsDownloaded() {
        val plan = planPhysiqueDriveSync(emptyList(), listOf(remote(a)))
        assertEquals(listOf(a), plan.download.map { it.photoId })
    }

    @Test fun deletedOnThisPhoneIsTrashedAndNeverDownloadedAgain() {
        val drive = remote(a, fileId = "driveA")
        val plan = planPhysiqueDriveSync(listOf(local(a, uploaded = true, pending = true)), listOf(drive))
        assertEquals(mapOf(a to listOf("driveA")), plan.trash)
        assertTrue(plan.download.isEmpty())
        assertTrue(plan.upload.isEmpty())
    }

    @Test fun trashedElsewhereIsRemovedFromThisPhone() {
        val plan = planPhysiqueDriveSync(listOf(local(a, uploaded = true)), listOf(remote(a, deleted = true)))
        assertEquals(setOf(a), plan.removeLocal)
        assertTrue(plan.upload.isEmpty())
    }

    @Test fun copyMissingFromDriveIsSentAgainNotDeletedLocally() {
        // Corbeille vidée, dossier supprimé : la photo du téléphone n'est jamais perdue.
        val plan = planPhysiqueDriveSync(listOf(local(a, uploaded = true)), emptyList())
        assertTrue(plan.removeLocal.isEmpty())
        assertEquals(listOf(a), plan.upload.map { it.id })
    }

    @Test fun liveCopyWinsOverATrashedDuplicate() {
        val plan = planPhysiqueDriveSync(listOf(local(a, uploaded = true)), listOf(remote(a, "old", deleted = true), remote(a, "live")))
        assertTrue(plan.removeLocal.isEmpty())
        assertTrue(plan.upload.isEmpty())
    }

    @Test fun downloadsRespectThePhotoLimitNewestFirst() {
        val plan = planPhysiqueDriveSync(listOf(local(a)), listOf(remote(b, takenAt = 5L), remote(c, takenAt = 9L)), maxCount = 2)
        assertEquals(listOf(c), plan.download.map { it.photoId })
    }

    @Test fun invalidIdsAreIgnored() {
        val plan = planPhysiqueDriveSync(emptyList(), listOf(remote("../evil")))
        assertTrue(plan.download.isEmpty())
    }

    private fun driveJson(trashed: Boolean = false, explicitly: Boolean = false, size: String = "1234") = JSONObject()
        .put("id", "abc_DEF-123").put("size", size).put("trashed", trashed).put("explicitlyTrashed", explicitly)
        .put("appProperties", JSONObject().put("trackPhysique", a).put("trackTakenAt", "1700000000000").put("trackFromImport", "1"))

    @Test fun driveFileIsParsed() {
        val file = parsePhysiqueDriveFile(driveJson())!!
        assertEquals(PhysiqueDriveFile("abc_DEF-123", a, 1_700_000_000_000L, true, 1234L, deleted = false), file)
    }

    @Test fun explicitlyTrashedFileIsADeletion() {
        assertEquals(true, parsePhysiqueDriveFile(driveJson(trashed = true, explicitly = true))?.deleted)
    }

    @Test fun fileTrashedWithItsFolderIsIgnored() {
        assertNull(parsePhysiqueDriveFile(driveJson(trashed = true, explicitly = false)))
    }

    @Test fun oversizedOrUnknownFilesAreIgnored() {
        assertNull(parsePhysiqueDriveFile(driveJson(size = (MAX_PHYSIQUE_STORED_BYTES + 1).toString())))
        assertNull(parsePhysiqueDriveFile(JSONObject().put("id", "x").put("size", "10")))
    }
}
