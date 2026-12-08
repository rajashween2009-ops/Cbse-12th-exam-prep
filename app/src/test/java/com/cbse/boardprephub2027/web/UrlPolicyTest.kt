package com.cbse.boardprephub2027.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlPolicyTest {

    @Test
    fun `home and subpaths on allowed host load inside WebView`() {
        assertEquals(UrlPolicy.UrlAction.LOAD_IN_WEBVIEW, UrlPolicy.classifyUrlString("https://examprep12th.netlify.app"))
        assertEquals(UrlPolicy.UrlAction.LOAD_IN_WEBVIEW, UrlPolicy.classifyUrlString("https://examprep12th.netlify.app/"))
        assertEquals(UrlPolicy.UrlAction.LOAD_IN_WEBVIEW, UrlPolicy.classifyUrlString("https://examprep12th.netlify.app/js/app.js?v=1"))
    }

    @Test
    fun `cleartext http on allowed host is blocked`() {
        assertEquals(UrlPolicy.UrlAction.BLOCK, UrlPolicy.classifyUrlString("http://examprep12th.netlify.app"))
        assertEquals(UrlPolicy.UrlAction.BLOCK, UrlPolicy.classifyUrlString("http://examprep12th.netlify.app/index.html"))
    }

    @Test
    fun `external https links route to external browser`() {
        assertEquals(UrlPolicy.UrlAction.OPEN_EXTERNAL_BROWSER, UrlPolicy.classifyUrlString("https://ncert.nic.in/textbook.php"))
        assertEquals(UrlPolicy.UrlAction.OPEN_EXTERNAL_BROWSER, UrlPolicy.classifyUrlString("https://cbseacademic.nic.in/"))
    }

    @Test
    fun `mailto and tel links route to external app`() {
        assertEquals(UrlPolicy.UrlAction.OPEN_EXTERNAL_APP, UrlPolicy.classifyUrlString("mailto:support@example.com"))
        assertEquals(UrlPolicy.UrlAction.OPEN_EXTERNAL_APP, UrlPolicy.classifyUrlString("tel:+911234567890"))
    }

    @Test
    fun `dangerous or invalid schemes are blocked`() {
        assertEquals(UrlPolicy.UrlAction.BLOCK, UrlPolicy.classifyUrlString(null))
        assertEquals(UrlPolicy.UrlAction.BLOCK, UrlPolicy.classifyUrlString(""))
        assertEquals(UrlPolicy.UrlAction.BLOCK, UrlPolicy.classifyUrlString("javascript:alert(1)"))
        assertEquals(UrlPolicy.UrlAction.BLOCK, UrlPolicy.classifyUrlString("file:///android_asset/index.html"))
        assertEquals(UrlPolicy.UrlAction.BLOCK, UrlPolicy.classifyUrlString("content://com.android.provider/test"))
        assertEquals(UrlPolicy.UrlAction.BLOCK, UrlPolicy.classifyUrlString("data:text/html,<h1>Hi</h1>"))
    }

    @Test
    fun `cacheable request check permits only GET on study hub origin`() {
        assertTrue(UrlPolicy.isCacheableSiteRequest("https://examprep12th.netlify.app/css/variables.css", "GET"))
        assertFalse(UrlPolicy.isCacheableSiteRequest("https://examprep12th.netlify.app/css/variables.css", "POST"))
        assertFalse(UrlPolicy.isCacheableSiteRequest("https://example.com/css/variables.css", "GET"))
        assertFalse(UrlPolicy.isCacheableSiteRequest("http://examprep12th.netlify.app/index.html", "GET"))
    }

    @Test
    fun `backup filename sanitization prevents traversal and enforces json extension`() {
        assertEquals("CBSE_2027_PrepHub_Backup_2027-01-10.json", UrlPolicy.sanitizeBackupFilename("CBSE_2027_PrepHub_Backup_2027-01-10.json"))
        assertEquals("evil.json", UrlPolicy.sanitizeBackupFilename("../../evil.json"))
        assertEquals("my_backup.json", UrlPolicy.sanitizeBackupFilename("my_backup"))
        assertEquals("CBSE_2027_PrepHub_Backup.json", UrlPolicy.sanitizeBackupFilename("bad name?.txt"))
    }
}
