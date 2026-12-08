package com.cbse.boardprephub2027.offline

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.charset.StandardCharsets

class OfflineCacheManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `root url with and without trailing slash resolves to identical cache key`() {
        val keyWithoutSlash = OfflineCacheManager.cacheKeyForUrl("https://examprep12th.netlify.app")
        val keyWithSlash = OfflineCacheManager.cacheKeyForUrl("https://examprep12th.netlify.app/")
        val keyWithFragment = OfflineCacheManager.cacheKeyForUrl("https://examprep12th.netlify.app#main-content")

        assertEquals(keyWithoutSlash, keyWithSlash)
        assertEquals(keyWithSlash, keyWithFragment)
    }

    @Test
    fun `atomic save and read preserves bytes and metadata`() {
        val manager = OfflineCacheManager(tempFolder.newFolder("mirror"))
        val homeUrl = "https://examprep12th.netlify.app"
        assertFalse(manager.hasCachedHomePage(homeUrl))

        val payload = "<!DOCTYPE html><html><body>CBSE 2027</body></html>".toByteArray(StandardCharsets.UTF_8)
        manager.saveAtomically(homeUrl, payload, "text/html", "UTF-8")

        assertTrue(manager.hasCachedHomePage("https://examprep12th.netlify.app/"))
        val cached = manager.getCached("https://examprep12th.netlify.app/")
        assertNotNull(cached)
        assertArrayEquals(payload, cached!!.bytes)
        assertEquals("text/html", cached.mimeType)
        assertEquals("UTF-8", cached.encoding)
    }

    @Test
    fun `content type header parsing handles mime, charset, and defaults`() {
        assertEquals("text/html" to "utf-8", OfflineCacheManager.parseContentTypeHeader("text/html; charset=utf-8"))
        assertEquals(
            "application/javascript" to "UTF-8",
            OfflineCacheManager.parseContentTypeHeader("application/javascript; charset=\"UTF-8\"")
        )
        assertEquals(
            "text/css" to "UTF-8",
            OfflineCacheManager.parseContentTypeHeader(null, fallbackMime = "text/css")
        )
    }

    @Test
    fun `mime type inference matches common static web assets`() {
        assertEquals("text/html", OfflineCacheManager.inferMimeType("https://examprep12th.netlify.app/"))
        assertEquals("text/css", OfflineCacheManager.inferMimeType("https://examprep12th.netlify.app/css/layout.css"))
        assertEquals("application/javascript", OfflineCacheManager.inferMimeType("https://examprep12th.netlify.app/js/app.js"))
        assertEquals("application/json", OfflineCacheManager.inferMimeType("https://examprep12th.netlify.app/data.json"))
        assertEquals("image/svg+xml", OfflineCacheManager.inferMimeType("https://examprep12th.netlify.app/icon.svg"))
    }
}
