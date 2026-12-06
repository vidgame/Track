package com.example.gymtracker

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.UUID

class DriveMediaHttpTest {
    private class Reply(url: URL, val bytes: ByteArray, val length: Long = bytes.size.toLong()) : HttpURLConnection(url) {
        var closed = false
        override fun connect() {}
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode() = 200
        override fun getInputStream() = ByteArrayInputStream(bytes)
        override fun getContentLengthLong() = length
    }

    @Test fun discoveryPaginatesOwnerFoldersAndArchivePagesWithoutCreatingAnything() {
        val owner = "synthetic-owner"
        val mediaId = UUID.randomUUID().toString()
        val tag = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }
        val requests = mutableListOf<Reply>()
        val api = DriveMediaApi("synthetic-token", openConnection = { url ->
            val query = URLDecoder.decode(url.query, "UTF-8")
            val json = if (query.contains("mimeType='application/vnd.google-apps.folder'")) {
                assertTrue(query.contains("value='$tag'"))
                if (!query.contains("pageToken=")) JSONObject().put("files", JSONArray().put(JSONObject().put("id", "folder1"))).put("nextPageToken", "folder-next")
                else JSONObject().put("files", JSONArray().put(JSONObject().put("id", "folder2")))
            } else if (query.contains("'folder2' in parents")) JSONObject() else {
                assertTrue(query.contains("'folder1' in parents"))
                assertFalse("Folder discovery must not use a key-only appProperties filter", query.contains("appProperties has"))
                val item = JSONObject().put("id", if (query.contains("pageToken=")) "older" else "latest")
                    .put("size", "100").put("modifiedTime", "2026-10-28T10:00:00Z")
                    .put("appProperties", JSONObject().put("trackMedia", mediaId))
                val unrelated = JSONObject().put("id", "unrelated-zip").put("size", "100")
                val invalid = JSONObject().put("id", "invalid-tag").put("size", "100")
                    .put("appProperties", JSONObject().put("trackMedia", "not-a-media-id"))
                JSONObject().put("files", JSONArray().put(item).put(unrelated).put(invalid)).apply { if (!query.contains("pageToken=")) put("nextPageToken", "files-next") }
            }
            Reply(url, json.toString().toByteArray()).also { requests += it }
        }, checkNetwork = {})
        assertEquals(2, api.archives(owner).size)
        assertEquals(5, requests.size)
        assertTrue(requests.all { it.requestMethod == "GET" && it.closed && !it.instanceFollowRedirects })
        assertTrue(requests.all { it.getRequestProperty("Authorization") == "Bearer synthetic-token" })
    }

    @Test fun mediaVersionsListsTheFolderOnceAndIndexesTrackVersions() {
        var requests = 0
        val api = DriveMediaApi("synthetic", openConnection = { url ->
            requests++
            assertTrue(URLDecoder.decode(url.query, "UTF-8").contains("'folder1' in parents"))
            val files = JSONArray()
                .put(JSONObject().put("id", "a").put("appProperties", JSONObject().put("trackMedia", "m1").put("trackVersion", "v1")))
                .put(JSONObject().put("id", "b").put("appProperties", JSONObject().put("trackMedia", "m1").put("trackVersion", "v2")))
                .put(JSONObject().put("id", "unrelated"))
            Reply(url, JSONObject().put("files", files).toString().toByteArray())
        }, checkNetwork = {})
        val versions = api.mediaVersions("folder1")
        assertEquals(1, requests)
        assertEquals(setOf("m1" to "v1", "m1" to "v2"), versions.keys)
        assertEquals("b", versions.getValue("m1" to "v2").getString("id"))
    }

    @Test fun repeatedPageTokenStopsDiscoveryInsteadOfLoopingForever() {
        var requests = 0
        val api = DriveMediaApi("synthetic", openConnection = { url ->
            requests++
            Reply(url, """{"files":[],"nextPageToken":"same"}""".toByteArray())
        }, checkNetwork = {})
        assertThrows(IllegalArgumentException::class.java) { api.archives("owner") }
        assertEquals(2, requests)
    }

    @Test fun downloadsAreBoundedCheckedAndDisconnected(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val target = File.createTempFile("drive-http-test-", ".zip", context.cacheDir)
        val archive = DriveMediaArchive("file1", UUID.randomUUID().toString(), 1, 3)
        var reply: Reply? = null
        try {
            val good = DriveMediaApi("synthetic", openConnection = { url ->
                assertEquals("https://www.googleapis.com/drive/v3/files/file1?alt=media", url.toString())
                Reply(url, byteArrayOf(1, 2, 3)).also { reply = it }
            }, checkNetwork = {})
            good.download(archive, target) {}
            assertArrayEquals(byteArrayOf(1, 2, 3), target.readBytes())
            assertTrue(reply!!.closed)
            target.writeBytes(byteArrayOf())
            val oversized = DriveMediaApi("synthetic", openConnection = { url -> Reply(url, byteArrayOf(1, 2, 3, 4), -1).also { reply = it } }, checkNetwork = {})
            try { oversized.download(archive, target) {}; fail("Oversized response must fail") } catch (_: IllegalArgumentException) { }
            assertEquals(0L, target.length())
            assertTrue(reply!!.closed)
        } finally { target.delete() }
    }
}
