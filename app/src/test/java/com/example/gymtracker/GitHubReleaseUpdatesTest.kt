package com.example.gymtracker

import com.sun.net.httpserver.HttpServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress

class GitHubReleaseUpdatesTest {
    private fun releaseJson(
        tag: String = "v1.2",
        name: String? = "Track 1.2",
        body: String? = "- Nouveau graphique",
        draft: Boolean = false,
        prerelease: Boolean = false,
        assets: List<String> = listOf("Track-v1.2.apk")
    ) = JSONObject()
        .put("id", 42)
        .put("tag_name", tag)
        .put("name", name ?: JSONObject.NULL)
        .put("body", body ?: JSONObject.NULL)
        .put("draft", draft)
        .put("prerelease", prerelease)
        .put("assets", JSONArray(assets.mapIndexed { i, asset ->
            JSONObject().put("id", 100 + i).put("name", asset)
                .put("browser_download_url", "https://github.com/o/r/releases/download/$tag/$asset")
        }))

    @Test fun publishedReleaseBecomesRecommendedUpdateWithDefaults() {
        val info = parseGitHubRelease(releaseJson()).toAppUpdateInfo()!!
        assertEquals("v1.2", info.targetVersion)
        assertEquals("Track 1.2", info.title)
        assertEquals("- Nouveau graphique", info.whatsNew)
        assertEquals(DEFAULT_UPDATE_MESSAGE, info.message)
        assertEquals(DEFAULT_REMINDER_DAYS, info.recommendedReminderDays)
        assertEquals("https://github.com/o/r/releases/download/v1.2/Track-v1.2.apk", info.downloadUrl)
        assertFalse(parseGitHubRelease(releaseJson()).mandatory)
    }

    @Test fun metadataCommentRoundTripsAndStaysOutOfNotes() {
        val settings = ReleaseUpdateSettings(true, 7, "Corrige la synchro -- urgent", "")
        val body = buildReleaseBody("- Correctif\n- Autre", settings)
        assertTrue(body.startsWith("- Correctif\n- Autre\n\n<!-- track-update "))
        assertEquals(1, Regex("-->").findAll(body).count()) // jamais fermé trop tôt
        val (notes, parsed) = splitReleaseBody(body)
        assertEquals("- Correctif\n- Autre", notes)
        assertEquals(settings, parsed)
        val release = parseGitHubRelease(releaseJson(body = body))
        assertTrue(release.mandatory)
        assertEquals(7, release.toAppUpdateInfo()!!.recommendedReminderDays)
        assertEquals("Corrige la synchro -- urgent", release.toAppUpdateInfo()!!.message)
    }

    @Test fun mandatoryMarkerInTitleIsHonouredAndHidden() {
        val release = parseGitHubRelease(releaseJson(name = "Track 1.2 [obligatoire]"))
        assertTrue(release.mandatory)
        assertEquals("Track 1.2", release.toAppUpdateInfo()!!.title)
    }

    @Test fun unusableReleasesAreIgnored() {
        assertNull(parseGitHubRelease(releaseJson(draft = true)).toAppUpdateInfo())
        assertNull(parseGitHubRelease(releaseJson(prerelease = true)).toAppUpdateInfo())
        assertNull(parseGitHubRelease(releaseJson(tag = "nightly")).toAppUpdateInfo())
        assertNull(parseGitHubRelease(releaseJson(assets = listOf("notes.txt"))).toAppUpdateInfo())
    }

    @Test fun nullNameAndBodyAndBrokenMetadataFallBackToDefaults() {
        val info = parseGitHubRelease(releaseJson(name = null, body = null)).toAppUpdateInfo()!!
        assertEquals(DEFAULT_UPDATE_TITLE, info.title)
        assertEquals("", info.whatsNew)
        val broken = parseGitHubRelease(releaseJson(body = "Texte <!-- track-update {pas du json} -->"))
        assertEquals("Texte", broken.notes)
        assertEquals(ReleaseUpdateSettings(), broken.settings)
    }

    @Test fun explicitDownloadUrlOverridesReleaseAsset() {
        val body = buildReleaseBody("", ReleaseUpdateSettings(downloadUrl = "https://example.org/track.apk"))
        val info = parseGitHubRelease(releaseJson(body = body, assets = emptyList())).toAppUpdateInfo()!!
        assertEquals("https://example.org/track.apk", info.downloadUrl)
    }

    @Test fun repositoryNamesAreValidated() {
        assertEquals("vidgame" to "Track", parseGitHubRepo("vidgame/Track"))
        assertEquals("o" to "r", parseGitHubRepo(" o/r.git "))
        assertNull(parseGitHubRepo("vidgame"))
        assertNull(parseGitHubRepo("a/b/c"))
        assertNull(parseGitHubRepo("a/../b"))
        assertNull(parseGitHubRepo("a/b?x=1"))
    }

