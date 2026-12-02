package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class DriveRecoveryPolicyTest {
    private val valid = DriveMediaArchive("google_file-1", "ab896575-d580-4fbb-a4c5-8d615362c9e6", 1000, 200)

    @Test fun acceptsOnlyBoundedTaggedMediaArchives() {
        assertTrue(validDriveMediaArchive(valid))
        assertTrue(validDriveMediaArchive(valid.copy(size = MAX_DRIVE_MEDIA_ARCHIVE_BYTES)))
        assertFalse(validDriveMediaArchive(valid.copy(size = MAX_DRIVE_MEDIA_ARCHIVE_BYTES + 1)))
        assertFalse(validDriveMediaArchive(valid.copy(size = 0)))
        assertFalse(validDriveMediaArchive(valid.copy(size = -1)))
    }

    @Test fun identifiersCannotEscapeTheDownloadEndpointOrNameLocalPaths() {
        for (fileId in listOf("../other", "file?alt=media", "https://example.invalid", "", "bad/id"))
            assertFalse(validDriveMediaArchive(valid.copy(fileId = fileId)))
        for (mediaId in listOf("../../index.json", "not-a-uuid", ""))
            assertFalse(validDriveMediaArchive(valid.copy(mediaId = mediaId)))
    }
}
