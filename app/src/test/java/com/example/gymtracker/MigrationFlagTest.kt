package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Test

class MigrationFlagTest {
    @Test fun requiredWithDownloadUrl() {
        assertEquals(
            MigrationFlag.Required("https://github.com/vidgame/Track/releases/tag/v1.4"),
            parseMigrationFlag("""{"migrationRequired": true, "downloadUrl": "https://github.com/vidgame/Track/releases/tag/v1.4"}""")
        )
    }

    @Test fun requiredWithApkUrl() {
        assertEquals(
            MigrationFlag.Required(apkUrl = "https://github.com/vidgame/Track/releases/download/v1.4/Track-v1.4.apk"),
            parseMigrationFlag("""{"migrationRequired": true, "apkUrl": "https://github.com/vidgame/Track/releases/download/v1.4/Track-v1.4.apk"}""")
        )
    }

    @Test fun requiredWithoutUsableUrlFallsBackToDefault() {
        assertEquals(MigrationFlag.Required(null), parseMigrationFlag("""{"migrationRequired": true}"""))
        assertEquals(MigrationFlag.Required(null), parseMigrationFlag("""{"migrationRequired": true, "downloadUrl": "http://exemple.fr"}"""))
    }

    @Test fun falseOrMissingFieldIsNotRequired() {
        assertEquals(MigrationFlag.NotRequired, parseMigrationFlag("""{"migrationRequired": false}"""))
        assertEquals(MigrationFlag.NotRequired, parseMigrationFlag("{}"))
    }

    @Test(expected = Exception::class) fun malformedJsonIsRejected() {
        parseMigrationFlag("pas du json")
    }
}