    // --- Client HTTP contre un faux serveur GitHub ---

    private lateinit var server: HttpServer
    private val requests = mutableListOf<String>()
    private val releases = mutableListOf<JSONObject>()
    private var nextId = 1

    private val base get() = "http://127.0.0.1:${server.address.port}"

    @Before fun startServer() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val method = exchange.requestHeaders.getFirst("X-HTTP-Method-Override") ?: exchange.requestMethod
            val body = exchange.requestBody.readBytes()
            requests += "$method ${exchange.requestURI} auth=${exchange.requestHeaders.getFirst("Authorization") ?: "-"}"
            val (code, response) = when {
                method == "GET" && path == "/repos/o/r/releases/latest" ->
                    releases.lastOrNull { !it.getBoolean("draft") }?.let { 200 to it.toString() } ?: (404 to """{"message":"Not Found"}""")
                method == "GET" && path == "/repos/o/r/releases" -> 200 to JSONArray(releases.reversed()).toString()
                method == "POST" && path == "/repos/o/r/releases" -> {
                    val input = JSONObject(String(body))
                    val release = JSONObject().put("id", nextId++).put("tag_name", input.getString("tag_name"))
                        .put("name", input.getString("name")).put("body", input.getString("body"))
                        .put("draft", input.getBoolean("draft")).put("prerelease", false).put("assets", JSONArray())
                    releases += release
                    201 to release.toString()
                }
                method == "PATCH" && path.startsWith("/repos/o/r/releases/") &&
                    releases.any { it.getInt("id") == path.substringAfterLast('/').toInt() } -> {
                    val release = releases.first { it.getInt("id") == path.substringAfterLast('/').toInt() }
                    val input = JSONObject(String(body))
                    for (key in listOf("name", "body", "draft")) if (input.has(key)) release.put(key, input.get(key))
                    200 to release.toString()
                }
                method == "POST" && path.startsWith("/upload/repos/o/r/releases/") -> {
                    val id = path.split('/')[6].toInt()
                    val name = exchange.requestURI.query.substringAfter("name=")
                    val release = releases.first { it.getInt("id") == id }
                    val asset = JSONObject().put("id", 500 + body.size).put("name", name)
                        .put("browser_download_url", "https://github.com/o/r/releases/download/${release.getString("tag_name")}/$name")
                    release.getJSONArray("assets").put(asset)
                    201 to asset.toString()
                }
                else -> 404 to """{"message":"Not Found"}"""
            }
            val bytes = response.toByteArray()
            exchange.sendResponseHeaders(code, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After fun stopServer() = server.stop(0)

    private fun client(token: String = "") = GitHubReleasesClient("o/r", token, base, "$base/upload")

    @Test fun repositoryWithoutReleaseMeansNoUpdate() {
        assertNull(client().latestRelease())
        assertEquals("GET /repos/o/r/releases/latest auth=-", requests.single())
    }

    @Test fun draftUploadThenPublishIsWhatTheAppSees() {
        val admin = client("secret-token")
        val draft = admin.createRelease("v2.0", DEFAULT_UPDATE_TITLE, buildReleaseBody("", ReleaseUpdateSettings()), draft = true)
        val apk = File.createTempFile("track", ".apk").apply { writeBytes(ByteArray(1234) { it.toByte() }); deleteOnExit() }
        admin.uploadApk(draft, "Track-v2.0.apk", apk)
        assertNull("un brouillon n'est jamais proposé", client().latestRelease())

        val withApk = admin.releaseForTag("v2.0")!!
        assertEquals(listOf("Track-v2.0.apk"), withApk.apks.map { it.name })
        admin.updateRelease(withApk.id, "Track 2", buildReleaseBody("- Nouveautés", ReleaseUpdateSettings(mandatory = true)), publish = true)

        val info = client().latestRelease()!!.toAppUpdateInfo()!!
        assertEquals("v2.0", info.targetVersion)
        assertEquals("Track 2", info.title)
        assertEquals("- Nouveautés", info.whatsNew)
        assertTrue(client().latestRelease()!!.mandatory)
        assertTrue(info.downloadUrl.endsWith("/v2.0/Track-v2.0.apk"))
        assertTrue(requests.filter { it.contains("auth=Bearer secret-token") }.size >= 4)
        assertTrue("l'app ne transmet jamais de jeton", requests.filter { it.contains("latest") }.all { it.endsWith("auth=-") })
    }

    @Test fun errorsAreReportedWithGitHubStatus() {
        try {
            client("t").updateRelease(999, "x", "y", publish = true)
            fail("expected error")
        } catch (error: GitHubHttpException) {
            assertEquals(404, error.code)
            assertEquals("GitHub (404) : Not Found", error.message)
        }
    }
}
