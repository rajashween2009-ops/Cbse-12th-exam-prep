package com.cbse.boardprephub2027.web

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView

/**
 * Restricted JavaScript bridge used solely to persist JSON progress backups exported via Blob URLs
 * from the verified study hub origin.
 */
class BackupDownloadBridge(
    private val webViewProvider: () -> WebView?,
    private val onBackupReceived: (filename: String, jsonContent: String) -> Unit
) {

    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun saveBackupJson(rawFilename: String?, jsonContent: String?) {
        if (jsonContent.isNullOrBlank()) return
        if (jsonContent.length > MAX_BACKUP_BYTES) return
        val trimmed = jsonContent.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return

        val safeName = UrlPolicy.sanitizeBackupFilename(rawFilename)
        mainHandler.post {
            val currentUrl = webViewProvider()?.url
            if (UrlPolicy.classifyUrl(currentUrl) == UrlPolicy.UrlAction.LOAD_IN_WEBVIEW) {
                onBackupReceived(safeName, jsonContent)
            }
        }
    }

    companion object {
        const val BRIDGE_NAME = "AndroidBackupBridge"
        private const val MAX_BACKUP_BYTES = 5 * 1024 * 1024
    }
}
