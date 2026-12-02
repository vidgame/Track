package com.example.gymtracker

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class DriveMediaPreferencesTest {
    @Test fun preferencesAreStoredPerAccountAndKeepExistingDefaults() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = "drive-test-${UUID.randomUUID()}"
        val other = "drive-test-${UUID.randomUUID()}"
        try {
            assertTrue(DriveMediaBackup.state(context, owner).includeVideos)
            assertTrue(DriveMediaBackup.state(context, owner).allowMobileData)
            DriveMediaBackup.setIncludeVideos(context, owner, false)
            DriveMediaBackup.setAllowMobileData(context, owner, false)
            assertFalse(DriveMediaBackup.state(context, owner).includeVideos)
            assertFalse(DriveMediaBackup.state(context, owner).allowMobileData)
            assertFalse(DriveMediaBackup.states.value.getValue(owner).includeVideos)
            assertFalse(DriveMediaBackup.states.value.getValue(owner).allowMobileData)
            assertTrue(DriveMediaBackup.state(context, other).includeVideos)
            assertTrue(DriveMediaBackup.state(context, other).allowMobileData)
            DriveMediaBackup.setIncludeVideos(context, owner, true)
            DriveMediaBackup.setAllowMobileData(context, owner, true)
            assertTrue(DriveMediaBackup.state(context, owner).includeVideos)
            assertTrue(DriveMediaBackup.state(context, owner).allowMobileData)
        } finally {
            context.getSharedPreferences("drive_media_backup", 0).edit()
                .remove("$owner:includeVideos").remove("$owner:allowMobileData").commit()
        }
    }
}
